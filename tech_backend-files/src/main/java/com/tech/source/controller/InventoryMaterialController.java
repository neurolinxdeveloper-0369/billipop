package com.tech.source.controller;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.service.IngredientMappingService;
import com.tech.source.service.InventoryContextService;
import com.tech.source.service.InventoryMaterialService;
import com.tech.source.service.InventoryPermission;
import com.tech.source.service.StockThresholdMonitorService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/inventory")
public class InventoryMaterialController {

    private final InventoryContextService contextService;
    private final InventoryMaterialService materialService;

    @Autowired(required = false)
    private IngredientMappingService ingredientMappingService;

    @Autowired(required = false)
    private StockThresholdMonitorService thresholdMonitor;

    public InventoryMaterialController(InventoryContextService contextService, InventoryMaterialService materialService) {
        this.contextService = contextService;
        this.materialService = materialService;
    }

    @GetMapping("/categories")
    public ResponseEntity<?> listCategories() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(materialService.listCategories(company));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/categories")
    public ResponseEntity<?> createCategory(@RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_MATERIALS);
            Company company = contextService.requireCompany();
            String name = payload.get("name") != null ? String.valueOf(payload.get("name")) : "";
            String desc = payload.get("description") != null ? String.valueOf(payload.get("description")) : null;
            return ResponseEntity.ok(materialService.saveCategory(company, null, name, desc));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/materials")
    public ResponseEntity<?> listMaterials(@RequestParam(defaultValue = "false") boolean activeOnly) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(materialService.listMaterials(company, activeOnly));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/materials")
    public ResponseEntity<?> createMaterial(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_MATERIALS);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(materialService.createOrUpdateMaterial(
                    company, branch, null, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/materials/{id}")
    public ResponseEntity<?> updateMaterial(@PathVariable Long id, @RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_MATERIALS);
            Company company = contextService.requireCompany();
            if (materialService.willModifyReorderLimits(company, id, payload)) {
                contextService.requirePermission(InventoryPermission.CONFIGURE_REORDER_LIMITS);
            }
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(materialService.createOrUpdateMaterial(
                    company, branch, id, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/materials/{id}/reorder-config")
    public ResponseEntity<?> configureReorderLimits(
            @PathVariable Long id,
            @RequestBody Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.CONFIGURE_REORDER_LIMITS);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(materialService.configureReorderLimits(
                    company, branch, id, payload, contextService.currentUsername(), contextService.currentUserRoleName()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/materials/reorder-config/bulk")
    public ResponseEntity<?> bulkConfigureReorderLimits(
            @RequestBody Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.CONFIGURE_REORDER_LIMITS);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = payload != null && payload.get("items") instanceof List<?>
                    ? (List<Map<String, Object>>) payload.get("items")
                    : List.of();
            return ResponseEntity.ok(materialService.bulkConfigureReorderLimits(
                    company, branch, items, contextService.currentUsername(), contextService.currentUserRoleName()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/materials/reorder-history")
    public ResponseEntity<?> listAllReorderHistory() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(materialService.listReorderHistory(contextService.requireCompany(), null));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/materials/{id}/reorder-history")
    public ResponseEntity<?> listMaterialReorderHistory(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(materialService.listReorderHistory(contextService.requireCompany(), id));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/materials/alert-history")
    public ResponseEntity<?> listAlertHistory(@RequestParam(required = false) Long materialId) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(thresholdMonitor != null ? thresholdMonitor.listAlertHistory(company, materialId) : List.of());
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/materials/{id}/linked-recipes")
    public ResponseEntity<?> listLinkedRecipes(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            if (ingredientMappingService == null) {
                return ResponseEntity.ok(List.of());
            }
            return ResponseEntity.ok(ingredientMappingService.listLinkedRecipesForMaterial(contextService.requireCompany(), id));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/materials/ingredient-extraction/preview")
    public ResponseEntity<?> previewIngredientExtraction(
            @RequestParam(defaultValue = "true") boolean includeDynamicEstimates) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            if (ingredientMappingService == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Ingredient mapping service unavailable."));
            }
            return ResponseEntity.ok(ingredientMappingService.inspectIngredientExtraction(
                    contextService.requireCompany(), includeDynamicEstimates));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/materials/ingredient-extraction/sync")
    public ResponseEntity<?> syncExtractedIngredients(
            @RequestBody(required = false) Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_MATERIALS);
            contextService.requirePermission(InventoryPermission.MANAGE_RECIPES);
            if (ingredientMappingService == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Ingredient mapping service unavailable."));
            }
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(ingredientMappingService.syncExtractedIngredientsToRawMaterials(
                    company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/materials/evaluate-alerts")
    public ResponseEntity<?> evaluateAllMaterialAlerts(HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_MATERIALS);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            int count = thresholdMonitor != null
                    ? thresholdMonitor.evaluateAllCompanyMaterials(company, branch, "MANUAL_SCAN", contextService.currentUsername())
                    : 0;
            return ResponseEntity.ok(Map.of("evaluatedCount", count));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/materials/{id}/adjust")
    public ResponseEntity<?> adjustMaterialStock(
            @PathVariable Long id,
            @RequestBody Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.ADJUST_STOCK);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            boolean isAdmin = contextService.isCurrentUserCompanyAdmin()
                    || contextService.hasPermission(InventoryPermission.ALLOW_NEGATIVE_STOCK);
            return ResponseEntity.ok(materialService.adjustMaterialStock(
                    company, branch, id, payload, contextService.currentUsername(), isAdmin));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PatchMapping("/materials/{id}/status")
    public ResponseEntity<?> toggleStatus(@PathVariable Long id, @RequestBody Map<String, Boolean> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_MATERIALS);
            Company company = contextService.requireCompany();
            boolean active = Boolean.TRUE.equals(payload.get("isActive"));
            return ResponseEntity.ok(materialService.toggleMaterialActive(company, id, active));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
