package com.tech.source.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Extracts unique recipe ingredients dynamically across all existing dish recipes,
 * normalizes names, detects ambiguous/duplicate candidates for manual review,
 * creates missing Raw Material master records with zero opening stock and no fabricated prices/vendors,
 * and idempotently maps recipe ingredients to confirmed raw_material_id records.
 */
@Service
public class IngredientMappingService {

    public static final List<String> STANDARD_CATEGORIES = List.of(
            "Vegetables",
            "Meat & Poultry",
            "Rice & Grains",
            "Dairy Products",
            "Oils & Fats",
            "Spices & Seasonings",
            "Bakery & Flour",
            "Other Ingredients"
    );

    private static final Set<String> GENERIC_HEAD_TOKENS = Set.of(
            "oil", "rice", "flour", "spices", "spice", "masala", "seasoning",
            "sauce", "cream", "cheese", "vegetables", "vegetable", "mix", "mixed",
            "salt", "herb", "herbs", "sugar", "milk"
    );

    private final InvRecipeRepository recipeRepository;
    private final InvMaterialRepository materialRepository;
    private final InvMaterialCategoryRepository categoryRepository;
    private final DishRepository dishRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private InvRecipeVersionRepository recipeVersionRepository;

    @Autowired(required = false)
    private InventoryAuditService auditService;

    @Autowired(required = false)
    private InvAuditLogRepository auditLogRepository;

    @Autowired(required = false)
    private StockThresholdMonitorService thresholdMonitor;

    public IngredientMappingService(
            InvRecipeRepository recipeRepository,
            InvMaterialRepository materialRepository,
            InvMaterialCategoryRepository categoryRepository,
            DishRepository dishRepository) {
        this.recipeRepository = recipeRepository;
        this.materialRepository = materialRepository;
        this.categoryRepository = categoryRepository;
        this.dishRepository = dishRepository;
    }

