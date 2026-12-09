package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "inv_vendor_invoices")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvVendorInvoice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "company_id", nullable = false)
    @JsonIgnore
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id")
    @JsonIgnore
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_id")
    @JsonIgnore
    private InvVendor vendor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "purchase_order_id")
    @JsonIgnore
    private InvPurchaseOrder purchaseOrder;

    @Column(length = 120)
    private String invoiceNumber;

    private LocalDate invoiceDate;

    @Column(length = 160)
    private String extractedVendorName;

    @Column(length = 40)
    private String extractedGstin;

    @Column(precision = 14, scale = 2)
    private BigDecimal subtotalAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal taxAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal otherCharges = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal poTotalAmount = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal taxDifference = BigDecimal.ZERO;

    @Column(nullable = false, length = 20)
    private String verificationMode = "AUTOMATIC";

    @Column(nullable = false, length = 30)
    private String status = "PARSED";

    @Column(length = 255)
    private String originalFilename;

    @Column(length = 100)
    private String contentType;

    private Long fileSize;

    @Column(length = 500)
    private String storedFilePath;

    @Column(length = 128)
    private String fileSha256;

    @Column(columnDefinition = "TEXT")
    private String rawOcrText;

    @Column(columnDefinition = "TEXT")
    private String discrepancySummary;

    @Column(length = 160)
    private String uploadedBy;

    @Column(length = 160)
    private String verifiedBy;

    private LocalDateTime verifiedAt;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

    @OneToMany(mappedBy = "vendorInvoice", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<InvVendorInvoiceItem> items = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Company getCompany() { return company; }
    public void setCompany(Company company) { this.company = company; }
    public Branch getBranch() { return branch; }
    public void setBranch(Branch branch) { this.branch = branch; }
    public InvVendor getVendor() { return vendor; }
    public void setVendor(InvVendor vendor) { this.vendor = vendor; }
    public InvPurchaseOrder getPurchaseOrder() { return purchaseOrder; }
    public void setPurchaseOrder(InvPurchaseOrder purchaseOrder) { this.purchaseOrder = purchaseOrder; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public void setInvoiceDate(LocalDate invoiceDate) { this.invoiceDate = invoiceDate; }
    public String getExtractedVendorName() { return extractedVendorName; }
    public void setExtractedVendorName(String extractedVendorName) { this.extractedVendorName = extractedVendorName; }
    public String getExtractedGstin() { return extractedGstin; }
    public void setExtractedGstin(String extractedGstin) { this.extractedGstin = extractedGstin; }
    public BigDecimal getSubtotalAmount() { return subtotalAmount; }
    public void setSubtotalAmount(BigDecimal subtotalAmount) { this.subtotalAmount = subtotalAmount; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public void setTaxAmount(BigDecimal taxAmount) { this.taxAmount = taxAmount; }
    public BigDecimal getOtherCharges() { return otherCharges; }
    public void setOtherCharges(BigDecimal otherCharges) { this.otherCharges = otherCharges; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public BigDecimal getPoTotalAmount() { return poTotalAmount; }
    public void setPoTotalAmount(BigDecimal poTotalAmount) { this.poTotalAmount = poTotalAmount; }
    public BigDecimal getTaxDifference() { return taxDifference; }
    public void setTaxDifference(BigDecimal taxDifference) { this.taxDifference = taxDifference; }
    public String getVerificationMode() { return verificationMode; }
    public void setVerificationMode(String verificationMode) { this.verificationMode = verificationMode; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public String getStoredFilePath() { return storedFilePath; }
    public void setStoredFilePath(String storedFilePath) { this.storedFilePath = storedFilePath; }
    public String getFileSha256() { return fileSha256; }
    public void setFileSha256(String fileSha256) { this.fileSha256 = fileSha256; }
    public String getRawOcrText() { return rawOcrText; }
    public void setRawOcrText(String rawOcrText) { this.rawOcrText = rawOcrText; }
    public String getDiscrepancySummary() { return discrepancySummary; }
    public void setDiscrepancySummary(String discrepancySummary) { this.discrepancySummary = discrepancySummary; }
    public String getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(String uploadedBy) { this.uploadedBy = uploadedBy; }
    public String getVerifiedBy() { return verifiedBy; }
    public void setVerifiedBy(String verifiedBy) { this.verifiedBy = verifiedBy; }
    public LocalDateTime getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(LocalDateTime verifiedAt) { this.verifiedAt = verifiedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public List<InvVendorInvoiceItem> getItems() { return items; }
    public void setItems(List<InvVendorInvoiceItem> items) { this.items = items; }
}
