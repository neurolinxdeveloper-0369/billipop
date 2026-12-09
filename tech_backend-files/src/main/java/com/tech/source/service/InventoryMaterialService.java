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
public class InventoryMaterialService {

    private final InvMaterialCategoryRepository categoryRepository;
    private final InvMaterialRepository materialRepository;
    private final InvVendorRepository vendorRepository;
    private final InvStorageLocationRepository locationRepository;
    private final InvLocationStockRepository locationStockRepository;
    private final InventoryLedgerService ledgerService;

    @Autowired(required = false)
    private InventoryAuditService auditService;

    @Autowired(required = false)
    private StockThresholdMonitorService thresholdMonitor;

    @Autowired(required = false)
    private InvRecipeRepository recipeRepository;

    @Autowired(required = false)
    private InvAuditLogRepository auditLogRepository;

    public InventoryMaterialService(
            InvMaterialCategoryRepository categoryRepository,
            InvMaterialRepository materialRepository,
            InvVendorRepository vendorRepository,
            InvStorageLocationRepository locationRepository,
            InvLocationStockRepository locationStockRepository,
            InventoryLedgerService ledgerService) {
        this.categoryRepository = categoryRepository;
        this.materialRepository = materialRepository;
        this.vendorRepository = vendorRepository;
        this.locationRepository = locationRepository;
        this.locationStockRepository = locationStockRepository;
        this.ledgerService = ledgerService;
    }

    public List<Map<String, Object>> listCategories(Company company) {
        return categoryRepository.findByCompanyOrderByNameAsc(company).stream()
                .map(c -> Map.<String, Object>of(
                        "id", c.getId(),
                        "name", c.getName(),
                        "description", c.getDescription() != null ? c.getDescription() : "",
                        "isActive", Boolean.TRUE.equals(c.getIsActive())
                ))
                .toList();
    }

