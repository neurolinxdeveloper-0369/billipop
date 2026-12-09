package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "inv_production_batch_items")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvProductionBatchItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "production_batch_id", nullable = false)
    @JsonIgnore
    private InvProductionBatch productionBatch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "material_id", nullable = false)
    @JsonIgnore
    private InvMaterial material;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id", nullable = false)
    @JsonIgnore
    private InvStorageLocation location;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal quantityDeducted;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal unitCost;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal lineCost;

    @Column(precision = 14, scale = 4)
    private BigDecimal expectedQty = BigDecimal.ZERO;

    @Column(precision = 14, scale = 4)
    private BigDecimal actualQty = BigDecimal.ZERO;

    @Column(precision = 14, scale = 4)
    private BigDecimal varianceQty = BigDecimal.ZERO;

    @Column(precision = 8, scale = 2)
    private BigDecimal variancePercent = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal varianceCost = BigDecimal.ZERO;

    @Column(length = 40)
    private String wasteReason;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public InvProductionBatch getProductionBatch() { return productionBatch; }
    public void setProductionBatch(InvProductionBatch productionBatch) { this.productionBatch = productionBatch; }
    public InvMaterial getMaterial() { return material; }
    public void setMaterial(InvMaterial material) { this.material = material; }
    public InvStorageLocation getLocation() { return location; }
    public void setLocation(InvStorageLocation location) { this.location = location; }
    public BigDecimal getQuantityDeducted() { return quantityDeducted; }
    public void setQuantityDeducted(BigDecimal quantityDeducted) { this.quantityDeducted = quantityDeducted; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public BigDecimal getLineCost() { return lineCost; }
    public void setLineCost(BigDecimal lineCost) { this.lineCost = lineCost; }
    public BigDecimal getExpectedQty() { return expectedQty; }
    public void setExpectedQty(BigDecimal expectedQty) { this.expectedQty = expectedQty; }
    public BigDecimal getActualQty() { return actualQty; }
    public void setActualQty(BigDecimal actualQty) { this.actualQty = actualQty; }
    public BigDecimal getVarianceQty() { return varianceQty; }
    public void setVarianceQty(BigDecimal varianceQty) { this.varianceQty = varianceQty; }
    public BigDecimal getVariancePercent() { return variancePercent; }
    public void setVariancePercent(BigDecimal variancePercent) { this.variancePercent = variancePercent; }
    public BigDecimal getVarianceCost() { return varianceCost; }
    public void setVarianceCost(BigDecimal varianceCost) { this.varianceCost = varianceCost; }
    public String getWasteReason() { return wasteReason; }
    public void setWasteReason(String wasteReason) { this.wasteReason = wasteReason; }
}
