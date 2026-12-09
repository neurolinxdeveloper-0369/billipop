package com.tech.source.controller;

import com.tech.source.model.Company;
import com.tech.source.service.DishImageService;
import com.tech.source.service.InventoryContextService;
import com.tech.source.service.InventoryPermission;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/inventory/dish-images")
public class InventoryDishImageController {

    private final InventoryContextService contextService;
    private final DishImageService dishImageService;

    public InventoryDishImageController(
            InventoryContextService contextService,
            DishImageService dishImageService) {
        this.contextService = contextService;
        this.dishImageService = dishImageService;
    }

    @GetMapping
    public ResponseEntity<?> listDishImageMappings() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(dishImageService.listDishImageMappings(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/{dishId}")
    public ResponseEntity<?> getDishImageMapping(@PathVariable Long dishId) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(dishImageService.getDishImageMapping(contextService.requireCompany(), dishId));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/suggest")
    public ResponseEntity<?> suggestDishImages(
            @RequestParam(required = false) Long dishId,
            @RequestParam(required = false) String dishName,
            @RequestParam(required = false) String category) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(dishImageService.suggestCandidatesForDish(
                    contextService.requireCompany(), dishId, dishName, category));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping(value = "/{dishId}/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadDishImage(@PathVariable Long dishId, @RequestParam("file") MultipartFile file) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_DISH_IMAGES);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(dishImageService.uploadDishImage(
                    company, dishId, file, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/{dishId}/assign")
    public ResponseEntity<?> assignConfirmedExternalImage(@PathVariable Long dishId, @RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_DISH_IMAGES);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(dishImageService.assignConfirmedExternalImage(
                    company, dishId, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/{dishId}")
    public ResponseEntity<?> removeDishImage(@PathVariable Long dishId) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_DISH_IMAGES);
            return ResponseEntity.ok(dishImageService.removeDishImage(
                    contextService.requireCompany(), dishId, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/{dishId}/history")
    public ResponseEntity<?> listDishImageHistory(@PathVariable Long dishId) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(dishImageService.listImageHistory(contextService.requireCompany(), dishId));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/{dishId}/restore/{historyId}")
    public ResponseEntity<?> restoreDishImage(@PathVariable Long dishId, @PathVariable Long historyId) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_DISH_IMAGES);
            return ResponseEntity.ok(dishImageService.restoreDishImage(
                    contextService.requireCompany(), dishId, historyId, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/sync-verified")
    public ResponseEntity<?> syncVerifiedImages(@RequestParam(defaultValue = "false") boolean retryMissing) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_DISH_IMAGES);
            return ResponseEntity.ok(dishImageService.syncVerifiedCatalogImages(
                    contextService.requireCompany(), contextService.currentUsername(), retryMissing));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }
}
