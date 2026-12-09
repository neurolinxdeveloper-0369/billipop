package com.tech.source.service;

import com.tech.source.model.*;
import com.tech.source.repository.*;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles secure vendor invoice uploads, PDF/OCR text extraction, PO line matching,
 * discrepancy detection, duplicate prevention, and manual/automatic verification.
 * SECURITY RULE: Uploading or verifying an invoice NEVER directly updates inventory stock.
 */
@Service
public class InvoiceOcrService {

    private static final long MAX_FILE_SIZE_BYTES = 15L * 1024L * 1024L;
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "application/pdf", "image/png", "image/jpeg", "image/jpg", "image/webp"
    );

    private static final Pattern INV_NO_PATTERN = Pattern.compile("(?i)Invoice\\s*(?:Number|No\\.?|#)\\s*[:\\-]?\\s*([A-Z0-9\\-_/]+)");
    private static final Pattern PO_REF_PATTERN = Pattern.compile("(?i)(?:PO\\s*(?:Reference|Ref|No\\.?|Number|#)|Order\\s*Ref)\\s*[:\\-]?\\s*([A-Z0-9\\-_/]+)");
    private static final Pattern VENDOR_PATTERN = Pattern.compile("(?i)(?:Vendor|Supplier|From)\\s*[:\\-]\\s*(.+)");
    private static final Pattern GSTIN_PATTERN = Pattern.compile("(?i)GSTIN\\s*[:\\-]?\\s*([0-9A-Z]{15})");
    private static final Pattern DATE_PATTERN = Pattern.compile("(?i)(?:Invoice\\s*Date|Date)\\s*[:\\-]?\\s*(\\d{2,4}[\\-/]\\d{2}[\\-/]\\d{2,4})");
    private static final Pattern SUBTOTAL_PATTERN = Pattern.compile("(?i)Subtotal\\s*[:\\-]?\\s*(?:Rs\\.?|INR|₹)?\\s*([0-9,]+(?:\\.[0-9]{1,2})?)");
    private static final Pattern TAX_PATTERN = Pattern.compile("(?i)(?:Total\\s*Tax|GST|Tax(?:es)?|CGST\\s*\\+\\s*SGST)\\s*[:\\-]?\\s*(?:Rs\\.?|INR|₹)?\\s*([0-9,]+(?:\\.[0-9]{1,2})?)");
    private static final Pattern OTHER_CHARGES_PATTERN = Pattern.compile("(?i)(?:Other\\s*Charges|Freight|Shipping|Delivery\\s*Fee)\\s*[:\\-]?\\s*(?:Rs\\.?|INR|₹)?\\s*([0-9,]+(?:\\.[0-9]{1,2})?)");
    private static final Pattern GRAND_TOTAL_PATTERN = Pattern.compile("(?i)(?:Grand\\s*Total|Total\\s*Amount|Net\\s*Payable|Invoice\\s*Total)\\s*[:\\-]?\\s*(?:Rs\\.?|INR|₹)?\\s*([0-9,]+(?:\\.[0-9]{1,2})?)");
    private static final Pattern LINE_ITEM_PATTERN = Pattern.compile(
            "^([A-Za-z][A-Za-z0-9\\s\\-()/&,\\.]{1,80}?)\\s+([0-9]+(?:\\.[0-9]+)?)\\s+([A-Za-z]{1,15})\\s+([0-9,]+(?:\\.[0-9]+)?)\\s+([0-9,]+(?:\\.[0-9]+)?)$"
    );

    private final InvVendorInvoiceRepository invoiceRepository;
    private final InvVendorRepository vendorRepository;
    private final InvPurchaseOrderRepository poRepository;
    private final InvMaterialRepository materialRepository;

    @Autowired(required = false)
    private InventoryAuditService auditService;

    @Value("${erp.upload.invoice-dir:uploads/invoices}")
    private String uploadDir = "uploads/invoices";

    public InvoiceOcrService(
            InvVendorInvoiceRepository invoiceRepository,
            InvVendorRepository vendorRepository,
            InvPurchaseOrderRepository poRepository,
            InvMaterialRepository materialRepository) {
        this.invoiceRepository = invoiceRepository;
        this.vendorRepository = vendorRepository;
        this.poRepository = poRepository;
        this.materialRepository = materialRepository;
    }

    void setUploadDir(String dir) {
        this.uploadDir = dir;
    }

    public List<Map<String, Object>> listInvoices(Company company) {
        return invoiceRepository.findByCompanyOrderByCreatedAtDesc(company).stream()
                .map(this::toInvoiceDto).toList();
    }

    public Map<String, Object> getInvoice(Company company, Long invoiceId) {
        InvVendorInvoice inv = invoiceRepository.findByIdAndCompany(invoiceId, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor invoice not found"));
        return toInvoiceDto(inv);
    }

    public Path resolveAuthorizedFilePath(Company company, Long invoiceId) {
        InvVendorInvoice inv = invoiceRepository.findByIdAndCompany(invoiceId, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor invoice not found"));
        if (inv.getStoredFilePath() == null || inv.getStoredFilePath().isBlank()) {
            throw new IllegalArgumentException("No file stored for this invoice.");
        }
        return Paths.get(inv.getStoredFilePath());
    }

    @Transactional
    public Map<String, Object> uploadAndParseInvoice(
            Company company,
            Branch branch,
            MultipartFile file,
            Long purchaseOrderId,
            Long vendorId,
            String verificationMode,
            String ocrTextOverride,
            String actor) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Invoice file (PDF or image) is required.");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new IllegalArgumentException("Invoice file exceeds maximum allowed size (15 MB).");
        }
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase(Locale.ROOT) : "";
        String origName = file.getOriginalFilename() != null ? Paths.get(file.getOriginalFilename()).getFileName().toString() : "invoice";
        if (!ALLOWED_TYPES.contains(contentType) && !hasAllowedExtension(origName)) {
            throw new IllegalArgumentException("Unsupported invoice file type. Allowed: PDF, PNG, JPG, JPEG, WEBP.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read uploaded invoice file.");
        }
        validateMagicBytes(bytes, contentType, origName);

        String sha256 = sha256Hex(bytes);
        if (invoiceRepository.findByCompanyAndFileSha256(company, sha256).isPresent()) {
            throw new IllegalStateException("Duplicate invoice file rejected: this exact invoice file has already been uploaded.");
        }

        String rawText = (ocrTextOverride != null && !ocrTextOverride.isBlank())
                ? ocrTextOverride
                : extractTextFromFile(bytes, contentType, origName);

        ParsedInvoice parsed = parseInvoiceText(rawText);

        InvPurchaseOrder po = null;
        if (purchaseOrderId != null) {
            po = poRepository.findByIdAndCompany(purchaseOrderId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
        } else if (parsed.poReference != null) {
            po = poRepository.findByCompanyAndPoNumberIgnoreCase(company, parsed.poReference).orElse(null);
        }

        InvVendor vendor = null;
        if (vendorId != null) {
            vendor = vendorRepository.findByIdAndCompany(vendorId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Vendor not found"));
        } else if (po != null) {
            vendor = po.getVendor();
        } else if (parsed.vendorName != null) {
            vendor = vendorRepository.findByCompanyOrderByNameAsc(company).stream()
                    .filter(v -> v.getName() != null && v.getName().equalsIgnoreCase(parsed.vendorName))
                    .findFirst().orElse(null);
        }

        if (vendor != null && parsed.invoiceNumber != null && !parsed.invoiceNumber.isBlank()) {
            if (invoiceRepository.findByCompanyAndVendorAndInvoiceNumberIgnoreCase(company, vendor, parsed.invoiceNumber).isPresent()) {
                throw new IllegalStateException("Duplicate invoice rejected: invoice '" + parsed.invoiceNumber
                        + "' already exists for vendor " + vendor.getName());
            }
        }

        String storedPath = persistSecureFile(company.getId(), origName, bytes);

        String mode = "MANUAL".equalsIgnoreCase(verificationMode) ? "MANUAL" : "AUTOMATIC";

        InvVendorInvoice invoice = new InvVendorInvoice();
        invoice.setCompany(company);
        invoice.setBranch(branch != null ? branch : (po != null ? po.getBranch() : null));
        invoice.setVendor(vendor);
        invoice.setPurchaseOrder(po);
        invoice.setInvoiceNumber(parsed.invoiceNumber);
        invoice.setInvoiceDate(parsed.invoiceDate);
        invoice.setExtractedVendorName(parsed.vendorName);
        invoice.setExtractedGstin(parsed.gstin);
        invoice.setSubtotalAmount(parsed.subtotal);
        invoice.setTaxAmount(parsed.taxAmount);
        invoice.setOtherCharges(parsed.otherCharges);
        invoice.setTotalAmount(parsed.grandTotal);
        invoice.setPoTotalAmount(po != null ? po.getTotalAmount() : BigDecimal.ZERO);
        invoice.setTaxDifference(parsed.taxAmount);
        invoice.setVerificationMode(mode);
        invoice.setOriginalFilename(origName);
        invoice.setContentType(contentType);
        invoice.setFileSize(file.getSize());
        invoice.setStoredFilePath(storedPath);
        invoice.setFileSha256(sha256);
        invoice.setRawOcrText(rawText);
        invoice.setUploadedBy(actor);

        List<InvMaterial> companyMaterials = materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company);
        reconcileInvoiceItems(invoice, parsed.items, po, companyMaterials);

        invoice = invoiceRepository.save(invoice);
        if (auditService != null) {
            auditService.record(company, invoice.getBranch(), "INVOICE_OCR", "INVOICE_UPLOADED",
                    "VENDOR_INVOICE", invoice.getId(), actor, null,
                    "Uploaded vendor invoice " + (invoice.getInvoiceNumber() != null ? invoice.getInvoiceNumber() : origName)
                            + " (status=" + invoice.getStatus() + ", stock untouched)",
                    null, Map.of("status", invoice.getStatus(), "totalAmount", invoice.getTotalAmount()));
        }
        return toInvoiceDto(invoice);
    }

    @Transactional
    public Map<String, Object> verifyOrEditInvoice(
            Company company,
            Long invoiceId,
            Map<String, Object> payload,
            String actor,
            boolean canApproveDiscrepancy) {
        InvVendorInvoice invoice = invoiceRepository.findByIdAndCompany(invoiceId, company)
                .orElseThrow(() -> new IllegalArgumentException("Vendor invoice not found"));
        if ("RECEIVED".equals(invoice.getStatus())) {
            throw new IllegalStateException("Invoice is already linked to a completed goods receipt.");
        }

        if (payload.get("vendorId") != null && !String.valueOf(payload.get("vendorId")).isBlank()) {
            Long vid = Long.parseLong(String.valueOf(payload.get("vendorId")));
            invoice.setVendor(vendorRepository.findByIdAndCompany(vid, company)
                    .orElseThrow(() -> new IllegalArgumentException("Vendor not found")));
        }
        if (payload.get("purchaseOrderId") != null && !String.valueOf(payload.get("purchaseOrderId")).isBlank()) {
            Long poId = Long.parseLong(String.valueOf(payload.get("purchaseOrderId")));
            InvPurchaseOrder po = poRepository.findByIdAndCompany(poId, company)
                    .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
            invoice.setPurchaseOrder(po);
            invoice.setPoTotalAmount(po.getTotalAmount());
        }
        if (payload.get("invoiceNumber") != null && !String.valueOf(payload.get("invoiceNumber")).isBlank()) {
            String invNo = String.valueOf(payload.get("invoiceNumber")).trim();
            if (invoice.getVendor() != null) {
                invoiceRepository.findByCompanyAndVendorAndInvoiceNumberIgnoreCase(company, invoice.getVendor(), invNo)
                        .filter(other -> !other.getId().equals(invoice.getId()))
                        .ifPresent(dup -> {
                            throw new IllegalStateException("Duplicate invoice number '" + invNo + "' for vendor.");
                        });
            }
            invoice.setInvoiceNumber(invNo);
        }
        if (payload.get("invoiceDate") != null && !String.valueOf(payload.get("invoiceDate")).isBlank()) {
            invoice.setInvoiceDate(LocalDate.parse(String.valueOf(payload.get("invoiceDate")).trim()));
        }
        if (payload.get("taxAmount") != null) {
            invoice.setTaxAmount(new BigDecimal(String.valueOf(payload.get("taxAmount"))));
        }
        if (payload.get("otherCharges") != null) {
            invoice.setOtherCharges(new BigDecimal(String.valueOf(payload.get("otherCharges"))));
        }
        if (payload.get("totalAmount") != null) {
            invoice.setTotalAmount(new BigDecimal(String.valueOf(payload.get("totalAmount"))));
        }
        if (payload.get("verificationMode") != null) {
            invoice.setVerificationMode(String.valueOf(payload.get("verificationMode")).trim().toUpperCase(Locale.ROOT));
        }

        if (payload.get("items") instanceof List<?> itemList) {
            List<ParsedLineItem> editedLines = new ArrayList<>();
            for (Object obj : itemList) {
                if (obj instanceof Map<?, ?> row) {
                    String desc = row.get("extractedDescription") != null ? String.valueOf(row.get("extractedDescription")).trim() : "Item";
                    BigDecimal invQty = row.get("invoiceQty") != null && !String.valueOf(row.get("invoiceQty")).isBlank()
                            ? new BigDecimal(String.valueOf(row.get("invoiceQty"))) : BigDecimal.ZERO;
                    BigDecimal recQty = row.get("receivedQty") != null && !String.valueOf(row.get("receivedQty")).isBlank()
                            ? new BigDecimal(String.valueOf(row.get("receivedQty"))) : invQty;
                    BigDecimal rate = row.get("invoiceUnitPrice") != null && !String.valueOf(row.get("invoiceUnitPrice")).isBlank()
                            ? new BigDecimal(String.valueOf(row.get("invoiceUnitPrice"))) : BigDecimal.ZERO;
                    String unit = row.get("unit") != null ? String.valueOf(row.get("unit")).trim() : "";
                    Long matId = row.get("materialId") != null && !String.valueOf(row.get("materialId")).isBlank()
                            ? Long.parseLong(String.valueOf(row.get("materialId"))) : null;
                    editedLines.add(new ParsedLineItem(desc, invQty, recQty, unit, rate, invQty.multiply(rate).setScale(2, RoundingMode.HALF_UP), matId));
                }
            }
            invoice.getItems().clear();
            List<InvMaterial> companyMaterials = materialRepository.findByCompanyAndIsActiveTrueOrderByNameAsc(company);
            reconcileInvoiceItems(invoice, editedLines, invoice.getPurchaseOrder(), companyMaterials);
        }

        boolean approveDiscrepancy = Boolean.TRUE.equals(payload.get("approveDiscrepancy"));
        if (approveDiscrepancy) {
            if (!canApproveDiscrepancy) {
                throw new SecurityException("Only authorized Manager or Owner can approve invoice discrepancies.");
            }
            invoice.setStatus("VERIFIED");
            invoice.setVerifiedBy(actor);
            invoice.setVerifiedAt(LocalDateTime.now(ZoneOffset.UTC));
        } else if ("MATCHED".equals(invoice.getStatus())) {
            invoice.setStatus("VERIFIED");
            invoice.setVerifiedBy(actor);
            invoice.setVerifiedAt(LocalDateTime.now(ZoneOffset.UTC));
        }

        InvVendorInvoice saved = invoiceRepository.save(invoice);
        if (auditService != null) {
            auditService.record(company, saved.getBranch(), "INVOICE_OCR", "INVOICE_VERIFIED",
                    "VENDOR_INVOICE", saved.getId(), actor, null,
                    "Updated/verified invoice #" + saved.getId() + " -> " + saved.getStatus(), null, toInvoiceDto(saved));
        }
        return toInvoiceDto(saved);
    }

    private void reconcileInvoiceItems(
            InvVendorInvoice invoice,
            List<ParsedLineItem> parsedLines,
            InvPurchaseOrder po,
            List<InvMaterial> companyMaterials) {
        Map<Long, InvPurchaseOrderItem> poItemsByMatId = new LinkedHashMap<>();
        if (po != null) {
            for (InvPurchaseOrderItem pi : po.getItems()) {
                poItemsByMatId.put(pi.getMaterial().getId(), pi);
            }
        }
        Set<Long> matchedPoMatIds = new HashSet<>();
        List<String> discrepancies = new ArrayList<>();

        for (ParsedLineItem line : parsedLines) {
            InvMaterial matchedMat = null;
            if (line.explicitMaterialId != null) {
                matchedMat = materialRepository.findByIdAndCompany(line.explicitMaterialId, invoice.getCompany()).orElse(null);
            }
            if (matchedMat == null && po != null) {
                for (InvPurchaseOrderItem pi : po.getItems()) {
                    if (namesMatch(pi.getMaterial().getName(), line.description)) {
                        matchedMat = pi.getMaterial();
                        break;
                    }
                }
            }
            if (matchedMat == null) {
                for (InvMaterial m : companyMaterials) {
                    if (namesMatch(m.getName(), line.description)) {
                        matchedMat = m;
                        break;
                    }
                }
            }

            InvVendorInvoiceItem item = new InvVendorInvoiceItem();
            item.setVendorInvoice(invoice);
            item.setMaterial(matchedMat);
            item.setExtractedDescription(line.description);
            item.setInvoiceQty(line.invoiceQty);
            item.setReceivedQty(line.receivedQty != null ? line.receivedQty : line.invoiceQty);
            item.setUnit(line.unit);
            item.setInvoiceUnitPrice(line.unitPrice);
            item.setLineTotal(line.lineTotal);
            item.setManuallyMapped(line.explicitMaterialId != null);

            if (matchedMat != null && poItemsByMatId.containsKey(matchedMat.getId())) {
                InvPurchaseOrderItem poItem = poItemsByMatId.get(matchedMat.getId());
                matchedPoMatIds.add(matchedMat.getId());
                BigDecimal poRemaining = poItem.getOrderedQty().subtract(poItem.getReceivedQty()).max(BigDecimal.ZERO);
                BigDecimal poQty = poRemaining.compareTo(BigDecimal.ZERO) > 0 ? poRemaining : poItem.getOrderedQty();
                item.setPoQty(poQty);
                item.setPoUnitPrice(poItem.getUnitPrice());
                BigDecimal diff = line.invoiceQty.subtract(poQty);
                item.setDifferenceQty(diff);

                boolean qtyMatch = diff.abs().compareTo(new BigDecimal("0.001")) <= 0;
                boolean priceMatch = line.unitPrice.subtract(poItem.getUnitPrice()).abs().compareTo(new BigDecimal("0.01")) <= 0;

                if (!qtyMatch) {
                    item.setMatchStatus(diff.compareTo(BigDecimal.ZERO) < 0 ? "SHORT_DELIVERY" : "EXCESS_DELIVERY");
                    discrepancies.add(matchedMat.getName() + ": PO=" + poQty + ", Inv=" + line.invoiceQty + " (" + diff + ")");
                } else if (!priceMatch) {
                    item.setMatchStatus("PRICE_DIFFERENCE");
                    discrepancies.add(matchedMat.getName() + ": price diff PO=" + poItem.getUnitPrice() + ", Inv=" + line.unitPrice);
                } else {
                    item.setMatchStatus("MATCHED");
                }
            } else if (po != null) {
                item.setPoQty(BigDecimal.ZERO);
                item.setDifferenceQty(line.invoiceQty);
                item.setMatchStatus(matchedMat != null ? "EXTRA_ITEM" : "UNMATCHED");
                discrepancies.add("Extra/Unmatched line: " + line.description + " (" + line.invoiceQty + ")");
            } else {
                item.setPoQty(BigDecimal.ZERO);
                item.setDifferenceQty(BigDecimal.ZERO);
                item.setMatchStatus(matchedMat != null ? "MATCHED" : "UNMATCHED");
                if (matchedMat == null) {
                    discrepancies.add("Unmapped material: " + line.description);
                }
            }

            invoice.getItems().add(item);
        }

        if (po != null) {
            for (InvPurchaseOrderItem poItem : po.getItems()) {
                if (!matchedPoMatIds.contains(poItem.getMaterial().getId())) {
                    InvVendorInvoiceItem missing = new InvVendorInvoiceItem();
                    missing.setVendorInvoice(invoice);
                    missing.setMaterial(poItem.getMaterial());
                    missing.setExtractedDescription(poItem.getMaterial().getName());
                    missing.setPoQty(poItem.getOrderedQty());
                    missing.setInvoiceQty(BigDecimal.ZERO);
                    missing.setReceivedQty(BigDecimal.ZERO);
                    missing.setDifferenceQty(poItem.getOrderedQty().negate());
                    missing.setUnit(poItem.getMaterial().getPurchaseUnit());
                    missing.setPoUnitPrice(poItem.getUnitPrice());
                    missing.setInvoiceUnitPrice(BigDecimal.ZERO);
                    missing.setLineTotal(BigDecimal.ZERO);
                    missing.setMatchStatus("MISSING_ITEM");
                    invoice.getItems().add(missing);
                    discrepancies.add("Missing from invoice: " + poItem.getMaterial().getName() + " (PO=" + poItem.getOrderedQty() + ")");
                }
            }
        }

        if (invoice.getItems().isEmpty()) {
            discrepancies.add("No line items detected by OCR; manual verification required.");
        }

        if (discrepancies.isEmpty()) {
            invoice.setStatus("MATCHED");
            invoice.setDiscrepancySummary("All items matched");
        } else {
            invoice.setStatus("DISCREPANCY_REVIEW");
            invoice.setDiscrepancySummary(String.join("; ", discrepancies));
        }
    }

    String extractTextFromFile(byte[] bytes, String contentType, String filename) {
        if ("application/pdf".equals(contentType) || filename.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            try (PDDocument doc = PDDocument.load(bytes)) {
                PDFTextStripper stripper = new PDFTextStripper();
                return stripper.getText(doc);
            } catch (IOException e) {
                throw new IllegalArgumentException("Unable to read PDF invoice: " + e.getMessage());
            }
        }
        // For images, try system tesseract if available; otherwise return empty so manual verification handles it
        return tryTesseractOcr(bytes, filename);
    }

    private String tryTesseractOcr(byte[] bytes, String filename) {
        Path tmp = null;
        try {
            String ext = filename.contains(".") ? filename.substring(filename.lastIndexOf('.')) : ".png";
            tmp = Files.createTempFile("billipop-ocr-", ext);
            Files.write(tmp, bytes);
            Process p = new ProcessBuilder("tesseract", tmp.toAbsolutePath().toString(), "stdout")
                    .redirectErrorStream(true).start();
            if (p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0) {
                return new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
            // Tesseract binary not installed — UI falls back to manual verification mode seamlessly
        } finally {
            if (tmp != null) {
                try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
            }
        }
        return "";
    }

    ParsedInvoice parseInvoiceText(String rawText) {
        ParsedInvoice parsed = new ParsedInvoice();
        if (rawText == null || rawText.isBlank()) {
            return parsed;
        }
        String normalized = rawText.replace("\r\n", "\n").replace("\r", "\n");

        parsed.vendorName = matchFirst(VENDOR_PATTERN, normalized);
        parsed.gstin = matchFirst(GSTIN_PATTERN, normalized);
        parsed.invoiceNumber = matchFirst(INV_NO_PATTERN, normalized);
        parsed.poReference = matchFirst(PO_REF_PATTERN, normalized);

        String dateStr = matchFirst(DATE_PATTERN, normalized);
        if (dateStr != null) {
            parsed.invoiceDate = parseFlexibleDate(dateStr);
        }

        parsed.subtotal = parseDecimal(matchFirst(SUBTOTAL_PATTERN, normalized));
        parsed.taxAmount = parseDecimal(matchFirst(TAX_PATTERN, normalized));
        parsed.otherCharges = parseDecimal(matchFirst(OTHER_CHARGES_PATTERN, normalized));
        parsed.grandTotal = parseDecimal(matchFirst(GRAND_TOTAL_PATTERN, normalized));

        for (String line : normalized.split("\n")) {
            String trimmed = line.trim().replaceAll("\\s{2,}", " ");
            if (trimmed.isEmpty()) continue;
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (lower.startsWith("item") || lower.startsWith("description") || lower.startsWith("subtotal")
                    || lower.startsWith("grand total") || lower.startsWith("tax")) {
                continue;
            }
            Matcher m = LINE_ITEM_PATTERN.matcher(trimmed);
            if (m.matches()) {
                String desc = m.group(1).trim();
                BigDecimal qty = parseDecimal(m.group(2));
                String unit = m.group(3).trim();
                BigDecimal rate = parseDecimal(m.group(4));
                BigDecimal amt = parseDecimal(m.group(5));
                parsed.items.add(new ParsedLineItem(desc, qty, qty, unit, rate, amt, null));
            }
        }

        if (parsed.grandTotal.compareTo(BigDecimal.ZERO) == 0 && !parsed.items.isEmpty()) {
            BigDecimal sum = parsed.items.stream().map(i -> i.lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
            parsed.subtotal = sum;
            parsed.grandTotal = sum.add(parsed.taxAmount).add(parsed.otherCharges);
        }
        return parsed;
    }

    private String persistSecureFile(Long companyId, String originalName, byte[] bytes) {
        try {
            Path dir = Paths.get(uploadDir, "company-" + companyId).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            String safeExt = originalName.contains(".") ? originalName.substring(originalName.lastIndexOf('.')).replaceAll("[^a-zA-Z0-9.]", "") : ".bin";
            Path target = dir.resolve(UUID.randomUUID() + safeExt);
            Files.write(target, bytes);
            return target.toString();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to store invoice file securely: " + e.getMessage());
        }
    }

    private static void validateMagicBytes(byte[] bytes, String contentType, String filename) {
        if (bytes.length < 4) {
            throw new IllegalArgumentException("Uploaded invoice file is empty or corrupt.");
        }
        String lowerName = filename.toLowerCase(Locale.ROOT);
        if ("application/pdf".equals(contentType) || lowerName.endsWith(".pdf")) {
            if (!(bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F')) {
                throw new IllegalArgumentException("Invalid PDF signature.");
            }
        } else if ("image/png".equals(contentType) || lowerName.endsWith(".png")) {
            if (!((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G')) {
                throw new IllegalArgumentException("Invalid PNG signature.");
            }
        } else if ("image/jpeg".equals(contentType) || "image/jpg".equals(contentType) || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) {
            if (!((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8)) {
                throw new IllegalArgumentException("Invalid JPEG signature.");
            }
        }
    }

    private static boolean hasAllowedExtension(String name) {
        String l = name.toLowerCase(Locale.ROOT);
        return l.endsWith(".pdf") || l.endsWith(".png") || l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".webp");
    }

    private static boolean namesMatch(String a, String b) {
        if (a == null || b == null) return false;
        String na = a.trim().toLowerCase(Locale.ROOT);
        String nb = b.trim().toLowerCase(Locale.ROOT);
        return na.equals(nb) || na.contains(nb) || nb.contains(na);
    }

    private static String matchFirst(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    private static BigDecimal parseDecimal(String val) {
        if (val == null || val.isBlank()) return BigDecimal.ZERO;
        try {
            return new BigDecimal(val.replace(",", "").trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private static LocalDate parseFlexibleDate(String s) {
        for (String fmt : List.of("dd-MM-yyyy", "yyyy-MM-dd", "dd/MM/yyyy", "MM/dd/yyyy")) {
            try {
                return LocalDate.parse(s.trim(), DateTimeFormatter.ofPattern(fmt));
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    public Map<String, Object> toInvoiceDto(InvVendorInvoice inv) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", inv.getId());
        dto.put("vendorId", inv.getVendor() != null ? inv.getVendor().getId() : null);
        dto.put("vendorName", inv.getVendor() != null ? inv.getVendor().getName() : inv.getExtractedVendorName());
        dto.put("purchaseOrderId", inv.getPurchaseOrder() != null ? inv.getPurchaseOrder().getId() : null);
        dto.put("poNumber", inv.getPurchaseOrder() != null ? inv.getPurchaseOrder().getPoNumber() : null);
        dto.put("invoiceNumber", inv.getInvoiceNumber());
        dto.put("invoiceDate", inv.getInvoiceDate());
        dto.put("extractedVendorName", inv.getExtractedVendorName());
        dto.put("extractedGstin", inv.getExtractedGstin());
        dto.put("subtotalAmount", inv.getSubtotalAmount());
        dto.put("taxAmount", inv.getTaxAmount());
        dto.put("otherCharges", inv.getOtherCharges());
        dto.put("totalAmount", inv.getTotalAmount());
        dto.put("poTotalAmount", inv.getPoTotalAmount());
        dto.put("taxDifference", inv.getTaxDifference());
        dto.put("verificationMode", inv.getVerificationMode());
        dto.put("status", inv.getStatus());
        dto.put("originalFilename", inv.getOriginalFilename());
        dto.put("discrepancySummary", inv.getDiscrepancySummary());
        dto.put("uploadedBy", inv.getUploadedBy());
        dto.put("verifiedBy", inv.getVerifiedBy());
        dto.put("verifiedAt", inv.getVerifiedAt());
        dto.put("createdAt", inv.getCreatedAt());
        dto.put("items", inv.getItems().stream().map(i -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", i.getId());
            row.put("materialId", i.getMaterial() != null ? i.getMaterial().getId() : null);
            row.put("materialName", i.getMaterial() != null ? i.getMaterial().getName() : null);
            row.put("extractedDescription", i.getExtractedDescription());
            row.put("poQty", i.getPoQty());
            row.put("invoiceQty", i.getInvoiceQty());
            row.put("receivedQty", i.getReceivedQty());
            row.put("differenceQty", i.getDifferenceQty());
            row.put("unit", i.getUnit());
            row.put("poUnitPrice", i.getPoUnitPrice());
            row.put("invoiceUnitPrice", i.getInvoiceUnitPrice());
            row.put("lineTotal", i.getLineTotal());
            row.put("matchStatus", i.getMatchStatus());
            row.put("manuallyMapped", i.getManuallyMapped());
            return row;
        }).toList());
        return dto;
    }

    static class ParsedInvoice {
        String vendorName;
        String gstin;
        String invoiceNumber;
        LocalDate invoiceDate;
        String poReference;
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal taxAmount = BigDecimal.ZERO;
        BigDecimal otherCharges = BigDecimal.ZERO;
        BigDecimal grandTotal = BigDecimal.ZERO;
        List<ParsedLineItem> items = new ArrayList<>();
    }

    static class ParsedLineItem {
        final String description;
        final BigDecimal invoiceQty;
        final BigDecimal receivedQty;
        final String unit;
        final BigDecimal unitPrice;
        final BigDecimal lineTotal;
        final Long explicitMaterialId;

        ParsedLineItem(String description, BigDecimal invoiceQty, BigDecimal receivedQty, String unit, BigDecimal unitPrice, BigDecimal lineTotal, Long explicitMaterialId) {
            this.description = description;
            this.invoiceQty = invoiceQty;
            this.receivedQty = receivedQty;
            this.unit = unit;
            this.unitPrice = unitPrice;
            this.lineTotal = lineTotal;
            this.explicitMaterialId = explicitMaterialId;
        }
    }
}
