package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Monitors raw-material stock thresholds across all stock events, computes net stock position
 * (Available + OnOrder - Reserved), persists deduplicated low-stock alert history,
 * and creates or recalculates SUGGESTED / pending auto-generated Purchase Orders without duplicates.
 */
@Service
public class StockThresholdMonitorService {

    private static final Logger log = LoggerFactory.getLogger(StockThresholdMonitorService.class);
    public static final String MODULE_ALERTS = "LOW_STOCK_ALERTS";
    public static final String MODULE_REORDER_LIMITS = "REORDER_LIMITS";

    public static final List<String> OPEN_PO_STATUSES = List.of(
            "SUGGESTED", "DRAFT", "PENDING_APPROVAL", "APPROVED", "SENT", "PARTIALLY_RECEIVED"
    );

    public record MaterialStockPosition(
            BigDecimal available,
            BigDecimal onOrder,
            BigDecimal reserved,
            BigDecimal effectivePosition,
            BigDecimal reorderLevel,
            BigDecimal minimumStock,
            BigDecimal targetStock,
            BigDecimal threshold,
            BigDecimal deficitConsumption,
            BigDecimal suggestedPurchaseQty,
            boolean reorderConfigured,
            boolean belowReorderLimit,
            boolean outOfStock,
            boolean hasPendingPo,
            String operationalStatus,
            String calculationBreakdown,
            String capacityWarning) {}

    private final InvMaterialRepository materialRepository;
    private final InvPurchaseOrderRepository poRepository;

    @Autowired(required = false) private InvProductionBatchRepository productionRepository;
    @Autowired(required = false) private InvVendorMaterialPriceRepository vendorPriceRepository;
    @Autowired(required = false) private InvLocationStockRepository locationStockRepository;
    @Autowired(required = false) private InvStockBatchRepository batchRepository;
    @Autowired(required = false) private InvPoHistoryRepository poHistoryRepository;
    @Autowired(required = false) private InvAuditLogRepository auditLogRepository;
    @Autowired(required = false) private InventoryAuditService auditService;

    public StockThresholdMonitorService(
            InvMaterialRepository materialRepository,
            InvPurchaseOrderRepository poRepository) {
        this.materialRepository = materialRepository;
        this.poRepository = poRepository;
    }

    public Map<Long, MaterialStockPosition> computeAllPositions(Company company) {
        List<InvMaterial> materials = materialRepository.findByCompanyOrderByNameAsc(company);
        List<InvPurchaseOrder> openPos = poRepository != null
                ? poRepository.findByCompanyAndStatusIn(company, OPEN_PO_STATUSES)
                : List.of();
        Map<Long, BigDecimal> onOrderByMat = computeOnOrderMap(openPos, null);
        Map<Long, BigDecimal> reservedByMat = computeReservedMap(company);
        Map<Long, BigDecimal> locUsedByLoc = computeLocationUsageMap(company);

        Map<Long, MaterialStockPosition> result = new LinkedHashMap<>();
        for (InvMaterial m : materials) {
            result.put(m.getId(), buildPosition(
                    m,
                    onOrderByMat.getOrDefault(m.getId(), BigDecimal.ZERO),
                    reservedByMat.getOrDefault(m.getId(), BigDecimal.ZERO),
                    locUsedByLoc));
        }
        return result;
    }

    public MaterialStockPosition computePosition(Company company, InvMaterial m, Long excludePoId) {
        List<InvPurchaseOrder> openPos = poRepository != null
                ? poRepository.findByCompanyAndStatusIn(company, OPEN_PO_STATUSES)
                : List.of();
        Map<Long, BigDecimal> onOrderByMat = computeOnOrderMap(openPos, excludePoId);
        Map<Long, BigDecimal> reservedByMat = computeReservedMap(company);
        Map<Long, BigDecimal> locUsedByLoc = computeLocationUsageMap(company);
        return buildPosition(
                m,
                onOrderByMat.getOrDefault(m.getId(), BigDecimal.ZERO),
                reservedByMat.getOrDefault(m.getId(), BigDecimal.ZERO),
                locUsedByLoc);
    }

