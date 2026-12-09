package com.tech.source.controller;

import com.tech.source.model.Branch;
import com.tech.source.model.Company;
import com.tech.source.service.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

@RestController
@RequestMapping("/api/inventory/procurement")
public class InventoryProcurementController {

    private final InventoryContextService contextService;
    private final InventoryProcurementService procurementService;

    @Autowired(required = false)
    private WhatsAppNotificationService whatsAppService;

    @Autowired(required = false)
    private InvoiceOcrService invoiceOcrService;

    public InventoryProcurementController(InventoryContextService contextService, InventoryProcurementService procurementService) {
        this.contextService = contextService;
        this.procurementService = procurementService;
    }

    @GetMapping("/vendors")
    public ResponseEntity<?> listVendors() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(procurementService.listVendors(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/vendors")
    public ResponseEntity<?> createVendor(@RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_VENDORS);
            return ResponseEntity.ok(procurementService.saveVendor(contextService.requireCompany(), null, payload));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/vendors/{id}")
    public ResponseEntity<?> updateVendor(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_VENDORS);
            return ResponseEntity.ok(procurementService.saveVendor(contextService.requireCompany(), id, payload));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PatchMapping("/vendors/{id}/status")
    public ResponseEntity<?> toggleVendorStatus(@PathVariable Long id, @RequestBody Map<String, Boolean> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_VENDORS);
            return ResponseEntity.ok(procurementService.toggleVendorActive(
                    contextService.requireCompany(), id, Boolean.TRUE.equals(payload.get("isActive"))));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/vendor-prices")
    public ResponseEntity<?> listVendorPrices() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(procurementService.listVendorPrices(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/vendor-prices")
    public ResponseEntity<?> upsertVendorPrice(@RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.MANAGE_VENDORS);
            return ResponseEntity.ok(procurementService.upsertVendorPrice(contextService.requireCompany(), payload));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/purchase-orders")
    public ResponseEntity<?> listPurchaseOrders() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(procurementService.listPurchaseOrders(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/purchase-orders/{id}/history")
    public ResponseEntity<?> listPoHistory(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(procurementService.listPoHistory(contextService.requireCompany(), id));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/purchase-orders")
    public ResponseEntity<?> createPurchaseOrder(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.CREATE_PO);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(procurementService.createPurchaseOrder(company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/purchase-orders/{id}")
    public ResponseEntity<?> revisePurchaseOrder(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.CREATE_PO);
            return ResponseEntity.ok(procurementService.revisePurchaseOrder(
                    contextService.requireCompany(), id, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/purchase-orders/{id}/approve")
    public ResponseEntity<?> approvePurchaseOrder(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.APPROVE_PO);
            return ResponseEntity.ok(procurementService.approvePurchaseOrder(
                    contextService.requireCompany(), id, contextService.currentUsername(), true));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/purchase-orders/{id}/reject")
    public ResponseEntity<?> rejectPurchaseOrder(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.APPROVE_PO);
            String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : null;
            return ResponseEntity.ok(procurementService.rejectPurchaseOrder(
                    contextService.requireCompany(), id, reason, contextService.currentUsername(), true));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/auto-po")
    public ResponseEntity<?> createAutoPurchaseOrders(
            @RequestBody(required = false) Map<String, Object> payload,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.CREATE_PO);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            String initialStatus = payload != null && payload.get("initialStatus") != null
                    ? String.valueOf(payload.get("initialStatus")).trim().toUpperCase()
                    : "PENDING_APPROVAL";
            Long fallbackVendorId = payload != null && payload.get("vendorId") != null && !String.valueOf(payload.get("vendorId")).isBlank()
                    ? Long.parseLong(String.valueOf(payload.get("vendorId")).trim())
                    : (payload != null && payload.get("fallbackVendorId") != null && !String.valueOf(payload.get("fallbackVendorId")).isBlank()
                            ? Long.parseLong(String.valueOf(payload.get("fallbackVendorId")).trim())
                            : null);
            boolean includeDemo = payload != null && Boolean.TRUE.equals(payload.get("includeDemo"));
            boolean includeUnconfiguredOut = payload != null && Boolean.TRUE.equals(payload.get("includeUnconfiguredOutOfStock"));
            java.util.List<Long> materialIds = null;
            if (payload != null && payload.get("materialIds") instanceof java.util.List<?> rawIds) {
                materialIds = rawIds.stream()
                        .filter(java.util.Objects::nonNull)
                        .map(v -> Long.parseLong(String.valueOf(v).trim()))
                        .toList();
            }
            return ResponseEntity.ok(procurementService.createAutoPurchaseOrders(
                    company, branch, contextService.currentUsername(), initialStatus,
                    fallbackVendorId, includeDemo, includeUnconfiguredOut, materialIds));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/purchase-orders/{id}/recalculate")
    public ResponseEntity<?> recalculatePurchaseOrder(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.APPROVE_PO);
            return ResponseEntity.ok(procurementService.recalculatePurchaseOrder(
                    contextService.requireCompany(), id, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/purchase-orders/{id}/cancel")
    public ResponseEntity<?> cancelPurchaseOrder(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.CREATE_PO);
            String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : "Cancelled";
            return ResponseEntity.ok(procurementService.cancelPurchaseOrder(
                    contextService.requireCompany(), id, reason, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/purchase-orders/{id}/whatsapp")
    public ResponseEntity<?> sendPoViaWhatsApp(@PathVariable Long id, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.SEND_WHATSAPP);
            if (whatsAppService == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "WhatsApp service unavailable."));
            }
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(whatsAppService.sendPurchaseOrderToVendor(company, branch, id, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/whatsapp-logs")
    public ResponseEntity<?> listWhatsAppLogs(@RequestParam(required = false) Long poId) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            if (whatsAppService == null) {
                return ResponseEntity.ok(java.util.List.of());
            }
            return ResponseEntity.ok(whatsAppService.listLogs(contextService.requireCompany(), poId));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/whatsapp-logs/{logId}/retry")
    public ResponseEntity<?> retryWhatsApp(@PathVariable Long logId) {
        try {
            contextService.requirePermission(InventoryPermission.SEND_WHATSAPP);
            if (whatsAppService == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "WhatsApp service unavailable."));
            }
            return ResponseEntity.ok(whatsAppService.retryMessage(contextService.requireCompany(), logId, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/invoices")
    public ResponseEntity<?> listInvoices() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            if (invoiceOcrService == null) {
                return ResponseEntity.ok(java.util.List.of());
            }
            return ResponseEntity.ok(invoiceOcrService.listInvoices(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping(value = "/invoices/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadInvoice(
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) Long purchaseOrderId,
            @RequestParam(required = false) Long vendorId,
            @RequestParam(defaultValue = "AUTOMATIC") String verificationMode,
            @RequestParam(required = false) String ocrTextOverride,
            HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.UPLOAD_INVOICE);
            if (invoiceOcrService == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Invoice OCR service unavailable."));
            }
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(invoiceOcrService.uploadAndParseInvoice(
                    company, branch, file, purchaseOrderId, vendorId, verificationMode, ocrTextOverride, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/invoices/{id}/verify")
    public ResponseEntity<?> verifyInvoice(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.UPLOAD_INVOICE);
            if (invoiceOcrService == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Invoice OCR service unavailable."));
            }
            boolean canApproveDiscrepancy = contextService.hasPermission(InventoryPermission.VERIFY_INVOICE_DISCREPANCY);
            return ResponseEntity.ok(invoiceOcrService.verifyOrEditInvoice(
                    contextService.requireCompany(), id, payload, contextService.currentUsername(), canApproveDiscrepancy));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/invoices/{id}/file")
    public ResponseEntity<?> downloadInvoiceFile(@PathVariable Long id) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            if (invoiceOcrService == null) {
                return ResponseEntity.notFound().build();
            }
            Company company = contextService.requireCompany();
            Path path = invoiceOcrService.resolveAuthorizedFilePath(company, id);
            if (!Files.exists(path)) {
                return ResponseEntity.notFound().build();
            }
            Resource resource = new UrlResource(path.toUri());
            String contentType = Files.probeContentType(path);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType != null ? contentType : MediaType.APPLICATION_OCTET_STREAM_VALUE))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + path.getFileName().toString() + "\"")
                    .body(resource);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/goods-receipts")
    public ResponseEntity<?> listGoodsReceipts() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_INVENTORY);
            return ResponseEntity.ok(procurementService.listGoodsReceipts(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/goods-receipts")
    public ResponseEntity<?> receiveGoods(@RequestBody Map<String, Object> payload, HttpServletRequest request) {
        try {
            contextService.requirePermission(InventoryPermission.RECEIVE_GOODS);
            Company company = contextService.requireCompany();
            Branch branch = contextService.resolveBranch(company, request);
            return ResponseEntity.ok(procurementService.receiveGoods(company, branch, payload, contextService.currentUsername()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/payments")
    public ResponseEntity<?> listPayments() {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_FINANCIAL_REPORTS);
            return ResponseEntity.ok(procurementService.listVendorPayments(contextService.requireCompany()));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/payments")
    public ResponseEntity<?> recordPayment(@RequestBody Map<String, Object> payload) {
        try {
            contextService.requirePermission(InventoryPermission.VIEW_FINANCIAL_REPORTS);
            return ResponseEntity.ok(procurementService.recordVendorPayment(contextService.requireCompany(), payload));
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("message", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
