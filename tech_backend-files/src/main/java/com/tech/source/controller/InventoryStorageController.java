package com.tech.source.controller;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.service.InventoryContextService;
import com.tech.source.service.InventoryPermission;
import com.tech.source.service.InventoryStorageService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/inventory/storage")
public class InventoryStorageController {

    private final InventoryContextService contextService;
    private final InventoryStorageService storageService;

    public InventoryStorageController(InventoryContextService contextService, InventoryStorageService storageService) {
        this.contextService = contextService;
        this.storageService = storageService;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<?> dashboard(
            @RequestParam(required = false) Long branchId,
            @RequestParam(defaultValue = "false") boolean includeArchived) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.getDashboard(company, branchId, includeArchived));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/locations")
    public ResponseEntity<?> listLocations(
            @RequestParam(required = false) Long branchId,
            @RequestParam(defaultValue = "false") boolean includeArchived) {
        try {
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.listLocations(company, branchId, includeArchived));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/locations/lookup")
    public ResponseEntity<?> lookupByBarcode(@RequestParam String barcode) {
        try {
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.lookupByBarcode(company, barcode));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/locations")
    public ResponseEntity<?> createLocation(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_STORAGE);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(storageService.saveLocation(company, branch, null, payload));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/locations/{id}")
    public ResponseEntity<?> updateLocation(@PathVariable Long id, @RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_STORAGE);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(storageService.saveLocation(company, branch, id, payload));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PatchMapping("/locations/{id}/status")
    public ResponseEntity<?> toggleStatus(@PathVariable Long id, @RequestBody Map<String, Boolean> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_STORAGE);
            Company company = contextService.requireCompany();
            boolean active = Boolean.TRUE.equals(payload.get("isActive"));
            return ResponseEntity.ok(storageService.toggleLocationActive(company, id, active));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/locations/{id}")
    public ResponseEntity<?> archiveLocation(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_STORAGE);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.archiveLocation(company, id));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/locations/{locationId}/assign-material")
    public ResponseEntity<?> assignMaterial(
            @PathVariable Long locationId,
            @RequestBody Map<String, Long> payload,
            HttpServletRequest request) {
        try {
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            storageService.assignMaterialToLocation(company, branch, locationId, payload.get("materialId"));
            return ResponseEntity.ok(Map.of("status", "assigned"));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/locations/{locationId}/history")
    public ResponseEntity<?> locationHistory(@PathVariable Long locationId) {
        try {
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.listLocationHistory(company, locationId));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/materials/{materialId}/history")
    public ResponseEntity<?> materialHistory(@PathVariable Long materialId) {
        try {
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.listMaterialHistory(company, materialId));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/movements")
    public ResponseEntity<?> listMovements(
            @RequestParam(required = false) Long locationId,
            @RequestParam(required = false) Long materialId,
            @RequestParam(required = false) String movementType,
            @RequestParam(required = false) Long branchId) {
        try {
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.listMovements(company, locationId, materialId, movementType, branchId));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/transfers")
    public ResponseEntity<?> listTransfers(@RequestParam(required = false) Long branchId) {
        try {
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(storageService.listTransfers(company, branchId));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/transfers")
    public ResponseEntity<?> createTransfer(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.TRANSFER_STOCK);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(storageService.transferStock(company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
