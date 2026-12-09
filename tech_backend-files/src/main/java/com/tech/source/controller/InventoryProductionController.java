package com.tech.source.controller;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.service.IngredientMappingService;
import com.tech.source.service.InventoryContextService;
import com.tech.source.service.InventoryPermission;
import com.tech.source.service.InventoryRecipeProductionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/inventory")
public class InventoryProductionController {

    private final InventoryContextService contextService;
    private final InventoryRecipeProductionService recipeProductionService;

    @Autowired(required = false)
    private IngredientMappingService ingredientMappingService;

    public InventoryProductionController(
            InventoryContextService contextService,
            InventoryRecipeProductionService recipeProductionService) {
        this.contextService = contextService;
        this.recipeProductionService = recipeProductionService;
    }

    @GetMapping("/recipes")
    public ResponseEntity<?> listRecipes() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(recipeProductionService.listRecipes(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/recipes/dish-catalog")
    public ResponseEntity<?> listDishCatalog() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(recipeProductionService.listDishCatalog(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/recipes/{id}/versions")
    public ResponseEntity<?> listRecipeVersions(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(recipeProductionService.listRecipeVersions(contextService.requireCompany(), id));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", extractReadableError(e)));
        }
    }

    @GetMapping("/recipes/{id}/scale")
    public ResponseEntity<?> scaleRecipe(@PathVariable Long id, @RequestParam BigDecimal quantity) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(recipeProductionService.scaleRecipe(contextService.requireCompany(), id, quantity));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", extractReadableError(e)));
        }
    }

    @GetMapping("/recipes/dish-estimate/{dishId}")
    public ResponseEntity<?> scaleDishEstimate(@PathVariable Long dishId, @RequestParam BigDecimal quantity) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(recipeProductionService.scaleDishEstimate(contextService.requireCompany(), dishId, quantity));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", extractReadableError(e)));
        }
    }

    @PostMapping("/recipes/{id}/confirm")
    public ResponseEntity<?> confirmRecipe(@PathVariable Long id, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_RECIPES);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.confirmRecipe(
                    company, branch, id, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/recipes/{id}/approve")
    public ResponseEntity<?> approveRecipe(@PathVariable Long id, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.APPROVE_RECIPES);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.approveRecipe(
                    company, branch, id, contextService.currentUsername(), true));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/recipes/items/{itemId}/map-material")
    public ResponseEntity<?> mapRecipeIngredientMaterial(
            @PathVariable Long itemId,
            @RequestBody Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_RECIPES);
            if (ingredientMappingService == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Ingredient mapping service unavailable."));
            }
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(ingredientMappingService.mapRecipeItemMaterial(
                    company, branch, itemId, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", extractReadableError(e)));
        }
    }

    @PostMapping("/recipes")
    public ResponseEntity<?> saveRecipe(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_RECIPES);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.saveRecipe(
                    company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", extractReadableError(e)));
        }
    }

    @DeleteMapping("/recipes/{id}")
    public ResponseEntity<?> deactivateRecipe(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_RECIPES);
            recipeProductionService.deactivateRecipe(contextService.requireCompany(), id);
            return ResponseEntity.ok(Map.of("status", "deactivated"));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", extractReadableError(e)));
        }
    }

    @GetMapping("/production")
    public ResponseEntity<?> listProduction() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(recipeProductionService.listProductionBatches(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/production/dish-stocks")
    public ResponseEntity<?> listDishStocks() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(recipeProductionService.listDishStocks(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/production")
    public ResponseEntity<?> createProduction(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_PRODUCTION);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.createProductionBatch(
                    company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/production/{id}/start")
    public ResponseEntity<?> startProduction(@PathVariable Long id, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_PRODUCTION);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.startProductionBatch(
                    company, branch, id, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/production/{id}/confirm")
    public ResponseEntity<?> confirmProduction(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_PRODUCTION);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.confirmProductionBatch(
                    company, branch, id, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/production/{id}/actual-usage")
    public ResponseEntity<?> recordActualUsage(
            @PathVariable Long id,
            @RequestBody Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_PRODUCTION);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.recordActualUsage(
                    company, branch, id, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/production/{id}/cancel")
    public ResponseEntity<?> cancelProduction(@PathVariable Long id, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_PRODUCTION);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(recipeProductionService.cancelProductionBatch(
                    company, branch, id, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("message", extractReadableError(e)));
        }
    }

    private String extractReadableError(Exception e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String msg = root.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : e.getClass().getSimpleName();
    }
}
