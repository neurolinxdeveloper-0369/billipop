package com.tech.source.model;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "restaurant_settings")
public class RestaurantSettings {
    private String currencySymbol = "₹";
    private String openingTime = "09:00";
    private String closingTime = "22:00";

    public String getCurrencySymbol() { return currencySymbol; }
    public void setCurrencySymbol(String currencySymbol) { this.currencySymbol = currencySymbol; }
    public String getOpeningTime() { return openingTime; }
    public void setOpeningTime(String openingTime) { this.openingTime = openingTime; }
    public String getClosingTime() { return closingTime; }
    public void setClosingTime(String closingTime) { this.closingTime = closingTime; }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String storeName = "BilliPoP POS";
    private String gstNumber;
    
    @Column(columnDefinition = "TEXT")
    private String address;
    
    @Column(columnDefinition = "TEXT")
    private String receiptFooter = "Thank you for dining with us!";
    
    private BigDecimal defaultTaxRate = new BigDecimal("5.0");
    private BigDecimal cgstRate = new BigDecimal("2.5");
    private BigDecimal sgstRate = new BigDecimal("2.5");
    private BigDecimal defaultDiscount = BigDecimal.ZERO;

    @Column(columnDefinition = "TEXT")
    private String upiQrImageBase64;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "company_id", nullable = false)
    private Company company;

    public RestaurantSettings() {}
    
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getStoreName() { return storeName; }
    public void setStoreName(String storeName) { this.storeName = storeName; }
    public String getGstNumber() { return gstNumber; }
    public void setGstNumber(String gstNumber) { this.gstNumber = gstNumber; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getReceiptFooter() { return receiptFooter; }
    public void setReceiptFooter(String receiptFooter) { this.receiptFooter = receiptFooter; }
    public BigDecimal getDefaultTaxRate() { return defaultTaxRate; }
    public void setDefaultTaxRate(BigDecimal defaultTaxRate) { this.defaultTaxRate = defaultTaxRate; }
    public BigDecimal getCgstRate() { return cgstRate; }
    public void setCgstRate(BigDecimal cgstRate) { this.cgstRate = cgstRate; }
    public BigDecimal getSgstRate() { return sgstRate; }
    public void setSgstRate(BigDecimal sgstRate) { this.sgstRate = sgstRate; }
    public BigDecimal getDefaultDiscount() { return defaultDiscount; }
    public void setDefaultDiscount(BigDecimal defaultDiscount) { this.defaultDiscount = defaultDiscount; }
    public String getUpiQrImageBase64() { return upiQrImageBase64; }
    public void setUpiQrImageBase64(String upiQrImageBase64) { this.upiQrImageBase64 = upiQrImageBase64; }
    public Company getCompany() { return company; }
    public void setCompany(Company company) { this.company = company; }
}
