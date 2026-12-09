package com.tech.source.controller;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.service.InventoryAuditService;
import com.tech.source.service.InventoryContextService;
import com.tech.source.service.InventoryControlService;
import com.tech.source.service.InventoryPermission;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/inventory")
public class InventoryControlController {

    private final InventoryContextService contextService;
    private final InventoryControlService controlService;

    @Autowired(required = false)
    private InventoryAuditService auditService;

    public InventoryControlController(InventoryContextService contextService, InventoryControlService controlService) {
        this.contextService = contextService;
        this.controlService = controlService;
    }

    @GetMapping("/waste")
    public ResponseEntity<?> listWaste() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(controlService.listWaste(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/waste")
    public ResponseEntity<?> recordWaste(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.RECORD_WASTE);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(controlService.recordWaste(company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/variances")
    public ResponseEntity<?> listVariances(@RequestParam(required = false) String reviewStatus) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(controlService.listProductionVariances(contextService.requireCompany(), reviewStatus));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/variances/{id}/review")
    public ResponseEntity<?> reviewVariance(
            @PathVariable Long id,
            @RequestBody Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.REVIEW_VARIANCE);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(controlService.reviewProductionVariance(
                    company, branch, id, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/audits")
    public ResponseEntity<?> listAudits() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(controlService.listAudits(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/audits")
    public ResponseEntity<?> applyCycleCount(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.ADJUST_STOCK);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(controlService.applyCycleCount(company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/controls/movements")
    public ResponseEntity<?> listMovements() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(controlService.listMovements(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/controls/batches")
    public ResponseEntity<?> listBatches() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(controlService.listBatches(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/controls/summary")
    public ResponseEntity<?> getSummary(@RequestParam(defaultValue = "true") boolean includeDemo) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(includeDemo
                    ? controlService.getAlertsAndReportSummary(company)
                    : controlService.getAlertsAndReportSummary(company, false));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/controls/intelligence-report")
    public ResponseEntity<?> getIntelligenceReport(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Long dishId,
            @RequestParam(required = false) Long materialId,
            @RequestParam(required = false) Long vendorId) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(controlService.getIntelligenceReport(
                    company, branchId, startDate, endDate, categoryId, dishId, materialId, vendorId));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/controls/permissions")
    public ResponseEntity<?> getPermissions() {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("username", contextService.currentUsername());
        res.put("role", contextService.currentUserRoleName());
        res.put("permissions", contextService.getPermissionsForCurrentUser().stream().map(Enum::name).sorted().toList());
        return ResponseEntity.ok(res);
    }

    @GetMapping("/controls/audit-logs")
    public ResponseEntity<?> getAuditLogs() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_FINANCIAL_REPORTS);
            Company company = contextService.requireCompany();
            return ResponseEntity.ok(auditService != null ? auditService.listAuditLogs(company) : java.util.List.of());
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }
}