    @Transactional
    public InvMaterialCategory saveCategory(Company company, Long id, String name, String description) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Category name is required.");
        }
        InvMaterialCategory category = id != null
                ? categoryRepository.findByIdAndCompany(id, company)
                    .orElseThrow(() -> new IllegalArgumentException("Category not found"))
                : new InvMaterialCategory();
        category.setCompany(company);
        category.setName(name.trim());
        category.setDescription(description);
        if (id == null) {
            category.setIsActive(true);
        }
        return categoryRepository.save(category);
    }

    public List<Map<String, Object>> listMaterials(Company company, boolean activeOnly) {
        List<InvMaterial> materials = activeOnly
                ? materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company)
                : materialRepository.findByCompanyOrderByNameAsc(company);

        List<InvLocationStock> allLocStocks = locationStockRepository.findByCompany(company);
        Map<Long, List<Map<String, Object>>> locBreakdownByMat = new HashMap<>();
        for (InvLocationStock ls : allLocStocks) {
            locBreakdownByMat.computeIfAbsent(ls.getMaterial().getId(), k -> new ArrayList<>())
                    .add(Map.of(
                            "locationId", ls.getLocation().getId(),
                            "locationName", ls.getLocation().getName(),
                            "quantity", ls.getQuantity()
                    ));
        }

        Map<Long, Integer> linkedRecipesCountByMat = new HashMap<>();
        if (recipeRepository != null) {
            for (InvRecipe r : recipeRepository.findByCompanyOrderByUpdatedAtDesc(company)) {
                if (!Boolean.TRUE.equals(r.getIsActive()) || r.getItems() == null) continue;
                Set<Long> matsInRecipe = new HashSet<>();
                for (InvRecipeItem item : r.getItems()) {
                    if (item.getMaterial() != null && item.getMaterial().getId() != null) {
                        matsInRecipe.add(item.getMaterial().getId());
                    }
                }
                for (Long mId : matsInRecipe) {
                    linkedRecipesCountByMat.merge(mId, 1, Integer::sum);
                }
            }
        }

        Map<Long, StockThresholdMonitorService.MaterialStockPosition> positions = thresholdMonitor != null
                ? thresholdMonitor.computeAllPositions(company)
                : Map.of();

        return materials.stream().map(m -> toMaterialDto(
                m,
                locBreakdownByMat.getOrDefault(m.getId(), List.of()),
                positions.get(m.getId()),
                linkedRecipesCountByMat.getOrDefault(m.getId(), 0))).toList();
    }

    @Transactional
    public Map<String, Object> createOrUpdateMaterial(Company company, Branch branch, Long id, Map<String, Object> payload) {
        return createOrUpdateMaterial(company, branch, id, payload, "system");
    }

    @Transactional
    public Map<String, Object> createOrUpdateMaterial(Company company, Branch branch, Long id, Map<String, Object> payload, String actor) {
        String name = str(payload.get("name"));
        String purchaseUnit = str(payload.get("purchaseUnit"));
        String consumptionUnit = str(payload.get("consumptionUnit"));
        if (name.isBlank() || purchaseUnit.isBlank() || consumptionUnit.isBlank()) {
            throw new IllegalArgumentException("Name, purchase unit, and consumption unit are required.");
        }

        BigDecimal conversionFactor = decimal(payload.get("conversionFactor"), BigDecimal.ONE);
        if (conversionFactor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Conversion factor must be greater than zero.");
        }

        BigDecimal minStock = decimal(payload.get("minimumStock"), BigDecimal.ZERO);
        BigDecimal reorderLevel = decimal(payload.get("reorderLevel"), BigDecimal.ZERO);
        BigDecimal targetStock = decimal(payload.get("targetStock"), reorderLevel.max(minStock));
        BigDecimal purchasePrice = decimal(payload.get("purchasePrice"), BigDecimal.ZERO);
        BigDecimal minOrderQty = decimal(payload.get("minOrderQty"), BigDecimal.ONE);
        BigDecimal acceptableVar = decimal(payload.get("acceptableVariancePercent"), new BigDecimal("5.00"));

        if (minStock.compareTo(BigDecimal.ZERO) < 0 || reorderLevel.compareTo(BigDecimal.ZERO) < 0
                || targetStock.compareTo(BigDecimal.ZERO) < 0 || purchasePrice.compareTo(BigDecimal.ZERO) < 0
                || minOrderQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Stock thresholds, prices, and MOQ must be valid non-negative values (MOQ > 0).");
        }

        boolean isCreate = (id == null);
        InvMaterial material = !isCreate
                ? materialRepository.findByIdAndCompany(id, company)
                    .orElseThrow(() -> new IllegalArgumentException("Raw material not found"))
                : new InvMaterial();

        Map<String, Object> beforeSnapshot = !isCreate ? snapshotReorderState(material) : null;
        boolean thresholdsChanged = !isCreate && (
                material.getMinimumStock().compareTo(minStock) != 0
                || material.getReorderLevel().compareTo(reorderLevel) != 0
                || (material.getTargetStock() != null ? material.getTargetStock() : BigDecimal.ZERO).compareTo(targetStock) != 0
                || (material.getMinOrderQty() != null ? material.getMinOrderQty() : BigDecimal.ONE).compareTo(minOrderQty) != 0
        );
        if (thresholdsChanged && (targetStock.compareTo(BigDecimal.ZERO) > 0 || reorderLevel.compareTo(BigDecimal.ZERO) > 0)
                && payload.containsKey("targetStock") && targetStock.compareTo(reorderLevel) <= 0) {
            throw new IllegalArgumentException("Target stock level must be strictly greater than reorder level.");
        }

        material.setCompany(company);
        if (isCreate) {
            material.setBranch(branch);
            // Opening stock always starts at 0 and only increments via an explicit ledger movement
            material.setCurrentStock(BigDecimal.ZERO);
            material.setAverageCost(BigDecimal.ZERO);
            material.setIsActive(true);
        }

        material.setName(name);
        material.setSku(strOrNull(payload.get("sku")));
        material.setBarcode(strOrNull(payload.get("barcode")));
        material.setDescription(strOrNull(payload.get("description")));
        material.setPurchasePrice(purchasePrice);
        material.setPurchaseUnit(purchaseUnit);
        material.setConsumptionUnit(consumptionUnit);
        material.setConversionFactor(conversionFactor);
        material.setMinimumStock(minStock);
        material.setReorderLevel(reorderLevel);
        material.setTargetStock(targetStock);
        material.setMinOrderQty(minOrderQty);
        material.setAcceptableVariancePercent(acceptableVar);

        String strategy = str(payload.get("allocationStrategy")).toUpperCase(Locale.ROOT);
        if (strategy.isEmpty()) {
            strategy = material.getAllocationStrategy() != null ? material.getAllocationStrategy() : "FEFO";
        }
        if (!"FEFO".equals(strategy) && !"FIFO".equals(strategy)) {
            throw new IllegalArgumentException("allocationStrategy must be FEFO or FIFO.");
        }
        material.setAllocationStrategy(strategy);

        if (payload.containsKey("expiryTracking")) {
            material.setExpiryTracking(Boolean.TRUE.equals(payload.get("expiryTracking")));
        }
        if (payload.get("shelfLifeDays") != null && !String.valueOf(payload.get("shelfLifeDays")).isBlank()) {
            material.setShelfLifeDays(Integer.parseInt(String.valueOf(payload.get("shelfLifeDays")).trim()));
        }
        if (payload.get("leadTimeDays") != null && !String.valueOf(payload.get("leadTimeDays")).isBlank()) {
            material.setLeadTimeDays(Math.max(0, Integer.parseInt(String.valueOf(payload.get("leadTimeDays")).trim())));
        }
        material.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));

        Long categoryId = longVal(payload.get("categoryId"));
        material.setCategory(categoryId != null
                ? categoryRepository.findByIdAndCompany(categoryId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Category not found"))
                : null);

        Long vendorId = longVal(payload.get("defaultVendorId"));
        material.setDefaultVendor(vendorId != null
                ? vendorRepository.findByIdAndCompany(vendorId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Default vendor not found"))
                : null);

        Long locationId = longVal(payload.get("defaultLocationId"));
        material.setDefaultLocation(locationId != null
                ? locationRepository.findByIdAndCompany(locationId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Default storage location not found"))
                : null);

        InvMaterial saved = materialRepository.save(material);

        // If explicit openingStock > 0 is passed during initial creation, record an audited OPENING_STOCK ledger entry
        BigDecimal openingStock = decimal(payload.get("openingStock"), BigDecimal.ZERO);
        if (isCreate && openingStock.compareTo(BigDecimal.ZERO) > 0) {
            InvStorageLocation openLoc = saved.getDefaultLocation();
            if (openLoc == null) {
                throw new IllegalArgumentException("Default storage location is required when specifying opening stock.");
            }
            BigDecimal unitCostConsumption = purchasePrice.compareTo(BigDecimal.ZERO) > 0
                    ? purchasePrice.divide(conversionFactor, 4, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            LocalDate openExpiry = payload.get("expiryDate") != null && !String.valueOf(payload.get("expiryDate")).isBlank()
                    ? LocalDate.parse(String.valueOf(payload.get("expiryDate")).trim())
                    : (saved.getShelfLifeDays() != null && saved.getShelfLifeDays() > 0
                        ? LocalDate.now().plusDays(saved.getShelfLifeDays()) : null);
            ledgerService.addStock(
                    company, branch, saved, openLoc, openingStock, unitCostConsumption,
                    "OPEN-" + saved.getId(), openExpiry, "OPENING_STOCK", "OPENING_STOCK", saved.getId(),
                    "OPEN-MAT-" + saved.getId(), "Opening stock on material creation", "Opening stock", actor);
            saved = materialRepository.findByIdAndCompany(saved.getId(), company).orElse(saved);
        }

        if (auditService != null) {
            auditService.record(company, branch, "MATERIALS", isCreate ? "MATERIAL_CREATED" : "MATERIAL_UPDATED",
                    "MATERIAL", saved.getId(), actor, null,
                    (isCreate ? "Created" : "Updated") + " material " + saved.getName(),
                    beforeSnapshot, toMaterialDto(saved, List.of()));
            if (thresholdsChanged) {
                auditService.record(company, branch, StockThresholdMonitorService.MODULE_REORDER_LIMITS,
                        "REORDER_LIMITS_UPDATED", "MATERIAL", saved.getId(), actor, null,
                        "Updated reorder limits for " + saved.getName() + " (Reorder=" + reorderLevel + ", Target=" + targetStock + ")",
                        beforeSnapshot, snapshotReorderState(saved));
            }
        }
        if (thresholdMonitor != null) {
            thresholdMonitor.evaluateAndMonitorStockChange(company, branch, saved, isCreate ? "MATERIAL_CREATED" : "MATERIAL_UPDATED", actor);
        }

        return toMaterialDto(saved, List.of());
    }

    @Transactional
    public Map<String, Object> adjustMaterialStock(
            Company company,
            Branch branch,
            Long materialId,
            Map<String, Object> payload,
            String actor,
            boolean isAuthorizedAdmin) {
        InvMaterial material = materialRepository.findByIdAndCompany(materialId, company)
                .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));

        Long locationId = longVal(payload.get("locationId"));
        InvStorageLocation location = locationId != null
                ? locationRepository.findByIdAndCompany(locationId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Storage location not found"))
                : material.getDefaultLocation();
        if (location == null) {
            throw new IllegalArgumentException("Storage location is required for stock adjustment.");
        }
        if (location.getCompany() == null || !location.getCompany().getId().equals(company.getId())) {
            throw new SecurityException("Cross-company storage location access denied.");
        }

        BigDecimal delta = decimal(payload.get("quantityDelta"), BigDecimal.ZERO);
        if (delta.compareTo(BigDecimal.ZERO) == 0) {
            throw new IllegalArgumentException("Adjustment quantity delta must be non-zero.");
        }

        boolean allowNegative = Boolean.TRUE.equals(payload.get("allowNegative"));
        if (allowNegative && !isAuthorizedAdmin) {
            throw new SecurityException("Only authorized company administrators can permit negative stock adjustments.");
        }
        String reason = str(payload.get("notes"));
        if (reason.isBlank()) {
            reason = str(payload.get("reason"));
        }
        if (reason.isBlank()) {
            reason = "Manual stock adjustment";
        }

        String clientKey = strOrNull(payload.get("idempotencyKey"));
        String idemKey = clientKey != null
                ? "MAT-ADJ-" + clientKey
                : "MAT-ADJ-" + material.getId() + "-" + System.nanoTime();

        if (delta.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal conv = material.getConversionFactor() != null && material.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                    ? material.getConversionFactor() : BigDecimal.ONE;
            BigDecimal unitCost = material.getAverageCost() != null && material.getAverageCost().compareTo(BigDecimal.ZERO) > 0
                    ? material.getAverageCost()
                    : (material.getPurchasePrice() != null ? material.getPurchasePrice().divide(conv, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO);
            ledgerService.addStock(
                    company, branch, material, location, delta, unitCost,
                    "ADJ-" + System.currentTimeMillis(), null, "ADJUSTMENT",
                    "MATERIAL_ADJUSTMENT", material.getId(), idemKey, reason, reason, actor);
        } else {
            BigDecimal deductQty = delta.abs();
            BigDecimal available = locationStockRepository.findByLocationAndMaterial(location, material)
                    .map(InvLocationStock::getQuantity)
                    .orElse(BigDecimal.ZERO);
            if (!allowNegative && available.compareTo(deductQty) < 0) {
                throw new IllegalStateException("Negative stock is not permitted in " + location.getName()
                        + " (available: " + available + ", requested deduction: " + deductQty + ")");
            }
            ledgerService.deductStock(
                    company, branch, material, location, deductQty, "ADJUSTMENT",
                    "MATERIAL_ADJUSTMENT", material.getId(), idemKey, reason, reason, actor, allowNegative);
        }

        InvMaterial updated = materialRepository.findByIdAndCompany(materialId, company).orElse(material);
        if (auditService != null) {
            auditService.record(company, branch, "MATERIALS", "STOCK_ADJUSTMENT",
                    "MATERIAL", updated.getId(), actor, null,
                    "Adjusted stock by " + delta + " " + updated.getConsumptionUnit() + " (" + reason + ")",
                    null, Map.of("newStock", updated.getCurrentStock(), "delta", delta));
        }
        return toMaterialDto(updated, List.of());
    }

    @Transactional
    public Map<String, Object> toggleMaterialActive(Company company, Long id, boolean active) {
        InvMaterial material = materialRepository.findByIdAndCompany(id, company)
                .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));
        material.setIsActive(active);
        material.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        return toMaterialDto(materialRepository.save(material), List.of());
    }

    @Transactional
    public Map<String, Object> configureReorderLimits(
            Company company,
            Branch branch,
            Long materialId,
            Map<String, Object> payload,
            String actor,
            String actorRole) {
        InvMaterial mat = materialRepository.findByIdAndCompany(materialId, company)
                .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));

        Map<String, Object> beforeState = snapshotReorderState(mat);

        BigDecimal minStock = payload.containsKey("minimumStock")
                ? decimal(payload.get("minimumStock"), BigDecimal.ZERO)
                : (mat.getMinimumStock() != null ? mat.getMinimumStock() : BigDecimal.ZERO);
        BigDecimal reorderLevel = payload.containsKey("reorderLevel")
                ? decimal(payload.get("reorderLevel"), BigDecimal.ZERO)
                : (mat.getReorderLevel() != null ? mat.getReorderLevel() : BigDecimal.ZERO);
        BigDecimal targetStock = payload.containsKey("targetStock")
                ? decimal(payload.get("targetStock"), BigDecimal.ZERO)
                : (mat.getTargetStock() != null ? mat.getTargetStock() : BigDecimal.ZERO);
        BigDecimal minOrderQty = payload.containsKey("minOrderQty")
                ? decimal(payload.get("minOrderQty"), BigDecimal.ONE)
                : (mat.getMinOrderQty() != null ? mat.getMinOrderQty() : BigDecimal.ONE);
        Integer leadTimeDays = payload.get("leadTimeDays") != null && !String.valueOf(payload.get("leadTimeDays")).isBlank()
                ? Math.max(0, Integer.parseInt(String.valueOf(payload.get("leadTimeDays")).trim()))
                : (mat.getLeadTimeDays() != null ? mat.getLeadTimeDays() : 1);

        if (minStock.compareTo(BigDecimal.ZERO) < 0 || reorderLevel.compareTo(BigDecimal.ZERO) < 0
                || targetStock.compareTo(BigDecimal.ZERO) < 0 || minOrderQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Reorder thresholds must be non-negative and MOQ must be greater than zero.");
        }
        if (targetStock.compareTo(reorderLevel) <= 0) {
            throw new IllegalArgumentException("Target stock level must be strictly greater than reorder level.");
        }
        if (targetStock.compareTo(minStock) <= 0 && minStock.compareTo(BigDecimal.ZERO) > 0) {
            throw new IllegalArgumentException("Target stock level must be strictly greater than minimum stock level.");
        }

        if (payload.containsKey("purchaseUnit") && !str(payload.get("purchaseUnit")).isEmpty()) {
            mat.setPurchaseUnit(str(payload.get("purchaseUnit")));
        }
        if (payload.containsKey("conversionFactor") && !str(payload.get("conversionFactor")).isEmpty()) {
            BigDecimal conv = decimal(payload.get("conversionFactor"), mat.getConversionFactor());
            if (conv.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Conversion factor must be greater than zero.");
            }
            mat.setConversionFactor(conv);
        }
        if (payload.containsKey("defaultVendorId")) {
            Long vendorId = longVal(payload.get("defaultVendorId"));
            mat.setDefaultVendor(vendorId != null
                    ? vendorRepository.findByIdAndCompany(vendorId, company)
                        .orElseThrow(() -> new IllegalArgumentException("Preferred vendor not found"))
                    : null);
        }

        mat.setMinimumStock(minStock);
        mat.setReorderLevel(reorderLevel);
        mat.setTargetStock(targetStock);
        mat.setMinOrderQty(minOrderQty);
        mat.setLeadTimeDays(leadTimeDays);
        mat.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        InvMaterial saved = materialRepository.save(mat);

        Map<String, Object> afterState = snapshotReorderState(saved);
        if (auditService != null) {
            auditService.record(
                    company, branch, StockThresholdMonitorService.MODULE_REORDER_LIMITS,
                    "REORDER_LIMITS_UPDATED", "MATERIAL", saved.getId(), actor, actorRole,
                    "Configured limits for " + saved.getName() + " (Min=" + minStock + ", Reorder=" + reorderLevel + ", Target=" + targetStock + ")",
                    beforeState, afterState);
        }
        if (thresholdMonitor != null) {
            thresholdMonitor.evaluateAndMonitorStockChange(company, branch, saved, "REORDER_LIMITS_CONFIGURED", actor);
        }

        StockThresholdMonitorService.MaterialStockPosition pos = thresholdMonitor != null
                ? thresholdMonitor.computePosition(company, saved, null)
                : null;
        return toMaterialDto(saved, List.of(), pos, 0);
    }

    @Transactional
    public Map<String, Object> bulkConfigureReorderLimits(
            Company company,
            Branch branch,
            List<Map<String, Object>> items,
            String actor,
            String actorRole) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("At least one material reorder configuration item is required.");
        }
        List<Map<String, Object>> updated = new ArrayList<>();
        for (Map<String, Object> item : items) {
            Long matId = longVal(item.get("materialId"));
            if (matId == null) {
                throw new IllegalArgumentException("materialId is required for every bulk reorder configuration row.");
            }
            updated.add(configureReorderLimits(company, branch, matId, item, actor, actorRole));
        }
        return Map.of("updatedCount", updated.size(), "materials", updated);
    }

    public List<Map<String, Object>> listReorderHistory(Company company, Long materialId) {
        if (auditLogRepository == null) return List.of();
        List<InvAuditLog> entries = materialId != null
                ? auditLogRepository.findTop100ByCompanyAndModuleAndEntityIdOrderByCreatedAtDescIdDesc(
                        company, StockThresholdMonitorService.MODULE_REORDER_LIMITS, materialId)
                : auditLogRepository.findTop200ByCompanyAndModuleOrderByCreatedAtDescIdDesc(
                        company, StockThresholdMonitorService.MODULE_REORDER_LIMITS);
        return entries.stream().map(a -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", a.getId());
            dto.put("materialId", a.getEntityId());
            dto.put("action", a.getAction());
            dto.put("summary", a.getSummary());
            dto.put("actor", a.getActor());
            dto.put("actorRole", a.getActorRole());
            dto.put("beforeState", a.getBeforeState());
            dto.put("afterState", a.getAfterState());
            dto.put("createdAt", a.getCreatedAt());
            return dto;
        }).toList();
    }

    @Transactional
    public Map<String, Object> clearDemoInventoryForCompany(Company company, Branch branch, String actor) {
        List<InvMaterial> all = materialRepository.findByCompanyOrderByNameAsc(company);
        int cleared = 0;
        for (InvMaterial m : all) {
            if (Boolean.TRUE.equals(m.getDemoModeEnabled()) || m.getDemoStockQty() != null
                    || m.getDemoReorderLevel() != null || m.getDemoTargetStock() != null) {
                m.setDemoModeEnabled(false);
                m.setDemoStockQty(null);
                m.setDemoReorderLevel(null);
                m.setDemoTargetStock(null);
                m.setDemoUnitPrice(null);
                m.setDemoNotes(null);
                materialRepository.save(m);
                cleared++;
            }
        }
        if (auditService != null && cleared > 0) {
            auditService.record(company, branch, "DEMO_INVENTORY", "DEMO_INVENTORY_CLEARED",
                    "COMPANY", company.getId(), actor, null,
                    "Cleared demo inventory overlay from " + cleared + " material(s)",
                    null, Map.of("clearedCount", cleared));
        }
        return Map.of("clearedCount", cleared);
    }

    public boolean willModifyReorderLimits(Company company, Long materialId, Map<String, Object> payload) {
        if (materialId == null || payload == null) return false;
        Optional<InvMaterial> opt = materialRepository.findByIdAndCompany(materialId, company);
        if (opt.isEmpty()) return false;
        InvMaterial mat = opt.get();
        BigDecimal minStock = decimal(payload.get("minimumStock"), mat.getMinimumStock());
        BigDecimal reorder = decimal(payload.get("reorderLevel"), mat.getReorderLevel());
        BigDecimal target = decimal(payload.get("targetStock"), mat.getTargetStock() != null ? mat.getTargetStock() : BigDecimal.ZERO);
        BigDecimal moq = decimal(payload.get("minOrderQty"), mat.getMinOrderQty() != null ? mat.getMinOrderQty() : BigDecimal.ONE);
        return (mat.getMinimumStock() != null && mat.getMinimumStock().compareTo(minStock) != 0)
                || (mat.getReorderLevel() != null && mat.getReorderLevel().compareTo(reorder) != 0)
                || (mat.getTargetStock() != null && mat.getTargetStock().compareTo(target) != 0)
                || (mat.getMinOrderQty() != null && mat.getMinOrderQty().compareTo(moq) != 0);
    }

    private Map<String, Object> snapshotReorderState(InvMaterial m) {
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("materialId", m.getId());
        snap.put("materialName", m.getName());
        snap.put("minimumStock", m.getMinimumStock() != null ? m.getMinimumStock() : BigDecimal.ZERO);
        snap.put("reorderLevel", m.getReorderLevel() != null ? m.getReorderLevel() : BigDecimal.ZERO);
        snap.put("targetStock", m.getTargetStock() != null ? m.getTargetStock() : BigDecimal.ZERO);
        snap.put("minOrderQty", m.getMinOrderQty() != null ? m.getMinOrderQty() : BigDecimal.ONE);
        snap.put("leadTimeDays", m.getLeadTimeDays() != null ? m.getLeadTimeDays() : 1);
        snap.put("purchaseUnit", m.getPurchaseUnit());
        snap.put("conversionFactor", m.getConversionFactor());
        snap.put("defaultVendorId", m.getDefaultVendor() != null ? m.getDefaultVendor().getId() : null);
        snap.put("defaultVendorName", m.getDefaultVendor() != null ? m.getDefaultVendor().getName() : null);
        return snap;
    }

    public Map<String, Object> toMaterialDto(InvMaterial m, List<Map<String, Object>> locationStocks) {
        StockThresholdMonitorService.MaterialStockPosition pos = thresholdMonitor != null && m.getCompany() != null && m.getId() != null
                ? thresholdMonitor.computePosition(m.getCompany(), m, null)
                : null;
        return toMaterialDto(m, locationStocks, pos, 0);
    }

    public Map<String, Object> toMaterialDto(
            InvMaterial m,
            List<Map<String, Object>> locationStocks,
            StockThresholdMonitorService.MaterialStockPosition pos,
            int linkedRecipesCount) {
        BigDecimal stock = m.getCurrentStock() != null ? m.getCurrentStock() : BigDecimal.ZERO;
        BigDecimal avgCost = m.getAverageCost() != null ? m.getAverageCost() : BigDecimal.ZERO;
        BigDecimal minStock = m.getMinimumStock() != null ? m.getMinimumStock() : BigDecimal.ZERO;
        BigDecimal reorder = m.getReorderLevel() != null ? m.getReorderLevel() : BigDecimal.ZERO;

        BigDecimal threshold = reorder.max(minStock);
        boolean hasThreshold = threshold.compareTo(BigDecimal.ZERO) > 0;
        boolean reorderConfigured = hasThreshold
                && m.getTargetStock() != null && m.getTargetStock().compareTo(BigDecimal.ZERO) > 0;
        String stockStatus = stock.compareTo(BigDecimal.ZERO) <= 0
                ? "OUT_OF_STOCK"
                : (hasThreshold && stock.compareTo(threshold) < 0 ? "LOW_STOCK" : "HEALTHY");

        BigDecimal onOrder = pos != null ? pos.onOrder() : BigDecimal.ZERO;
        BigDecimal reserved = pos != null ? pos.reserved() : BigDecimal.ZERO;
        BigDecimal suggestedQty = pos != null ? pos.suggestedPurchaseQty() : BigDecimal.ZERO;
        boolean hasPendingPo = pos != null && pos.hasPendingPo();
        String operationalStatus = pos != null
                ? pos.operationalStatus()
                : (stock.compareTo(BigDecimal.ZERO) <= 0 ? "OUT_OF_STOCK" : ("LOW_STOCK".equals(stockStatus) ? "LOW_STOCK" : "IN_STOCK"));

        boolean demoMode = false;
        BigDecimal demoQty = null;
        BigDecimal demoPrice = null;
        BigDecimal demoValuation = BigDecimal.ZERO;

        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", m.getId());
        dto.put("name", m.getName());
        dto.put("sku", m.getSku());
        dto.put("barcode", m.getBarcode());
        dto.put("description", m.getDescription());
        dto.put("ingredientAliases", m.getIngredientAliases());
        dto.put("purchasePrice", m.getPurchasePrice() != null ? m.getPurchasePrice() : BigDecimal.ZERO);
        dto.put("categoryId", m.getCategory() != null ? m.getCategory().getId() : null);
        dto.put("categoryName", m.getCategory() != null ? m.getCategory().getName() : "Uncategorized");
        dto.put("purchaseUnit", m.getPurchaseUnit());
        dto.put("consumptionUnit", m.getConsumptionUnit());
        dto.put("conversionFactor", m.getConversionFactor());
        dto.put("currentStock", stock);
        dto.put("actualCurrentStock", stock);
        dto.put("minimumStock", minStock);
        dto.put("reorderLevel", reorder);
        dto.put("targetStock", m.getTargetStock() != null ? m.getTargetStock() : BigDecimal.ZERO);
        dto.put("reorderConfigured", reorderConfigured);
        dto.put("configurationStatus", reorderConfigured ? "CONFIGURED" : "REORDER_CONFIG_REQUIRED");
        dto.put("onOrderStock", onOrder);
        dto.put("reservedStock", reserved);
        dto.put("suggestedPurchaseQty", suggestedQty);
        dto.put("hasPendingPo", hasPendingPo);
        dto.put("operationalStatus", operationalStatus);
        dto.put("calculationBreakdown", pos != null ? pos.calculationBreakdown() : null);
        dto.put("capacityWarning", pos != null ? pos.capacityWarning() : null);
        dto.put("linkedRecipesCount", linkedRecipesCount);
        dto.put("demoModeEnabled", demoMode);
        dto.put("demoStockQty", demoQty);
        dto.put("demoReorderLevel", m.getDemoReorderLevel());
        dto.put("demoTargetStock", m.getDemoTargetStock());
        dto.put("demoUnitPrice", demoPrice);
        dto.put("demoNotes", m.getDemoNotes());
        dto.put("demoValuation", demoValuation);
        dto.put("allocationStrategy", m.getAllocationStrategy() != null ? m.getAllocationStrategy() : "FEFO");
        dto.put("expiryTracking", Boolean.TRUE.equals(m.getExpiryTracking()));
        dto.put("shelfLifeDays", m.getShelfLifeDays());
        dto.put("minOrderQty", m.getMinOrderQty() != null ? m.getMinOrderQty() : BigDecimal.ONE);
        dto.put("leadTimeDays", m.getLeadTimeDays() != null ? m.getLeadTimeDays() : 1);
        dto.put("acceptableVariancePercent", m.getAcceptableVariancePercent() != null ? m.getAcceptableVariancePercent() : new BigDecimal("5.00"));
        dto.put("averageCost", avgCost);
        dto.put("stockValuation", stock.multiply(avgCost));
        dto.put("stockStatus", stockStatus);
        dto.put("defaultVendorId", m.getDefaultVendor() != null ? m.getDefaultVendor().getId() : null);
        dto.put("defaultVendorName", m.getDefaultVendor() != null ? m.getDefaultVendor().getName() : null);
        dto.put("defaultVendorWhatsappVerified", m.getDefaultVendor() != null && Boolean.TRUE.equals(m.getDefaultVendor().getWhatsappVerified()));
        dto.put("defaultLocationId", m.getDefaultLocation() != null ? m.getDefaultLocation().getId() : null);
        dto.put("defaultLocationName", m.getDefaultLocation() != null ? m.getDefaultLocation().getName() : null);
        dto.put("isActive", Boolean.TRUE.equals(m.getIsActive()));
        dto.put("locationStocks", locationStocks);
        return dto;
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String strOrNull(Object v) {
        String s = str(v);
        return s.isEmpty() ? null : s;
    }

    private static BigDecimal decimal(Object v, BigDecimal fallback) {
        if (v == null || String.valueOf(v).isBlank()) return fallback;
        return new BigDecimal(String.valueOf(v).trim());
    }

    private static Long longVal(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        return Long.parseLong(String.valueOf(v).trim());
    }
}