    @Transactional
    public int evaluateAllCompanyMaterials(Company company, Branch branch, String triggerEvent, String actor) {
        if (company == null) return 0;
        List<InvMaterial> active = materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company);
        int evaluated = 0;
        for (InvMaterial m : active) {
            evaluateAndMonitorStockChange(company, branch, m, triggerEvent, actor);
            evaluated++;
        }
        return evaluated;
    }

    @Transactional
    public void evaluateAndMonitorStockChange(
            Company company,
            Branch branch,
            InvMaterial material,
            String triggerEvent,
            String actor) {
        if (company == null || material == null || material.getId() == null || !Boolean.TRUE.equals(material.getIsActive())) {
            return;
        }
        try {
            InvMaterial fresh = materialRepository.findByIdAndCompany(material.getId(), company).orElse(material);
            BigDecimal reorder = safe(fresh.getReorderLevel());
            BigDecimal minStock = safe(fresh.getMinimumStock());
            BigDecimal target = safe(fresh.getTargetStock());
            BigDecimal threshold = reorder.max(minStock);
            BigDecimal available = safe(fresh.getCurrentStock());

            // 1. Recalculate any existing open SUGGESTED / unapproved auto-generated PO lines for this material
            List<InvPurchaseOrder> openPos = poRepository != null
                    ? poRepository.findByCompanyAndStatusIn(company, OPEN_PO_STATUSES)
                    : List.of();
            boolean hasExistingSuggestionOrPendingAutoPo = false;

            for (InvPurchaseOrder po : openPos) {
                if (!("SUGGESTED".equals(po.getStatus())
                        || (("DRAFT".equals(po.getStatus()) || "PENDING_APPROVAL".equals(po.getStatus()))
                        && Boolean.TRUE.equals(po.getAutoGenerated())))) {
                    continue;
                }
                InvPurchaseOrderItem targetItem = po.getItems().stream()
                        .filter(it -> it.getMaterial() != null && fresh.getId().equals(it.getMaterial().getId()))
                        .findFirst()
                        .orElse(null);
                if (targetItem == null) continue;

                hasExistingSuggestionOrPendingAutoPo = true;
                MaterialStockPosition posExcludingThis = computePosition(company, fresh, po.getId());
                BigDecimal nextPurchaseQty = posExcludingThis.suggestedPurchaseQty();

                if ("SUGGESTED".equals(po.getStatus()) && nextPurchaseQty.compareTo(BigDecimal.ZERO) <= 0) {
                    if (po.getItems().size() == 1) {
                        String prev = po.getStatus();
                        po.setStatus("CANCELLED");
                        po.setNotes("Auto-cancelled: stock replenished above reorder level (" + triggerEvent + ")");
                        poRepository.save(po);
                        recordPoHistory(po, "AUTO_CANCELLED", prev, "CANCELLED", actor, po.getNotes());
                        hasExistingSuggestionOrPendingAutoPo = false;
                    }
                    continue;
                }

                if (nextPurchaseQty.compareTo(BigDecimal.ZERO) > 0
                        && nextPurchaseQty.compareTo(targetItem.getOrderedQty()) != 0) {
                    BigDecimal prevQty = targetItem.getOrderedQty();
                    targetItem.setOrderedQty(nextPurchaseQty);
                    BigDecimal unitPrice = targetItem.getUnitPrice() != null ? targetItem.getUnitPrice() : BigDecimal.ZERO;
                    targetItem.setLineTotal(nextPurchaseQty.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP));
                    BigDecimal newTotal = po.getItems().stream()
                            .map(i -> i.getLineTotal() != null ? i.getLineTotal() : BigDecimal.ZERO)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    po.setTotalAmount(newTotal);
                    po.setCalculationSummary(posExcludingThis.calculationBreakdown());
                    poRepository.save(po);
                    recordPoHistory(po, "RECALCULATED", po.getStatus(), po.getStatus(), actor,
                            "Recalculated " + fresh.getName() + " qty from " + prevQty + " to " + nextPurchaseQty
                                    + " (" + triggerEvent + ")");
                }
            }

            // 2. Evaluate current overall position including open POs
            MaterialStockPosition currentPos = computePosition(company, fresh, null);
            boolean configured = currentPos.reorderConfigured();

            if (currentPos.outOfStock()) {
                recordAlertIfChanged(company, branch, fresh, "OUT_OF_STOCK", currentPos, triggerEvent, actor);
            } else if (configured && currentPos.belowReorderLimit()) {
                String sev = currentPos.onOrder().compareTo(BigDecimal.ZERO) > 0 && currentPos.deficitConsumption().compareTo(BigDecimal.ZERO) <= 0
                        ? "PO_PENDING"
                        : "LOW_STOCK";
                recordAlertIfChanged(company, branch, fresh, sev, currentPos, triggerEvent, actor);
            } else if (configured && available.compareTo(threshold) >= 0 && currentPos.effectivePosition().compareTo(threshold) >= 0) {
                recordAlertResolvedIfNeeded(company, branch, fresh, currentPos, triggerEvent, actor);
            }

            // 3. Auto-create a SUGGESTED draft PO (never sent automatically) when net position deficit > 0 and no auto-PO exists
            if (configured
                    && currentPos.belowReorderLimit()
                    && currentPos.suggestedPurchaseQty().compareTo(BigDecimal.ZERO) > 0
                    && !hasExistingSuggestionOrPendingAutoPo
                    && fresh.getDefaultVendor() != null
                    && Boolean.TRUE.equals(fresh.getDefaultVendor().getIsActive())) {
                createSuggestedPurchaseOrder(company, branch, fresh, currentPos, triggerEvent, actor);
            }
        } catch (Exception ex) {
            log.warn("Low-stock monitoring skipped for material {}: {}", material.getName(), ex.getMessage());
        }
    }

    public List<Map<String, Object>> listAlertHistory(Company company, Long materialId) {
        if (auditLogRepository == null) return List.of();
        List<InvAuditLog> entries = materialId != null
                ? auditLogRepository.findTop100ByCompanyAndModuleAndEntityIdOrderByCreatedAtDescIdDesc(company, MODULE_ALERTS, materialId)
                : auditLogRepository.findTop200ByCompanyAndModuleOrderByCreatedAtDescIdDesc(company, MODULE_ALERTS);
        return entries.stream().map(a -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", a.getId());
            dto.put("materialId", a.getEntityId());
            dto.put("severity", a.getAction());
            dto.put("summary", a.getSummary());
            dto.put("actor", a.getActor());
            dto.put("details", a.getAfterState());
            dto.put("createdAt", a.getCreatedAt());
            return dto;
        }).toList();
    }

    private void createSuggestedPurchaseOrder(
            Company company,
            Branch branch,
            InvMaterial m,
            MaterialStockPosition pos,
            String triggerEvent,
            String actor) {
        if (poRepository == null) return;
        InvVendor vendor = m.getDefaultVendor();
        BigDecimal conv = m.getConversionFactor() != null && m.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                ? m.getConversionFactor() : BigDecimal.ONE;
        BigDecimal unitPrice = resolveVendorOrMaterialPrice(vendor, m, conv);
        BigDecimal qty = pos.suggestedPurchaseQty();
        BigDecimal lineTotal = qty.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);

        InvPurchaseOrder po = new InvPurchaseOrder();
        po.setCompany(company);
        po.setBranch(branch != null ? branch : m.getBranch());
        po.setPoNumber("PO-SUG-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 90 + 10));
        po.setVendor(vendor);
        po.setStatus("SUGGESTED");
        po.setAutoGenerated(true);
        po.setRevisionNumber(1);
        po.setTotalAmount(lineTotal);
        int lead = Math.max(
                vendor.getLeadTimeDays() != null ? vendor.getLeadTimeDays() : 1,
                m.getLeadTimeDays() != null ? m.getLeadTimeDays() : 1);
        po.setExpectedDate(LocalDate.now().plusDays(lead));
        po.setCreatedBy(actor != null && !actor.isBlank() ? actor : "system-monitor");
        po.setSubmittedBy("system-monitor");
        po.setSubmittedAt(LocalDateTime.now(ZoneOffset.UTC));
        po.setNotes("Auto-suggested PO triggered by " + triggerEvent);
        po.setCalculationSummary(pos.calculationBreakdown());

        InvPurchaseOrderItem item = new InvPurchaseOrderItem();
        item.setPurchaseOrder(po);
        item.setMaterial(m);
        item.setOrderedQty(qty);
        item.setReceivedQty(BigDecimal.ZERO);
        item.setUnitPrice(unitPrice);
        item.setLineTotal(lineTotal);
        po.getItems().add(item);

        InvPurchaseOrder saved = poRepository.save(po);
        recordPoHistory(saved, "SUGGESTED", null, "SUGGESTED", "system-monitor",
                "Auto-suggested order of " + qty + " " + m.getPurchaseUnit() + " (" + pos.calculationBreakdown() + ")");
    }

    private BigDecimal resolveVendorOrMaterialPrice(InvVendor vendor, InvMaterial m, BigDecimal conv) {
        if (vendor != null && vendorPriceRepository != null) {
            Optional<InvVendorMaterialPrice> vp = vendorPriceRepository.findByVendorAndMaterial(vendor, m);
            if (vp.isPresent() && vp.get().getUnitPrice() != null) {
                return vp.get().getUnitPrice();
            }
        }
        if (m.getPurchasePrice() != null && m.getPurchasePrice().compareTo(BigDecimal.ZERO) > 0) {
            return m.getPurchasePrice();
        }
        return m.getAverageCost() != null ? m.getAverageCost().multiply(conv) : BigDecimal.ZERO;
    }

    private void recordAlertIfChanged(
            Company company,
            Branch branch,
            InvMaterial m,
            String severity,
            MaterialStockPosition pos,
            String triggerEvent,
            String actor) {
        if (auditService == null) return;
        if (auditLogRepository != null) {
            List<InvAuditLog> latest = auditLogRepository
                    .findTop100ByCompanyAndModuleAndEntityIdOrderByCreatedAtDescIdDesc(company, MODULE_ALERTS, m.getId());
            if (!latest.isEmpty()) {
                InvAuditLog prev = latest.get(0);
                if (severity.equals(prev.getAction())
                        && prev.getAfterState() != null
                        && prev.getAfterState().contains("\"suggestedPurchaseQty\":" + pos.suggestedPurchaseQty().toPlainString())) {
                    return;
                }
            }
        }
        String summary = m.getName() + " " + severity + " — Available: " + pos.available()
                + " " + m.getConsumptionUnit() + ", Reorder: " + pos.reorderLevel()
                + (pos.suggestedPurchaseQty().compareTo(BigDecimal.ZERO) > 0
                    ? ", Suggested PO: " + pos.suggestedPurchaseQty() + " " + m.getPurchaseUnit()
                    : "");
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("severity", severity);
        state.put("triggerEvent", triggerEvent);
        state.put("available", pos.available());
        state.put("onOrder", pos.onOrder());
        state.put("reserved", pos.reserved());
        state.put("reorderLevel", pos.reorderLevel());
        state.put("targetStock", pos.targetStock());
        state.put("suggestedPurchaseQty", pos.suggestedPurchaseQty());
        auditService.record(company, branch, MODULE_ALERTS, severity, "MATERIAL", m.getId(), actor, null, summary, null, state);
    }

    private void recordAlertResolvedIfNeeded(
            Company company,
            Branch branch,
            InvMaterial m,
            MaterialStockPosition pos,
            String triggerEvent,
            String actor) {
        if (auditService == null || auditLogRepository == null) return;
        List<InvAuditLog> latest = auditLogRepository
                .findTop100ByCompanyAndModuleAndEntityIdOrderByCreatedAtDescIdDesc(company, MODULE_ALERTS, m.getId());
        if (!latest.isEmpty() && !"ALERT_RESOLVED".equals(latest.get(0).getAction())) {
            auditService.record(
                    company, branch, MODULE_ALERTS, "ALERT_RESOLVED", "MATERIAL", m.getId(), actor, null,
                    m.getName() + " replenished above reorder limit (" + pos.available() + " " + m.getConsumptionUnit() + ")",
                    null, Map.of("triggerEvent", triggerEvent, "available", pos.available()));
        }
    }

    private MaterialStockPosition buildPosition(
            InvMaterial m,
            BigDecimal onOrder,
            BigDecimal reserved,
            Map<Long, BigDecimal> locUsedByLoc) {
        BigDecimal available = safe(m.getCurrentStock());
        BigDecimal reorder = safe(m.getReorderLevel());
        BigDecimal minStock = safe(m.getMinimumStock());
        BigDecimal threshold = reorder.max(minStock);
        BigDecimal rawTarget = safe(m.getTargetStock());
        BigDecimal target = rawTarget.compareTo(BigDecimal.ZERO) > 0 ? rawTarget : threshold;
        boolean reorderConfigured = threshold.compareTo(BigDecimal.ZERO) > 0 && rawTarget.compareTo(BigDecimal.ZERO) > 0;

        BigDecimal effectivePosition = available.add(onOrder).subtract(reserved);
        boolean outOfStock = available.compareTo(BigDecimal.ZERO) <= 0;
        boolean belowReorder = outOfStock
                || (threshold.compareTo(BigDecimal.ZERO) > 0
                && (available.compareTo(threshold) < 0 || effectivePosition.compareTo(threshold) < 0));

        BigDecimal deficit = target.compareTo(BigDecimal.ZERO) > 0
                ? target.subtract(effectivePosition).max(BigDecimal.ZERO)
                : BigDecimal.ZERO;

        BigDecimal conv = m.getConversionFactor() != null && m.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                ? m.getConversionFactor() : BigDecimal.ONE;
        BigDecimal moq = m.getMinOrderQty() != null && m.getMinOrderQty().compareTo(BigDecimal.ZERO) > 0
                ? m.getMinOrderQty() : BigDecimal.ONE;

        BigDecimal suggestedPurchase = BigDecimal.ZERO;
        if (belowReorder && deficit.compareTo(BigDecimal.ZERO) > 0) {
            suggestedPurchase = deficit.divide(conv, 2, RoundingMode.CEILING).max(moq);
        }

        String capacityWarning = null;
        if (suggestedPurchase.compareTo(BigDecimal.ZERO) > 0
                && m.getDefaultLocation() != null
                && m.getDefaultLocation().getCapacityLimit() != null
                && m.getDefaultLocation().getCapacityLimit().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal used = locUsedByLoc.getOrDefault(m.getDefaultLocation().getId(), BigDecimal.ZERO);
            BigDecimal remainingCap = m.getDefaultLocation().getCapacityLimit().subtract(used).max(BigDecimal.ZERO);
            if (deficit.compareTo(remainingCap) > 0) {
                capacityWarning = "Suggested order (" + deficit + ") exceeds free capacity (" + remainingCap + ") at "
                        + m.getDefaultLocation().getName();
            }
        }

        boolean hasPendingPo = onOrder.compareTo(BigDecimal.ZERO) > 0;
        String operationalStatus;
        if (outOfStock) {
            operationalStatus = "OUT_OF_STOCK";
        } else if (threshold.compareTo(BigDecimal.ZERO) > 0 && available.compareTo(threshold) < 0) {
            operationalStatus = "LOW_STOCK";
        } else if (threshold.compareTo(BigDecimal.ZERO) > 0 && effectivePosition.compareTo(threshold) < 0) {
            operationalStatus = "REORDER_REQUIRED";
        } else {
            operationalStatus = "IN_STOCK";
        }

        String breakdown = reorderConfigured
                ? ("Target (" + target.stripTrailingZeros().toPlainString() + ") - [Avail ("
                    + available.stripTrailingZeros().toPlainString() + ") + OnOrder ("
                    + onOrder.stripTrailingZeros().toPlainString() + ") - Reserved ("
                    + reserved.stripTrailingZeros().toPlainString() + ")] = "
                    + deficit.stripTrailingZeros().toPlainString() + " " + m.getConsumptionUnit()
                    + " => Suggest " + suggestedPurchase.stripTrailingZeros().toPlainString() + " " + m.getPurchaseUnit())
                : "Reorder Configuration Required (set Reorder Level and Target Stock)";

        return new MaterialStockPosition(
                available, onOrder, reserved, effectivePosition, reorder, minStock, target, threshold,
                deficit, suggestedPurchase, reorderConfigured, belowReorder, outOfStock, hasPendingPo, operationalStatus,
                breakdown, capacityWarning);
    }

    private Map<Long, BigDecimal> computeOnOrderMap(List<InvPurchaseOrder> openPos, Long excludePoId) {
        Map<Long, BigDecimal> map = new HashMap<>();
        if (openPos == null) return map;
        for (InvPurchaseOrder po : openPos) {
            if (excludePoId != null && excludePoId.equals(po.getId())) continue;
            if (po.getItems() == null) continue;
            for (InvPurchaseOrderItem pi : po.getItems()) {
                if (pi.getMaterial() == null || pi.getMaterial().getId() == null) continue;
                BigDecimal remaining = safe(pi.getOrderedQty()).subtract(safe(pi.getReceivedQty())).max(BigDecimal.ZERO);
                BigDecimal conv = pi.getMaterial().getConversionFactor() != null && pi.getMaterial().getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                        ? pi.getMaterial().getConversionFactor() : BigDecimal.ONE;
                map.merge(pi.getMaterial().getId(), remaining.multiply(conv), BigDecimal::add);
            }
        }
        return map;
    }

    private Map<Long, BigDecimal> computeReservedMap(Company company) {
        Map<Long, BigDecimal> map = new HashMap<>();
        if (productionRepository == null) return map;
        for (InvProductionBatch b : productionRepository.findByCompanyAndStatusIn(company, List.of("PLANNED", "IN_PROGRESS"))) {
            if (b.getItems() == null) continue;
            for (InvProductionBatchItem item : b.getItems()) {
                if (item.getMaterial() == null || item.getMaterial().getId() == null) continue;
                map.merge(item.getMaterial().getId(), safe(item.getExpectedQty()), BigDecimal::add);
            }
        }
        return map;
    }

    private Map<Long, BigDecimal> computeLocationUsageMap(Company company) {
        Map<Long, BigDecimal> map = new HashMap<>();
        if (locationStockRepository == null) return map;
        for (InvLocationStock ls : locationStockRepository.findByCompany(company)) {
            if (ls.getLocation() != null && ls.getLocation().getId() != null) {
                map.merge(ls.getLocation().getId(), safe(ls.getQuantity()), BigDecimal::add);
            }
        }
        return map;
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
        poHistoryRepository.save(hist);
    }

    private static BigDecimal safe(BigDecimal val) {
        return val != null ? val : BigDecimal.ZERO;
    }
}