    public Map<String, Object> inspectIngredientExtraction(Company company, boolean includeDynamicEstimates) {
        List<InvRecipe> recipes = recipeRepository.findByCompanyOrderByUpdatedAtDesc(company);
        List<InvMaterial> materials = materialRepository.findByCompanyOrderByNameAsc(company);
        List<Dish> dishes = dishRepository != null ? dishRepository.findByCompany(company) : List.of();

        Set<Long> persistedDishIds = new HashSet<>();
        for (InvRecipe r : recipes) {
            if (r.getDish() != null && r.getDish().getId() != null) {
                persistedDishIds.add(r.getDish().getId());
            }
        }

        // Group extracted ingredients by normalized key across all persisted recipes (and optional dynamic templates)
        Map<String, ExtractionAccumulator> byKey = new LinkedHashMap<>();

        for (InvRecipe r : recipes) {
            if (r.getItems() == null) continue;
            String dishName = r.getDish() != null ? r.getDish().getName() : "Dish #" + r.getId();
            Long dishId = r.getDish() != null ? r.getDish().getId() : null;
            for (InvRecipeItem item : r.getItems()) {
                String rawName = item.getMaterial() != null
                        ? (item.getIngredientName() != null && !item.getIngredientName().isBlank() ? item.getIngredientName() : item.getMaterial().getName())
                        : item.getIngredientName();
                if (rawName == null || rawName.isBlank()) continue;
                String normKey = normalizeIngredientKey(rawName);
                ExtractionAccumulator acc = byKey.computeIfAbsent(normKey,
                        k -> new ExtractionAccumulator(k, toCleanDisplayName(rawName), item.getUnit()));
                acc.addVariant(rawName.trim());
                acc.addDishUsage(dishId, dishName, item.getId(), r.getId(), item.getMaterial());
                acc.addUnit(item.getUnit());
            }
        }

        if (includeDynamicEstimates) {
            for (Dish d : dishes) {
                if (d.getId() == null || persistedDishIds.contains(d.getId())) continue;
                RecipeDemoEstimator.EstimatedTemplate tpl = RecipeDemoEstimator.buildTemplate(d);
                for (RecipeDemoEstimator.TemplateIngredient ti : tpl.ingredients()) {
                    String normKey = normalizeIngredientKey(ti.name());
                    ExtractionAccumulator acc = byKey.computeIfAbsent(normKey,
                            k -> new ExtractionAccumulator(k, toCleanDisplayName(ti.name()), ti.unit()));
                    acc.addVariant(ti.name());
                    acc.addDishUsage(d.getId(), d.getName(), null, null, null);
                    acc.addUnit(ti.unit());
                }
            }
        }

        List<String> allKeys = new ArrayList<>(byKey.keySet());
        List<Map<String, Object>> ingredients = new ArrayList<>();
        List<Map<String, Object>> potentialDuplicateGroups = new ArrayList<>();
        Set<String> duplicatePairsSeen = new HashSet<>();

        int matchedExistingCount = 0;
        int createNewCount = 0;
        int ambiguousCount = 0;
        int alreadyMappedCount = 0;

        for (ExtractionAccumulator acc : byKey.values()) {
            MatchResolution res = resolveMatch(acc, allKeys, materials);
            switch (res.status()) {
                case "ALREADY_MAPPED" -> alreadyMappedCount++;
                case "MATCHED_EXISTING" -> matchedExistingCount++;
                case "CREATE_NEW" -> createNewCount++;
                case "AMBIGUOUS" -> ambiguousCount++;
                default -> {}
            }

            UnitSpec unitSpec = inferDefaultUnits(acc.primaryUnit);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("normalizedKey", acc.normalizedKey);
            row.put("displayName", acc.displayName);
            row.put("variants", new ArrayList<>(acc.variants));
            row.put("suggestedCategory", inferCategoryName(acc.displayName));
            row.put("suggestedPurchaseUnit", unitSpec.purchaseUnit());
            row.put("suggestedConsumptionUnit", unitSpec.consumptionUnit());
            row.put("suggestedConversionFactor", unitSpec.conversionFactor());
            row.put("matchStatus", res.status());
            row.put("requiresManualConfirmation", res.requiresManualConfirmation());
            row.put("reason", res.reason());
            row.put("matchedMaterialId", res.matchedMaterial() != null ? res.matchedMaterial().getId() : null);
            row.put("matchedMaterialName", res.matchedMaterial() != null ? res.matchedMaterial().getName() : null);
            row.put("candidateMaterials", res.candidates().stream().map(m -> Map.<String, Object>of(
                    "id", m.getId(),
                    "name", m.getName(),
                    "categoryName", m.getCategory() != null ? m.getCategory().getName() : "Uncategorized",
                    "consumptionUnit", m.getConsumptionUnit() != null ? m.getConsumptionUnit() : "g",
                    "purchaseUnit", m.getPurchaseUnit() != null ? m.getPurchaseUnit() : "kg"
            )).toList());
            row.put("similarExtractedKeys", res.similarExtractedKeys());
            row.put("dishNames", new ArrayList<>(acc.dishNames));
            row.put("usageCount", acc.recipeItemCount);
            row.put("unmappedCount", acc.unmappedItemCount);
            ingredients.add(row);

            for (String simKey : res.similarExtractedKeys()) {
                String pairKey = acc.normalizedKey.compareTo(simKey) <= 0
                        ? acc.normalizedKey + "|" + simKey
                        : simKey + "|" + acc.normalizedKey;
                if (duplicatePairsSeen.add(pairKey) && byKey.containsKey(simKey)) {
                    potentialDuplicateGroups.add(Map.of(
                            "primaryKey", acc.normalizedKey,
                            "primaryName", acc.displayName,
                            "similarKey", simKey,
                            "similarName", byKey.get(simKey).displayName,
                            "note", "Similar ingredient names detected — review before merging or creating both"
                    ));
                }
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("inspectedRecipesCount", recipes.size());
        summary.put("inspectedDishesCount", dishes.size());
        summary.put("uniqueIngredientCount", ingredients.size());
        summary.put("alreadyMappedCount", alreadyMappedCount);
        summary.put("matchedExistingCount", matchedExistingCount);
        summary.put("createNewCount", createNewCount);
        summary.put("ambiguousCount", ambiguousCount);
        summary.put("potentialDuplicateCount", potentialDuplicateGroups.size());
        summary.put("standardCategories", STANDARD_CATEGORIES);
        summary.put("ingredients", ingredients);
        summary.put("potentialDuplicates", potentialDuplicateGroups);
        return summary;
    }

    @Transactional
    public Map<String, Object> syncExtractedIngredientsToRawMaterials(
            Company company,
            Branch branch,
            Map<String, Object> payload,
            String actor) {

        String idemKey = payload != null && payload.get("idempotencyKey") != null
                && !String.valueOf(payload.get("idempotencyKey")).isBlank()
                ? String.valueOf(payload.get("idempotencyKey")).trim()
                : null;

        if (idemKey != null && auditLogRepository != null) {
            List<InvAuditLog> prior = auditLogRepository.findTop200ByCompanyAndModuleOrderByCreatedAtDescIdDesc(company, "INGREDIENT_SYNC");
            for (InvAuditLog logEntry : prior) {
                if (idemKey.equals(logEntry.getEntityType()) && logEntry.getAfterState() != null) {
                    try {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> cached = objectMapper.readValue(logEntry.getAfterState(), Map.class);
                        cached.put("idempotentReplay", true);
                        return cached;
                    } catch (Exception ignored) {}
                }
            }
        }

        Map<String, Map<String, Object>> confirmations = extractConfirmations(payload);
        boolean autoCreateMissing = payload == null || !Boolean.FALSE.equals(payload.get("autoCreateMissing"));

        List<InvRecipe> recipes = recipeRepository.findByCompanyOrderByUpdatedAtDesc(company);
        List<InvMaterial> materials = new ArrayList<>(materialRepository.findByCompanyOrderByNameAsc(company));
        Map<String, InvMaterial> createdByNormKey = new LinkedHashMap<>();

        // Collect all normalized keys across persisted recipes to allow similarity checks
        Map<String, ExtractionAccumulator> accByKey = new LinkedHashMap<>();
        for (InvRecipe r : recipes) {
            if (r.getItems() == null) continue;
            String dishName = r.getDish() != null ? r.getDish().getName() : "Dish";
            Long dishId = r.getDish() != null ? r.getDish().getId() : null;
            for (InvRecipeItem item : r.getItems()) {
                String rawName = item.getIngredientName();
                if ((rawName == null || rawName.isBlank()) && item.getMaterial() != null) {
                    rawName = item.getMaterial().getName();
                }
                if (rawName == null || rawName.isBlank()) continue;
                final String effectiveRawName = rawName;
                String normKey = normalizeIngredientKey(effectiveRawName);
                ExtractionAccumulator acc = accByKey.computeIfAbsent(normKey,
                        k -> new ExtractionAccumulator(k, toCleanDisplayName(effectiveRawName), item.getUnit()));
                acc.addVariant(effectiveRawName.trim());
                acc.addDishUsage(dishId, dishName, item.getId(), r.getId(), item.getMaterial());
                acc.addUnit(item.getUnit());
            }
        }
        List<String> allKeys = new ArrayList<>(accByKey.keySet());

        Map<String, InvMaterial> resolvedMaterialByKey = new LinkedHashMap<>();
        Map<String, String> unresolvedReasonByKey = new LinkedHashMap<>();
        int createdMaterialsCount = 0;
        int reusedExistingCount = 0;
        List<Map<String, Object>> createdMaterialsDto = new ArrayList<>();
        List<Map<String, Object>> flaggedAmbiguous = new ArrayList<>();

        for (ExtractionAccumulator acc : accByKey.values()) {
            String key = acc.normalizedKey;
            Map<String, Object> conf = confirmations.get(key);
            if (conf != null) {
                String action = conf.get("action") != null
                        ? String.valueOf(conf.get("action")).trim().toUpperCase(Locale.ROOT)
                        : "";
                if ("SKIP".equals(action)) {
                    unresolvedReasonByKey.put(key, "Skipped during manual review — needs mapping");
                    continue;
                }
                if ("LINK_EXISTING".equals(action) && conf.get("materialId") != null) {
                    Long matId = Long.parseLong(String.valueOf(conf.get("materialId")));
                    InvMaterial mat = materialRepository.findByIdAndCompany(matId, company)
                            .orElseThrow(() -> new IllegalArgumentException("Raw material not found for confirmation: " + matId));
                    appendAlias(mat, key);
                    materialRepository.save(mat);
                    resolvedMaterialByKey.put(key, mat);
                    reusedExistingCount++;
                    continue;
                }
                if ("CREATE_NEW".equals(action)) {
                    InvMaterial existingExact = findExactMaterialMatch(key, materials);
                    if (existingExact != null) {
                        resolvedMaterialByKey.put(key, existingExact);
                        reusedExistingCount++;
                        continue;
                    }
                    String customName = conf.get("materialName") != null && !String.valueOf(conf.get("materialName")).isBlank()
                            ? String.valueOf(conf.get("materialName")).trim()
                            : acc.displayName;
                    String customCat = conf.get("categoryName") != null && !String.valueOf(conf.get("categoryName")).isBlank()
                            ? String.valueOf(conf.get("categoryName")).trim()
                            : inferCategoryName(customName);
                    InvMaterial created = createZeroStockRawMaterial(company, branch, customName, key, customCat, acc.primaryUnit);
                    materials.add(created);
                    createdByNormKey.put(key, created);
                    resolvedMaterialByKey.put(key, created);
                    createdMaterialsCount++;
                    createdMaterialsDto.add(Map.of(
                            "id", created.getId(),
                            "name", created.getName(),
                            "categoryName", created.getCategory() != null ? created.getCategory().getName() : "Other Ingredients",
                            "purchaseUnit", created.getPurchaseUnit(),
                            "consumptionUnit", created.getConsumptionUnit()
                    ));
                    continue;
                }
            }

            MatchResolution res = resolveMatch(acc, allKeys, materials);
            if (("ALREADY_MAPPED".equals(res.status()) || "MATCHED_EXISTING".equals(res.status())) && res.matchedMaterial() != null) {
                InvMaterial existing = res.matchedMaterial();
                if (appendAliasIfMissing(existing, key)) {
                    materialRepository.save(existing);
                }
                resolvedMaterialByKey.put(key, existing);
                reusedExistingCount++;
            } else if ("CREATE_NEW".equals(res.status()) && autoCreateMissing) {
                InvMaterial created = createdByNormKey.get(key);
                if (created == null) {
                    String catName = inferCategoryName(acc.displayName);
                    created = createZeroStockRawMaterial(company, branch, acc.displayName, key, catName, acc.primaryUnit);
                    materials.add(created);
                    createdByNormKey.put(key, created);
                    createdMaterialsCount++;
                    createdMaterialsDto.add(Map.of(
                            "id", created.getId(),
                            "name", created.getName(),
                            "categoryName", created.getCategory() != null ? created.getCategory().getName() : "Other Ingredients",
                            "purchaseUnit", created.getPurchaseUnit(),
                            "consumptionUnit", created.getConsumptionUnit()
                    ));
                }
                resolvedMaterialByKey.put(key, created);
            } else {
                unresolvedReasonByKey.put(key, res.reason());
                flaggedAmbiguous.add(Map.of(
                        "normalizedKey", key,
                        "displayName", acc.displayName,
                        "reason", res.reason(),
                        "candidateMaterials", res.candidates().stream().map(m -> Map.<String, Object>of(
                                "id", m.getId(),
                                "name", m.getName()
                        )).toList()
                ));
            }
        }

        int linkedItemsCount = 0;
        int preservedUnmappedCount = 0;
        int updatedRecipesCount = 0;

        for (InvRecipe recipe : recipes) {
            if (recipe.getItems() == null || recipe.getItems().isEmpty()) continue;
            boolean recipeChanged = false;
            for (InvRecipeItem item : recipe.getItems()) {
                if (item.getMaterial() != null) {
                    if (!"MAPPED".equals(item.getMappingStatus())) {
                        item.setMappingStatus("MAPPED");
                        item.setMappingNote(null);
                        recipeChanged = true;
                    }
                    // Refresh priceSource if real inventory cost now exists
                    BigDecimal realCost = resolveEffectiveUnitCost(item.getMaterial());
                    String nextPriceSource = realCost.compareTo(BigDecimal.ZERO) > 0 ? "ACTUAL_COST" : "ILLUSTRATIVE_DEMO";
                    if (!nextPriceSource.equals(item.getPriceSource())) {
                        item.setPriceSource(nextPriceSource);
                        recipeChanged = true;
                    }
                    continue;
                }

                String rawName = item.getIngredientName();
                String key = normalizeIngredientKey(rawName);
                InvMaterial matched = resolvedMaterialByKey.get(key);
                if (matched != null) {
                    // Link material while preserving quantity, unit, prepLossPercent, preparationNotes, and estimatedUnitPrice
                    item.setMaterial(matched);
                    if (item.getIngredientName() == null || item.getIngredientName().isBlank()) {
                        item.setIngredientName(matched.getName());
                    }
                    item.setMappingStatus("MAPPED");
                    item.setMappingNote(null);
                    BigDecimal realCost = resolveEffectiveUnitCost(matched);
                    item.setPriceSource(realCost.compareTo(BigDecimal.ZERO) > 0 ? "ACTUAL_COST" : "ILLUSTRATIVE_DEMO");
                    linkedItemsCount++;
                    recipeChanged = true;
                } else {
                    String nextStatus = unresolvedReasonByKey.containsKey(key) ? "AMBIGUOUS" : "NEEDS_MAPPING";
                    String note = unresolvedReasonByKey.getOrDefault(key, "Requires manual raw material mapping");
                    if (!nextStatus.equals(item.getMappingStatus()) || !Objects.equals(note, item.getMappingNote())) {
                        item.setMappingStatus(nextStatus);
                        item.setMappingNote(note);
                        recipeChanged = true;
                    }
                    preservedUnmappedCount++;
                }
            }

            if (recipeChanged) {
                int nextVer = (recipe.getCurrentVersion() != null ? recipe.getCurrentVersion() : 1) + 1;
                recipe.setCurrentVersion(nextVer);
                recipe.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
                InvRecipe saved = recipeRepository.save(recipe);
                updatedRecipesCount++;

                if (recipeVersionRepository != null) {
                    InvRecipeVersion v = new InvRecipeVersion();
                    v.setCompany(company);
                    v.setRecipe(saved);
                    v.setDish(saved.getDish());
                    v.setVersionNumber(nextVer);
                    v.setYieldQuantity(saved.getYieldQuantity());
                    v.setYieldUnit(saved.getYieldUnit());
                    v.setConsumptionMode(saved.getConsumptionMode());
                    v.setTotalCost(BigDecimal.ZERO);
                    v.setChangeSummary("Auto-linked recipe ingredients to raw materials (v" + nextVer + ")");
                    v.setEditedBy(actor);
                    recipeVersionRepository.save(v);
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("inspectedRecipesCount", recipes.size());
        result.put("createdMaterialsCount", createdMaterialsCount);
        result.put("reusedExistingCount", reusedExistingCount);
        result.put("linkedRecipeItemsCount", linkedItemsCount);
        result.put("updatedRecipesCount", updatedRecipesCount);
        result.put("needsMappingCount", preservedUnmappedCount);
        result.put("ambiguousCount", flaggedAmbiguous.size());
        result.put("createdMaterials", createdMaterialsDto);
        result.put("ambiguousItems", flaggedAmbiguous);
        result.put("idempotentReplay", false);

        if (auditService != null) {
            auditService.record(
                    company, branch, "INGREDIENT_SYNC", "MATERIALS_AND_RECIPES_SYNCED",
                    idemKey != null ? idemKey : "SYNC", null, actor, null,
                    "Created " + createdMaterialsCount + " zero-stock materials and linked " + linkedItemsCount + " recipe items",
                    null, result);
        }
        if (thresholdMonitor != null && createdMaterialsCount > 0) {
            thresholdMonitor.evaluateAllCompanyMaterials(company, branch, "INGREDIENT_SYNC", actor);
        }

        return result;
    }

    @Transactional
    public Map<String, Object> mapRecipeItemMaterial(
            Company company,
            Branch branch,
            Long recipeItemId,
            Map<String, Object> payload,
            String actor) {
        if (recipeItemId == null) {
            throw new IllegalArgumentException("Recipe item ID is required.");
        }
        Long materialId = payload != null && payload.get("materialId") != null && !String.valueOf(payload.get("materialId")).isBlank()
                ? Long.parseLong(String.valueOf(payload.get("materialId")))
                : null;
        if (materialId == null) {
            throw new IllegalArgumentException("Target raw materialId is required.");
        }
        InvMaterial targetMat = materialRepository.findByIdAndCompany(materialId, company)
                .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));

        boolean rememberMapping = payload == null || !Boolean.FALSE.equals(payload.get("rememberMapping"));
        boolean applyToMatching = payload != null && Boolean.TRUE.equals(payload.get("applyToMatchingIngredients"));

        List<InvRecipe> recipes = recipeRepository.findByCompanyOrderByUpdatedAtDesc(company);
        InvRecipe targetRecipe = null;
        InvRecipeItem targetItem = null;
        for (InvRecipe r : recipes) {
            if (r.getItems() == null) continue;
            for (InvRecipeItem it : r.getItems()) {
                if (recipeItemId.equals(it.getId())) {
                    targetRecipe = r;
                    targetItem = it;
                    break;
                }
            }
            if (targetItem != null) break;
        }
        if (targetItem == null || targetRecipe == null) {
            throw new IllegalArgumentException("Recipe ingredient item not found: " + recipeItemId);
        }

        String normKey = normalizeIngredientKey(targetItem.getIngredientName());
        // Preserve existing quantities, units, prep loss, notes & estimates; only link raw_material_id cleanly
        InventoryRecipeProductionService.convertToConsumptionUnit(targetItem.getQuantity(), targetItem.getUnit(), targetMat);
        targetItem.setMaterial(targetMat);
        targetItem.setMappingStatus("MAPPED");
        targetItem.setMappingNote(null);
        BigDecimal realCost = resolveEffectiveUnitCost(targetMat);
        targetItem.setPriceSource(realCost.compareTo(BigDecimal.ZERO) > 0 ? "ACTUAL_COST" : "ILLUSTRATIVE_DEMO");

        int updatedItems = 1;
        if (rememberMapping && !normKey.isEmpty()) {
            appendAliasIfMissing(targetMat, normKey);
            materialRepository.save(targetMat);
        }

        targetRecipe.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        recipeRepository.save(targetRecipe);

        if (applyToMatching && !normKey.isEmpty()) {
            for (InvRecipe r : recipes) {
                if (r.getItems() == null) continue;
                boolean changed = false;
                for (InvRecipeItem it : r.getItems()) {
                    if (it.getMaterial() == null && normKey.equals(normalizeIngredientKey(it.getIngredientName()))) {
                        it.setMaterial(targetMat);
                        it.setMappingStatus("MAPPED");
                        it.setMappingNote(null);
                        it.setPriceSource(realCost.compareTo(BigDecimal.ZERO) > 0 ? "ACTUAL_COST" : "ILLUSTRATIVE_DEMO");
                        updatedItems++;
                        changed = true;
                    }
                }
                if (changed && !r.getId().equals(targetRecipe.getId())) {
                    r.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
                    recipeRepository.save(r);
                }
            }
        }

        if (auditService != null) {
            auditService.record(company, branch, "RECIPES", "RECIPE_INGREDIENT_MAPPED",
                    "RECIPE_ITEM", recipeItemId, actor, null,
                    "Mapped ingredient '" + targetItem.getIngredientName() + "' to material '" + targetMat.getName() + "'",
                    null, Map.of("materialId", targetMat.getId(), "updatedItemsCount", updatedItems));
        }

        return Map.of(
                "recipeItemId", recipeItemId,
                "recipeId", targetRecipe.getId(),
                "materialId", targetMat.getId(),
                "materialName", targetMat.getName(),
                "mappingStatus", "MAPPED",
                "updatedItemsCount", updatedItems
        );
    }

    public List<Map<String, Object>> listLinkedRecipesForMaterial(Company company, Long materialId) {
        InvMaterial mat = materialRepository.findByIdAndCompany(materialId, company)
                .orElseThrow(() -> new IllegalArgumentException("Raw material not found"));
        List<InvRecipe> recipes = recipeRepository.findByCompanyOrderByUpdatedAtDesc(company);
        List<Map<String, Object>> linked = new ArrayList<>();
        for (InvRecipe r : recipes) {
            if (r.getItems() == null) continue;
            for (InvRecipeItem item : r.getItems()) {
                if (item.getMaterial() != null && mat.getId().equals(item.getMaterial().getId())) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("recipeId", r.getId());
                    row.put("dishId", r.getDish() != null ? r.getDish().getId() : null);
                    row.put("dishName", r.getDish() != null ? r.getDish().getName() : "Unknown");
                    row.put("approvalStatus", r.getRecipeStatus() != null ? r.getRecipeStatus() : "APPROVED_OPERATIONAL");
                    row.put("yieldQuantity", r.getYieldQuantity());
                    row.put("yieldUnit", r.getYieldUnit());
                    row.put("quantity", item.getQuantity());
                    row.put("unit", item.getUnit());
                    row.put("prepLossPercent", item.getPrepLossPercent());
                    linked.add(row);
                }
            }
        }
        return linked;
    }

    private InvMaterial createZeroStockRawMaterial(
            Company company,
            Branch branch,
            String name,
            String normKey,
            String categoryName,
            String recipeUnit) {
        InvMaterialCategory category = getOrCreateCategory(company, categoryName);
        UnitSpec unitSpec = inferDefaultUnits(recipeUnit);

        InvMaterial mat = new InvMaterial();
        mat.setCompany(company);
        mat.setBranch(branch);
        mat.setCategory(category);
        mat.setName(toCleanDisplayName(name));
        mat.setIngredientAliases("|" + normKey + "|");
        mat.setPurchaseUnit(unitSpec.purchaseUnit());
        mat.setConsumptionUnit(unitSpec.consumptionUnit());
        mat.setConversionFactor(unitSpec.conversionFactor());
        // Strict rules: zero opening stock, no fake purchase prices, no fake vendors, no arbitrary reorder limits
        mat.setCurrentStock(BigDecimal.ZERO);
        mat.setMinimumStock(BigDecimal.ZERO);
        mat.setReorderLevel(BigDecimal.ZERO);
        mat.setTargetStock(BigDecimal.ZERO);
        mat.setPurchasePrice(BigDecimal.ZERO);
        mat.setAverageCost(BigDecimal.ZERO);
        mat.setMinOrderQty(BigDecimal.ONE);
        mat.setLeadTimeDays(1);
        mat.setDefaultVendor(null);
        mat.setDefaultLocation(null);
        mat.setExpiryTracking(isPerishableCategory(category.getName()));
        mat.setAllocationStrategy("FEFO");
        mat.setIsActive(true);
        mat.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        mat.setUpdatedAt(LocalDateTime.now(ZoneOffset.UTC));
        return materialRepository.save(mat);
    }

    private InvMaterialCategory getOrCreateCategory(Company company, String rawCatName) {
        String cleanName = rawCatName != null && !rawCatName.isBlank() ? rawCatName.trim() : "Other Ingredients";
        return categoryRepository.findByCompanyAndNameIgnoreCase(company, cleanName)
                .orElseGet(() -> {
                    InvMaterialCategory c = new InvMaterialCategory();
                    c.setCompany(company);
                    c.setName(cleanName);
                    c.setIsActive(true);
                    c.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
                    return categoryRepository.save(c);
                });
    }

    private MatchResolution resolveMatch(ExtractionAccumulator acc, List<String> allExtractedKeys, List<InvMaterial> materials) {
        if (acc.mappedMaterialIds.size() == 1 && acc.unmappedItemCount == 0 && acc.mappedMaterial != null) {
            return new MatchResolution("ALREADY_MAPPED", false, "All recipe references already linked",
                    acc.mappedMaterial, List.of(acc.mappedMaterial), List.of());
        }

        String normKey = acc.normalizedKey;
        List<InvMaterial> exactMatches = findAllExactMatches(normKey, materials);
        if (exactMatches.size() == 1) {
            InvMaterial match = exactMatches.get(0);
            String msg = acc.unmappedItemCount > 0 ? "Exact match with existing raw material" : "Already linked";
            return new MatchResolution("MATCHED_EXISTING", false, msg, match, List.of(match), findSimilarExtracted(normKey, allExtractedKeys));
        }
        if (exactMatches.size() > 1) {
            return new MatchResolution("AMBIGUOUS", true,
                    "Multiple raw materials match '" + acc.displayName + "' — select the exact material",
                    null, exactMatches, findSimilarExtracted(normKey, allExtractedKeys));
        }

        // Check partial / subset overlap with existing InvMaterial records
        List<InvMaterial> partialCandidates = findPartialCandidates(normKey, materials);
        if (!partialCandidates.isEmpty()) {
            String reason = partialCandidates.size() > 1
                    ? "Multiple similar raw materials exist — manual confirmation required"
                    : "Similar raw material '" + partialCandidates.get(0).getName() + "' exists — confirm reuse or create separate material";
            return new MatchResolution("AMBIGUOUS", true, reason, null, partialCandidates, findSimilarExtracted(normKey, allExtractedKeys));
        }

        // Check composite slash/ampersand phrases (e.g. "Seasoning & Salt", "Cooking Oil / Ghee") or duplicate overlap across extracted ingredients
        List<String> similarKeys = findSimilarExtracted(normKey, allExtractedKeys);
        if (isCompositeIngredient(acc.displayName)) {
            return new MatchResolution("AMBIGUOUS", true,
                    "Composite or multi-item ingredient ('" + acc.displayName + "') flagged for manual confirmation",
                    null, List.of(), similarKeys);
        }
        if (!similarKeys.isEmpty() && isSubsetOfAny(normKey, similarKeys)) {
            return new MatchResolution("AMBIGUOUS", true,
                    "Potential duplicate of more specific ingredient (" + String.join(", ", similarKeys) + ") — confirm before creating",
                    null, List.of(), similarKeys);
        }

        return new MatchResolution("CREATE_NEW", false, "Ready to create new Raw Material (0 opening stock)", null, List.of(), similarKeys);
    }

    private List<InvMaterial> findAllExactMatches(String normKey, List<InvMaterial> materials) {
        List<InvMaterial> hits = new ArrayList<>();
        for (InvMaterial m : materials) {
            String matKey = normalizeIngredientKey(m.getName());
            if (normKey.equals(matKey) || hasAlias(m, normKey)) {
                hits.add(m);
            }
        }
        return hits;
    }

    private InvMaterial findExactMaterialMatch(String normKey, List<InvMaterial> materials) {
        List<InvMaterial> hits = findAllExactMatches(normKey, materials);
        return hits.size() == 1 ? hits.get(0) : null;
    }

    private List<InvMaterial> findPartialCandidates(String normKey, List<InvMaterial> materials) {
        Set<String> keyTokens = meaningfulTokens(normKey);
        if (keyTokens.isEmpty()) return List.of();
        List<InvMaterial> candidates = new ArrayList<>();
        for (InvMaterial m : materials) {
            Set<String> matTokens = meaningfulTokens(normalizeIngredientKey(m.getName()));
            if (matTokens.isEmpty()) continue;
            // Strict subset or superset OR shared generic head noun when single-word key matches
            boolean subsetOverlap = matTokens.containsAll(keyTokens) || keyTokens.containsAll(matTokens);
            boolean genericHeadMatch = keyTokens.size() == 1 && GENERIC_HEAD_TOKENS.containsAll(keyTokens)
                    && matTokens.containsAll(keyTokens);
            if (subsetOverlap || genericHeadMatch) {
                candidates.add(m);
            }
        }
        return candidates;
    }

    private List<String> findSimilarExtracted(String normKey, List<String> allKeys) {
        Set<String> t1 = meaningfulTokens(normKey);
        if (t1.isEmpty()) return List.of();
        List<String> similar = new ArrayList<>();
        for (String other : allKeys) {
            if (normKey.equals(other)) continue;
            Set<String> t2 = meaningfulTokens(other);
            if (t2.isEmpty()) continue;
            if (t1.containsAll(t2) || t2.containsAll(t1)) {
                similar.add(other);
            }
        }
        return similar;
    }

    private boolean isSubsetOfAny(String normKey, List<String> similarKeys) {
        Set<String> base = meaningfulTokens(normKey);
        for (String other : similarKeys) {
            Set<String> otherTokens = meaningfulTokens(other);
            if (otherTokens.containsAll(base) && otherTokens.size() > base.size()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCompositeIngredient(String rawName) {
        if (rawName == null) return false;
        String lower = rawName.toLowerCase(Locale.ROOT);
        return lower.contains("/") || lower.contains(" & ") || lower.contains(" and ")
                || lower.contains("seasoning") || lower.contains("mixed vegetables");
    }

    static String normalizeIngredientKey(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().toLowerCase(Locale.ROOT)
                .replace("&", " and ")
                .replaceAll("[,()\\[\\]]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isEmpty()) return "";
        String[] parts = cleaned.split(" ");
        for (int i = 0; i < parts.length; i++) {
            parts[i] = singularizeWord(parts[i]);
        }
        return String.join(" ", parts).trim();
    }

    private static String singularizeWord(String w) {
        if (w.length() <= 3) return w;
        if (w.equals("potatoes")) return "potato";
        if (w.equals("tomatoes")) return "tomato";
        if (w.equals("onions")) return "onion";
        if (w.equals("chillies") || w.equals("chilies") || w.equals("chilis")) return "chilli";
        if (w.equals("eggs")) return "egg";
        if (w.equals("prawns")) return "prawn";
        if (w.equals("noodles")) return "noodle";
        if (w.equals("leaves")) return "leaf";
        if (w.equals("spices") || w.equals("vegetables") || w.equals("herbs") || w.equals("fries")) {
            return w;
        }
        if (w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is")) {
            return w.substring(0, w.length() - 1);
        }
        return w;
    }

    private static String toCleanDisplayName(String raw) {
        if (raw == null || raw.isBlank()) return "Unnamed Ingredient";
        String collapsed = raw.trim().replaceAll("\\s+", " ");
        StringBuilder out = new StringBuilder();
        boolean capNext = true;
        for (char c : collapsed.toCharArray()) {
            if (Character.isWhitespace(c) || c == '/' || c == '(') {
                out.append(c);
                capNext = true;
            } else if (capNext) {
                out.append(Character.toUpperCase(c));
                capNext = false;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static Set<String> meaningfulTokens(String normKey) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String p : normKey.split("[\\s/\\-]+")) {
            if (!p.isBlank() && !"and".equals(p) && !"with".equals(p) && !"in".equals(p)) {
                tokens.add(p);
            }
        }
        return tokens;
    }

    static String inferCategoryName(String name) {
        String n = name != null ? name.toLowerCase(Locale.ROOT) : "";
        if (n.contains("chicken") || n.contains("mutton") || n.contains("lamb") || n.contains("fish")
                || n.contains("prawn") || n.contains("meat") || n.contains("egg")) {
            return "Meat & Poultry";
        }
        if (n.contains("rice") || n.contains("basmati") || n.contains("dal") || n.contains("lentil")
                || n.contains("grain") || n.contains("wheat grain")) {
            return "Rice & Grains";
        }
        if (n.contains("paneer") || n.contains("butter") || n.contains("cream") || n.contains("curd")
                || n.contains("yogurt") || n.contains("dahi") || n.contains("milk") || n.contains("cheese")) {
            return "Dairy Products";
        }
        if (n.contains("oil") || n.contains("ghee") || n.contains("fat")) {
            return "Oils & Fats";
        }
        if (n.contains("flour") || n.contains("maida") || n.contains("atta") || n.contains("batter")
                || n.contains("bread") || n.contains("bun") || n.contains("pav") || n.contains("noodle")
                || n.contains("pasta")) {
            return "Bakery & Flour";
        }
        if (n.contains("spice") || n.contains("masala") || n.contains("seasoning") || n.contains("salt")
                || n.contains("pepper") || n.contains("herb") || n.contains("chilli") || n.contains("sauce")
                || n.contains("sugar") || n.contains("ginger") || n.contains("garlic") || n.contains("cashew")) {
            return "Spices & Seasonings";
        }
        if (n.contains("potato") || n.contains("tomato") || n.contains("onion") || n.contains("vegetable")
                || n.contains("pea") || n.contains("carrot") || n.contains("beans") || n.contains("mushroom")
                || n.contains("capsicum") || n.contains("spinach") || n.contains("palak") || n.contains("coriander")
                || n.contains("mint") || n.contains("lemon")) {
            return "Vegetables";
        }
        return "Other Ingredients";
    }

    private static boolean isPerishableCategory(String categoryName) {
        return Set.of("Vegetables", "Meat & Poultry", "Dairy Products").contains(categoryName);
    }

    record UnitSpec(String purchaseUnit, String consumptionUnit, BigDecimal conversionFactor) {}

    private static UnitSpec inferDefaultUnits(String rawUnit) {
        String u = rawUnit != null ? rawUnit.trim().toLowerCase(Locale.ROOT) : "g";
        if (Set.of("l", "ltr", "ltrs", "litre", "litres", "liter", "liters", "ml", "millilitre", "milliliter").contains(u)) {
            return new UnitSpec("litre", "ml", new BigDecimal("1000"));
        }
        if (Set.of("pc", "pcs", "piece", "pieces", "unit", "units").contains(u)) {
            return new UnitSpec("piece", "piece", BigDecimal.ONE);
        }
        if (Set.of("doz", "dozen", "dozens").contains(u)) {
            return new UnitSpec("dozen", "piece", new BigDecimal("12"));
        }
        return new UnitSpec("kg", "gram", new BigDecimal("1000"));
    }

    private static boolean hasAlias(InvMaterial mat, String normKey) {
        if (mat.getIngredientAliases() == null || mat.getIngredientAliases().isBlank()) return false;
        return mat.getIngredientAliases().contains("|" + normKey + "|");
    }

    private static boolean appendAliasIfMissing(InvMaterial mat, String normKey) {
        if (normKey == null || normKey.isBlank() || hasAlias(mat, normKey)) return false;
        appendAlias(mat, normKey);
        return true;
    }

    private static void appendAlias(InvMaterial mat, String normKey) {
        String existing = mat.getIngredientAliases() != null ? mat.getIngredientAliases() : "";
        String next = existing.isBlank() ? ("|" + normKey + "|") : (existing + normKey + "|");
        if (next.length() <= 1000) {
            mat.setIngredientAliases(next);
        }
    }

    private static BigDecimal resolveEffectiveUnitCost(InvMaterial mat) {
        if (mat == null) return BigDecimal.ZERO;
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

    private Map<String, Map<String, Object>> extractConfirmations(Map<String, Object> payload) {
        Map<String, Map<String, Object>> map = new LinkedHashMap<>();
        if (payload == null) return map;
        Object raw = payload.get("confirmations");
        if (raw instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> m && m.get("normalizedKey") != null) {
                    String k = normalizeIngredientKey(String.valueOf(m.get("normalizedKey")));
                    Map<String, Object> val = new LinkedHashMap<>();
                    m.forEach((mk, mv) -> val.put(String.valueOf(mk), mv));
                    map.put(k, val);
                }
            }
        } else if (raw instanceof Map<?, ?> m) {
            m.forEach((k, v) -> {
                if (v instanceof Map<?, ?> vm) {
                    Map<String, Object> val = new LinkedHashMap<>();
                    vm.forEach((mk, mv) -> val.put(String.valueOf(mk), mv));
                    map.put(normalizeIngredientKey(String.valueOf(k)), val);
                }
            });
        }
        return map;
    }

    private record MatchResolution(
            String status,
            boolean requiresManualConfirmation,
            String reason,
            InvMaterial matchedMaterial,
            List<InvMaterial> candidates,
            List<String> similarExtractedKeys) {}

    private static class ExtractionAccumulator {
        final String normalizedKey;
        final String displayName;
        String primaryUnit;
        final Set<String> variants = new LinkedHashSet<>();
        final Set<String> dishNames = new LinkedHashSet<>();
        final Set<Long> mappedMaterialIds = new LinkedHashSet<>();
        InvMaterial mappedMaterial;
        int recipeItemCount = 0;
        int unmappedItemCount = 0;

        ExtractionAccumulator(String normalizedKey, String displayName, String primaryUnit) {
            this.normalizedKey = normalizedKey;
            this.displayName = displayName;
            this.primaryUnit = primaryUnit;
        }

        void addVariant(String raw) {
            if (raw != null && !raw.isBlank()) variants.add(raw);
        }

        void addDishUsage(Long dishId, String dishName, Long itemId, Long recipeId, InvMaterial mat) {
            recipeItemCount++;
            if (dishName != null && !dishName.isBlank()) dishNames.add(dishName);
            if (mat != null) {
                mappedMaterialIds.add(mat.getId());
                if (mappedMaterial == null) mappedMaterial = mat;
            } else {
                unmappedItemCount++;
            }
        }

        void addUnit(String u) {
            if ((primaryUnit == null || primaryUnit.isBlank()) && u != null && !u.isBlank()) {
                primaryUnit = u;
            }
        }
    }
}
