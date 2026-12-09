package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "inv_vendor_invoice_items")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvVendorInvoiceItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_invoice_id", nullable = false)
    @JsonIgnore
    private InvVendorInvoice vendorInvoice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "material_id")
    @JsonIgnore
    private InvMaterial material;

    @Column(nullable = false, length = 250)
    private String extractedDescription;

    @Column(precision = 14, scale = 4)
    private BigDecimal poQty = BigDecimal.ZERO;

    @Column(precision = 14, scale = 4)
    private BigDecimal invoiceQty = BigDecimal.ZERO;

    @Column(precision = 14, scale = 4)
    private BigDecimal receivedQty = BigDecimal.ZERO;

    @Column(precision = 14, scale = 4)
    private BigDecimal differenceQty = BigDecimal.ZERO;

    @Column(length = 40)
    private String unit;

    @Column(precision = 14, scale = 4)
    private BigDecimal poUnitPrice = BigDecimal.ZERO;

    @Column(precision = 14, scale = 4)
    private BigDecimal invoiceUnitPrice = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal lineTotal = BigDecimal.ZERO;

    @Column(nullable = false, length = 30)
    private String matchStatus = "UNMATCHED";

    @Column(nullable = false)
    private Boolean manuallyMapped = false;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public InvVendorInvoice getVendorInvoice() { return vendorInvoice; }
    public void setVendorInvoice(InvVendorInvoice vendorInvoice) { this.vendorInvoice = vendorInvoice; }
    public InvMaterial getMaterial() { return material; }
    public void setMaterial(InvMaterial material) { this.material = material; }
    public String getExtractedDescription() { return extractedDescription; }
    public void setExtractedDescription(String extractedDescription) { this.extractedDescription = extractedDescription; }
    public BigDecimal getPoQty() { return poQty; }
    public void setPoQty(BigDecimal poQty) { this.poQty = poQty; }
    public BigDecimal getInvoiceQty() { return invoiceQty; }
    public void setInvoiceQty(BigDecimal invoiceQty) { this.invoiceQty = invoiceQty; }
    public BigDecimal getReceivedQty() { return receivedQty; }
    public void setReceivedQty(BigDecimal receivedQty) { this.receivedQty = receivedQty; }
    public BigDecimal getDifferenceQty() { return differenceQty; }
    public void setDifferenceQty(BigDecimal differenceQty) { this.differenceQty = differenceQty; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public BigDecimal getPoUnitPrice() { return poUnitPrice; }
    public void setPoUnitPrice(BigDecimal poUnitPrice) { this.poUnitPrice = poUnitPrice; }
    public BigDecimal getInvoiceUnitPrice() { return invoiceUnitPrice; }
    public void setInvoiceUnitPrice(BigDecimal invoiceUnitPrice) { this.invoiceUnitPrice = invoiceUnitPrice; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public void setLineTotal(BigDecimal lineTotal) { this.lineTotal = lineTotal; }
    public String getMatchStatus() { return matchStatus; }
    public void setMatchStatus(String matchStatus) { this.matchStatus = matchStatus; }
    public Boolean getManuallyMapped() { return manuallyMapped; }
    public void setManuallyMapped(Boolean manuallyMapped) { this.manuallyMapped = manuallyMapped; }
}
