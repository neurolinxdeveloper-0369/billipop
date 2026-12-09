package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "inv_stock_batches")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvStockBatch {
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
    @JoinColumn(name = "material_id", nullable = false)
    @JsonIgnore
    private InvMaterial material;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false)
    @JsonIgnore
    private InvStorageLocation location;

    @Column(nullable = false, length = 80)
    private String batchNumber;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal initialQty;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal remainingQty;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal unitCost = BigDecimal.ZERO;

    private LocalDate expiryDate;

    @Column(nullable = false)
    private LocalDateTime receivedAt = LocalDateTime.now(ZoneOffset.UTC);

    @Version
    private Long version = 0L;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Company getCompany() { return company; }
    public void setCompany(Company company) { this.company = company; }
    public Branch getBranch() { return branch; }
    public void setBranch(Branch branch) { this.branch = branch; }
    public InvMaterial getMaterial() { return material; }
    public void setMaterial(InvMaterial material) { this.material = material; }
    public InvStorageLocation getLocation() { return location; }
    public void setLocation(InvStorageLocation location) { this.location = location; }
    public String getBatchNumber() { return batchNumber; }
    public void setBatchNumber(String batchNumber) { this.batchNumber = batchNumber; }
    public BigDecimal getInitialQty() { return initialQty; }
    public void setInitialQty(BigDecimal initialQty) { this.initialQty = initialQty; }
    public BigDecimal getRemainingQty() { return remainingQty; }
    public void setRemainingQty(BigDecimal remainingQty) { this.remainingQty = remainingQty; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }
    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime receivedAt) { this.receivedAt = receivedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
