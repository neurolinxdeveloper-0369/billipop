package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Service
public class InventoryControlService {

    private final InvWasteEntryRepository wasteRepository;
    private final InvStockAuditRepository auditRepository;
    private final InvStockMovementRepository movementRepository;
    private final InvStockBatchRepository batchRepository;
    private final InvMaterialRepository materialRepository;
    private final InvStorageLocationRepository locationRepository;
    private final InvLocationStockRepository locationStockRepository;
    private final InvVendorMaterialPriceRepository vendorPriceRepository;
    private final InventoryLedgerService ledgerService;

    @Autowired(required = false) private InvProductionVarianceRepository varianceRepository;
    @Autowired(required = false) private InvPurchaseOrderRepository poRepository;
    @Autowired(required = false) private InvGoodsReceiptRepository grnRepository;
    @Autowired(required = false) private InvVendorInvoiceRepository invoiceRepository;
    @Autowired(required = false) private InvProductionBatchRepository productionRepository;
    @Autowired(required = false) private InvRecipeRepository recipeRepository;
    @Autowired(required = false) private CustomerOrderRepository orderRepository;
    @Autowired(required = false) private BranchRepository branchRepository;
    @Autowired(required = false) private InventoryAuditService auditService;
    @Autowired(required = false) private StockThresholdMonitorService thresholdMonitor;
    @Autowired(required = false) private CompanyRepository companyRepository;

    public InventoryControlService(
            InvWasteEntryRepository wasteRepository,
            InvStockAuditRepository auditRepository,
            InvStockMovementRepository movementRepository,
            InvStockBatchRepository batchRepository,
            InvMaterialRepository materialRepository,
            InvStorageLocationRepository locationRepository,
            InvLocationStockRepository locationStockRepository,
            InvVendorMaterialPriceRepository vendorPriceRepository,
            InventoryLedgerService ledgerService) {
        this.wasteRepository = wasteRepository;
        this.auditRepository = auditRepository;
        this.movementRepository = movementRepository;
        this.batchRepository = batchRepository;
        this.materialRepository = materialRepository;
        this.locationRepository = locationRepository;
        this.locationStockRepository = locationStockRepository;
        this.vendorPriceRepository = vendorPriceRepository;
        this.ledgerService = ledgerService;
    }

