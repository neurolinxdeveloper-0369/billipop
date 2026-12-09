package com.tech.source.service;

import com.fasterxml.jackson.databind.ObjectMapper;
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
public class InventoryProcurementService {

    private final InvVendorRepository vendorRepository;
    private final InvVendorMaterialPriceRepository priceRepository;
    private final InvPurchaseOrderRepository poRepository;
    private final InvGoodsReceiptRepository grnRepository;
    private final InvVendorPaymentRepository paymentRepository;
    private final InvMaterialRepository materialRepository;
    private final InvStorageLocationRepository locationRepository;
    private final InventoryLedgerService ledgerService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false) private InvPoHistoryRepository poHistoryRepository;
    @Autowired(required = false) private InvProductionBatchRepository productionRepository;
    @Autowired(required = false) private InvVendorInvoiceRepository invoiceRepository;
    @Autowired(required = false) private InventoryAuditService auditService;
    @Autowired(required = false) private StockThresholdMonitorService thresholdMonitor;

    public InventoryProcurementService(
            InvVendorRepository vendorRepository,
            InvVendorMaterialPriceRepository priceRepository,
            InvPurchaseOrderRepository poRepository,
            InvGoodsReceiptRepository grnRepository,
            InvVendorPaymentRepository paymentRepository,
            InvMaterialRepository materialRepository,
            InvStorageLocationRepository locationRepository,
            InventoryLedgerService ledgerService) {
        this.vendorRepository = vendorRepository;
        this.priceRepository = priceRepository;
        this.poRepository = poRepository;
        this.grnRepository = grnRepository;
        this.paymentRepository = paymentRepository;
        this.materialRepository = materialRepository;
        this.locationRepository = locationRepository;
        this.ledgerService = ledgerService;
    }

    public List<InvVendor> listVendors(Company company) {
        return vendorRepository.findByCompanyOrderByNameAsc(company);
    }

    @Transactional
    public InvVendor saveVendor(Company company, Long id, Map<String, Object> payload) {
        String name = str(payload.get("name"));
        if (name.isBlank()) {
            throw new IllegalArgumentException("Vendor name is required.");
        }
        InvVendor vendor = id != null
                ? vendorRepository.findByIdAndCompany(id, company)
                    .orElseThrow(() -> new IllegalArgumentException("Vendor not found"))
                : new InvVendor();
        vendor.setCompany(company);
        if (id == null) vendor.setIsActive(true);
        vendor.setName(name);
        vendor.setContactPerson(strOrNull(payload.get("contactPerson")));
        vendor.setPhone(strOrNull(payload.get("phone")));

        String waRaw = strOrNull(payload.get("whatsappNumber"));
        if (waRaw != null) {
            String normalizedWa = WhatsAppNotificationService.normalizePhone(waRaw);
            if (normalizedWa == null) {
                throw new IllegalArgumentException("Invalid WhatsApp phone number format.");
            }
            vendor.setWhatsappNumber(normalizedWa);
        } else {
            vendor.setWhatsappNumber(null);
        }
        if (payload.containsKey("whatsappVerified")) {
            boolean wantVerified = Boolean.TRUE.equals(payload.get("whatsappVerified"));
            if (wantVerified && vendor.getWhatsappNumber() == null && WhatsAppNotificationService.normalizePhone(vendor.getPhone()) == null) {
                throw new IllegalArgumentException("Cannot mark WhatsApp verified without a valid WhatsApp or phone number.");
            }
            vendor.setWhatsappVerified(wantVerified);
        }
        if (payload.get("leadTimeDays") != null && !String.valueOf(payload.get("leadTimeDays")).isBlank()) {
            vendor.setLeadTimeDays(Math.max(0, Integer.parseInt(String.valueOf(payload.get("leadTimeDays")).trim())));
        }

        vendor.setEmail(strOrNull(payload.get("email")));
        vendor.setAddress(strOrNull(payload.get("address")));
        vendor.setGstNumber(strOrNull(payload.get("gstNumber")));
        vendor.setPaymentTerms(strOrNull(payload.get("paymentTerms")));
        return vendorRepository.save(vendor);
    }

    @Transactional
    public InvVendor toggleVendorActive(Company company, Long id, boolean active) {
        InvVendor vendor = vendorRepository.findByIdAndCompany(id, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found"));
        vendor.setIsActive(active);
        return vendorRepository.save(vendor);
    }

    public List<Map<String, Object>> listVendorPrices(Company company) {
        return priceRepository.findByCompany(company).stream().map(p -> Map.<String, Object>of(
                "id", p.getId(),
                "vendorId", p.getVendor().getId(),
                "vendorName", p.getVendor().getName(),
                "materialId", p.getMaterial().getId(),
                "materialName", p.getMaterial().getName(),
                "unitPrice", p.getUnitPrice(),
                "purchaseUnit", p.getPurchaseUnit(),
                "lastUpdated", p.getLastUpdated()
        )).toList();
    }

    @Transactional
    public Map<String, Object> upsertVendorPrice(Company company, Map<String, Object> payload) {
        Long vendorId = Long.parseLong(String.valueOf(payload.get("vendorId")));
        Long materialId = Long.parseLong(String.valueOf(payload.get("materialId")));
        BigDecimal unitPrice = new BigDecimal(String.valueOf(payload.get("unitPrice")));
        if (unitPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Unit price cannot be negative.");
        }

        InvVendor vendor = vendorRepository.findByIdAndCompany(vendorId, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found"));
        InvMaterial mat = materialRepository.findByIdAndCompany(materialId, company)
                .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));

        InvVendorMaterialPrice price = priceRepository.findByVendorAndMaterial(vendor, mat)
                .orElseGet(InvVendorMaterialPrice::new);
        price.setCompany(company);
        price.setVendor(vendor);
        price.setMaterial(mat);
        price.setUnitPrice(unitPrice);
        price.setPurchaseUnit(mat.getPurchaseUnit());
        price.setLastUpdated(LocalDateTime.now(ZoneOffset.UTC));
        price = priceRepository.save(price);

        return Map.of(
                "id", price.getId(),
                "vendorId", vendor.getId(),
                "materialId", mat.getId(),
                "unitPrice", price.getUnitPrice(),
                "purchaseUnit", price.getPurchaseUnit()
        );
    }

    public List<Map<String, Object>> listPurchaseOrders(Company company) {
        return poRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                .map(this::toPoDto).toList();
    }

    public List<Map<String, Object>> listPoHistory(Company company, Long poId) {
        InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
        if (poHistoryRepository == null) {
            return List.of();
        }
        return poHistoryRepository.findByCompanyAndPurchaseOrderOrderByCreatedAtDesc(company, po).stream()
                .map(h -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", h.getId());
                    m.put("action", h.getAction());
                    m.put("fromStatus", h.getFromStatus());
                    m.put("toStatus", h.getToStatus());
                    m.put("actor", h.getActor());
                    m.put("notes", h.getNotes());
                    m.put("createdAt", h.getCreatedAt());
                    return m;
                }).toList();
    }

    @Transactional
    public Map<String, Object> createPurchaseOrder(Company company, Branch branch, Map<String, Object> payload, String actor) {
        String idemKey = strOrNull(payload.get("idempotencyKey"));
        if (idemKey != null) {
            Optional<InvPurchaseOrder> existing = poRepository.findByCompanyAndIdempotencyKey(company, idemKey);
            if (existing.isPresent()) {
                Map<String, Object> dto = toPoDto(existing.get());
                dto.put("idempotentReplay", true);
                return dto;
            }
        }

        Long vendorId = Long.parseLong(String.valueOf(payload.get("vendorId")));
        InvVendor vendor = vendorRepository.findByIdAndCompany(vendorId, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Purchase order must contain at least one item.");
        }

        String requestedStatus = str(payload.get("status")).toUpperCase(Locale.ROOT);
        String initialStatus = Set.of("SUGGESTED", "DRAFT", "PENDING_APPROVAL").contains(requestedStatus)
                ? requestedStatus : "PENDING_APPROVAL";

        InvPurchaseOrder po = new InvPurchaseOrder();
        po.setCompany(company);
        po.setBranch(branch);
        po.setPoNumber(("SUGGESTED".equals(initialStatus) ? "PO-SUG-" : "PO-") + System.currentTimeMillis() + "-" + (int) (Math.random() * 90 + 10));
        po.setVendor(vendor);
        po.setStatus(initialStatus);
        po.setNotes(strOrNull(payload.get("notes")));
        po.setCalculationSummary(strOrNull(payload.get("calculationSummary")));
        po.setCreatedBy(actor);
        po.setSubmittedBy(actor);
        po.setSubmittedAt(LocalDateTime.now(ZoneOffset.UTC));
        po.setAutoGenerated(Boolean.TRUE.equals(payload.get("autoGenerated")));
        po.setIdempotencyKey(idemKey);
        po.setRevisionNumber(1);

        if (payload.get("expectedDate") != null && !String.valueOf(payload.get("expectedDate")).isBlank()) {
            po.setExpectedDate(LocalDate.parse(String.valueOf(payload.get("expectedDate"))));
        } else {
            int lead = vendor.getLeadTimeDays() != null ? vendor.getLeadTimeDays() : 2;
            po.setExpectedDate(LocalDate.now().plusDays(lead));
        }

        BigDecimal total = populatePoItems(po, items, company);
        po.setTotalAmount(total);

        InvPurchaseOrder saved = poRepository.save(po);
        recordPoHistory(saved, "CREATED", null, initialStatus, actor,
                "Purchase order created" + (Boolean.TRUE.equals(saved.getAutoGenerated()) ? " (auto-generated)" : ""));

        if (auditService != null) {
            auditService.record(company, branch, "PROCUREMENT", "PO_CREATED",
                    "PURCHASE_ORDER", saved.getId(), actor, null,
                    "Created PO " + saved.getPoNumber() + " (" + initialStatus + ") total=" + total, null, toPoDto(saved));
        }
        // Business rule: creating a PO NEVER updates stock and requires manager approval before dispatch
        return toPoDto(saved);
    }

    @Transactional
    public List<Map<String, Object>> createAutoPurchaseOrders(Company company, Branch branch, String actor) {
        return createAutoPurchaseOrders(company, branch, actor, "PENDING_APPROVAL", null, false, false, null);
    }

    @Transactional
    public List<Map<String, Object>> createAutoPurchaseOrders(Company company, Branch branch, String actor, String targetInitialStatus) {
        return createAutoPurchaseOrders(company, branch, actor, targetInitialStatus, null, false, false, null);
    }

    @Transactional
    public List<Map<String, Object>> createAutoPurchaseOrders(
            Company company,
            Branch branch,
            String actor,
            String targetInitialStatus,
            Long fallbackVendorId,
            boolean includeDemo,
            boolean includeUnconfiguredOutOfStock,
            List<Long> restrictMaterialIds) {
        String initialStatus = Set.of("SUGGESTED", "DRAFT", "PENDING_APPROVAL").contains(targetInitialStatus)
                ? targetInitialStatus : "PENDING_APPROVAL";
        List<InvMaterial> activeMaterials = materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company);
        if (restrictMaterialIds != null && !restrictMaterialIds.isEmpty()) {
            Set<Long> allowedIds = new HashSet<>(restrictMaterialIds);
            activeMaterials = activeMaterials.stream()
                    .filter(m -> m.getId() != null && allowedIds.contains(m.getId()))
                    .toList();
        }
        List<InvPurchaseOrder> openPos = poRepository.findByCompanyAndStatusIn(
                company, StockThresholdMonitorService.OPEN_PO_STATUSES);

        // Calculate OnOrder stock (in consumption units) across all open POs
        Map<Long, BigDecimal> onOrderByMat = new HashMap<>();
        Set<Long> materialsWithPendingAutoPo = new HashSet<>();
        for (InvPurchaseOrder openPo : openPos) {
            for (InvPurchaseOrderItem pi : openPo.getItems()) {
                BigDecimal remainingPurchase = pi.getOrderedQty().subtract(pi.getReceivedQty()).max(BigDecimal.ZERO);
                BigDecimal conv = pi.getMaterial().getConversionFactor() != null && pi.getMaterial().getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                        ? pi.getMaterial().getConversionFactor() : BigDecimal.ONE;
                onOrderByMat.merge(pi.getMaterial().getId(), remainingPurchase.multiply(conv), BigDecimal::add);
                if (("SUGGESTED".equals(openPo.getStatus()) || "DRAFT".equals(openPo.getStatus()) || "PENDING_APPROVAL".equals(openPo.getStatus()))
                        && Boolean.TRUE.equals(openPo.getAutoGenerated())) {
                    materialsWithPendingAutoPo.add(pi.getMaterial().getId());
                }
            }
        }

        // Calculate Reserved stock from PLANNED/IN_PROGRESS production batches
        Map<Long, BigDecimal> reservedByMat = new HashMap<>();
        if (productionRepository != null) {
            for (InvProductionBatch b : productionRepository.findByCompanyAndStatusIn(company, List.of("PLANNED", "IN_PROGRESS"))) {
                for (InvProductionBatchItem item : b.getItems()) {
                    BigDecimal req = item.getExpectedQty() != null ? item.getExpectedQty() : BigDecimal.ZERO;
                    reservedByMat.merge(item.getMaterial().getId(), req, BigDecimal::add);
                }
            }
        }

        InvVendor resolvedFallbackVendor = null;
        boolean fallbackChecked = false;
        Map<Long, InvVendor> vendorByMaterialPrice = null;

        Map<Long, List<Map<String, Object>>> itemsByVendor = new LinkedHashMap<>();
        Map<Long, Integer> maxLeadByVendor = new HashMap<>();
        Map<Long, List<String>> calcNotesByVendor = new HashMap<>();
        int skippedMissingVendorCount = 0;

        for (InvMaterial m : activeMaterials) {
            if (materialsWithPendingAutoPo.contains(m.getId())) {
                // Prevent duplicate auto-POs while an existing unapproved auto-PO is pending
                continue;
            }
            BigDecimal available = m.getCurrentStock() != null ? m.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal reorder = m.getReorderLevel() != null ? m.getReorderLevel() : BigDecimal.ZERO;
            BigDecimal minStock = m.getMinimumStock() != null ? m.getMinimumStock() : BigDecimal.ZERO;
            BigDecimal threshold = reorder.max(minStock);
            BigDecimal rawTarget = m.getTargetStock() != null ? m.getTargetStock() : BigDecimal.ZERO;

            boolean hasRealConfig = threshold.compareTo(BigDecimal.ZERO) > 0 || rawTarget.compareTo(BigDecimal.ZERO) > 0;

            BigDecimal conv = m.getConversionFactor() != null && m.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                    ? m.getConversionFactor() : BigDecimal.ONE;
            BigDecimal moq = m.getMinOrderQty() != null && m.getMinOrderQty().compareTo(BigDecimal.ZERO) > 0
                    ? m.getMinOrderQty() : BigDecimal.ONE;

            BigDecimal onOrder = onOrderByMat.getOrDefault(m.getId(), BigDecimal.ZERO);
            BigDecimal reserved = reservedByMat.getOrDefault(m.getId(), BigDecimal.ZERO);
            BigDecimal effectivePosition = available.add(onOrder).subtract(reserved);

            boolean configured = hasRealConfig;
            BigDecimal target;
            boolean needsReorder;
            if (configured) {
                target = rawTarget.compareTo(BigDecimal.ZERO) > 0 ? rawTarget : threshold;
                needsReorder = available.compareTo(BigDecimal.ZERO) <= 0
                        || available.compareTo(threshold) < 0
                        || effectivePosition.compareTo(threshold) < 0;
            } else if (includeUnconfiguredOutOfStock && available.compareTo(BigDecimal.ZERO) <= 0) {
                target = moq.multiply(conv);
                needsReorder = true;
            } else {
                continue;
            }

            if (!needsReorder) {
                continue;
            }

            // Formula: Suggested = Target - (Available + OnOrder - Reserved)
            BigDecimal deficitConsumption = target.subtract(effectivePosition);
            if (deficitConsumption.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            // Resolve Preferred Vendor -> Material Price Vendor -> Explicit Fallback Vendor -> Any Active Company Vendor
            InvVendor vendor = (m.getDefaultVendor() != null && Boolean.TRUE.equals(m.getDefaultVendor().getIsActive()))
                    ? m.getDefaultVendor() : null;
            boolean usedFallbackVendor = false;
            if (vendor == null && fallbackVendorId != null) {
                InvVendor requestedVendor = vendorRepository.findByIdAndCompany(fallbackVendorId, company).orElse(null);
                if (requestedVendor != null && Boolean.TRUE.equals(requestedVendor.getIsActive())) {
                    vendor = requestedVendor;
                    usedFallbackVendor = true;
                }
            }
            if (vendor == null) {
                if (!fallbackChecked) {
                    fallbackChecked = true;
                    vendorByMaterialPrice = new HashMap<>();
                    for (InvVendorMaterialPrice vp : priceRepository.findByCompany(company)) {
                        if (vp.getMaterial() != null && vp.getVendor() != null && Boolean.TRUE.equals(vp.getVendor().getIsActive())) {
                            vendorByMaterialPrice.putIfAbsent(vp.getMaterial().getId(), vp.getVendor());
                        }
                    }
                    resolvedFallbackVendor = vendorRepository.findByCompanyOrderByNameAsc(company).stream()
                            .filter(v -> Boolean.TRUE.equals(v.getIsActive()))
                            .findFirst()
                            .orElse(null);
                }
                vendor = vendorByMaterialPrice != null ? vendorByMaterialPrice.get(m.getId()) : null;
                if (vendor == null) {
                    vendor = resolvedFallbackVendor;
                }
                usedFallbackVendor = vendor != null;
            }
            if (vendor == null) {
                skippedMissingVendorCount++;
                continue;
            }

            BigDecimal orderQty = deficitConsumption.divide(conv, 2, RoundingMode.CEILING).max(moq);

            BigDecimal unitPrice = priceRepository.findByVendorAndMaterial(vendor, m)
                    .map(InvVendorMaterialPrice::getUnitPrice)
                    .orElse(m.getPurchasePrice() != null && m.getPurchasePrice().compareTo(BigDecimal.ZERO) > 0
                            ? m.getPurchasePrice()
                            : (m.getAverageCost() != null && m.getAverageCost().compareTo(BigDecimal.ZERO) > 0
                                    ? m.getAverageCost().multiply(conv)
                                    : BigDecimal.ZERO));

            itemsByVendor.computeIfAbsent(vendor.getId(), k -> new ArrayList<>()).add(Map.of(
                    "materialId", m.getId(),
                    "orderedQty", orderQty,
                    "unitPrice", unitPrice
            ));
            String tag = !configured ? " [Out-of-Stock MOQ]" : "";
            if (usedFallbackVendor) {
                tag += " [Vendor Auto-Selected]";
            }
            calcNotesByVendor.computeIfAbsent(vendor.getId(), k -> new ArrayList<>()).add(
                    m.getName() + tag + ": Target(" + target.stripTrailingZeros().toPlainString() + ") - [Avail("
                            + available.stripTrailingZeros().toPlainString() + ") + OnOrder("
                            + onOrder.stripTrailingZeros().toPlainString() + ") - Reserved("
                            + reserved.stripTrailingZeros().toPlainString() + ")] = "
                            + orderQty.stripTrailingZeros().toPlainString() + " " + m.getPurchaseUnit());
            int lead = Math.max(
                    vendor.getLeadTimeDays() != null ? vendor.getLeadTimeDays() : 1,
                    m.getLeadTimeDays() != null ? m.getLeadTimeDays() : 1);
            maxLeadByVendor.merge(vendor.getId(), lead, Math::max);
        }

        if (itemsByVendor.isEmpty() && skippedMissingVendorCount > 0) {
            throw new IllegalStateException("Found " + skippedMissingVendorCount
                    + " low/out-of-stock material(s) ready to reorder, but no active Vendor exists or is assigned. Please add or select a Vendor.");
        }

        List<Map<String, Object>> created = new ArrayList<>();
        for (Map.Entry<Long, List<Map<String, Object>>> entry : itemsByVendor.entrySet()) {
            Long vendorId = entry.getKey();
            int leadDays = maxLeadByVendor.getOrDefault(vendorId, 2);
            Map<String, Object> poPayload = new LinkedHashMap<>();
            poPayload.put("vendorId", vendorId);
            poPayload.put("status", initialStatus);
            poPayload.put("expectedDate", LocalDate.now().plusDays(leadDays).toString());
            poPayload.put("autoGenerated", true);
            poPayload.put("notes", "Auto-PO generated from reorder & net-stock calculation");
            String summary = String.join("; ", calcNotesByVendor.getOrDefault(vendorId, List.of()));
            poPayload.put("calculationSummary", summary.length() > 990 ? summary.substring(0, 990) : summary);
            poPayload.put("items", entry.getValue());
            created.add(createPurchaseOrder(company, branch, poPayload, actor));
        }
        return created;
    }

    @Transactional
    public Map<String, Object> revisePurchaseOrder(Company company, Long poId, Map<String, Object> payload, String actor) {
        InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
        if ("RECEIVED".equals(po.getStatus()) || "CANCELLED".equals(po.getStatus())) {
            throw new IllegalStateException("Cannot revise a " + po.getStatus() + " purchase order.");
        }
        if ("PARTIALLY_RECEIVED".equals(po.getStatus())) {
            throw new IllegalStateException("Cannot revise a partially received purchase order.");
        }

        String prevStatus = po.getStatus();
        if (payload.get("notes") != null) {
            po.setNotes(strOrNull(payload.get("notes")));
        }
        if (payload.get("expectedDate") != null && !String.valueOf(payload.get("expectedDate")).isBlank()) {
            po.setExpectedDate(LocalDate.parse(String.valueOf(payload.get("expectedDate"))));
        }
        if (payload.get("items") instanceof List<?> rawList && !rawList.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) rawList;
            po.getItems().clear();
            BigDecimal total = populatePoItems(po, items, company);
            po.setTotalAmount(total);
        }

        po.setRevisionNumber((po.getRevisionNumber() != null ? po.getRevisionNumber() : 1) + 1);
        po.setStatus("PENDING_APPROVAL");
        po.setSubmittedBy(actor);
        po.setSubmittedAt(LocalDateTime.now(ZoneOffset.UTC));
        po.setApprovedBy(null);
        po.setApprovedAt(null);
        InvPurchaseOrder saved = poRepository.save(po);

        recordPoHistory(saved, "REVISED", prevStatus, "PENDING_APPROVAL", actor,
                "Revised PO (rev #" + saved.getRevisionNumber() + ")");
        return toPoDto(saved);
    }

    @Transactional
    public Map<String, Object> recalculatePurchaseOrder(Company company, Long poId, String actor) {
        InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
        if (!Set.of("SUGGESTED", "DRAFT", "PENDING_APPROVAL").contains(po.getStatus())) {
            throw new IllegalStateException("Only Suggested, Draft, or Pending Approval POs can be recalculated.");
        }
        String summary = performStockRecheckAndUpdatePo(company, po, actor, true);
        InvPurchaseOrder saved = poRepository.save(po);
        Map<String, Object> dto = toPoDto(saved);
        dto.put("recheckNote", summary);
        return dto;
    }

    @Transactional
    public Map<String, Object> approvePurchaseOrder(Company company, Long poId, String actor, boolean isAuthorizedApprover) {
        if (!isAuthorizedApprover) {
            throw new SecurityException("Only authorized Manager or Owner can approve purchase orders.");
        }
        InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));

        if (!"SUGGESTED".equals(po.getStatus()) && !"DRAFT".equals(po.getStatus()) && !"PENDING_APPROVAL".equals(po.getStatus())) {
            throw new IllegalStateException("Purchase order cannot be approved from status: " + po.getStatus());
        }

        // Segregation of duties: creator/submitter cannot approve their own purchase order
        if (actor != null && ((po.getCreatedBy() != null && actor.equalsIgnoreCase(po.getCreatedBy()))
                || (po.getSubmittedBy() != null && actor.equalsIgnoreCase(po.getSubmittedBy())))) {
            throw new SecurityException("Self-approval is prohibited: employees cannot approve their own purchase orders.");
        }

        // Recheck stock position before approval for auto-generated / suggested POs
        String recheckNote = performStockRecheckAndUpdatePo(company, po, actor, false);

        String prevStatus = po.getStatus();
        po.setStatus("APPROVED");
        po.setApprovedBy(actor);
        po.setApprovedAt(LocalDateTime.now(ZoneOffset.UTC));
        po.setRejectedBy(null);
        po.setRejectedAt(null);
        po.setRejectionReason(null);
        InvPurchaseOrder saved = poRepository.save(po);

        recordPoHistory(saved, "APPROVED", prevStatus, "APPROVED", actor,
                "Approved by " + actor + (recheckNote != null && !recheckNote.isBlank() ? " | " + recheckNote : ""));
        if (auditService != null) {
            auditService.record(company, saved.getBranch(), "PROCUREMENT", "PO_APPROVED",
                    "PURCHASE_ORDER", saved.getId(), actor, null,
                    "Approved PO " + saved.getPoNumber() + " (createdBy=" + saved.getCreatedBy() + ")", null, toPoDto(saved));
        }
        Map<String, Object> dto = toPoDto(saved);
        dto.put("stockRecheckNote", recheckNote);
        return dto;
    }

    private String performStockRecheckAndUpdatePo(Company company, InvPurchaseOrder po, String actor, boolean allowZeroOnManual) {
        if (po.getItems() == null || po.getItems().isEmpty()) {
            return null;
        }
        boolean isAutoOrSuggested = Boolean.TRUE.equals(po.getAutoGenerated()) || "SUGGESTED".equals(po.getStatus());
        List<InvPurchaseOrder> openPos = poRepository.findByCompanyAndStatusIn(
                company, StockThresholdMonitorService.OPEN_PO_STATUSES);

        Map<Long, BigDecimal> onOrderExclThis = new HashMap<>();
        for (InvPurchaseOrder openPo : openPos) {
            if (po.getId() != null && po.getId().equals(openPo.getId())) continue;
            for (InvPurchaseOrderItem pi : openPo.getItems()) {
                BigDecimal rem = pi.getOrderedQty().subtract(pi.getReceivedQty()).max(BigDecimal.ZERO);
                BigDecimal conv = pi.getMaterial().getConversionFactor() != null && pi.getMaterial().getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                        ? pi.getMaterial().getConversionFactor() : BigDecimal.ONE;
                onOrderExclThis.merge(pi.getMaterial().getId(), rem.multiply(conv), BigDecimal::add);
            }
        }
        Map<Long, BigDecimal> reservedByMat = new HashMap<>();
        if (productionRepository != null) {
            for (InvProductionBatch b : productionRepository.findByCompanyAndStatusIn(company, List.of("PLANNED", "IN_PROGRESS"))) {
                for (InvProductionBatchItem pbi : b.getItems()) {
                    reservedByMat.merge(pbi.getMaterial().getId(),
                            pbi.getExpectedQty() != null ? pbi.getExpectedQty() : BigDecimal.ZERO, BigDecimal::add);
                }
            }
        }

        List<String> changes = new ArrayList<>();
        int itemsWithTargetConfigured = 0;
        int itemsWithRemainingNeed = 0;
        for (InvPurchaseOrderItem item : po.getItems()) {
            InvMaterial m = item.getMaterial();
            if (m == null) continue;
            BigDecimal target = m.getTargetStock() != null ? m.getTargetStock() : BigDecimal.ZERO;
            if (target.compareTo(BigDecimal.ZERO) <= 0) continue;
            itemsWithTargetConfigured++;

            BigDecimal available = m.getCurrentStock() != null ? m.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal onOrder = onOrderExclThis.getOrDefault(m.getId(), BigDecimal.ZERO);
            BigDecimal reserved = reservedByMat.getOrDefault(m.getId(), BigDecimal.ZERO);
            BigDecimal effective = available.add(onOrder).subtract(reserved);
            BigDecimal deficit = target.subtract(effective).max(BigDecimal.ZERO);
            if (deficit.compareTo(BigDecimal.ZERO) <= 0) {
                changes.add(m.getName() + " now at/above target (" + effective + " >= " + target + ")");
                continue;
            }
            itemsWithRemainingNeed++;
            BigDecimal conv = m.getConversionFactor() != null && m.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                    ? m.getConversionFactor() : BigDecimal.ONE;
            BigDecimal moq = m.getMinOrderQty() != null && m.getMinOrderQty().compareTo(BigDecimal.ZERO) > 0
                    ? m.getMinOrderQty() : BigDecimal.ONE;
            BigDecimal recalcQty = deficit.divide(conv, 2, RoundingMode.CEILING).max(moq);

            if (isAutoOrSuggested && recalcQty.compareTo(item.getOrderedQty()) != 0) {
                BigDecimal oldQty = item.getOrderedQty();
                item.setOrderedQty(recalcQty);
                BigDecimal unitPrice = item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO;
                item.setLineTotal(recalcQty.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP));
                changes.add(m.getName() + ": " + oldQty + " -> " + recalcQty + " " + m.getPurchaseUnit());
            }
        }

        if (!allowZeroOnManual && "SUGGESTED".equals(po.getStatus()) && itemsWithTargetConfigured > 0 && itemsWithRemainingNeed == 0) {
            throw new IllegalStateException("Stock recheck before approval: stock already meets target levels; cancel or refresh this suggestion.");
        }

        BigDecimal newTotal = po.getItems().stream()
                .map(i -> i.getLineTotal() != null ? i.getLineTotal() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        po.setTotalAmount(newTotal);
        if (!changes.isEmpty()) {
            String note = "Stock recheck adjusted: " + String.join("; ", changes);
            po.setCalculationSummary(note.length() > 990 ? note.substring(0, 990) : note);
            return note;
        }
        return "Stock rechecked (" + itemsWithTargetConfigured + " configured item(s) verified)";
    }

    @Transactional
    public Map<String, Object> rejectPurchaseOrder(Company company, Long poId, String reason, String actor, boolean isAuthorizedApprover) {
        if (!isAuthorizedApprover) {
            throw new SecurityException("Only authorized Manager or Owner can reject purchase orders.");
        }
        InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
        if ("RECEIVED".equals(po.getStatus()) || "CANCELLED".equals(po.getStatus())) {
            throw new IllegalStateException("Cannot reject a " + po.getStatus() + " purchase order.");
        }
        String prevStatus = po.getStatus();
        po.setStatus("REJECTED");
        po.setRejectedBy(actor);
        po.setRejectedAt(LocalDateTime.now(ZoneOffset.UTC));
        po.setRejectionReason(reason != null && !reason.isBlank() ? reason.trim() : "Rejected by manager");
        InvPurchaseOrder saved = poRepository.save(po);

        recordPoHistory(saved, "REJECTED", prevStatus, "REJECTED", actor, saved.getRejectionReason());
        return toPoDto(saved);
    }

    @Transactional
    public Map<String, Object> cancelPurchaseOrder(Company company, Long poId) {
        return cancelPurchaseOrder(company, poId, "Cancelled", "system");
    }

    @Transactional
    public Map<String, Object> cancelPurchaseOrder(Company company, Long poId, String reason, String actor) {
        InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
        if ("RECEIVED".equals(po.getStatus())) {
            throw new IllegalStateException("Cannot cancel a fully received purchase order.");
        }
        String prevStatus = po.getStatus();
        po.setStatus("CANCELLED");
        InvPurchaseOrder saved = poRepository.save(po);
        recordPoHistory(saved, "CANCELLED", prevStatus, "CANCELLED", actor, reason != null ? reason : "Cancelled");
        return toPoDto(saved);
    }

    @Transactional
    public Map<String, Object> receiveGoods(Company company, Branch branch, Map<String, Object> payload, String actor) {
        String idemKey = strOrNull(payload.get("idempotencyKey"));
        if (idemKey != null) {
            Optional<InvGoodsReceipt> existing = grnRepository.findByCompanyAndIdempotencyKey(company, idemKey);
            if (existing.isPresent()) {
                Map<String, Object> dto = toGrnDto(existing.get());
                dto.put("idempotentReplay", true);
                return dto;
            }
        }

        Long vendorId = Long.parseLong(String.valueOf(payload.get("vendorId")));
        Long locationId = Long.parseLong(String.valueOf(payload.get("locationId")));
        InvVendor vendor = vendorRepository.findByIdAndCompany(vendorId, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found"));
        InvStorageLocation location = locationRepository.findByIdAndCompany(locationId, company)
                .orElseThrow(() -> new IllegalArgumentException("Storage location not found"));

        InvPurchaseOrder po = null;
        if (payload.get("purchaseOrderId") != null && !String.valueOf(payload.get("purchaseOrderId")).isBlank()) {
            Long poId = Long.parseLong(String.valueOf(payload.get("purchaseOrderId")));
            po = poRepository.findByIdAndCompany(poId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
            if (!Set.of("APPROVED", "SENT", "PARTIALLY_RECEIVED").contains(po.getStatus())) {
                throw new IllegalStateException("Purchase order must be APPROVED before receiving goods (current status: " + po.getStatus() + ").");
            }
        }

        InvVendorInvoice linkedInvoice = null;
        if (payload.get("vendorInvoiceId") != null && !String.valueOf(payload.get("vendorInvoiceId")).isBlank() && invoiceRepository != null) {
            Long invId = Long.parseLong(String.valueOf(payload.get("vendorInvoiceId")));
            linkedInvoice = invoiceRepository.findByIdAndCompany(invId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Vendor invoice not found"));
            if ("RECEIVED".equals(linkedInvoice.getStatus())) {
                throw new IllegalStateException("Duplicate receiving rejected: this vendor invoice has already been received.");
            }
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Goods receipt must include at least one received item.");
        }

        InvGoodsReceipt grn = new InvGoodsReceipt();
        grn.setCompany(company);
        grn.setBranch(branch);
        grn.setGrnNumber("GRN-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 90 + 10));
        grn.setPurchaseOrder(po);
        grn.setVendor(vendor);
        grn.setLocation(location);
        grn.setVendorInvoiceId(linkedInvoice != null ? linkedInvoice.getId() : null);
        grn.setInvoiceNumber(linkedInvoice != null ? linkedInvoice.getInvoiceNumber() : strOrNull(payload.get("invoiceNumber")));
        grn.setIdempotencyKey(idemKey);
        grn.setNotes(strOrNull(payload.get("notes")));
        grn.setReceivedBy(actor);
        grn = grnRepository.save(grn);

        BigDecimal totalAmount = BigDecimal.ZERO;
        for (Map<String, Object> row : items) {
            Long matId = Long.parseLong(String.valueOf(row.get("materialId")));
            InvMaterial mat = materialRepository.findByIdAndCompany(matId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));
            BigDecimal receivedPurchaseQty = row.get("receivedQty") != null && !String.valueOf(row.get("receivedQty")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("receivedQty")))
                    : null;
            BigDecimal acceptedPurchaseQty = row.get("acceptedQty") != null && !String.valueOf(row.get("acceptedQty")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("acceptedQty")))
                    : receivedPurchaseQty;
            BigDecimal rejectedPurchaseQty = row.get("rejectedQty") != null && !String.valueOf(row.get("rejectedQty")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("rejectedQty")))
                    : (receivedPurchaseQty != null && acceptedPurchaseQty != null
                        ? receivedPurchaseQty.subtract(acceptedPurchaseQty).max(BigDecimal.ZERO)
                        : BigDecimal.ZERO);
            if (receivedPurchaseQty == null && acceptedPurchaseQty != null) {
                receivedPurchaseQty = acceptedPurchaseQty.add(rejectedPurchaseQty);
            }
            if (receivedPurchaseQty == null || acceptedPurchaseQty == null) {
                throw new IllegalArgumentException("Received/accepted quantity is required for " + mat.getName());
            }
            BigDecimal unitCostPurchase = new BigDecimal(String.valueOf(row.get("unitCost")));
            if (acceptedPurchaseQty.compareTo(BigDecimal.ZERO) < 0 || rejectedPurchaseQty.compareTo(BigDecimal.ZERO) < 0
                    || acceptedPurchaseQty.add(rejectedPurchaseQty).compareTo(BigDecimal.ZERO) <= 0
                    || acceptedPurchaseQty.compareTo(receivedPurchaseQty) > 0
                    || unitCostPurchase.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Invalid accepted/rejected quantities or unit cost for " + mat.getName());
            }
            String rejectionReason = strOrNull(row.get("rejectionReason"));

            BigDecimal conv = mat.getConversionFactor() != null && mat.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                    ? mat.getConversionFactor() : BigDecimal.ONE;
            BigDecimal convertedAcceptedQty = acceptedPurchaseQty.multiply(conv).setScale(4, RoundingMode.HALF_UP);
            BigDecimal unitCostConsumption = unitCostPurchase.divide(conv, 4, RoundingMode.HALF_UP);

            String batchNo = row.get("batchNumber") != null && !String.valueOf(row.get("batchNumber")).isBlank()
                    ? String.valueOf(row.get("batchNumber")).trim()
                    : grn.getGrnNumber() + "-" + mat.getId();
            LocalDate expiry = row.get("expiryDate") != null && !String.valueOf(row.get("expiryDate")).isBlank()
                    ? LocalDate.parse(String.valueOf(row.get("expiryDate")))
                    : (Boolean.TRUE.equals(mat.getExpiryTracking()) && mat.getShelfLifeDays() != null && mat.getShelfLifeDays() > 0
                        ? LocalDate.now().plusDays(mat.getShelfLifeDays()) : null);

            InvGoodsReceiptItem grnItem = new InvGoodsReceiptItem();
            grnItem.setGoodsReceipt(grn);
            grnItem.setMaterial(mat);
            grnItem.setReceivedQty(receivedPurchaseQty);
            grnItem.setAcceptedQty(acceptedPurchaseQty);
            grnItem.setRejectedQty(rejectedPurchaseQty);
            grnItem.setRejectionReason(rejectionReason);
            grnItem.setConvertedQty(convertedAcceptedQty);
            grnItem.setUnitCost(unitCostPurchase);
            grnItem.setBatchNumber(batchNo);
            grnItem.setExpiryDate(expiry);
            grn.getItems().add(grnItem);

            // Payable/stock value only reflects physically accepted goods
            totalAmount = totalAmount.add(acceptedPurchaseQty.multiply(unitCostPurchase).setScale(2, RoundingMode.HALF_UP));

            if (acceptedPurchaseQty.compareTo(BigDecimal.ZERO) > 0) {
                // Update vendor material price on accepted receipt
                InvVendorMaterialPrice vmp = priceRepository.findByVendorAndMaterial(vendor, mat)
                        .orElseGet(InvVendorMaterialPrice::new);
                vmp.setCompany(company);
                vmp.setVendor(vendor);
                vmp.setMaterial(mat);
                vmp.setUnitPrice(unitCostPurchase);
                vmp.setPurchaseUnit(mat.getPurchaseUnit());
                vmp.setLastUpdated(LocalDateTime.now(ZoneOffset.UTC));
                priceRepository.save(vmp);

                // Stock updates ONLY on physically accepted goods receipt (never on PO creation, invoice upload, or rejected goods)
                ledgerService.addStock(
                        company, branch, mat, location, convertedAcceptedQty, unitCostConsumption,
                        batchNo, expiry, "GOODS_RECEIPT", "GRN", grn.getId(),
                        "GRN-" + grn.getId() + "-" + mat.getId(),
                        "Received from " + vendor.getName(), "Goods receipt " + grn.getGrnNumber(), actor);

                if (po != null) {
                    for (InvPurchaseOrderItem poItem : po.getItems()) {
                        if (poItem.getMaterial().getId().equals(mat.getId())) {
                            poItem.setReceivedQty(poItem.getReceivedQty().add(acceptedPurchaseQty));
                        }
                    }
                }
            }
        }

        grn.setTotalAmount(totalAmount);
        grn = grnRepository.save(grn);

        if (po != null) {
            String prevStatus = po.getStatus();
            boolean allReceived = po.getItems().stream()
                    .allMatch(i -> i.getReceivedQty().compareTo(i.getOrderedQty()) >= 0);
            String nextStatus = allReceived ? "RECEIVED" : "PARTIALLY_RECEIVED";
            po.setStatus(nextStatus);
            poRepository.save(po);
            recordPoHistory(po, nextStatus, prevStatus, nextStatus, actor, "Received via " + grn.getGrnNumber());
        }

        if (linkedInvoice != null && invoiceRepository != null) {
            linkedInvoice.setStatus("RECEIVED");
            linkedInvoice.setVerifiedBy(actor);
            linkedInvoice.setVerifiedAt(LocalDateTime.now(ZoneOffset.UTC));
            invoiceRepository.save(linkedInvoice);
        }

        if (auditService != null) {
            auditService.record(company, branch, "PROCUREMENT", "GOODS_RECEIVED",
                    "GOODS_RECEIPT", grn.getId(), actor, null,
                    "Received goods " + grn.getGrnNumber() + " total=" + totalAmount, null, toGrnDto(grn));
        }

        return toGrnDto(grn);
    }

    public List<Map<String, Object>> listGoodsReceipts(Company company) {
        return grnRepository.findByCompanyOrderByReceivedAtDesc(company).stream()
                .map(this::toGrnDto).toList();
    }

    public List<Map<String, Object>> listVendorPayments(Company company) {
        return paymentRepository.findByCompanyOrderByPaymentDateDescIdDesc(company).stream()
                .map(p -> {
                    Map<String, Object> dto = new LinkedHashMap<>();
                    dto.put("id", p.getId());
                    dto.put("vendorId", p.getVendor().getId());
                    dto.put("vendorName", p.getVendor().getName());
                    dto.put("purchaseOrderId", p.getPurchaseOrder() != null ? p.getPurchaseOrder().getId() : null);
                    dto.put("poNumber", p.getPurchaseOrder() != null ? p.getPurchaseOrder().getPoNumber() : null);
                    dto.put("amount", p.getAmount());
                    dto.put("paymentMethod", p.getPaymentMethod());
                    dto.put("referenceNumber", p.getReferenceNumber());
                    dto.put("paymentDate", p.getPaymentDate());
                    dto.put("notes", p.getNotes());
                    return dto;
                }).toList();
    }

    @Transactional
    public InvVendorPayment recordVendorPayment(Company company, Map<String, Object> payload) {
        Long vendorId = Long.parseLong(String.valueOf(payload.get("vendorId")));
        InvVendor vendor = vendorRepository.findByIdAndCompany(vendorId, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found"));

        InvVendorPayment payment = new InvVendorPayment();
        payment.setCompany(company);
        payment.setVendor(vendor);
        if (payload.get("purchaseOrderId") != null && !String.valueOf(payload.get("purchaseOrderId")).isBlank()) {
            Long poId = Long.parseLong(String.valueOf(payload.get("purchaseOrderId")));
            payment.setPurchaseOrder(poRepository.findByIdAndCompany(poId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Purchase order not found")));
        }
        BigDecimal amount = new BigDecimal(String.valueOf(payload.get("amount")));
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Payment amount must be greater than zero.");
        }
        payment.setAmount(amount);
        payment.setPaymentMethod(str(payload.get("paymentMethod")).isEmpty() ? "BANK_TRANSFER" : str(payload.get("paymentMethod")));
        payment.setReferenceNumber(strOrNull(payload.get("referenceNumber")));
        payment.setPaymentDate(payload.get("paymentDate") != null && !String.valueOf(payload.get("paymentDate")).isBlank()
                ? LocalDate.parse(String.valueOf(payload.get("paymentDate")))
                : LocalDate.now());
        payment.setNotes(strOrNull(payload.get("notes")));
        return paymentRepository.save(payment);
    }

    private BigDecimal populatePoItems(InvPurchaseOrder po, List<Map<String, Object>> items, Company company) {
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : items) {
            Long matId = Long.parseLong(String.valueOf(row.get("materialId")));
            InvMaterial mat = materialRepository.findByIdAndCompany(matId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));
            BigDecimal qty = new BigDecimal(String.valueOf(row.get("orderedQty")));
            BigDecimal unitPrice = new BigDecimal(String.valueOf(row.get("unitPrice")));
            if (qty.compareTo(BigDecimal.ZERO) <= 0 || unitPrice.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Ordered quantity must be > 0 and unit price >= 0 for " + mat.getName());
            }
            BigDecimal lineTotal = qty.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);

            InvPurchaseOrderItem item = new InvPurchaseOrderItem();
            item.setPurchaseOrder(po);
            item.setMaterial(mat);
            item.setOrderedQty(qty);
            item.setReceivedQty(BigDecimal.ZERO);
            item.setUnitPrice(unitPrice);
            item.setLineTotal(lineTotal);
            po.getItems().add(item);
            total = total.add(lineTotal);
        }
        return total;
    }

    private void recordPoHistory(InvPurchaseOrder po, String action, String fromStatus, String toStatus, String actor, String notes) {
        if (poHistoryRepository == null) return;
        InvPoHistory hist = new InvPoHistory();
        hist.setCompany(po.getCompany());
        hist.setPurchaseOrder(po);
        hist.setAction(action);
        hist.setFromStatus(fromStatus);
        hist.setToStatus(toStatus);
        hist.setActor(actor);
        hist.setNotes(notes);
        try {
            hist.setSnapshotJson(objectMapper.writeValueAsString(toPoDto(po)));
        } catch (Exception ignored) {}
        poHistoryRepository.save(hist);
    }

    private Map<String, Object> toPoDto(InvPurchaseOrder po) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", po.getId());
        dto.put("poNumber", po.getPoNumber());
        dto.put("vendorId", po.getVendor().getId());
        dto.put("vendorName", po.getVendor().getName());
        dto.put("vendorWhatsapp", po.getVendor().getWhatsappNumber() != null ? po.getVendor().getWhatsappNumber() : po.getVendor().getPhone());
        dto.put("vendorWhatsappVerified", Boolean.TRUE.equals(po.getVendor().getWhatsappVerified()));
        dto.put("status", po.getStatus());
        dto.put("totalAmount", po.getTotalAmount());
        dto.put("expectedDate", po.getExpectedDate());
        dto.put("notes", po.getNotes());
        dto.put("calculationSummary", po.getCalculationSummary());
        boolean hasVerifiedPricing = po.getItems().stream().anyMatch(i -> i.getUnitPrice() != null && i.getUnitPrice().compareTo(BigDecimal.ZERO) > 0);
        dto.put("hasVerifiedPricing", hasVerifiedPricing);
        dto.put("createdBy", po.getCreatedBy());
        dto.put("submittedBy", po.getSubmittedBy());
        dto.put("approvedBy", po.getApprovedBy());
        dto.put("approvedAt", po.getApprovedAt());
        dto.put("rejectedBy", po.getRejectedBy());
        dto.put("rejectionReason", po.getRejectionReason());
        dto.put("revisionNumber", po.getRevisionNumber() != null ? po.getRevisionNumber() : 1);
        dto.put("autoGenerated", Boolean.TRUE.equals(po.getAutoGenerated()));
        dto.put("whatsappStatus", po.getWhatsappStatus());
        dto.put("whatsappSentAt", po.getWhatsappSentAt());
        dto.put("createdAt", po.getCreatedAt());
        dto.put("items", po.getItems().stream().map(i -> {
            Map<String, Object> itemMap = new LinkedHashMap<>();
            itemMap.put("id", i.getId());
            itemMap.put("materialId", i.getMaterial().getId());
            itemMap.put("materialName", i.getMaterial().getName());
            itemMap.put("purchaseUnit", i.getMaterial().getPurchaseUnit());
            itemMap.put("orderedQty", i.getOrderedQty());
            itemMap.put("receivedQty", i.getReceivedQty());
            itemMap.put("unitPrice", i.getUnitPrice());
            itemMap.put("lineTotal", i.getLineTotal());
            return itemMap;
        }).toList());
        return dto;
    }

    private Map<String, Object> toGrnDto(InvGoodsReceipt grn) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", grn.getId());
        dto.put("grnNumber", grn.getGrnNumber());
        dto.put("purchaseOrderId", grn.getPurchaseOrder() != null ? grn.getPurchaseOrder().getId() : null);
        dto.put("poNumber", grn.getPurchaseOrder() != null ? grn.getPurchaseOrder().getPoNumber() : null);
        dto.put("vendorInvoiceId", grn.getVendorInvoiceId());
        dto.put("invoiceNumber", grn.getInvoiceNumber());
        dto.put("vendorId", grn.getVendor().getId());
        dto.put("vendorName", grn.getVendor().getName());
        dto.put("locationId", grn.getLocation().getId());
        dto.put("locationName", grn.getLocation().getName());
        dto.put("totalAmount", grn.getTotalAmount());
        dto.put("receivedBy", grn.getReceivedBy());
        dto.put("receivedAt", grn.getReceivedAt());
        dto.put("items", grn.getItems().stream().map(i -> {
            Map<String, Object> im = new LinkedHashMap<>();
            im.put("materialId", i.getMaterial().getId());
            im.put("materialName", i.getMaterial().getName());
            im.put("purchaseUnit", i.getMaterial().getPurchaseUnit());
            im.put("consumptionUnit", i.getMaterial().getConsumptionUnit());
            im.put("receivedQty", i.getReceivedQty());
            im.put("acceptedQty", i.getAcceptedQty() != null ? i.getAcceptedQty() : i.getReceivedQty());
            im.put("rejectedQty", i.getRejectedQty() != null ? i.getRejectedQty() : BigDecimal.ZERO);
            im.put("rejectionReason", i.getRejectionReason());
            im.put("convertedQty", i.getConvertedQty());
            im.put("unitCost", i.getUnitCost());
            im.put("batchNumber", i.getBatchNumber());
            im.put("expiryDate", i.getExpiryDate());
            return im;
        }).toList());
        return dto;
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String strOrNull(Object v) {
        String s = str(v);
        return s.isEmpty() ? null : s;
    }
}
