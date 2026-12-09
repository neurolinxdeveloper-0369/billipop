package com.tech.source.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Service
public class InventoryRecipeProductionService {

    private static final Logger log = LoggerFactory.getLogger(InventoryRecipeProductionService.class);
    private static final BigDecimal DEFAULT_ACCEPTABLE_VARIANCE_PCT = new BigDecimal("5.00");

    public static final Set<String> VALID_WASTE_REASONS = Set.of(
            "SPILLAGE", "OVER_PREPARATION", "SPOILAGE", "COOKING_LOSS", "MEASUREMENT_ERROR", "OTHER"
    );

    private final InvRecipeRepository recipeRepository;
    private final InvProductionBatchRepository productionRepository;
    private final DishRepository dishRepository;
    private final InvMaterialRepository materialRepository;
    private final InvStorageLocationRepository locationRepository;
    private final InventoryLedgerService ledgerService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private InvStockMovementRepository movementRepository;

    @Autowired(required = false)
    private InvRecipeVersionRepository recipeVersionRepository;

    @Autowired(required = false)
    private InvDishStockRepository dishStockRepository;

    @Autowired(required = false)
    private InvProductionVarianceRepository varianceRepository;

    @Autowired(required = false)
    private InventoryAuditService auditService;

    public InventoryRecipeProductionService(
            InvRecipeRepository recipeRepository,
            InvProductionBatchRepository productionRepository,
            DishRepository dishRepository,
            InvMaterialRepository materialRepository,
            InvStorageLocationRepository locationRepository,
            InventoryLedgerService ledgerService) {
        this.recipeRepository = recipeRepository;
        this.productionRepository = productionRepository;
        this.dishRepository = dishRepository;
        this.materialRepository = materialRepository;
        this.locationRepository = locationRepository;
        this.ledgerService = ledgerService;
    }

    public List<Map<String, Object>> listRecipes(Company company) {
        return recipeRepository.findByCompanyOrderByUpdatedAtDesc(company).stream()
                .map(this::toRecipeDto).toList();
    }

    public List<Map<String, Object>> listDishCatalog(Company company) {
        List<Dish> dishes = dishRepository.findByCompany(company);
        List<InvRecipe> recipes = recipeRepository.findByCompanyOrderByUpdatedAtDesc(company);
        List<InvMaterial> companyMaterials = materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company);
        Map<Long, InvRecipe> recipeByDishId = new HashMap<>();
        for (InvRecipe r : recipes) {
            if (r.getDish() != null && r.getDish().getId() != null) {
                recipeByDishId.putIfAbsent(r.getDish().getId(), r);
            }
        }

        Map<Long, BigDecimal> dishStockMap = new HashMap<>();
        if (dishStockRepository != null) {
            for (InvDishStock ds : dishStockRepository.findByCompany(company)) {
                if (ds.getDish() != null && ds.getDish().getId() != null && ds.getQuantity() != null) {
                    dishStockMap.merge(ds.getDish().getId(), ds.getQuantity(), BigDecimal::add);
                }
            }
        }

