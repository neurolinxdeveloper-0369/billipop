package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "inv_materials")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvMaterial {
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
    @JoinColumn(name = "category_id")
    @JsonIgnore
    private InvMaterialCategory category;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "default_vendor_id")
    @JsonIgnore
    private InvVendor defaultVendor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "default_location_id")
    @JsonIgnore
    private InvStorageLocation defaultLocation;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 80)
    private String sku;

    @Column(length = 100)
    private String barcode;

    @Column(length = 500)
    private String description;

    @Column(length = 1000)
    private String ingredientAliases;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal purchasePrice = BigDecimal.ZERO;

    @Column(nullable = false, length = 40)
    private String purchaseUnit;

    @Column(nullable = false, length = 40)
    private String consumptionUnit;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal conversionFactor = BigDecimal.ONE;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal currentStock = BigDecimal.ZERO;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal minimumStock = BigDecimal.ZERO;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal reorderLevel = BigDecimal.ZERO;

    @Column(precision = 14, scale = 4)
    private BigDecimal targetStock = BigDecimal.ZERO;

    @Column(length = 20)
    private String allocationStrategy = "FEFO";

    private Boolean expiryTracking = false;

    private Integer shelfLifeDays;

    @Column(precision = 14, scale = 4)
    private BigDecimal minOrderQty = BigDecimal.ONE;

    private Integer leadTimeDays = 1;

    @Column(precision = 6, scale = 2)
    private BigDecimal acceptableVariancePercent = new BigDecimal("5.00");

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal averageCost = BigDecimal.ZERO;

    private Boolean demoModeEnabled = false;

    @Column(precision = 14, scale = 4)
    private BigDecimal demoStockQty;

    @Column(precision = 14, scale = 4)
    private BigDecimal demoReorderLevel;

    @Column(precision = 14, scale = 4)
    private BigDecimal demoTargetStock;

    @Column(precision = 14, scale = 4)
    private BigDecimal demoUnitPrice;

    @Column(length = 300)
    private String demoNotes;

    @Version
    private Long version = 0L;

    @Column(nullable = false)
    private Boolean isActive = true;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

    @Column(nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Company getCompany() { return company; }
    public void setCompany(Company company) { this.company = company; }
    public Branch getBranch() { return branch; }
    public void setBranch(Branch branch) { this.branch = branch; }
    public InvMaterialCategory getCategory() { return category; }
    public void setCategory(InvMaterialCategory category) { this.category = category; }
    public InvVendor getDefaultVendor() { return defaultVendor; }
    public void setDefaultVendor(InvVendor defaultVendor) { this.defaultVendor = defaultVendor; }
    public InvStorageLocation getDefaultLocation() { return defaultLocation; }
    public void setDefaultLocation(InvStorageLocation defaultLocation) { this.defaultLocation = defaultLocation; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }
    public String getBarcode() { return barcode; }
    public void setBarcode(String barcode) { this.barcode = barcode; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getIngredientAliases() { return ingredientAliases; }
    public void setIngredientAliases(String ingredientAliases) { this.ingredientAliases = ingredientAliases; }
    public BigDecimal getPurchasePrice() { return purchasePrice; }
    public void setPurchasePrice(BigDecimal purchasePrice) { this.purchasePrice = purchasePrice; }
    public String getPurchaseUnit() { return purchaseUnit; }
    public void setPurchaseUnit(String purchaseUnit) { this.purchaseUnit = purchaseUnit; }
    public String getConsumptionUnit() { return consumptionUnit; }
    public void setConsumptionUnit(String consumptionUnit) { this.consumptionUnit = consumptionUnit; }
    public BigDecimal getConversionFactor() { return conversionFactor; }
    public void setConversionFactor(BigDecimal conversionFactor) { this.conversionFactor = conversionFactor; }
    public BigDecimal getCurrentStock() { return currentStock; }
    public void setCurrentStock(BigDecimal currentStock) { this.currentStock = currentStock; }
    public BigDecimal getMinimumStock() { return minimumStock; }
    public void setMinimumStock(BigDecimal minimumStock) { this.minimumStock = minimumStock; }
    public BigDecimal getReorderLevel() { return reorderLevel; }
    public void setReorderLevel(BigDecimal reorderLevel) { this.reorderLevel = reorderLevel; }
    public BigDecimal getTargetStock() { return targetStock; }
    public void setTargetStock(BigDecimal targetStock) { this.targetStock = targetStock; }
    public String getAllocationStrategy() { return allocationStrategy; }
    public void setAllocationStrategy(String allocationStrategy) { this.allocationStrategy = allocationStrategy; }
    public Boolean getExpiryTracking() { return expiryTracking; }
    public void setExpiryTracking(Boolean expiryTracking) { this.expiryTracking = expiryTracking; }
    public Integer getShelfLifeDays() { return shelfLifeDays; }
    public void setShelfLifeDays(Integer shelfLifeDays) { this.shelfLifeDays = shelfLifeDays; }
    public BigDecimal getMinOrderQty() { return minOrderQty; }
    public void setMinOrderQty(BigDecimal minOrderQty) { this.minOrderQty = minOrderQty; }
    public Integer getLeadTimeDays() { return leadTimeDays; }
    public void setLeadTimeDays(Integer leadTimeDays) { this.leadTimeDays = leadTimeDays; }
    public BigDecimal getAcceptableVariancePercent() { return acceptableVariancePercent; }
    public void setAcceptableVariancePercent(BigDecimal acceptableVariancePercent) { this.acceptableVariancePercent = acceptableVariancePercent; }
    public BigDecimal getAverageCost() { return averageCost; }
    public void setAverageCost(BigDecimal averageCost) { this.averageCost = averageCost; }
    public Boolean getDemoModeEnabled() { return demoModeEnabled; }
    public void setDemoModeEnabled(Boolean demoModeEnabled) { this.demoModeEnabled = demoModeEnabled; }
    public BigDecimal getDemoStockQty() { return demoStockQty; }
    public void setDemoStockQty(BigDecimal demoStockQty) { this.demoStockQty = demoStockQty; }
    public BigDecimal getDemoReorderLevel() { return demoReorderLevel; }
    public void setDemoReorderLevel(BigDecimal demoReorderLevel) { this.demoReorderLevel = demoReorderLevel; }
    public BigDecimal getDemoTargetStock() { return demoTargetStock; }
    public void setDemoTargetStock(BigDecimal demoTargetStock) { this.demoTargetStock = demoTargetStock; }
    public BigDecimal getDemoUnitPrice() { return demoUnitPrice; }
    public void setDemoUnitPrice(BigDecimal demoUnitPrice) { this.demoUnitPrice = demoUnitPrice; }
    public String getDemoNotes() { return demoNotes; }
    public void setDemoNotes(String demoNotes) { this.demoNotes = demoNotes; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