    public List<Map<String, Object>> listWaste(Company company) {
        return wasteRepository.findByCompanyOrderByRecordedAtDesc(company).stream().map(w -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", w.getId());
            dto.put("materialId", w.getMaterial().getId());
            dto.put("materialName", w.getMaterial().getName());
            dto.put("unit", w.getMaterial().getConsumptionUnit());
            dto.put("locationId", w.getLocation().getId());
            dto.put("locationName", w.getLocation().getName());
            dto.put("branchId", w.getBranch() != null ? w.getBranch().getId() : null);
            dto.put("quantity", w.getQuantity());
            dto.put("reason", w.getReason());
            dto.put("entryClassification", w.getEntryClassification() != null ? w.getEntryClassification() : "CONFIRMED_WASTE");
            dto.put("reviewStatus", w.getReviewStatus() != null ? w.getReviewStatus() : "APPROVED");
            dto.put("productionBatchId", w.getProductionBatchId());
            dto.put("expectedQty", w.getExpectedQty());
            dto.put("actualQty", w.getActualQty());
            dto.put("variancePercent", w.getVariancePercent());
            dto.put("costImpact", w.getCostImpact());
            dto.put("notes", w.getNotes());
            dto.put("recordedBy", w.getRecordedBy());
            dto.put("recordedAt", w.getRecordedAt());
            dto.put("reviewedBy", w.getReviewedBy());
            dto.put("reviewedAt", w.getReviewedAt());
            dto.put("reviewNotes", w.getReviewNotes());
            return dto;
        }).toList();
    }

    @Transactional
    public Map<String, Object> recordWaste(Company company, Branch branch, Map<String, Object> payload, String actor) {
        Long matId = Long.parseLong(String.valueOf(payload.get("materialId")));
        Long locId = Long.parseLong(String.valueOf(payload.get("locationId")));
        BigDecimal qty = new BigDecimal(String.valueOf(payload.get("quantity")));
        if (qty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Waste quantity must be greater than zero.");
        }
        String reason = payload.get("reason") != null
                ? InventoryRecipeProductionService.normalizeWasteReason(String.valueOf(payload.get("reason")))
                : "SPOILAGE";
        String classification = payload.get("entryClassification") != null && !String.valueOf(payload.get("entryClassification")).isBlank()
                ? String.valueOf(payload.get("entryClassification")).trim().toUpperCase(Locale.ROOT)
                : "CONFIRMED_WASTE";
        String clientKey = payload.get("idempotencyKey") != null && !String.valueOf(payload.get("idempotencyKey")).isBlank()
                ? String.valueOf(payload.get("idempotencyKey")).trim()
                : null;

        if (companyRepository != null) companyRepository.lockForPosWrite(company.getId());
        InvMaterial mat = materialRepository.findByIdAndCompany(matId, company)
                .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));
        InvStorageLocation loc = locationRepository.findByIdAndCompany(locId, company)
                .orElseThrow(() -> new IllegalArgumentException("Storage location not found"));

        if (clientKey != null) {
            var movement = movementRepository.findByCompanyAndIdempotencyKey(company, "WASTE-" + clientKey);
            if (movement.isPresent()) {
                InvWasteEntry existing = wasteRepository.findByIdAndCompany(movement.get().getReferenceId(), company)
                        .orElseThrow(() -> new IllegalStateException("The existing waste movement has no waste record."));
                if (!Objects.equals(branch == null ? null : branch.getId(), existing.getBranch() == null ? null : existing.getBranch().getId())
                        || !matId.equals(existing.getMaterial().getId()) || !locId.equals(existing.getLocation().getId())
                        || qty.compareTo(existing.getQuantity()) != 0 || !reason.equals(existing.getReason())
                        || !classification.equals(existing.getEntryClassification())) {
                    throw new IllegalStateException("This waste request key was already used for a different entry.");
                }
                return wasteResult(existing, mat);
            }
        }

        InvWasteEntry entry = new InvWasteEntry();
        entry.setCompany(company);
        entry.setBranch(branch);
        entry.setMaterial(mat);
        entry.setLocation(loc);
        entry.setQuantity(qty);
        entry.setReason(reason);
        entry.setEntryClassification(classification);
        entry.setReviewStatus("CONFIRMED_WASTE".equals(classification) ? "APPROVED" : "PENDING_REVIEW");
        entry.setNotes(payload.get("notes") != null ? String.valueOf(payload.get("notes")).trim() : null);
        entry.setRecordedBy(actor);
        entry = wasteRepository.save(entry);

        String idemKey = clientKey != null ? "WASTE-" + clientKey : "WASTE-" + entry.getId();
        List<InventoryLedgerService.ConsumedBatchSlice> slices = ledgerService.deductStock(
                company, branch, mat, loc, qty, "WASTE",
                "WASTE", entry.getId(), idemKey,
                "Waste (" + reason + "): " + (entry.getNotes() != null ? entry.getNotes() : ""),
                reason, actor, false);

        BigDecimal costImpact = slices.stream()
                .map(s -> s.quantity().multiply(s.unitCost()))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        entry.setCostImpact(costImpact);
        entry = wasteRepository.save(entry);

        if (auditService != null) {
            auditService.record(company, branch, "WASTE", "WASTE_RECORDED",
                    "WASTE_ENTRY", entry.getId(), actor, null,
                    "Recorded " + classification + " (" + reason + ") for " + mat.getName() + ": " + qty + " " + mat.getConsumptionUnit(),
                    null, Map.of("costImpact", costImpact));
        }

        return wasteResult(entry, mat);
    }

    private Map<String, Object> wasteResult(InvWasteEntry entry, InvMaterial mat) {
        return Map.of(
                "id", entry.getId(),
                "materialId", mat.getId(),
                "materialName", mat.getName(),
                "quantity", entry.getQuantity(),
                "reason", entry.getReason(),
                "entryClassification", entry.getEntryClassification(),
                "reviewStatus", entry.getReviewStatus(),
                "costImpact", entry.getCostImpact()
        );
    }

    public List<Map<String, Object>> listProductionVariances(Company company, String reviewStatusFilter) {
        if (varianceRepository == null) {
            return List.of();
        }
        return varianceRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                .filter(v -> reviewStatusFilter == null || reviewStatusFilter.isBlank()
                        || reviewStatusFilter.equalsIgnoreCase("ALL")
                        || reviewStatusFilter.equalsIgnoreCase(v.getReviewStatus()))
                .map(this::toVarianceDto)
                .toList();
    }

    @Transactional
    public Map<String, Object> reviewProductionVariance(
            Company company,
            Branch branch,
            Long varianceId,
            Map<String, Object> payload,
            String reviewer) {
        if (varianceRepository == null) {
            throw new IllegalStateException("Variance repository unavailable.");
        }
        InvProductionVariance v = varianceRepository.findByIdAndCompany(varianceId, company)
                .orElseThrow(() -> new IllegalArgumentException("Production variance not found"));

        String decision = payload.get("decision") != null
                ? String.valueOf(payload.get("decision")).trim().toUpperCase(Locale.ROOT)
                : "APPROVED_AS_WASTE";
        if (!Set.of("APPROVED_AS_WASTE", "APPROVED_NORMAL", "UNEXPLAINED_VARIANCE", "DISMISSED").contains(decision)) {
            throw new IllegalArgumentException("Invalid variance review decision: " + decision);
        }

        String wasteReason = payload.get("wasteReason") != null && !String.valueOf(payload.get("wasteReason")).isBlank()
                ? InventoryRecipeProductionService.normalizeWasteReason(String.valueOf(payload.get("wasteReason")))
                : (v.getWasteReason() != null ? v.getWasteReason() : "OTHER");
        String reviewNotes = payload.get("reviewNotes") != null ? String.valueOf(payload.get("reviewNotes")).trim() : null;

        v.setReviewStatus(decision);
        v.setWasteReason(wasteReason);
        v.setReviewedBy(reviewer);
        v.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        v.setReviewNotes(reviewNotes);

        if ("APPROVED_AS_WASTE".equals(decision)) {
            v.setClassification("CONFIRMED_WASTE");
            // Record an official waste ledger summary entry (stock was already deducted on production completion)
            if (v.getVarianceQty().compareTo(BigDecimal.ZERO) > 0 && v.getLocation() != null) {
                InvWasteEntry w = new InvWasteEntry();
                w.setCompany(company);
                w.setBranch(branch != null ? branch : v.getBranch());
                w.setMaterial(v.getMaterial());
                w.setLocation(v.getLocation());
                w.setQuantity(v.getVarianceQty());
                w.setReason(wasteReason);
                w.setEntryClassification("CONFIRMED_WASTE");
                w.setReviewStatus("APPROVED");
                w.setProductionBatchId(v.getProductionBatch().getId());
                w.setExpectedQty(v.getExpectedQty());
                w.setActualQty(v.getActualQty());
                w.setVariancePercent(v.getVariancePercent());
                w.setCostImpact(v.getVarianceCost().max(BigDecimal.ZERO));
                w.setNotes("Confirmed from production batch " + v.getProductionBatch().getBatchNumber()
                        + (reviewNotes != null ? " - " + reviewNotes : ""));
                w.setRecordedBy(v.getSubmittedBy());
                w.setReviewedBy(reviewer);
                w.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
                w.setReviewNotes(reviewNotes);
                wasteRepository.save(w);
            }
        } else if ("APPROVED_NORMAL".equals(decision)) {
            v.setClassification("NORMAL_VARIANCE");
        } else {
            v.setClassification("UNEXPLAINED_VARIANCE");
        }

        InvProductionVariance saved = varianceRepository.save(v);
        if (auditService != null) {
            auditService.record(company, branch, "WASTE_VARIANCE", "VARIANCE_REVIEWED",
                    "PRODUCTION_VARIANCE", saved.getId(), reviewer, null,
                    "Reviewed variance #" + saved.getId() + " as " + decision + " (" + saved.getClassification() + ")",
                    null, toVarianceDto(saved));
        }
        return toVarianceDto(saved);
    }

    public List<Map<String, Object>> listAudits(Company company) {
        return auditRepository.findByCompanyOrderByCreatedAtDesc(company).stream().map(a -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", a.getId());
            dto.put("auditNumber", a.getAuditNumber());
            dto.put("locationId", a.getLocation().getId());
            dto.put("locationName", a.getLocation().getName());
            dto.put("status", a.getStatus());
            dto.put("notes", a.getNotes());
            dto.put("createdBy", a.getCreatedBy());
            dto.put("createdAt", a.getCreatedAt());
            dto.put("items", a.getItems().stream().map(i -> Map.of(
                    "materialId", i.getMaterial().getId(),
                    "materialName", i.getMaterial().getName(),
                    "unit", i.getMaterial().getConsumptionUnit(),
                    "systemQty", i.getSystemQty(),
                    "countedQty", i.getCountedQty(),
                    "varianceQty", i.getVarianceQty(),
                    "costVariance", i.getCostVariance()
            )).toList());
            return dto;
        }).toList();
    }

    @Transactional
    public Map<String, Object> applyCycleCount(Company company, Branch branch, Map<String, Object> payload, String actor) {
        Long locId = Long.parseLong(String.valueOf(payload.get("locationId")));
        InvStorageLocation loc = locationRepository.findByIdAndCompany(locId, company)
                .orElseThrow(() -> new IllegalArgumentException("Storage location not found"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("At least one counted material is required.");
        }

        InvStockAudit audit = new InvStockAudit();
        audit.setCompany(company);
        audit.setBranch(branch);
        audit.setAuditNumber("AUD-" + System.currentTimeMillis());
        audit.setLocation(loc);
        audit.setStatus("APPLIED");
        audit.setNotes(payload.get("notes") != null ? String.valueOf(payload.get("notes")).trim() : null);
        audit.setCreatedBy(actor);
        audit = auditRepository.save(audit);

        for (Map<String, Object> row : items) {
            Long matId = Long.parseLong(String.valueOf(row.get("materialId")));
            BigDecimal countedQty = new BigDecimal(String.valueOf(row.get("countedQty")));
            InvMaterial mat = materialRepository.findByIdAndCompany(matId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));

            BigDecimal systemQty = locationStockRepository.findByLocationAndMaterial(loc, mat)
                    .map(InvLocationStock::getQuantity)
                    .orElse(BigDecimal.ZERO);
            BigDecimal variance = countedQty.subtract(systemQty);
            BigDecimal costVar = variance.multiply(mat.getAverageCost() != null ? mat.getAverageCost() : BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);

            InvStockAuditItem aItem = new InvStockAuditItem();
            aItem.setAudit(audit);
            aItem.setMaterial(mat);
            aItem.setSystemQty(systemQty);
            aItem.setCountedQty(countedQty);
            aItem.setVarianceQty(variance);
            aItem.setCostVariance(costVar);
            audit.getItems().add(aItem);

            ledgerService.adjustLocationStock(
                    company, branch, mat, loc, countedQty,
                    "AUDIT", audit.getId(), "Cycle count " + audit.getAuditNumber(), actor);
        }

        audit = auditRepository.save(audit);
        return Map.of("id", audit.getId(), "auditNumber", audit.getAuditNumber(), "status", audit.getStatus());
    }

    public List<Map<String, Object>> listMovements(Company company) {
        return movementRepository.findTop200ByCompanyOrderByCreatedAtDescIdDesc(company).stream().map(m -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", m.getId());
            dto.put("branchId", m.getBranch() != null ? m.getBranch().getId() : null);
            dto.put("branchName", m.getBranch() != null ? m.getBranch().getName() : "All Branches");
            dto.put("materialId", m.getMaterial().getId());
            dto.put("materialName", m.getMaterial().getName());
            dto.put("unit", m.getUnit() != null ? m.getUnit() : m.getMaterial().getConsumptionUnit());
            dto.put("locationName", m.getLocation() != null ? m.getLocation().getName() : "-");
            dto.put("movementType", m.getMovementType());
            dto.put("quantityDelta", m.getQuantityDelta());
            dto.put("balanceBefore", m.getBalanceBefore() != null ? m.getBalanceBefore() : BigDecimal.ZERO);
            dto.put("balanceAfter", m.getBalanceAfter());
            dto.put("unitCost", m.getUnitCost());
            dto.put("referenceType", m.getReferenceType());
            dto.put("referenceId", m.getReferenceId());
            dto.put("reason", m.getReason());
            dto.put("notes", m.getNotes());
            dto.put("createdBy", m.getCreatedBy());
            dto.put("createdAt", m.getCreatedAt());
            return dto;
        }).toList();
    }

    public List<Map<String, Object>> listBatches(Company company) {
        LocalDate today = LocalDate.now();
        LocalDate nearExpiryCutoff = today.plusDays(7);
        return batchRepository.findByCompanyOrderByReceivedAtDesc(company).stream().map(b -> {
            String expiryStatus = "NO_EXPIRY";
            if (b.getExpiryDate() != null) {
                if (b.getExpiryDate().isBefore(today)) {
                    expiryStatus = "EXPIRED";
                } else if (!b.getExpiryDate().isAfter(nearExpiryCutoff)) {
                    expiryStatus = "NEAR_EXPIRY";
                } else {
                    expiryStatus = "FRESH";
                }
            }
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", b.getId());
            dto.put("batchNumber", b.getBatchNumber());
            dto.put("materialId", b.getMaterial().getId());
            dto.put("materialName", b.getMaterial().getName());
            dto.put("unit", b.getMaterial().getConsumptionUnit());
            dto.put("locationName", b.getLocation().getName());
            dto.put("initialQty", b.getInitialQty());
            dto.put("remainingQty", b.getRemainingQty());
            dto.put("unitCost", b.getUnitCost());
            dto.put("expiryDate", b.getExpiryDate());
            dto.put("expiryStatus", expiryStatus);
            dto.put("receivedAt", b.getReceivedAt());
            return dto;
        }).toList();
    }

    public Map<String, Object> getAlertsAndReportSummary(Company company) {
        return getAlertsAndReportSummary(company, true);
    }

    public Map<String, Object> getAlertsAndReportSummary(Company company, boolean includeDemo) {
        List<InvMaterial> materials = materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company);
        List<InvWasteEntry> waste = wasteRepository.findByCompanyOrderByRecordedAtDesc(company);
        List<InvStockBatch> batches = batchRepository.findByCompanyOrderByReceivedAtDesc(company);

        Map<Long, BigDecimal> onOrderConsumptionByMat = computeOnOrderConsumptionByMaterial(company);
        Map<Long, BigDecimal> reservedConsumptionByMat = computeReservedConsumptionByMaterial(company);

        BigDecimal totalValuation = BigDecimal.ZERO;
        BigDecimal demoValuation = BigDecimal.ZERO;
        List<Map<String, Object>> alerts = new ArrayList<>();
        List<Map<String, Object>> poSuggestions = new ArrayList<>();
        List<Map<String, Object>> unconfiguredRestockItems = new ArrayList<>();

        int actualOutCount = 0;
        int actualLowCount = 0;
        int actualInStockCount = 0;
        int displayedInStockCount = 0;
        int poPendingCount = 0;
        int demoMaterialsCount = 0;

        for (InvMaterial m : materials) {
            BigDecimal actualStock = m.getCurrentStock() != null ? m.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal avgCost = m.getAverageCost() != null ? m.getAverageCost() : BigDecimal.ZERO;
            BigDecimal actualReorder = m.getReorderLevel() != null ? m.getReorderLevel() : BigDecimal.ZERO;
            BigDecimal actualMin = m.getMinimumStock() != null ? m.getMinimumStock() : BigDecimal.ZERO;
            BigDecimal actualThreshold = actualReorder.max(actualMin);
            BigDecimal actualTarget = m.getTargetStock() != null ? m.getTargetStock() : BigDecimal.ZERO;
            boolean hasRealReorder = actualThreshold.compareTo(BigDecimal.ZERO) > 0 && actualTarget.compareTo(BigDecimal.ZERO) > 0;
            boolean hasRealStock = actualStock.compareTo(BigDecimal.ZERO) > 0;

            totalValuation = totalValuation.add(actualStock.multiply(avgCost));

            // Actual operational counters (never polluted by demo data)
            if (actualStock.compareTo(BigDecimal.ZERO) <= 0) {
                actualOutCount++;
            } else if (hasRealReorder && actualStock.compareTo(actualThreshold) < 0) {
                actualLowCount++;
            } else {
                actualInStockCount++;
            }

            boolean isDemoOverlay = false;

            BigDecimal conv = m.getConversionFactor() != null && m.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                    ? m.getConversionFactor() : BigDecimal.ONE;

            BigDecimal stock = actualStock;
            BigDecimal reorder = actualReorder;
            BigDecimal minStock = actualMin;
            BigDecimal threshold = reorder.max(minStock);
            BigDecimal target = actualTarget;
            boolean hasThreshold = threshold.compareTo(BigDecimal.ZERO) > 0;
            boolean reorderConfigured = hasThreshold && target.compareTo(BigDecimal.ZERO) > 0;

            BigDecimal onOrder = onOrderConsumptionByMat.getOrDefault(m.getId(), BigDecimal.ZERO);
            BigDecimal reserved = reservedConsumptionByMat.getOrDefault(m.getId(), BigDecimal.ZERO);
            BigDecimal netPosition = stock.add(onOrder).subtract(reserved);
            if (onOrder.compareTo(BigDecimal.ZERO) > 0) {
                poPendingCount++;
            }

            boolean isOut = stock.compareTo(BigDecimal.ZERO) <= 0;
            boolean isLow = !isOut && hasThreshold && (stock.compareTo(threshold) < 0 || netPosition.compareTo(threshold) < 0);

            if (!isOut && !isLow) {
                displayedInStockCount++;
                continue;
            }

            String severity = isOut ? "OUT_OF_STOCK" : "LOW_STOCK";
            boolean hasPendingPo = onOrder.compareTo(BigDecimal.ZERO) > 0;

            Map<String, Object> alertDto = new LinkedHashMap<>();
            alertDto.put("materialId", m.getId());
            alertDto.put("materialName", m.getName());
            alertDto.put("currentStock", stock);
            alertDto.put("reorderLevel", reorder);
            alertDto.put("minimumStock", minStock);
            alertDto.put("targetStock", target);
            alertDto.put("onOrderStock", onOrder);
            alertDto.put("reservedStock", reserved);
            alertDto.put("consumptionUnit", m.getConsumptionUnit());
            alertDto.put("severity", severity);
            alertDto.put("hasPendingPo", hasPendingPo);
            alertDto.put("reorderConfigured", reorderConfigured);
            alertDto.put("configurationStatus", reorderConfigured ? "CONFIGURED" : "REORDER_CONFIG_REQUIRED");
            alertDto.put("isDemo", isDemoOverlay);
            alerts.add(alertDto);

            if (!reorderConfigured) {
                Map<String, Object> uncfg = new LinkedHashMap<>();
                uncfg.put("materialId", m.getId());
                uncfg.put("materialName", m.getName());
                uncfg.put("categoryName", m.getCategory() != null ? m.getCategory().getName() : "Uncategorized");
                uncfg.put("currentStock", stock);
                uncfg.put("onOrderStock", onOrder);
                uncfg.put("reservedStock", reserved);
                uncfg.put("consumptionUnit", m.getConsumptionUnit());
                uncfg.put("purchaseUnit", m.getPurchaseUnit());
                uncfg.put("vendorId", m.getDefaultVendor() != null ? m.getDefaultVendor().getId() : null);
                uncfg.put("vendorName", m.getDefaultVendor() != null ? m.getDefaultVendor().getName() : "Unassigned");
                uncfg.put("severity", severity);
                uncfg.put("hasPendingPo", hasPendingPo);
                uncfg.put("configurationStatus", "REORDER_CONFIG_REQUIRED");
                uncfg.put("reason", (isOut ? "Out of stock" : "Low stock") + " — Reorder Configuration Required");
                unconfiguredRestockItems.add(uncfg);
                continue;
            }

            // Suggested = Target - (Available + OnOrder - Reserved)
            BigDecimal deficitConsumption = target.subtract(netPosition).max(BigDecimal.ZERO);

            if (deficitConsumption.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal moq = m.getMinOrderQty() != null && m.getMinOrderQty().compareTo(BigDecimal.ZERO) > 0
                        ? m.getMinOrderQty() : BigDecimal.ONE;
                BigDecimal suggestedPurchaseQty = deficitConsumption.divide(conv, 2, RoundingMode.CEILING).max(moq);
                BigDecimal estPrice = BigDecimal.ZERO;
                if (m.getDefaultVendor() != null) {
                    estPrice = vendorPriceRepository.findByVendorAndMaterial(m.getDefaultVendor(), m)
                            .map(InvVendorMaterialPrice::getUnitPrice)
                            .orElse(m.getPurchasePrice() != null && m.getPurchasePrice().compareTo(BigDecimal.ZERO) > 0
                                    ? m.getPurchasePrice() : avgCost.multiply(conv));
                } else if (m.getPurchasePrice() != null && m.getPurchasePrice().compareTo(BigDecimal.ZERO) > 0) {
                    estPrice = m.getPurchasePrice();
                }
                boolean isDemoPrice = false;
                if (estPrice.compareTo(BigDecimal.ZERO) <= 0 && isDemoOverlay && m.getDemoUnitPrice() != null) {
                    estPrice = m.getDemoUnitPrice();
                    isDemoPrice = true;
                }
                BigDecimal estTotalValue = suggestedPurchaseQty.multiply(estPrice).setScale(2, RoundingMode.HALF_UP);
                String calcBreakdown = "Target (" + target.stripTrailingZeros().toPlainString() + ") - [Avail ("
                        + stock.stripTrailingZeros().toPlainString() + ") + OnOrder ("
                        + onOrder.stripTrailingZeros().toPlainString() + ") - Reserved ("
                        + reserved.stripTrailingZeros().toPlainString() + ")] = "
                        + deficitConsumption.stripTrailingZeros().toPlainString() + " " + m.getConsumptionUnit()
                        + " -> " + suggestedPurchaseQty.stripTrailingZeros().toPlainString() + " " + m.getPurchaseUnit();

                Map<String, Object> sug = new LinkedHashMap<>();
                sug.put("materialId", m.getId());
                sug.put("materialName", m.getName());
                sug.put("categoryName", m.getCategory() != null ? m.getCategory().getName() : "Uncategorized");
                sug.put("vendorId", m.getDefaultVendor() != null ? m.getDefaultVendor().getId() : null);
                sug.put("vendorName", m.getDefaultVendor() != null ? m.getDefaultVendor().getName() : "Unassigned");
                sug.put("vendorWhatsappVerified", m.getDefaultVendor() != null && Boolean.TRUE.equals(m.getDefaultVendor().getWhatsappVerified()));
                sug.put("currentStock", stock);
                sug.put("reorderLevel", reorder);
                sug.put("minimumStock", minStock);
                sug.put("onOrderStock", onOrder);
                sug.put("reservedStock", reserved);
                sug.put("targetStock", target);
                sug.put("suggestedQty", suggestedPurchaseQty);
                sug.put("purchaseUnit", m.getPurchaseUnit());
                sug.put("consumptionUnit", m.getConsumptionUnit());
                sug.put("conversionFactor", conv);
                sug.put("estimatedUnitPrice", estPrice);
                sug.put("estimatedPurchaseValue", estTotalValue);
                sug.put("isDemoPrice", isDemoPrice);
                sug.put("isDemo", isDemoOverlay);
                sug.put("severity", severity);
                sug.put("hasPendingPo", hasPendingPo);
                sug.put("reorderConfigured", true);
                sug.put("reason", isOut
                        ? "Out of stock (Available " + stock.stripTrailingZeros().toPlainString() + " " + m.getConsumptionUnit() + ")"
                        : "Below reorder level (" + stock.stripTrailingZeros().toPlainString() + " < " + threshold.stripTrailingZeros().toPlainString() + " " + m.getConsumptionUnit() + ")");
                sug.put("calculationBreakdown", calcBreakdown);
                poSuggestions.add(sug);
            }
        }

        LocalDate today = LocalDate.now();
        LocalDate nearCutoff = today.plusDays(7);
        List<Map<String, Object>> expiryAlerts = new ArrayList<>();
        for (InvStockBatch b : batches) {
            if (b.getRemainingQty() == null || b.getRemainingQty().compareTo(BigDecimal.ZERO) <= 0 || b.getExpiryDate() == null) {
                continue;
            }
            if (!b.getExpiryDate().isAfter(nearCutoff)) {
                expiryAlerts.add(Map.of(
                        "batchId", b.getId(),
                        "batchNumber", b.getBatchNumber(),
                        "materialId", b.getMaterial().getId(),
                        "materialName", b.getMaterial().getName(),
                        "locationName", b.getLocation().getName(),
                        "remainingQty", b.getRemainingQty(),
                        "unit", b.getMaterial().getConsumptionUnit(),
                        "expiryDate", b.getExpiryDate(),
                        "severity", b.getExpiryDate().isBefore(today) ? "EXPIRED" : "NEAR_EXPIRY"
                ));
            }
        }

        BigDecimal totalWasteCost = waste.stream()
                .map(w -> w.getCostImpact() != null ? w.getCostImpact() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long pendingVarianceCount = varianceRepository != null
                ? varianceRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                    .filter(v -> "PENDING_REVIEW".equals(v.getReviewStatus())).count()
                : 0L;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalMaterials", materials.size());
        summary.put("totalStockValuation", totalValuation.setScale(2, RoundingMode.HALF_UP));
        summary.put("demoStockValuation", demoValuation.setScale(2, RoundingMode.HALF_UP));
        summary.put("demoMaterialsCount", demoMaterialsCount);
        summary.put("actualOutOfStockCount", actualOutCount);
        summary.put("actualLowStockCount", actualLowCount);
        summary.put("actualInStockCount", actualInStockCount);
        summary.put("alertCount", alerts.size());
        summary.put("outOfStockCount", alerts.stream().filter(a -> "OUT_OF_STOCK".equals(a.get("severity"))).count());
        summary.put("lowStockCount", alerts.stream().filter(a -> "LOW_STOCK".equals(a.get("severity"))).count());
        summary.put("inStockCount", displayedInStockCount);
        summary.put("poPendingCount", poPendingCount);
        summary.put("unconfiguredCount", unconfiguredRestockItems.size());
        summary.put("suggestionCount", poSuggestions.size());
        summary.put("expiryAlertCount", expiryAlerts.size());
        summary.put("pendingVarianceCount", pendingVarianceCount);
        summary.put("totalWasteCost", totalWasteCost.setScale(2, RoundingMode.HALF_UP));
        summary.put("alerts", alerts);
        summary.put("expiryAlerts", expiryAlerts);
        summary.put("poSuggestions", poSuggestions);
        summary.put("unconfiguredRestockItems", unconfiguredRestockItems);
        summary.put("alertHistory", thresholdMonitor != null ? thresholdMonitor.listAlertHistory(company, null) : List.of());
        return summary;
    }

    public Map<String, Object> getIntelligenceReport(
            Company company,
            Long branchId,
            LocalDate startDate,
            LocalDate endDate,
            Long categoryId,
            Long dishId,
            Long materialId,
            Long vendorId) {
        LocalDateTime startDt = startDate != null ? startDate.atStartOfDay() : LocalDate.now().minusDays(30).atStartOfDay();
        LocalDateTime endDt = endDate != null ? endDate.plusDays(1).atStartOfDay() : LocalDate.now().plusDays(1).atStartOfDay();

        List<InvMaterial> materials = materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company).stream()
                .filter(m -> categoryId == null || (m.getCategory() != null && m.getCategory().getId().equals(categoryId)))
                .filter(m -> materialId == null || m.getId().equals(materialId))
                .filter(m -> vendorId == null || (m.getDefaultVendor() != null && m.getDefaultVendor().getId().equals(vendorId)))
                .toList();

        List<InvStockMovement> movements = movementRepository.findTop200ByCompanyOrderByCreatedAtDescIdDesc(company).stream()
                .filter(m -> !m.getCreatedAt().isBefore(startDt) && m.getCreatedAt().isBefore(endDt))
                .filter(m -> branchId == null || (m.getBranch() != null && m.getBranch().getId().equals(branchId)))
                .filter(m -> materialId == null || m.getMaterial().getId().equals(materialId))
                .filter(m -> categoryId == null || (m.getMaterial().getCategory() != null && m.getMaterial().getCategory().getId().equals(categoryId)))
                .toList();

        BigDecimal consumptionCost = BigDecimal.ZERO;
        Map<Long, BigDecimal> consumedQtyByMat = new HashMap<>();
        Map<Long, BigDecimal> consumedCostByMat = new HashMap<>();
        for (InvStockMovement m : movements) {
            if ("PRODUCTION_DEDUCTION".equals(m.getMovementType())
                    || "POS_SALE_DEDUCTION".equals(m.getMovementType())
                    || "PRODUCTION_VARIANCE_DEDUCTION".equals(m.getMovementType())) {
                BigDecimal qty = m.getQuantityDelta().abs();
                BigDecimal cost = qty.multiply(m.getUnitCost() != null ? m.getUnitCost() : BigDecimal.ZERO);
                consumptionCost = consumptionCost.add(cost);
                consumedQtyByMat.merge(m.getMaterial().getId(), qty, BigDecimal::add);
                consumedCostByMat.merge(m.getMaterial().getId(), cost, BigDecimal::add);
            }
        }

        BigDecimal posRevenue = BigDecimal.ZERO;
        if (orderRepository != null) {
            List<CustomerOrder> orders = branchId != null
                    ? orderRepository.findByCompanyAndBranchIdAndCreatedAtBetweenOrderByIdDesc(company, branchId, startDt, endDt)
                    : orderRepository.findByCompanyAndCreatedAtBetweenOrderByIdDesc(company, startDt, endDt);
            posRevenue = orders.stream()
                    .filter(o -> "Completed".equalsIgnoreCase(o.getStatus()) || "Paid".equalsIgnoreCase(o.getStatus()))
                    .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        BigDecimal foodCostPercent = posRevenue.compareTo(BigDecimal.ZERO) > 0
                ? consumptionCost.multiply(new BigDecimal("100")).divide(posRevenue, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        List<Map<String, Object>> productionHistory = productionRepository != null
                ? productionRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                    .filter(p -> !p.getCreatedAt().isBefore(startDt) && p.getCreatedAt().isBefore(endDt))
                    .filter(p -> branchId == null || (p.getBranch() != null && p.getBranch().getId().equals(branchId)))
                    .filter(p -> dishId == null || p.getDish().getId().equals(dishId))
                    .map(p -> {
                        BigDecimal produced = p.getProducedQty() != null && p.getProducedQty().compareTo(BigDecimal.ZERO) > 0
                                ? p.getProducedQty() : p.getPlannedQty();
                        BigDecimal costPerUnit = produced != null && produced.compareTo(BigDecimal.ZERO) > 0
                                ? p.getTotalMaterialCost().divide(produced, 2, RoundingMode.HALF_UP)
                                : BigDecimal.ZERO;
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("batchNumber", p.getBatchNumber());
                        row.put("dishName", p.getDish().getName());
                        row.put("status", p.getStatus());
                        row.put("plannedQty", p.getPlannedQty());
                        row.put("producedQty", p.getProducedQty());
                        row.put("yieldUnit", p.getYieldUnit());
                        row.put("expectedCost", p.getExpectedTotalCost());
                        row.put("actualCost", p.getTotalMaterialCost());
                        row.put("varianceCost", p.getTotalVarianceCost());
                        row.put("costPerUnit", costPerUnit);
                        row.put("createdBy", p.getCreatedBy());
                        row.put("createdAt", p.getCreatedAt());
                        return row;
                    }).toList()
                : List.of();

        List<Map<String, Object>> variances = varianceRepository != null
                ? varianceRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                    .filter(v -> !v.getCreatedAt().isBefore(startDt) && v.getCreatedAt().isBefore(endDt))
                    .filter(v -> branchId == null || (v.getBranch() != null && v.getBranch().getId().equals(branchId)))
                    .filter(v -> materialId == null || v.getMaterial().getId().equals(materialId))
                    .map(this::toVarianceDto).toList()
                : List.of();

        List<Map<String, Object>> vendorPerformance = new ArrayList<>();
        if (poRepository != null) {
            Map<Long, Map<String, Object>> byVendor = new LinkedHashMap<>();
            for (InvPurchaseOrder po : poRepository.findByCompanyOrderByCreatedAtDesc(company)) {
                if (po.getCreatedAt().isBefore(startDt) || !po.getCreatedAt().isBefore(endDt)) continue;
                if (branchId != null && (po.getBranch() == null || !po.getBranch().getId().equals(branchId))) continue;
                if (vendorId != null && !po.getVendor().getId().equals(vendorId)) continue;
                Map<String, Object> vp = byVendor.computeIfAbsent(po.getVendor().getId(), k -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("vendorId", po.getVendor().getId());
                    m.put("vendorName", po.getVendor().getName());
                    m.put("poCount", 0);
                    m.put("receivedCount", 0);
                    m.put("totalSpend", BigDecimal.ZERO);
                    m.put("discrepancyCount", 0);
                    return m;
                });
                vp.put("poCount", ((Integer) vp.get("poCount")) + 1);
                if ("RECEIVED".equals(po.getStatus()) || "PARTIALLY_RECEIVED".equals(po.getStatus())) {
                    vp.put("receivedCount", ((Integer) vp.get("receivedCount")) + 1);
                }
                vp.put("totalSpend", ((BigDecimal) vp.get("totalSpend")).add(po.getTotalAmount() != null ? po.getTotalAmount() : BigDecimal.ZERO));
            }
            if (invoiceRepository != null) {
                for (InvVendorInvoice inv : invoiceRepository.findByCompanyOrderByCreatedAtDesc(company)) {
                    if (inv.getVendor() != null && byVendor.containsKey(inv.getVendor().getId())
                            && "DISCREPANCY_REVIEW".equals(inv.getStatus())) {
                        Map<String, Object> vp = byVendor.get(inv.getVendor().getId());
                        vp.put("discrepancyCount", ((Integer) vp.get("discrepancyCount")) + 1);
                    }
                }
            }
            vendorPerformance.addAll(byVendor.values());
        }

        List<Map<String, Object>> branchInventory = new ArrayList<>();
        if (branchRepository != null) {
            Map<Long, BigDecimal> valByBranch = new HashMap<>();
            for (InvLocationStock ls : locationStockRepository.findByCompany(company)) {
                Long bId = ls.getBranch() != null ? ls.getBranch().getId() : 0L;
                BigDecimal val = ls.getQuantity().multiply(ls.getMaterial().getAverageCost() != null ? ls.getMaterial().getAverageCost() : BigDecimal.ZERO);
                valByBranch.merge(bId, val, BigDecimal::add);
            }
            for (Branch b : branchRepository.findByCompany(company)) {
                branchInventory.add(Map.of(
                        "branchId", b.getId(),
                        "branchName", b.getName(),
                        "stockValuation", valByBranch.getOrDefault(b.getId(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
                ));
            }
        }

        List<Map<String, Object>> materialConsumption = materials.stream().map(m -> Map.<String, Object>of(
                "materialId", m.getId(),
                "materialName", m.getName(),
                "unit", m.getConsumptionUnit(),
                "consumedQty", consumedQtyByMat.getOrDefault(m.getId(), BigDecimal.ZERO),
                "consumedCost", consumedCostByMat.getOrDefault(m.getId(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
                "currentStock", m.getCurrentStock(),
                "valuation", m.getCurrentStock().multiply(m.getAverageCost()).setScale(2, RoundingMode.HALF_UP)
        )).toList();

        List<Map<String, Object>> invoiceDiscrepancies = invoiceRepository != null
                ? invoiceRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                    .filter(inv -> !inv.getCreatedAt().isBefore(startDt) && inv.getCreatedAt().isBefore(endDt))
                    .filter(inv -> branchId == null || (inv.getBranch() != null && inv.getBranch().getId().equals(branchId)))
                    .filter(inv -> vendorId == null || (inv.getVendor() != null && inv.getVendor().getId().equals(vendorId)))
                    .map(inv -> Map.<String, Object>of(
                            "id", inv.getId(),
                            "invoiceNumber", inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : "-",
                            "vendorName", inv.getVendor() != null ? inv.getVendor().getName() : (inv.getExtractedVendorName() != null ? inv.getExtractedVendorName() : "Unknown"),
                            "status", inv.getStatus(),
                            "totalAmount", inv.getTotalAmount() != null ? inv.getTotalAmount() : BigDecimal.ZERO,
                            "poTotalAmount", inv.getPoTotalAmount() != null ? inv.getPoTotalAmount() : BigDecimal.ZERO,
                            "taxDifference", inv.getTaxDifference() != null ? inv.getTaxDifference() : BigDecimal.ZERO,
                            "discrepancySummary", inv.getDiscrepancySummary() != null ? inv.getDiscrepancySummary() : ""
                    )).toList()
                : List.of();

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("posRevenue", posRevenue.setScale(2, RoundingMode.HALF_UP));
        report.put("totalConsumptionCost", consumptionCost.setScale(2, RoundingMode.HALF_UP));
        report.put("foodCostPercent", foodCostPercent);
        report.put("materialConsumption", materialConsumption);
        report.put("productionHistory", productionHistory);
        report.put("variances", variances);
        report.put("vendorPerformance", vendorPerformance);
        report.put("branchInventory", branchInventory);
        report.put("invoiceDiscrepancies", invoiceDiscrepancies);
        return report;
    }

    private Map<Long, BigDecimal> computeOnOrderConsumptionByMaterial(Company company) {
        Map<Long, BigDecimal> map = new HashMap<>();
        if (poRepository == null) return map;
        List<InvPurchaseOrder> openPos = poRepository.findByCompanyAndStatusIn(
                company, StockThresholdMonitorService.OPEN_PO_STATUSES);
        for (InvPurchaseOrder po : openPos) {
            for (InvPurchaseOrderItem item : po.getItems()) {
                BigDecimal remainingPurchase = item.getOrderedQty().subtract(item.getReceivedQty()).max(BigDecimal.ZERO);
                BigDecimal conv = item.getMaterial().getConversionFactor() != null && item.getMaterial().getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                        ? item.getMaterial().getConversionFactor() : BigDecimal.ONE;
                map.merge(item.getMaterial().getId(), remainingPurchase.multiply(conv), BigDecimal::add);
            }
        }
        return map;
    }

    private Map<Long, BigDecimal> computeReservedConsumptionByMaterial(Company company) {
        Map<Long, BigDecimal> map = new HashMap<>();
        if (productionRepository == null) return map;
        List<InvProductionBatch> activeBatches = productionRepository.findByCompanyAndStatusIn(
                company, List.of("PLANNED", "IN_PROGRESS"));
        for (InvProductionBatch b : activeBatches) {
            for (InvProductionBatchItem item : b.getItems()) {
                BigDecimal req = item.getExpectedQty() != null ? item.getExpectedQty() : BigDecimal.ZERO;
                map.merge(item.getMaterial().getId(), req, BigDecimal::add);
            }
        }
        return map;
    }

    private Map<String, Object> toVarianceDto(InvProductionVariance v) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", v.getId());
        dto.put("productionBatchId", v.getProductionBatch().getId());
        dto.put("batchNumber", v.getProductionBatch().getBatchNumber());
        dto.put("dishName", v.getProductionBatch().getDish().getName());
        dto.put("materialId", v.getMaterial().getId());
        dto.put("materialName", v.getMaterial().getName());
        dto.put("unit", v.getMaterial().getConsumptionUnit());
        dto.put("locationName", v.getLocation() != null ? v.getLocation().getName() : "-");
        dto.put("expectedQty", v.getExpectedQty());
        dto.put("actualQty", v.getActualQty());
        dto.put("varianceQty", v.getVarianceQty());
        dto.put("variancePercent", v.getVariancePercent());
        dto.put("varianceCost", v.getVarianceCost());
        dto.put("acceptableLimitPercent", v.getAcceptableLimitPercent());
        dto.put("classification", v.getClassification());
        dto.put("wasteReason", v.getWasteReason());
        dto.put("reviewStatus", v.getReviewStatus());
        dto.put("notes", v.getNotes());
        dto.put("submittedBy", v.getSubmittedBy());
        dto.put("reviewedBy", v.getReviewedBy());
        dto.put("reviewedAt", v.getReviewedAt());
        dto.put("reviewNotes", v.getReviewNotes());
        dto.put("createdAt", v.getCreatedAt());
        return dto;
    }
}