        return dishes.stream()
                .sorted(Comparator.comparing(Dish::getName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .map(dish -> toDishCatalogDto(dish, recipeByDishId.get(dish.getId()),
                        dishStockMap.getOrDefault(dish.getId(), BigDecimal.ZERO), companyMaterials))
                .toList();
    }

    @Transactional
    public Map<String, Object> saveRecipe(Company company, Branch branch, Map<String, Object> payload) {
        return saveRecipe(company, branch, payload, "system");
    }

    @Transactional
    public Map<String, Object> saveRecipe(Company company, Branch branch, Map<String, Object> payload, String actor) {
        if (payload.get("dishId") == null) {
            throw new IllegalArgumentException("Dish ID is required.");
        }
        Long dishId = Long.parseLong(String.valueOf(payload.get("dishId")));
        Dish dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new IllegalArgumentException("Dish not found"));
        if (dish.getCompany() == null || !dish.getCompany().getId().equals(company.getId())) {
            throw new SecurityException("Access denied: dish belongs to another company.");
        }

        Optional<InvRecipe> existingOpt = recipeRepository.findByCompanyAndDish(company, dish);
        boolean isUpdate = existingOpt.isPresent();
        InvRecipe recipe = existingOpt.orElseGet(InvRecipe::new);
        recipe.setCompany(company);
        recipe.setBranch(branch);
        recipe.setDish(dish);
        if (!isUpdate) {
            recipe.setCreatedBy(actor);
        }

        BigDecimal yieldQty = payload.get("yieldQuantity") != null && !String.valueOf(payload.get("yieldQuantity")).isBlank()
                ? new BigDecimal(String.valueOf(payload.get("yieldQuantity")))
                : BigDecimal.ONE;
        if (yieldQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Yield quantity must be greater than zero.");
        }
        recipe.setYieldQuantity(yieldQty);

        String yieldUnit = payload.get("yieldUnit") != null && !String.valueOf(payload.get("yieldUnit")).isBlank()
                ? String.valueOf(payload.get("yieldUnit")).trim()
                : (recipe.getYieldUnit() != null ? recipe.getYieldUnit() : "servings");
        recipe.setYieldUnit(yieldUnit);

        String consumptionMode = payload.get("consumptionMode") != null && !String.valueOf(payload.get("consumptionMode")).isBlank()
                ? String.valueOf(payload.get("consumptionMode")).trim().toUpperCase(Locale.ROOT)
                : (recipe.getConsumptionMode() != null ? recipe.getConsumptionMode() : "MADE_TO_ORDER");
        if (!"MADE_TO_ORDER".equals(consumptionMode) && !"BATCH_PRODUCTION".equals(consumptionMode)) {
            throw new IllegalArgumentException("Invalid consumptionMode. Allowed: MADE_TO_ORDER, BATCH_PRODUCTION");
        }
        recipe.setConsumptionMode(consumptionMode);

        recipe.setNotes(payload.get("notes") != null && !String.valueOf(payload.get("notes")).isBlank()
                ? String.valueOf(payload.get("notes")).trim() : null);
        recipe.setIsActive(true);
        recipe.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));

        String requestedRecipeStatus = payload.get("recipeStatus") != null && !String.valueOf(payload.get("recipeStatus")).isBlank()
                ? String.valueOf(payload.get("recipeStatus")).trim().toUpperCase(Locale.ROOT)
                : (isUpdate && recipe.getRecipeStatus() != null ? recipe.getRecipeStatus() : "APPROVED_OPERATIONAL");
        boolean requestedDemo = Boolean.TRUE.equals(payload.get("isDemoEstimate"));

        int nextVersion = isUpdate
                ? (recipe.getCurrentVersion() != null ? recipe.getCurrentVersion() : 1) + 1
                : 1;
        recipe.setCurrentVersion(nextVersion);

        recipe.getItems().clear();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) payload.get("items");
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Recipe must contain at least one ingredient.");
        }

        Set<Long> seenMaterials = new HashSet<>();
        Set<String> seenIngredientNames = new HashSet<>();
        boolean hasUnmappedMaterial = false;
        for (Map<String, Object> row : items) {
            boolean hasMatId = row.get("materialId") != null && !String.valueOf(row.get("materialId")).isBlank();
            InvMaterial mat = null;
            String ingName;
            if (hasMatId) {
                Long matId = Long.parseLong(String.valueOf(row.get("materialId")));
                mat = materialRepository.findByIdAndCompany(matId, company)
                        .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));
                if (!seenMaterials.add(mat.getId())) {
                    throw new IllegalArgumentException("Duplicate raw material in recipe: " + mat.getName());
                }
                ingName = mat.getName();
            } else {
                hasUnmappedMaterial = true;
                ingName = row.get("ingredientName") != null ? String.valueOf(row.get("ingredientName")).trim() : "";
                if (ingName.isBlank()) {
                    throw new IllegalArgumentException("Raw material selection or ingredient name is required for every ingredient.");
                }
            }
            if (!seenIngredientNames.add(ingName.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Duplicate ingredient in recipe: " + ingName);
            }

            BigDecimal qtyPerServing = row.get("quantityPerServing") != null && !String.valueOf(row.get("quantityPerServing")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("quantityPerServing")))
                    : null;
            BigDecimal qty = row.get("quantity") != null && !String.valueOf(row.get("quantity")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("quantity")))
                    : (qtyPerServing != null ? qtyPerServing.multiply(yieldQty).setScale(4, RoundingMode.HALF_UP) : null);

            if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Ingredient quantity must be greater than zero.");
            }
            if (qtyPerServing == null) {
                qtyPerServing = qty.divide(yieldQty, 4, RoundingMode.HALF_UP);
            } else if (qtyPerServing.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Quantity per serving must be greater than zero.");
            }

            BigDecimal prepLoss = row.get("prepLossPercent") != null && !String.valueOf(row.get("prepLossPercent")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("prepLossPercent")))
                    : BigDecimal.ZERO;
            if (prepLoss.compareTo(BigDecimal.ZERO) < 0 || prepLoss.compareTo(new BigDecimal("100")) >= 0) {
                throw new IllegalArgumentException("Preparation loss percentage must be between 0 and 99.99%.");
            }

            BigDecimal acceptableVar = row.get("acceptableVariancePercent") != null && !String.valueOf(row.get("acceptableVariancePercent")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("acceptableVariancePercent")))
                    : null;
            if (acceptableVar != null && (acceptableVar.compareTo(BigDecimal.ZERO) < 0 || acceptableVar.compareTo(new BigDecimal("100")) > 0)) {
                throw new IllegalArgumentException("Acceptable variance percentage must be between 0 and 100%.");
            }

            String unit = row.get("unit") != null && !String.valueOf(row.get("unit")).isBlank()
                    ? String.valueOf(row.get("unit")).trim()
                    : (mat != null ? mat.getConsumptionUnit() : "g");

            if (mat != null) {
                // Validate unit conversion upfront (does NOT mutate stock)
                convertToConsumptionUnit(qty, unit, mat);
            } else {
                String normUnit = normalizeUnit(unit);
                if (normUnit.isBlank()) {
                    throw new IllegalArgumentException("Ingredient measurement unit is required.");
                }
            }

            BigDecimal estPrice = row.get("estimatedUnitPrice") != null && !String.valueOf(row.get("estimatedUnitPrice")).isBlank()
                    ? new BigDecimal(String.valueOf(row.get("estimatedUnitPrice")))
                    : null;
            if (estPrice != null && estPrice.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Estimated ingredient unit price cannot be negative.");
            }
            BigDecimal realCost = mat != null ? resolveEffectiveUnitCost(mat) : BigDecimal.ZERO;
            String priceSource = (mat != null && realCost.compareTo(BigDecimal.ZERO) > 0)
                    ? "ACTUAL_COST"
                    : "ILLUSTRATIVE_DEMO";

            String prepNotes = row.get("preparationNotes") != null && !String.valueOf(row.get("preparationNotes")).isBlank()
                    ? String.valueOf(row.get("preparationNotes")).trim()
                    : null;

            InvRecipeItem item = new InvRecipeItem();
            item.setRecipe(recipe);
            item.setMaterial(mat);
            item.setIngredientName(ingName);
            item.setQuantity(qty);
            item.setQuantityPerServing(qtyPerServing);
            item.setUnit(unit);
            item.setPrepLossPercent(prepLoss);
            item.setPreparationNotes(prepNotes);
            item.setAcceptableVariancePercent(acceptableVar);
            item.setEstimatedUnitPrice(estPrice);
            item.setPriceSource(priceSource);
            item.setMappingStatus(mat != null ? "MAPPED" : "NEEDS_MAPPING");
            item.setMappingNote(mat != null ? null : (row.get("mappingNote") != null ? String.valueOf(row.get("mappingNote")) : "Needs raw material mapping"));
            recipe.getItems().add(item);
        }

        if (hasUnmappedMaterial || "ESTIMATED_NEEDS_CONFIRMATION".equals(requestedRecipeStatus)) {
            if ("APPROVED_OPERATIONAL".equals(requestedRecipeStatus) && hasUnmappedMaterial) {
                throw new IllegalArgumentException("All ingredients must be linked to raw materials before recipe approval.");
            }
            recipe.setRecipeStatus(Set.of("ESTIMATED_NEEDS_CONFIRMATION", "REVIEWED_PENDING_APPROVAL").contains(requestedRecipeStatus)
                    ? requestedRecipeStatus : "REVIEWED_PENDING_APPROVAL");
            recipe.setIsDemoEstimate(false);
        } else if ("REVIEWED_PENDING_APPROVAL".equals(requestedRecipeStatus)) {
            recipe.setRecipeStatus("REVIEWED_PENDING_APPROVAL");
            recipe.setReviewedBy(actor);
            recipe.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
            recipe.setIsDemoEstimate(false);
        } else {
            recipe.setRecipeStatus("APPROVED_OPERATIONAL");
            recipe.setIsDemoEstimate(false);
        }

        InvRecipe saved = recipeRepository.save(recipe);
        Map<String, Object> dto = toRecipeDto(saved);

        if (recipeVersionRepository != null) {
            InvRecipeVersion version = new InvRecipeVersion();
            version.setCompany(company);
            version.setRecipe(saved);
            version.setDish(dish);
            version.setVersionNumber(nextVersion);
            version.setYieldQuantity(saved.getYieldQuantity());
            version.setYieldUnit(saved.getYieldUnit());
            version.setConsumptionMode(saved.getConsumptionMode());
            version.setTotalCost((BigDecimal) dto.get("totalRecipeCost"));
            String changeSummary = payload.get("changeSummary") != null && !String.valueOf(payload.get("changeSummary")).isBlank()
                    ? String.valueOf(payload.get("changeSummary")).trim()
                    : (isUpdate ? "Recipe updated (v" + nextVersion + ")" : "Initial recipe created");
            version.setChangeSummary(changeSummary);
            version.setEditedBy(actor);
            try {
                version.setSnapshotJson(objectMapper.writeValueAsString(dto));
            } catch (Exception ignored) {}
            recipeVersionRepository.save(version);
        }

        if (auditService != null) {
            auditService.record(company, branch, "RECIPES", isUpdate ? "RECIPE_UPDATED" : "RECIPE_CREATED",
                    "RECIPE", saved.getId(), actor, null,
                    "Saved recipe v" + nextVersion + " for dish " + dish.getName(), null, dto);
        }

        return dto;
    }

    public List<Map<String, Object>> listRecipeVersions(Company company, Long recipeId) {
        InvRecipe recipe = recipeRepository.findByIdAndCompany(recipeId, company)
                .orElseThrow(() -> new IllegalArgumentException("Recipe not found"));
        if (recipeVersionRepository == null) {
            return List.of();
        }
        return recipeVersionRepository.findByCompanyAndRecipeOrderByVersionNumberDesc(company, recipe).stream()
                .map(v -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", v.getId());
                    m.put("versionNumber", v.getVersionNumber());
                    m.put("yieldQuantity", v.getYieldQuantity());
                    m.put("yieldUnit", v.getYieldUnit());
                    m.put("consumptionMode", v.getConsumptionMode());
                    m.put("totalCost", v.getTotalCost());
                    m.put("changeSummary", v.getChangeSummary());
                    m.put("editedBy", v.getEditedBy());
                    m.put("snapshotJson", v.getSnapshotJson());
                    m.put("createdAt", v.getCreatedAt());
                    return m;
                }).toList();
    }

    public Map<String, Object> scaleRecipe(Company company, Long recipeId, BigDecimal targetQuantity) {
        if (targetQuantity == null || targetQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Target production quantity must be greater than zero.");
        }
        InvRecipe recipe = recipeRepository.findByIdAndCompany(recipeId, company)
                .orElseThrow(() -> new IllegalArgumentException("Recipe not found"));
        BigDecimal yield = recipe.getYieldQuantity() != null && recipe.getYieldQuantity().compareTo(BigDecimal.ZERO) > 0
                ? recipe.getYieldQuantity() : BigDecimal.ONE;
        BigDecimal scale = targetQuantity.divide(yield, 6, RoundingMode.HALF_UP);

        List<Map<String, Object>> scaledItems = new ArrayList<>();
        BigDecimal totalEstimatedCost = BigDecimal.ZERO;
        boolean allSufficient = true;
        List<String> warnings = new ArrayList<>();

        for (InvRecipeItem rItem : recipe.getItems()) {
            InvMaterial mat = rItem.getMaterial();
            BigDecimal baseScaled = rItem.getQuantity().multiply(scale).setScale(4, RoundingMode.HALF_UP);
            BigDecimal effectiveScaled = applyPrepLoss(rItem.getQuantity(), rItem.getPrepLossPercent())
                    .multiply(scale).setScale(4, RoundingMode.HALF_UP);
            BigDecimal requiredConsumption = mat != null
                    ? convertToConsumptionUnit(effectiveScaled, rItem.getUnit(), mat).setScale(4, RoundingMode.HALF_UP)
                    : effectiveScaled;

            BigDecimal available = mat != null && mat.getCurrentStock() != null ? mat.getCurrentStock() : BigDecimal.ZERO;
            BigDecimal shortage = mat != null ? requiredConsumption.subtract(available).max(BigDecimal.ZERO) : requiredConsumption;
            boolean sufficient = mat != null && shortage.compareTo(BigDecimal.ZERO) == 0;
            if (mat == null) {
                allSufficient = false;
                String ingLabel = rItem.getIngredientName() != null ? rItem.getIngredientName() : "Unmapped ingredient";
                warnings.add("Missing raw material mapping for " + ingLabel + " (" + effectiveScaled + " " + rItem.getUnit() + ")");
            } else if (!sufficient) {
                allSufficient = false;
                warnings.add("Insufficient " + mat.getName() + ": required " + requiredConsumption + " "
                        + mat.getConsumptionUnit() + ", available " + available + " " + mat.getConsumptionUnit());
            }

            BigDecimal realCost = mat != null ? resolveEffectiveUnitCost(mat) : BigDecimal.ZERO;
            BigDecimal unitCost = realCost.compareTo(BigDecimal.ZERO) > 0
                    ? realCost
                    : (rItem.getEstimatedUnitPrice() != null ? rItem.getEstimatedUnitPrice() : BigDecimal.ZERO);
            BigDecimal estLineCost = requiredConsumption.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            totalEstimatedCost = totalEstimatedCost.add(estLineCost);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("materialId", mat != null ? mat.getId() : null);
            row.put("materialName", mat != null ? mat.getName() : rItem.getIngredientName());
            row.put("ingredientName", rItem.getIngredientName() != null ? rItem.getIngredientName() : (mat != null ? mat.getName() : null));
            row.put("missingMaterial", mat == null);
            row.put("priceSource", realCost.compareTo(BigDecimal.ZERO) > 0 ? "ACTUAL_COST" : "ILLUSTRATIVE_DEMO");
            row.put("recipeUnit", rItem.getUnit());
            row.put("baseQuantity", baseScaled);
            row.put("prepLossPercent", rItem.getPrepLossPercent() != null ? rItem.getPrepLossPercent() : BigDecimal.ZERO);
            row.put("effectiveQuantity", effectiveScaled);
            row.put("consumptionUnit", mat != null ? mat.getConsumptionUnit() : rItem.getUnit());
            row.put("requiredConsumptionQty", requiredConsumption);
            row.put("availableStock", available);
            row.put("shortageQty", shortage);
            row.put("sufficient", sufficient);
            row.put("defaultLocationId", mat != null && mat.getDefaultLocation() != null ? mat.getDefaultLocation().getId() : null);
            row.put("defaultLocationName", mat != null && mat.getDefaultLocation() != null ? mat.getDefaultLocation().getName() : "Unassigned");
            row.put("estimatedCost", estLineCost);
            scaledItems.add(row);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("recipeId", recipe.getId());
        result.put("dishId", recipe.getDish().getId());
        result.put("dishName", recipe.getDish().getName());
        result.put("approvalStatus", recipe.getRecipeStatus() != null ? recipe.getRecipeStatus() : "APPROVED_OPERATIONAL");
        result.put("isDemoEstimate", Boolean.TRUE.equals(recipe.getIsDemoEstimate()));
        result.put("baseYieldQuantity", yield);
        result.put("yieldUnit", recipe.getYieldUnit() != null ? recipe.getYieldUnit() : "servings");
        result.put("targetQuantity", targetQuantity);
        result.put("scaleFactor", scale.setScale(4, RoundingMode.HALF_UP));
        result.put("estimatedTotalCost", totalEstimatedCost);
        result.put("costPerUnit", totalEstimatedCost.divide(targetQuantity, 2, RoundingMode.HALF_UP));
        result.put("allIngredientsSufficient", allSufficient);
        result.put("warnings", warnings);
        result.put("items", scaledItems);
        return result;
    }

    /**
     * Read-only production scaling calculator for any existing dish (even before saving a recipe in DB).
     * Never deducts stock or creates production transactions.
     */
    public Map<String, Object> scaleDishEstimate(Company company, Long dishId, BigDecimal targetQuantity) {
        if (targetQuantity == null || targetQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Target production quantity must be greater than zero.");
        }
        Dish dish = dishRepository.findById(dishId)
                .orElseThrow(() -> new IllegalArgumentException("Dish not found"));
        if (dish.getCompany() == null || !dish.getCompany().getId().equals(company.getId())) {
            throw new SecurityException("Access denied: dish belongs to another company.");
        }
        Optional<InvRecipe> existing = recipeRepository.findByCompanyAndDish(company, dish);
        if (existing.isPresent() && Boolean.TRUE.equals(existing.get().getIsActive()) && !existing.get().getItems().isEmpty()) {
            return scaleRecipe(company, existing.get().getId(), targetQuantity);
        }
        throw new IllegalArgumentException("No recipe configured for " + dish.getName() + ". Map ingredients first.");
    }

    @Transactional
    public Map<String, Object> confirmRecipe(Company company, Branch branch, Long recipeId, String actor) {
        InvRecipe recipe = recipeRepository.findByIdAndCompany(recipeId, company)
                .orElseThrow(() -> new IllegalArgumentException("Recipe not found"));
        if ("APPROVED_OPERATIONAL".equals(recipe.getRecipeStatus()) && !Boolean.TRUE.equals(recipe.getIsDemoEstimate())) {
            throw new IllegalStateException("Recipe is already an approved operational recipe.");
        }
        List<String> unmapped = new ArrayList<>();
        if (recipe.getItems() != null) {
            for (InvRecipeItem item : recipe.getItems()) {
                if (item.getMaterial() == null) {
                    unmapped.add(item.getIngredientName() != null ? item.getIngredientName() : "Unknown ingredient");
                }
            }
        }
        if (!unmapped.isEmpty()) {
            throw new IllegalStateException("Cannot confirm recipe: map raw materials for missing ingredients first: " + String.join(", ", unmapped));
        }
        recipe.setRecipeStatus("REVIEWED_PENDING_APPROVAL");
        recipe.setReviewedBy(actor);
        recipe.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        recipe.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        InvRecipe saved = recipeRepository.save(recipe);
        Map<String, Object> dto = toRecipeDto(saved);
        if (auditService != null) {
            auditService.record(company, branch, "RECIPES", "RECIPE_CONFIRMED",
                    "RECIPE", saved.getId(), actor, null,
                    "Confirmed review of recipe for " + saved.getDish().getName(), null, dto);
        }
        return dto;
    }

    @Transactional
    public Map<String, Object> approveRecipe(Company company, Branch branch, Long recipeId, String actor, boolean isAuthorizedApprover) {
        if (!isAuthorizedApprover) {
            throw new SecurityException("Only authorized Manager, Owner, or Admin can approve operational recipes.");
        }
        InvRecipe recipe = recipeRepository.findByIdAndCompany(recipeId, company)
                .orElseThrow(() -> new IllegalArgumentException("Recipe not found"));
        if (recipe.getItems() == null || recipe.getItems().isEmpty()) {
            throw new IllegalStateException("Cannot approve empty recipe.");
        }
        List<String> unmapped = new ArrayList<>();
        for (InvRecipeItem item : recipe.getItems()) {
            if (item.getMaterial() == null) {
                unmapped.add(item.getIngredientName() != null ? item.getIngredientName() : "Unknown ingredient");
            }
        }
        if (!unmapped.isEmpty()) {
            throw new IllegalStateException("Cannot approve recipe: map raw materials for missing ingredients first: " + String.join(", ", unmapped));
        }
        recipe.setRecipeStatus("APPROVED_OPERATIONAL");
        recipe.setIsDemoEstimate(false);
        if (recipe.getReviewedBy() == null) {
            recipe.setReviewedBy(actor);
            recipe.setReviewedAt(LocalDateTime.now(ZoneOffset.UTC));
        }
        recipe.setApprovedBy(actor);
        recipe.setApprovedAt(LocalDateTime.now(ZoneOffset.UTC));
        recipe.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        int nextVer = (recipe.getCurrentVersion() != null ? recipe.getCurrentVersion() : 1) + 1;
        recipe.setCurrentVersion(nextVer);
        InvRecipe saved = recipeRepository.save(recipe);
        Map<String, Object> dto = toRecipeDto(saved);

        if (recipeVersionRepository != null) {
            InvRecipeVersion v = new InvRecipeVersion();
            v.setCompany(company);
            v.setRecipe(saved);
            v.setDish(saved.getDish());
            v.setVersionNumber(nextVer);
            v.setYieldQuantity(saved.getYieldQuantity());
            v.setYieldUnit(saved.getYieldUnit());
            v.setConsumptionMode(saved.getConsumptionMode());
            v.setTotalCost((BigDecimal) dto.get("totalRecipeCost"));
            v.setChangeSummary("Approved operational recipe (v" + nextVer + ")");
            v.setEditedBy(actor);
            try { v.setSnapshotJson(objectMapper.writeValueAsString(dto)); } catch (Exception ignored) {}
            recipeVersionRepository.save(v);
        }
        if (auditService != null) {
            auditService.record(company, branch, "RECIPES", "RECIPE_APPROVED",
                    "RECIPE", saved.getId(), actor, null,
                    "Approved operational recipe for " + saved.getDish().getName(), null, dto);
        }
        return dto;
    }

    @Transactional
    public Map<String, Object> clearDemoEstimatesForCompany(Company company, Branch branch, String actor) {
        List<InvRecipe> all = recipeRepository.findByCompanyOrderByUpdatedAtDesc(company);
        List<InvRecipe> removable = all.stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsDemoEstimate())
                        && !"APPROVED_OPERATIONAL".equalsIgnoreCase(r.getRecipeStatus()))
                .toList();
        if (!removable.isEmpty()) {
            recipeRepository.deleteAll(removable);
        }
        if (auditService != null && !removable.isEmpty()) {
            auditService.record(company, branch, "RECIPES", "DEMO_ESTIMATES_CLEARED",
                    "RECIPE_DEMO", null, actor, null,
                    "Cleared " + removable.size() + " unapproved demo recipe estimates", null,
                    Map.of("deletedCount", removable.size()));
        }
        return Map.of("deletedCount", removable.size());
    }

    @Transactional
    public void deactivateRecipe(Company company, Long recipeId) {
        InvRecipe recipe = recipeRepository.findByIdAndCompany(recipeId, company)
                .orElseThrow(() -> new IllegalArgumentException("Recipe not found"));
        recipe.setIsActive(false);
        recipe.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        recipeRepository.save(recipe);
    }

    public List<Map<String, Object>> listProductionBatches(Company company) {
        return productionRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                .map(this::toProductionDto).toList();
    }

    public List<Map<String, Object>> listDishStocks(Company company) {
        if (dishStockRepository == null) {
            return List.of();
        }
        return dishStockRepository.findByCompany(company).stream().map(ds -> {
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", ds.getId());
            dto.put("dishId", ds.getDish().getId());
            dto.put("dishName", ds.getDish().getName());
            dto.put("branchId", ds.getBranch() != null ? ds.getBranch().getId() : null);
            dto.put("branchName", ds.getBranch() != null ? ds.getBranch().getName() : "All Branches");
            dto.put("quantity", ds.getQuantity());
            dto.put("unit", ds.getUnit());
            dto.put("updatedAt", ds.getUpdatedAt());
            return dto;
        }).toList();
    }

    @Transactional
    public Map<String, Object> createProductionBatch(Company company, Branch branch, Map<String, Object> payload, String actor) {
        String clientKey = payload.get("idempotencyKey") != null && !String.valueOf(payload.get("idempotencyKey")).isBlank()
                ? String.valueOf(payload.get("idempotencyKey")).trim()
                : null;
        if (clientKey != null) {
            Optional<InvProductionBatch> existing = productionRepository.findByCompanyAndIdempotencyKey(company, clientKey);
            if (existing.isPresent()) {
                Map<String, Object> dto = toProductionDto(existing.get());
                dto.put("idempotentReplay", true);
                return dto;
            }
        }

        Long recipeId = Long.parseLong(String.valueOf(payload.get("recipeId")));
        InvRecipe recipe = recipeRepository.findByIdAndCompany(recipeId, company)
                .orElseThrow(() -> new IllegalArgumentException("Recipe not found"));
        ensureOperationalRecipe(recipe);

        BigDecimal plannedQty = payload.get("plannedQty") != null && !String.valueOf(payload.get("plannedQty")).isBlank()
                ? new BigDecimal(String.valueOf(payload.get("plannedQty")))
                : new BigDecimal(String.valueOf(payload.get("producedQty")));
        BigDecimal producedQty = payload.get("producedQty") != null && !String.valueOf(payload.get("producedQty")).isBlank()
                ? new BigDecimal(String.valueOf(payload.get("producedQty")))
                : plannedQty;
        if (plannedQty.compareTo(BigDecimal.ZERO) <= 0 || producedQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Production quantity must be greater than zero.");
        }

        String requestedStatus = payload.get("status") != null && !String.valueOf(payload.get("status")).isBlank()
                ? String.valueOf(payload.get("status")).trim().toUpperCase(Locale.ROOT)
                : "COMPLETED";
        if (!Set.of("DRAFT", "PLANNED", "IN_PROGRESS", "COMPLETED").contains(requestedStatus)) {
            throw new IllegalArgumentException("Invalid production status: " + requestedStatus);
        }

        Long locationId = payload.get("locationId") != null && !String.valueOf(payload.get("locationId")).isBlank()
                ? Long.parseLong(String.valueOf(payload.get("locationId")))
                : null;
        InvStorageLocation explicitLocation = locationId != null
                ? locationRepository.findByIdAndCompany(locationId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Storage location not found"))
                : null;

        InvProductionBatch batch = new InvProductionBatch();
        batch.setCompany(company);
        batch.setBranch(branch);
        batch.setBatchNumber("PRD-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 900 + 100));
        batch.setRecipe(recipe);
        batch.setDish(recipe.getDish());
        batch.setPlannedQty(plannedQty);
        batch.setProducedQty("COMPLETED".equals(requestedStatus) ? producedQty : BigDecimal.ZERO);
        batch.setYieldUnit(recipe.getYieldUnit() != null ? recipe.getYieldUnit() : "servings");
        batch.setIdempotencyKey(clientKey);
        batch.setStatus("COMPLETED".equals(requestedStatus) ? "PLANNED" : requestedStatus);
        batch.setNotes(payload.get("notes") != null ? String.valueOf(payload.get("notes")).trim() : null);
        batch.setCreatedBy(actor);
        if ("IN_PROGRESS".equals(requestedStatus)) {
            batch.setStartedAt(LocalDateTime.now(ZoneOffset.UTC));
        }

        BigDecimal yield = recipe.getYieldQuantity() != null && recipe.getYieldQuantity().compareTo(BigDecimal.ZERO) > 0
                ? recipe.getYieldQuantity() : BigDecimal.ONE;
        BigDecimal scale = plannedQty.divide(yield, 6, RoundingMode.HALF_UP);

        BigDecimal expectedCostTotal = BigDecimal.ZERO;
        for (InvRecipeItem rItem : recipe.getItems()) {
            InvMaterial mat = rItem.getMaterial();
            InvStorageLocation loc = explicitLocation != null ? explicitLocation : mat.getDefaultLocation();
            if (loc == null) {
                throw new IllegalStateException("No storage location specified or configured for material: " + mat.getName());
            }
            BigDecimal effectiveRecipeQty = applyPrepLoss(rItem.getQuantity(), rItem.getPrepLossPercent()).multiply(scale);
            BigDecimal expectedQty = convertToConsumptionUnit(effectiveRecipeQty, rItem.getUnit(), mat)
                    .setScale(4, RoundingMode.HALF_UP);
            BigDecimal unitCost = resolveEffectiveUnitCost(mat);
            BigDecimal lineCost = expectedQty.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);

            InvProductionBatchItem pItem = new InvProductionBatchItem();
            pItem.setProductionBatch(batch);
            pItem.setMaterial(mat);
            pItem.setLocation(loc);
            pItem.setExpectedQty(expectedQty);
            pItem.setActualQty(expectedQty);
            pItem.setQuantityDeducted(BigDecimal.ZERO);
            pItem.setUnitCost(unitCost);
            pItem.setLineCost(lineCost);
            batch.getItems().add(pItem);
            expectedCostTotal = expectedCostTotal.add(lineCost);
        }
        batch.setExpectedTotalCost(expectedCostTotal);
        batch.setTotalMaterialCost(expectedCostTotal);
        batch = productionRepository.save(batch);

        if ("COMPLETED".equals(requestedStatus)) {
            Map<String, Object> confirmPayload = new LinkedHashMap<>(payload);
            confirmPayload.put("actualProducedQty", producedQty);
            return confirmProductionBatchEntity(company, branch, batch, confirmPayload, actor);
        }

        if (auditService != null) {
            auditService.record(company, branch, "PRODUCTION", "BATCH_" + requestedStatus,
                    "PRODUCTION_BATCH", batch.getId(), actor, null,
                    "Created production batch " + batch.getBatchNumber() + " (" + requestedStatus + ")", null, toProductionDto(batch));
        }

        return toProductionDto(batch);
    }

    @Transactional
    public Map<String, Object> startProductionBatch(Company company, Branch branch, Long batchId, String actor) {
        InvProductionBatch batch = productionRepository.findByIdAndCompany(batchId, company)
                .orElseThrow(() -> new IllegalArgumentException("Production batch not found"));
        ensureOperationalRecipe(batch.getRecipe());
        if ("CANCELLED".equals(batch.getStatus()) || "COMPLETED".equals(batch.getStatus())) {
            throw new IllegalStateException("Cannot start batch in status: " + batch.getStatus());
        }
        batch.setStatus("IN_PROGRESS");
        if (batch.getStartedAt() == null) {
            batch.setStartedAt(LocalDateTime.now(ZoneOffset.UTC));
        }
        batch = productionRepository.save(batch);
        Map<String, Object> dto = toProductionDto(batch);

        // Attach stock warnings without deducting yet
        List<String> warnings = new ArrayList<>();
        for (InvProductionBatchItem item : batch.getItems()) {
            BigDecimal available = item.getMaterial().getCurrentStock() != null ? item.getMaterial().getCurrentStock() : BigDecimal.ZERO;
            if (available.compareTo(item.getExpectedQty()) < 0) {
                warnings.add("Low stock for " + item.getMaterial().getName() + ": required " + item.getExpectedQty()
                        + ", available " + available);
            }
        }
        dto.put("warnings", warnings);
        return dto;
    }

    @Transactional
    public Map<String, Object> confirmProductionBatch(Company company, Branch branch, Long batchId, Map<String, Object> payload, String actor) {
        InvProductionBatch batch = productionRepository.findByIdAndCompany(batchId, company)
                .orElseThrow(() -> new IllegalArgumentException("Production batch not found"));
        return confirmProductionBatchEntity(company, branch, batch, payload, actor);
    }

    private Map<String, Object> confirmProductionBatchEntity(
            Company company, Branch branch, InvProductionBatch batch, Map<String, Object> payload, String actor) {

        if ("COMPLETED".equals(batch.getStatus())) {
            Map<String, Object> dto = toProductionDto(batch);
            dto.put("idempotentReplay", true);
            return dto;
        }
        if ("CANCELLED".equals(batch.getStatus())) {
            throw new IllegalStateException("Cannot confirm a cancelled production batch.");
        }
        ensureOperationalRecipe(batch.getRecipe());

        BigDecimal actualProducedQty = payload != null && payload.get("actualProducedQty") != null && !String.valueOf(payload.get("actualProducedQty")).isBlank()
                ? new BigDecimal(String.valueOf(payload.get("actualProducedQty")))
                : (payload != null && payload.get("producedQty") != null && !String.valueOf(payload.get("producedQty")).isBlank()
                    ? new BigDecimal(String.valueOf(payload.get("producedQty")))
                    : batch.getPlannedQty());
        if (actualProducedQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Produced quantity must be greater than zero.");
        }

        Map<Long, Map<String, Object>> actualOverrideByMaterial = extractActualOverrides(payload);
        Long explicitLocId = payload != null && payload.get("locationId") != null && !String.valueOf(payload.get("locationId")).isBlank()
                ? Long.parseLong(String.valueOf(payload.get("locationId")))
                : null;
        InvStorageLocation explicitLocation = explicitLocId != null
                ? locationRepository.findByIdAndCompany(explicitLocId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Storage location not found"))
                : null;

        // If batch was created before items were populated (e.g. legacy mock), ensure items exist
        if (batch.getItems().isEmpty() && batch.getRecipe() != null) {
            InvRecipe recipe = batch.getRecipe();
            BigDecimal yield = recipe.getYieldQuantity() != null && recipe.getYieldQuantity().compareTo(BigDecimal.ZERO) > 0
                    ? recipe.getYieldQuantity() : BigDecimal.ONE;
            BigDecimal scale = batch.getPlannedQty().divide(yield, 6, RoundingMode.HALF_UP);
            for (InvRecipeItem rItem : recipe.getItems()) {
                InvMaterial mat = rItem.getMaterial();
                InvStorageLocation loc = explicitLocation != null ? explicitLocation : mat.getDefaultLocation();
                if (loc == null) {
                    throw new IllegalStateException("No storage location specified or configured for material: " + mat.getName());
                }
                BigDecimal expectedQty = convertToConsumptionUnit(
                        applyPrepLoss(rItem.getQuantity(), rItem.getPrepLossPercent()).multiply(scale),
                        rItem.getUnit(), mat).setScale(4, RoundingMode.HALF_UP);
                InvProductionBatchItem pItem = new InvProductionBatchItem();
                pItem.setProductionBatch(batch);
                pItem.setMaterial(mat);
                pItem.setLocation(loc);
                pItem.setExpectedQty(expectedQty);
                pItem.setActualQty(expectedQty);
                pItem.setQuantityDeducted(BigDecimal.ZERO);
                pItem.setUnitCost(resolveEffectiveUnitCost(mat));
                pItem.setLineCost(BigDecimal.ZERO);
                batch.getItems().add(pItem);
            }
        }

        Map<Long, BigDecimal> limitByMatId = new HashMap<>();
        if (batch.getRecipe() != null) {
            for (InvRecipeItem ri : batch.getRecipe().getItems()) {
                if (ri.getAcceptableVariancePercent() != null) {
                    limitByMatId.put(ri.getMaterial().getId(), ri.getAcceptableVariancePercent());
                }
            }
        }

        BigDecimal totalActualCost = BigDecimal.ZERO;
        BigDecimal totalExpectedCost = BigDecimal.ZERO;
        BigDecimal totalVarianceCost = BigDecimal.ZERO;

        for (InvProductionBatchItem pItem : batch.getItems()) {
            InvMaterial mat = pItem.getMaterial();
            InvStorageLocation loc = explicitLocation != null ? explicitLocation : pItem.getLocation();
            pItem.setLocation(loc);

            BigDecimal expectedQty = pItem.getExpectedQty() != null && pItem.getExpectedQty().compareTo(BigDecimal.ZERO) > 0
                    ? pItem.getExpectedQty() : pItem.getActualQty();
            BigDecimal actualQty = expectedQty;
            String wasteReason = null;
            String itemNotes = null;

            Map<String, Object> ov = actualOverrideByMaterial.get(mat.getId());
            if (ov != null) {
                if (ov.get("actualQty") != null && !String.valueOf(ov.get("actualQty")).isBlank()) {
                    actualQty = new BigDecimal(String.valueOf(ov.get("actualQty"))).setScale(4, RoundingMode.HALF_UP);
                }
                if (ov.get("wasteReason") != null && !String.valueOf(ov.get("wasteReason")).isBlank()) {
                    wasteReason = normalizeWasteReason(String.valueOf(ov.get("wasteReason")));
                }
                if (ov.get("notes") != null && !String.valueOf(ov.get("notes")).isBlank()) {
                    itemNotes = String.valueOf(ov.get("notes")).trim();
                }
            }
            if (actualQty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Actual ingredient consumption must be greater than zero for " + mat.getName());
            }

            String idemKey = batch.getIdempotencyKey() != null
                    ? "PRD-" + batch.getIdempotencyKey() + "-" + mat.getId()
                    : "PRD-" + batch.getId() + "-" + mat.getId();

            List<InventoryLedgerService.ConsumedBatchSlice> slices = ledgerService.deductStockFefo(
                    company, branch != null ? branch : batch.getBranch(), mat, loc, actualQty, "PRODUCTION_DEDUCTION",
                    "PRODUCTION", batch.getId(), idemKey,
                    "Production batch " + batch.getBatchNumber() + " for " + batch.getDish().getName(), actor);

            BigDecimal lineCost = slices.stream()
                    .map(s -> s.quantity().multiply(s.unitCost()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal unitCost = lineCost.divide(actualQty, 4, RoundingMode.HALF_UP);

            BigDecimal expectedCost = expectedQty.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            BigDecimal varianceQty = actualQty.subtract(expectedQty).setScale(4, RoundingMode.HALF_UP);
            BigDecimal variancePct = expectedQty.compareTo(BigDecimal.ZERO) > 0
                    ? varianceQty.multiply(new BigDecimal("100")).divide(expectedQty, 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            BigDecimal varianceCost = varianceQty.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);

            pItem.setExpectedQty(expectedQty);
            pItem.setActualQty(actualQty);
            pItem.setQuantityDeducted(actualQty);
            pItem.setUnitCost(unitCost);
            pItem.setLineCost(lineCost);
            pItem.setVarianceQty(varianceQty);
            pItem.setVariancePercent(variancePct);
            pItem.setVarianceCost(varianceCost);
            pItem.setWasteReason(wasteReason);

            totalActualCost = totalActualCost.add(lineCost);
            totalExpectedCost = totalExpectedCost.add(expectedCost);
            totalVarianceCost = totalVarianceCost.add(varianceCost);

            recordProductionVarianceIfAny(company, branch != null ? branch : batch.getBranch(), batch, pItem,
                    limitByMatId.get(mat.getId()), wasteReason, itemNotes, actor);
        }

        batch.setProducedQty(actualProducedQty);
        batch.setExpectedTotalCost(totalExpectedCost);
        batch.setActualTotalCost(totalActualCost);
        batch.setTotalMaterialCost(totalActualCost);
        batch.setTotalVarianceCost(totalVarianceCost);
        batch.setStatus("COMPLETED");
        batch.setConfirmedBy(actor);
        batch.setCompletedAt(LocalDateTime.now(ZoneOffset.UTC));
        if (batch.getStartedAt() == null) {
            batch.setStartedAt(batch.getCompletedAt());
        }
        batch = productionRepository.save(batch);

        // Model A (Batch Production): Add finished dish stock so POS sales deduct dish stock instead of raw ingredients
        if (batch.getRecipe() != null && "BATCH_PRODUCTION".equalsIgnoreCase(batch.getRecipe().getConsumptionMode())) {
            adjustDishStock(company, branch != null ? branch : batch.getBranch(), batch.getDish(),
                    actualProducedQty, batch.getYieldUnit());
        }

        if (auditService != null) {
            auditService.record(company, branch != null ? branch : batch.getBranch(), "PRODUCTION", "BATCH_CONFIRMED",
                    "PRODUCTION_BATCH", batch.getId(), actor, null,
                    "Confirmed production batch " + batch.getBatchNumber() + " (" + actualProducedQty + " " + batch.getYieldUnit() + ")",
                    null, toProductionDto(batch));
        }

        return toProductionDto(batch);
    }

    @Transactional
    public Map<String, Object> recordActualUsage(Company company, Branch branch, Long batchId, Map<String, Object> payload, String actor) {
        InvProductionBatch batch = productionRepository.findByIdAndCompany(batchId, company)
                .orElseThrow(() -> new IllegalArgumentException("Production batch not found"));
        ensureOperationalRecipe(batch.getRecipe());
        if ("CANCELLED".equals(batch.getStatus())) {
            throw new IllegalStateException("Cannot update actual usage on a cancelled production batch.");
        }
        if (!"COMPLETED".equals(batch.getStatus())) {
            return confirmProductionBatch(company, branch, batchId, payload, actor);
        }

        Map<Long, Map<String, Object>> actualOverrideByMaterial = extractActualOverrides(payload);
        Map<Long, BigDecimal> limitByMatId = new HashMap<>();
        if (batch.getRecipe() != null) {
            for (InvRecipeItem ri : batch.getRecipe().getItems()) {
                if (ri.getAcceptableVariancePercent() != null) {
                    limitByMatId.put(ri.getMaterial().getId(), ri.getAcceptableVariancePercent());
                }
            }
        }

        BigDecimal totalActualCost = BigDecimal.ZERO;
        BigDecimal totalVarianceCost = BigDecimal.ZERO;
        for (InvProductionBatchItem pItem : batch.getItems()) {
            InvMaterial mat = pItem.getMaterial();
            Map<String, Object> ov = actualOverrideByMaterial.get(mat.getId());
            if (ov != null) {
                BigDecimal newActual = ov.get("actualQty") != null && !String.valueOf(ov.get("actualQty")).isBlank()
                        ? new BigDecimal(String.valueOf(ov.get("actualQty"))).setScale(4, RoundingMode.HALF_UP)
                        : pItem.getActualQty();
                if (newActual.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("Actual usage must be greater than zero for " + mat.getName());
                }

                BigDecimal prevDeducted = pItem.getQuantityDeducted();
                BigDecimal delta = newActual.subtract(prevDeducted);
                String revSuffix = String.valueOf(System.nanoTime());
                if (delta.compareTo(BigDecimal.ZERO) > 0) {
                    ledgerService.deductStockFefo(
                            company, branch != null ? branch : batch.getBranch(), mat, pItem.getLocation(),
                            delta, "PRODUCTION_VARIANCE_DEDUCTION", "PRODUCTION_ADJUST", batch.getId(),
                            "PRD-ACT-" + batch.getId() + "-" + mat.getId() + "-" + revSuffix,
                            "Actual usage excess for batch " + batch.getBatchNumber(), actor);
                } else if (delta.compareTo(BigDecimal.ZERO) < 0) {
                    ledgerService.addStock(
                            company, branch != null ? branch : batch.getBranch(), mat, pItem.getLocation(),
                            delta.abs(), pItem.getUnitCost(), "ADJ-" + batch.getBatchNumber(), null,
                            "PRODUCTION_VARIANCE_RESTORE", "PRODUCTION_ADJUST", batch.getId(),
                            "PRD-ACT-REV-" + batch.getId() + "-" + mat.getId() + "-" + revSuffix,
                            "Actual usage reduction for batch " + batch.getBatchNumber(), actor);
                }

                String wasteReason = ov.get("wasteReason") != null && !String.valueOf(ov.get("wasteReason")).isBlank()
                        ? normalizeWasteReason(String.valueOf(ov.get("wasteReason")))
                        : pItem.getWasteReason();
                String itemNotes = ov.get("notes") != null ? String.valueOf(ov.get("notes")).trim() : null;

                BigDecimal expectedQty = pItem.getExpectedQty();
                BigDecimal unitCost = pItem.getUnitCost();
                BigDecimal lineCost = newActual.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
                BigDecimal varianceQty = newActual.subtract(expectedQty).setScale(4, RoundingMode.HALF_UP);
                BigDecimal variancePct = expectedQty.compareTo(BigDecimal.ZERO) > 0
                        ? varianceQty.multiply(new BigDecimal("100")).divide(expectedQty, 2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
                BigDecimal varianceCost = varianceQty.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);

                pItem.setActualQty(newActual);
                pItem.setQuantityDeducted(newActual);
                pItem.setLineCost(lineCost);
                pItem.setVarianceQty(varianceQty);
                pItem.setVariancePercent(variancePct);
                pItem.setVarianceCost(varianceCost);
                pItem.setWasteReason(wasteReason);

                recordProductionVarianceIfAny(company, branch != null ? branch : batch.getBranch(), batch, pItem,
                        limitByMatId.get(mat.getId()), wasteReason, itemNotes, actor);
            }
            totalActualCost = totalActualCost.add(pItem.getLineCost());
            totalVarianceCost = totalVarianceCost.add(pItem.getVarianceCost() != null ? pItem.getVarianceCost() : BigDecimal.ZERO);
        }

        batch.setActualTotalCost(totalActualCost);
        batch.setTotalMaterialCost(totalActualCost);
        batch.setTotalVarianceCost(totalVarianceCost);
        return toProductionDto(productionRepository.save(batch));
    }

    private void recordProductionVarianceIfAny(
            Company company,
            Branch branch,
            InvProductionBatch batch,
            InvProductionBatchItem pItem,
            BigDecimal recipeLimitOverride,
            String wasteReason,
            String notes,
            String actor) {
        if (varianceRepository == null || pItem.getVarianceQty() == null || pItem.getVarianceQty().compareTo(BigDecimal.ZERO) == 0) {
            return;
        }
        InvMaterial mat = pItem.getMaterial();
        BigDecimal limitPct = recipeLimitOverride != null
                ? recipeLimitOverride
                : (mat.getAcceptableVariancePercent() != null ? mat.getAcceptableVariancePercent() : DEFAULT_ACCEPTABLE_VARIANCE_PCT);
        BigDecimal absPct = pItem.getVariancePercent().abs();
        boolean withinLimit = absPct.compareTo(limitPct) <= 0;

        InvProductionVariance v = new InvProductionVariance();
        v.setCompany(company);
        v.setBranch(branch);
        v.setProductionBatch(batch);
        v.setMaterial(mat);
        v.setLocation(pItem.getLocation());
        v.setExpectedQty(pItem.getExpectedQty());
        v.setActualQty(pItem.getActualQty());
        v.setVarianceQty(pItem.getVarianceQty());
        v.setVariancePercent(pItem.getVariancePercent());
        v.setVarianceCost(pItem.getVarianceCost());
        v.setAcceptableLimitPercent(limitPct);
        v.setWasteReason(wasteReason);
        v.setNotes(notes);
        v.setSubmittedBy(actor);

        if (withinLimit) {
            // Normal variation within configured threshold is recorded automatically
            v.setClassification("NORMAL_VARIANCE");
            v.setReviewStatus("AUTO_RECORDED");
        } else {
            // Excess usage is NEVER auto-confirmed as waste; requires manager review/classification
            v.setClassification("UNEXPLAINED_VARIANCE");
            v.setReviewStatus("PENDING_REVIEW");
        }
        varianceRepository.save(v);
    }

    /**
     * Connects completed/paid POS orders to the right inventory model:
     * - Model A (BATCH_PRODUCTION): reduces finished dish stock only (no raw ingredient double-deduction)
     * - Model B (MADE_TO_ORDER): deducts recipe ingredients transactionally with idempotency
     */
    @Transactional
    public void deductForSoldOrder(CustomerOrder order, String actor) {
        if (order == null || order.getId() == null || order.getCompany() == null || order.getItems() == null) {
            return;
        }
        String status = order.getStatus();
        if (!"Completed".equalsIgnoreCase(status) && !"Paid".equalsIgnoreCase(status)) {
            return;
        }
        if (Boolean.TRUE.equals(order.getInventoryDeducted())) {
            return;
        }

        Company company = order.getCompany();
        Branch branch = order.getBranch();
        boolean anyProcessed = false;

        for (OrderItem oItem : order.getItems()) {
            if (oItem.getDish() == null || oItem.getQuantity() == null || oItem.getQuantity() <= 0) {
                continue;
            }
            Optional<InvRecipe> recipeOpt = recipeRepository.findByCompanyAndDish(company, oItem.getDish());
            if (recipeOpt.isEmpty() || !Boolean.TRUE.equals(recipeOpt.get().getIsActive()) || !isOperationalApproved(recipeOpt.get())) {
                continue;
            }
            InvRecipe recipe = recipeOpt.get();
            BigDecimal soldServings = BigDecimal.valueOf(oItem.getQuantity());

            if ("BATCH_PRODUCTION".equalsIgnoreCase(recipe.getConsumptionMode())) {
                // Model A: Deduct finished dish stock ONLY; raw materials were already consumed during batch production
                adjustDishStock(company, branch, oItem.getDish(), soldServings.negate(), recipe.getYieldUnit());
                anyProcessed = true;
                continue;
            }

            // Model B: Made-to-order preparation consumes recipe raw materials directly
            BigDecimal yield = recipe.getYieldQuantity() != null && recipe.getYieldQuantity().compareTo(BigDecimal.ZERO) > 0
                    ? recipe.getYieldQuantity() : BigDecimal.ONE;

            for (InvRecipeItem rItem : recipe.getItems()) {
                InvMaterial mat = rItem.getMaterial();
                InvStorageLocation loc = mat.getDefaultLocation();
                if (loc == null) {
                    continue;
                }
                String idemKey = "POS-ORD-" + order.getId() + "-DISH-" + oItem.getDish().getId() + "-MAT-" + mat.getId();
                if (movementRepository != null && movementRepository.findByCompanyAndIdempotencyKey(company, idemKey).isPresent()) {
                    anyProcessed = true;
                    continue;
                }

                BigDecimal qtyPerServing = rItem.getQuantityPerServing() != null
                        ? rItem.getQuantityPerServing()
                        : rItem.getQuantity().divide(yield, 6, RoundingMode.HALF_UP);
                BigDecimal effectiveQty = applyPrepLoss(qtyPerServing, rItem.getPrepLossPercent()).multiply(soldServings);
                BigDecimal requiredQty = convertToConsumptionUnit(effectiveQty, rItem.getUnit(), mat)
                        .setScale(4, RoundingMode.HALF_UP);

                if (requiredQty.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                try {
                    ledgerService.deductStockFefo(
                            company, branch, mat, loc, requiredQty, "POS_SALE_DEDUCTION",
                            "ORDER", order.getId(), idemKey,
                            "POS Order " + order.getOrderNumber() + " (" + oItem.getDish().getName() + " x" + oItem.getQuantity() + ")",
                            actor);
                    anyProcessed = true;
                } catch (Exception ex) {
                    log.warn("Skipped POS recipe deduction for order={} material={}: {}", order.getOrderNumber(), mat.getName(), ex.getMessage());
                }
            }
        }

        if (anyProcessed) {
            order.setInventoryDeducted(true);
        }
    }

    /**
     * Explicit stock reversal for cancelled or refunded POS orders (idempotent).
     */
    @Transactional
    public void restoreForCancelledOrRefundedOrder(CustomerOrder order, String reason, String actor) {
        if (order == null || order.getId() == null || order.getCompany() == null || order.getItems() == null) {
            return;
        }
        if (Boolean.TRUE.equals(order.getInventoryRestored())) {
            return;
        }

        Company company = order.getCompany();
        Branch branch = order.getBranch();
        boolean anyRestored = false;

        for (OrderItem oItem : order.getItems()) {
            if (oItem.getDish() == null || oItem.getQuantity() == null || oItem.getQuantity() <= 0) {
                continue;
            }
            Optional<InvRecipe> recipeOpt = recipeRepository.findByCompanyAndDish(company, oItem.getDish());
            if (recipeOpt.isEmpty()) {
                continue;
            }
            InvRecipe recipe = recipeOpt.get();
            BigDecimal qty = BigDecimal.valueOf(oItem.getQuantity());

            if ("BATCH_PRODUCTION".equalsIgnoreCase(recipe.getConsumptionMode())) {
                if (Boolean.TRUE.equals(order.getInventoryDeducted())) {
                    adjustDishStock(company, branch, oItem.getDish(), qty, recipe.getYieldUnit());
                    anyRestored = true;
                }
                continue;
            }

            BigDecimal yield = recipe.getYieldQuantity() != null && recipe.getYieldQuantity().compareTo(BigDecimal.ZERO) > 0
                    ? recipe.getYieldQuantity() : BigDecimal.ONE;

            for (InvRecipeItem rItem : recipe.getItems()) {
                InvMaterial mat = rItem.getMaterial();
                InvStorageLocation loc = mat.getDefaultLocation();
                if (loc == null) {
                    continue;
                }
                String dedKey = "POS-ORD-" + order.getId() + "-DISH-" + oItem.getDish().getId() + "-MAT-" + mat.getId();
                String revKey = "POS-REV-ORD-" + order.getId() + "-DISH-" + oItem.getDish().getId() + "-MAT-" + mat.getId();

                if (movementRepository != null && movementRepository.findByCompanyAndIdempotencyKey(company, revKey).isPresent()) {
                    anyRestored = true;
                    continue;
                }
                // Only restore if we actually deducted (either tracked on order or present in movement ledger)
                boolean deducted = Boolean.TRUE.equals(order.getInventoryDeducted())
                        || (movementRepository != null && movementRepository.findByCompanyAndIdempotencyKey(company, dedKey).isPresent());
                if (!deducted) {
                    continue;
                }

                BigDecimal qtyPerServing = rItem.getQuantityPerServing() != null
                        ? rItem.getQuantityPerServing()
                        : rItem.getQuantity().divide(yield, 6, RoundingMode.HALF_UP);
                BigDecimal effectiveQty = applyPrepLoss(qtyPerServing, rItem.getPrepLossPercent()).multiply(qty);
                BigDecimal restoreQty = convertToConsumptionUnit(effectiveQty, rItem.getUnit(), mat)
                        .setScale(4, RoundingMode.HALF_UP);
                if (restoreQty.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }

                ledgerService.addStock(
                        company, branch, mat, loc, restoreQty, resolveEffectiveUnitCost(mat),
                        "POS-REV-" + order.getOrderNumber(), null,
                        "POS_ORDER_REVERSAL", "ORDER_REVERSAL", order.getId(), revKey,
                        "Reversed POS order " + order.getOrderNumber() + " (" + (reason != null ? reason : "Cancelled/Refunded") + ")",
                        reason, actor);
                anyRestored = true;
            }
        }

        if (anyRestored || Boolean.TRUE.equals(order.getInventoryDeducted())) {
            order.setInventoryRestored(true);
        }
    }

    @Transactional
    public Map<String, Object> cancelProductionBatch(Company company, Branch branch, Long batchId, String actor) {
        InvProductionBatch batch = productionRepository.findByIdAndCompany(batchId, company)
                .orElseThrow(() -> new IllegalArgumentException("Production batch not found"));
        if ("CANCELLED".equals(batch.getStatus())) {
            throw new IllegalStateException("Production batch is already cancelled.");
        }

        if ("COMPLETED".equals(batch.getStatus())) {
            for (InvProductionBatchItem item : batch.getItems()) {
                BigDecimal restoreQty = item.getQuantityDeducted();
                if (restoreQty == null || restoreQty.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                ledgerService.addStock(
                        company, branch != null ? branch : batch.getBranch(), item.getMaterial(), item.getLocation(),
                        restoreQty, item.getUnitCost(),
                        "RESTORE-" + batch.getBatchNumber(), null,
                        "PRODUCTION_RESTORATION", "PRODUCTION_CANCEL", batch.getId(),
                        "PRD-CANCEL-" + batch.getId() + "-" + item.getMaterial().getId(),
                        "Cancelled production batch " + batch.getBatchNumber(), "Production batch cancelled", actor);
            }
            if (batch.getRecipe() != null && "BATCH_PRODUCTION".equalsIgnoreCase(batch.getRecipe().getConsumptionMode())) {
                BigDecimal produced = batch.getProducedQty() != null ? batch.getProducedQty() : BigDecimal.ZERO;
                if (produced.compareTo(BigDecimal.ZERO) > 0) {
                    adjustDishStock(company, branch != null ? branch : batch.getBranch(), batch.getDish(),
                            produced.negate(), batch.getYieldUnit());
                }
            }
        }

        batch.setStatus("CANCELLED");
        batch.setCancelledAt(LocalDateTime.now(ZoneOffset.UTC));
        InvProductionBatch saved = productionRepository.save(batch);

        if (auditService != null) {
            auditService.record(company, branch != null ? branch : batch.getBranch(), "PRODUCTION", "BATCH_CANCELLED",
                    "PRODUCTION_BATCH", saved.getId(), actor, null,
                    "Cancelled production batch " + saved.getBatchNumber(), null, null);
        }

        return toProductionDto(saved);
    }

    private void adjustDishStock(Company company, Branch branch, Dish dish, BigDecimal delta, String unit) {
        if (dishStockRepository == null || dish == null || delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return;
        }
        Optional<InvDishStock> opt = branch != null
                ? dishStockRepository.findByCompanyAndBranchAndDish(company, branch, dish)
                : dishStockRepository.findByCompanyAndBranchIsNullAndDish(company, dish);

        InvDishStock ds = opt.orElseGet(() -> {
            InvDishStock s = new InvDishStock();
            s.setCompany(company);
            s.setBranch(branch);
            s.setDish(dish);
            s.setQuantity(BigDecimal.ZERO);
            s.setUnit(unit != null && !unit.isBlank() ? unit : "servings");
            return s;
        });

        BigDecimal next = ds.getQuantity().add(delta);
        if (next.compareTo(BigDecimal.ZERO) < 0) {
            next = BigDecimal.ZERO;
        }
        ds.setQuantity(next);
        ds.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        dishStockRepository.save(ds);
    }

    private Map<Long, Map<String, Object>> extractActualOverrides(Map<String, Object> payload) {
        Map<Long, Map<String, Object>> map = new HashMap<>();
        if (payload == null) return map;
        Object raw = payload.get("actualItems");
        if (raw == null) raw = payload.get("items");
        if (raw instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> m && m.get("materialId") != null) {
                    Long matId = Long.parseLong(String.valueOf(m.get("materialId")));
                    Map<String, Object> normalized = new LinkedHashMap<>();
                    m.forEach((k, v) -> normalized.put(String.valueOf(k), v));
                    map.put(matId, normalized);
                }
            }
        }
        return map;
    }

    static String normalizeWasteReason(String raw) {
        if (raw == null || raw.isBlank()) return "OTHER";
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (VALID_WASTE_REASONS.contains(norm)) return norm;
        if (norm.contains("SPILL")) return "SPILLAGE";
        if (norm.contains("OVER")) return "OVER_PREPARATION";
        if (norm.contains("SPOIL") || norm.contains("EXPIRE")) return "SPOILAGE";
        if (norm.contains("COOK")) return "COOKING_LOSS";
        if (norm.contains("MEAS") || norm.contains("WEIGH")) return "MEASUREMENT_ERROR";
        return norm;
    }

    static BigDecimal applyPrepLoss(BigDecimal qty, BigDecimal prepLossPercent) {
        if (qty == null) {
            return BigDecimal.ZERO;
        }
        if (prepLossPercent == null || prepLossPercent.compareTo(BigDecimal.ZERO) <= 0) {
            return qty;
        }
        BigDecimal factor = BigDecimal.ONE.add(prepLossPercent.divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP));
        return qty.multiply(factor);
    }

    static BigDecimal convertToConsumptionUnit(BigDecimal qty, String fromUnit, InvMaterial material) {
        if (qty == null) {
            return BigDecimal.ZERO;
        }
        String targetUnit = material.getConsumptionUnit();
        if (fromUnit == null || fromUnit.isBlank() || targetUnit == null || targetUnit.isBlank()) {
            return qty;
        }
        String fromNorm = normalizeUnit(fromUnit);
        String targetNorm = normalizeUnit(targetUnit);
        if (fromNorm.equals(targetNorm)) {
            return qty;
        }

        // Weight conversions
        if ("kg".equals(fromNorm) && "g".equals(targetNorm)) return qty.multiply(new BigDecimal("1000"));
        if ("g".equals(fromNorm) && "kg".equals(targetNorm)) return qty.divide(new BigDecimal("1000"), 6, RoundingMode.HALF_UP);
        if ("g".equals(fromNorm) && "mg".equals(targetNorm)) return qty.multiply(new BigDecimal("1000"));
        if ("mg".equals(fromNorm) && "g".equals(targetNorm)) return qty.divide(new BigDecimal("1000"), 6, RoundingMode.HALF_UP);

        // Volume conversions
        if ("litre".equals(fromNorm) && "ml".equals(targetNorm)) return qty.multiply(new BigDecimal("1000"));
        if ("ml".equals(fromNorm) && "litre".equals(targetNorm)) return qty.divide(new BigDecimal("1000"), 6, RoundingMode.HALF_UP);

        // Count conversions
        if ("dozen".equals(fromNorm) && "pcs".equals(targetNorm)) return qty.multiply(new BigDecimal("12"));
        if ("pcs".equals(fromNorm) && "dozen".equals(targetNorm)) return qty.divide(new BigDecimal("12"), 6, RoundingMode.HALF_UP);

        // Material-specific purchase -> consumption conversion factor
        String purchaseNorm = normalizeUnit(material.getPurchaseUnit());
        if (fromNorm.equals(purchaseNorm)
                && material.getConversionFactor() != null
                && material.getConversionFactor().compareTo(BigDecimal.ZERO) > 0) {
            return qty.multiply(material.getConversionFactor());
        }

        throw new IllegalArgumentException("Incompatible unit '" + fromUnit + "' for material '" + material.getName()
                + "' (consumption unit: " + targetUnit + ")");
    }

    private static String normalizeUnit(String unit) {
        if (unit == null) return "";
        String u = unit.trim().toLowerCase(Locale.ROOT);
        return switch (u) {
            case "g", "gm", "gms", "gram", "grams" -> "g";
            case "kg", "kgs", "kilogram", "kilograms" -> "kg";
            case "mg", "milligram", "milligrams" -> "mg";
            case "l", "ltr", "ltrs", "litre", "litres", "liter", "liters" -> "litre";
            case "ml", "millilitre", "millilitres", "milliliter", "milliliters" -> "ml";
            case "pc", "pcs", "piece", "pieces", "unit", "units" -> "pcs";
            case "doz", "dozen", "dozens" -> "dozen";
            case "pack", "packs", "pkt", "packet", "packets" -> "pack";
            default -> u;
        };
    }

    private BigDecimal resolveEffectiveUnitCost(InvMaterial mat) {
        if (mat.getAverageCost() != null && mat.getAverageCost().compareTo(BigDecimal.ZERO) > 0) {
            return mat.getAverageCost();
        }
        if (mat.getPurchasePrice() != null && mat.getPurchasePrice().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal factor = mat.getConversionFactor() != null && mat.getConversionFactor().compareTo(BigDecimal.ZERO) > 0
                    ? mat.getConversionFactor()
                    : BigDecimal.ONE;
            return mat.getPurchasePrice().divide(factor, 4, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    static boolean isOperationalApproved(InvRecipe r) {
        if (r == null) return false;
        if (Boolean.TRUE.equals(r.getIsDemoEstimate())) return false;
        String st = r.getRecipeStatus();
        if (st != null && ("ESTIMATED_NEEDS_CONFIRMATION".equalsIgnoreCase(st)
                || "REVIEWED_PENDING_APPROVAL".equalsIgnoreCase(st))) {
            return false;
        }
        return r.getItems() == null || r.getItems().stream().allMatch(it -> it.getMaterial() != null);
    }

    private static void ensureOperationalRecipe(InvRecipe r) {
        if (!isOperationalApproved(r)) {
            String st = r != null && r.getRecipeStatus() != null ? r.getRecipeStatus() : "ESTIMATED_NEEDS_CONFIRMATION";
            throw new IllegalStateException("Only approved operational recipes can trigger production or deduct stock (current status: " + st + ").");
        }
    }

    private BigDecimal safeConvertForEstimate(BigDecimal qty, String fromUnit, InvMaterial material) {
        try {
            return convertToConsumptionUnit(qty, fromUnit, material);
        } catch (IllegalArgumentException ignored) {
            return qty;
        }
    }

    private Map<String, Object> toDishCatalogDto(Dish dish, InvRecipe r, BigDecimal finishedDishStock, List<InvMaterial> companyMaterials) {
        boolean mapped = r != null && Boolean.TRUE.equals(r.getIsActive()) && r.getItems() != null && !r.getItems().isEmpty();
        BigDecimal sellingPrice = dish.getPrice() != null ? dish.getPrice() : BigDecimal.ZERO;

        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("dishId", dish.getId());
        dto.put("dishName", dish.getName());
        dto.put("categoryName", dish.getCategory() != null ? dish.getCategory().getName() : "Uncategorized");
        String resolvedImage = DishImageService.resolveEffectiveDisplayUrl(dish);
        dto.put("imageUrl", resolvedImage);
        dto.put("imageBase64", resolvedImage);
        dto.put("imageSource", dish.getImageSource() != null ? dish.getImageSource() : "NONE");
        dto.put("imageVerificationStatus", dish.getImageVerificationStatus() != null ? dish.getImageVerificationStatus() : (resolvedImage != null ? "VERIFIED" : "MISSING"));
        dto.put("sellingPrice", sellingPrice);
        dto.put("isAvailable", Boolean.TRUE.equals(dish.getIsAvailable()));
        dto.put("mapped", mapped);
        dto.put("recipeStatus", mapped ? "Mapped" : "Not Mapped");
        dto.put("finishedDishStock", finishedDishStock);

        if (mapped) {
            Map<String, Object> recipeDto = toRecipeDto(r);
            dto.put("recipeId", recipeDto.get("id"));
            dto.put("approvalStatus", recipeDto.get("approvalStatus"));
            dto.put("isDemoEstimate", false);
            dto.put("hasMissingMaterial", recipeDto.get("hasMissingMaterial"));
            dto.put("hasMissingPrice", recipeDto.get("hasMissingPrice"));
            dto.put("costingSource", recipeDto.get("costingSource"));
            dto.put("actualCostItemsCount", recipeDto.get("actualCostItemsCount"));
            dto.put("estimatedCostItemsCount", recipeDto.get("estimatedCostItemsCount"));
            dto.put("needsMappingCount", recipeDto.get("needsMappingCount"));
            dto.put("yieldQuantity", recipeDto.get("yieldQuantity"));
            dto.put("yieldUnit", recipeDto.get("yieldUnit"));
            dto.put("consumptionMode", recipeDto.get("consumptionMode"));
            dto.put("currentVersion", recipeDto.get("currentVersion"));
            dto.put("linkedIngredientsCount", r.getItems().size());
            dto.put("totalRecipeCost", recipeDto.get("totalRecipeCost"));
            dto.put("costPerServing", recipeDto.get("costPerServing"));
            dto.put("grossProfit", recipeDto.get("grossMargin"));
            dto.put("grossMargin", recipeDto.get("grossMargin"));
            dto.put("grossMarginPercent", recipeDto.get("grossMarginPercent"));
            dto.put("foodCostPercent", recipeDto.get("foodCostPercent"));
            dto.put("reviewedBy", recipeDto.get("reviewedBy"));
            dto.put("approvedBy", recipeDto.get("approvedBy"));
            dto.put("notes", recipeDto.get("notes"));
            dto.put("items", recipeDto.get("items"));
            dto.put("demoEstimate", null);
        } else {
            dto.put("recipeId", null);
            dto.put("approvalStatus", "MISSING");
            dto.put("isDemoEstimate", false);
            dto.put("hasMissingMaterial", false);
            dto.put("hasMissingPrice", false);
            dto.put("costingSource", "NOT_CONFIGURED");
            dto.put("yieldQuantity", BigDecimal.ONE);
            dto.put("yieldUnit", "servings");
            dto.put("consumptionMode", "MADE_TO_ORDER");
            dto.put("currentVersion", 0);
            dto.put("linkedIngredientsCount", 0);
            dto.put("totalRecipeCost", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dto.put("costPerServing", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dto.put("grossProfit", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dto.put("grossMargin", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dto.put("grossMarginPercent", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dto.put("foodCostPercent", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dto.put("notes", null);
            dto.put("items", List.of());
            dto.put("demoEstimate", null);
        }
        return dto;
    }

    private Map<String, Object> toRecipeDto(InvRecipe r) {
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal yield = r.getYieldQuantity() != null && r.getYieldQuantity().compareTo(BigDecimal.ZERO) > 0
                ? r.getYieldQuantity() : BigDecimal.ONE;
        boolean hasMissingMat = false;
        boolean hasMissingPrice = false;

        int totalCostItems = r.getItems().size();
        int actualCostCount = 0;
        int needsMappingCount = 0;
        List<Map<String, Object>> itemDtos = new ArrayList<>();
        for (InvRecipeItem i : r.getItems()) {
            InvMaterial mat = i.getMaterial();
            BigDecimal realCost = mat != null ? resolveEffectiveUnitCost(mat) : BigDecimal.ZERO;
            boolean missingRealPrice = realCost.compareTo(BigDecimal.ZERO) <= 0;
            if (!missingRealPrice) actualCostCount++;
            if (mat == null) needsMappingCount++;
            BigDecimal unitCost = !missingRealPrice ? realCost : BigDecimal.ZERO;
            BigDecimal effectiveQty = applyPrepLoss(i.getQuantity(), i.getPrepLossPercent());
            BigDecimal qtyInConsumption = mat != null
                    ? safeConvertForEstimate(effectiveQty, i.getUnit(), mat)
                    : effectiveQty;
            BigDecimal lineCost = qtyInConsumption.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
            totalCost = totalCost.add(lineCost);
            if (mat == null) hasMissingMat = true;
            if (missingRealPrice) hasMissingPrice = true;

            BigDecimal qtyPerServing = i.getQuantityPerServing() != null
                    ? i.getQuantityPerServing()
                    : i.getQuantity().divide(yield, 4, RoundingMode.HALF_UP);
            String mapStatus = mat != null ? "MAPPED"
                    : (i.getMappingStatus() != null && !i.getMappingStatus().isBlank() ? i.getMappingStatus() : "NEEDS_MAPPING");

            Map<String, Object> itemMap = new LinkedHashMap<>();
            itemMap.put("id", i.getId());
            itemMap.put("materialId", mat != null ? mat.getId() : null);
            itemMap.put("materialName", mat != null ? mat.getName() : i.getIngredientName());
            itemMap.put("ingredientName", i.getIngredientName() != null ? i.getIngredientName() : (mat != null ? mat.getName() : null));
            itemMap.put("mappingStatus", mapStatus);
            itemMap.put("mappingNote", i.getMappingNote());
            itemMap.put("quantity", i.getQuantity());
            itemMap.put("quantityPerServing", qtyPerServing);
            itemMap.put("unit", i.getUnit());
            itemMap.put("consumptionUnit", mat != null ? mat.getConsumptionUnit() : i.getUnit());
            itemMap.put("prepLossPercent", i.getPrepLossPercent() != null ? i.getPrepLossPercent() : BigDecimal.ZERO);
            itemMap.put("acceptableVariancePercent", i.getAcceptableVariancePercent());
            itemMap.put("preparationNotes", i.getPreparationNotes());
            itemMap.put("unitCost", unitCost);
            itemMap.put("actualUnitCost", realCost);
            itemMap.put("estimatedUnitPrice", null);
            itemMap.put("lineCost", lineCost);
            itemMap.put("missingMaterial", mat == null);
            itemMap.put("missingPrice", missingRealPrice);
            itemMap.put("priceSource", missingRealPrice ? "MISSING_COST" : "ACTUAL_COST");
            itemDtos.add(itemMap);
        }

        BigDecimal costPerServing = totalCost.divide(yield, 2, RoundingMode.HALF_UP);
        BigDecimal sellingPrice = r.getDish().getPrice() != null ? r.getDish().getPrice() : BigDecimal.ZERO;
        BigDecimal grossMargin = sellingPrice.subtract(costPerServing);
        BigDecimal grossMarginPct = sellingPrice.compareTo(BigDecimal.ZERO) > 0
                ? grossMargin.multiply(new BigDecimal("100")).divide(sellingPrice, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal foodCostPct = sellingPrice.compareTo(BigDecimal.ZERO) > 0
                ? costPerServing.multiply(new BigDecimal("100")).divide(sellingPrice, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        String approvalStatus = r.getRecipeStatus() != null && !r.getRecipeStatus().isBlank()
                ? r.getRecipeStatus()
                : "APPROVED_OPERATIONAL";
        String costingSource = totalCostItems > 0 && actualCostCount == totalCostItems
                ? "VERIFIED_ACTUAL"
                : (actualCostCount > 0 ? "PARTIAL_ACTUAL" : "MISSING_COST");

        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", r.getId());
        dto.put("dishId", r.getDish().getId());
        dto.put("dishName", r.getDish().getName());
        String dishImg = DishImageService.resolveEffectiveDisplayUrl(r.getDish());
        dto.put("imageUrl", dishImg);
        dto.put("imageBase64", dishImg);
        dto.put("imageVerificationStatus", r.getDish().getImageVerificationStatus());
        dto.put("sellingPrice", sellingPrice);
        dto.put("yieldQuantity", yield);
        dto.put("yieldUnit", r.getYieldUnit() != null ? r.getYieldUnit() : "servings");
        dto.put("consumptionMode", r.getConsumptionMode() != null ? r.getConsumptionMode() : "MADE_TO_ORDER");
        dto.put("approvalStatus", approvalStatus);
        dto.put("isDemoEstimate", false);
        dto.put("hasMissingMaterial", hasMissingMat);
        dto.put("hasMissingPrice", hasMissingPrice);
        dto.put("costingSource", costingSource);
        dto.put("actualCostItemsCount", actualCostCount);
        dto.put("estimatedCostItemsCount", totalCostItems - actualCostCount);
        dto.put("needsMappingCount", needsMappingCount);
        dto.put("reviewedBy", r.getReviewedBy());
        dto.put("reviewedAt", r.getReviewedAt());
        dto.put("approvedBy", r.getApprovedBy());
        dto.put("approvedAt", r.getApprovedAt());
        dto.put("currentVersion", r.getCurrentVersion() != null ? r.getCurrentVersion() : 1);
        dto.put("totalRecipeCost", totalCost);
        dto.put("costPerServing", costPerServing);
        dto.put("grossProfit", grossMargin);
        dto.put("grossMargin", grossMargin);
        dto.put("grossMarginPercent", grossMarginPct);
        dto.put("foodCostPercent", foodCostPct);
        dto.put("notes", r.getNotes());
        dto.put("isActive", Boolean.TRUE.equals(r.getIsActive()));
        dto.put("items", itemDtos);
        return dto;
    }

    private Map<String, Object> toProductionDto(InvProductionBatch b) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", b.getId());
        dto.put("batchNumber", b.getBatchNumber());
        dto.put("recipeId", b.getRecipe().getId());
        dto.put("dishId", b.getDish().getId());
        dto.put("dishName", b.getDish().getName());
        String batchDishImg = DishImageService.resolveEffectiveDisplayUrl(b.getDish());
        dto.put("imageUrl", batchDishImg);
        dto.put("imageBase64", batchDishImg);
        dto.put("consumptionMode", b.getRecipe().getConsumptionMode() != null ? b.getRecipe().getConsumptionMode() : "MADE_TO_ORDER");
        dto.put("branchId", b.getBranch() != null ? b.getBranch().getId() : null);
        dto.put("branchName", b.getBranch() != null ? b.getBranch().getName() : "All Branches");
        dto.put("plannedQty", b.getPlannedQty());
        dto.put("producedQty", b.getProducedQty());
        dto.put("yieldUnit", b.getYieldUnit() != null ? b.getYieldUnit() : "servings");
        dto.put("expectedTotalCost", b.getExpectedTotalCost());
        dto.put("actualTotalCost", b.getActualTotalCost());
        dto.put("totalMaterialCost", b.getTotalMaterialCost());
        dto.put("totalVarianceCost", b.getTotalVarianceCost());
        dto.put("status", b.getStatus());
        dto.put("notes", b.getNotes());
        dto.put("createdBy", b.getCreatedBy());
        dto.put("confirmedBy", b.getConfirmedBy());
        dto.put("createdAt", b.getCreatedAt());
        dto.put("startedAt", b.getStartedAt());
        dto.put("completedAt", b.getCompletedAt());
        dto.put("cancelledAt", b.getCancelledAt());
        dto.put("items", b.getItems().stream().map(i -> {
            Map<String, Object> itemMap = new LinkedHashMap<>();
            itemMap.put("materialId", i.getMaterial().getId());
            itemMap.put("materialName", i.getMaterial().getName());
            itemMap.put("locationId", i.getLocation().getId());
            itemMap.put("locationName", i.getLocation().getName());
            itemMap.put("expectedQty", i.getExpectedQty());
            itemMap.put("actualQty", i.getActualQty());
            itemMap.put("quantityDeducted", i.getQuantityDeducted());
            itemMap.put("varianceQty", i.getVarianceQty());
            itemMap.put("variancePercent", i.getVariancePercent());
            itemMap.put("varianceCost", i.getVarianceCost());
            itemMap.put("wasteReason", i.getWasteReason());
            itemMap.put("unit", i.getMaterial().getConsumptionUnit());
            itemMap.put("unitCost", i.getUnitCost());
            itemMap.put("lineCost", i.getLineCost());
            return itemMap;
        }).toList());
        return dto;
    }
}
