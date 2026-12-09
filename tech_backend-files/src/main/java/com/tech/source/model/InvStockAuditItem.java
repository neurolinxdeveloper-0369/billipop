package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "inv_stock_audit_items")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvStockAuditItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "audit_id", nullable = false)
    @JsonIgnore
    private InvStockAudit audit;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "material_id", nullable = false)
    @JsonIgnore
    private InvMaterial material;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal systemQty;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal countedQty;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal varianceQty;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal costVariance = BigDecimal.ZERO;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public InvStockAudit getAudit() { return audit; }
    public void setAudit(InvStockAudit audit) { this.audit = audit; }
    public InvMaterial getMaterial() { return material; }
    public void setMaterial(InvMaterial material) { this.material = material; }
    public BigDecimal getSystemQty() { return systemQty; }
    public void setSystemQty(BigDecimal systemQty) { this.systemQty = systemQty; }
    public BigDecimal getCountedQty() { return countedQty; }
    public void setCountedQty(BigDecimal countedQty) { this.countedQty = countedQty; }
    public BigDecimal getVarianceQty() { return varianceQty; }
    public void setVarianceQty(BigDecimal varianceQty) { this.varianceQty = varianceQty; }
    public BigDecimal getCostVariance() { return costVariance; }
    public void setCostVariance(BigDecimal costVariance) { this.costVariance = costVariance; }
}
