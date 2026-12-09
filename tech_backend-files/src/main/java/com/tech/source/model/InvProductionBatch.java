package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "inv_production_batches")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvProductionBatch {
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

    @Column(nullable = false, length = 80)
    private String batchNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipe_id", nullable = false)
    @JsonIgnore
    private InvRecipe recipe;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "dish_id", nullable = false)
    @JsonIgnore
    private Dish dish;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal plannedQty;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal producedQty;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal totalMaterialCost = BigDecimal.ZERO;

    @Column(length = 40)
    private String yieldUnit = "servings";

    @Column(length = 160)
    private String idempotencyKey;

    private LocalDateTime startedAt;

    private LocalDateTime completedAt;

    @Column(length = 160)
    private String confirmedBy;

    private Long finishedLocationId;

    @Column(precision = 14, scale = 2)
    private BigDecimal expectedTotalCost = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal actualTotalCost = BigDecimal.ZERO;

    @Column(precision = 14, scale = 2)
    private BigDecimal totalVarianceCost = BigDecimal.ZERO;

    @Version
    private Long version = 0L;

    @Column(nullable = false, length = 30)
    private String status = "COMPLETED";

    @Column(length = 500)
    private String notes;

    @Column(length = 160)
    private String createdBy;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now(ZoneOffset.UTC);

    private LocalDateTime cancelledAt;

    @OneToMany(mappedBy = "productionBatch", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<InvProductionBatchItem> items = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Company getCompany() { return company; }
    public void setCompany(Company company) { this.company = company; }
    public Branch getBranch() { return branch; }
    public void setBranch(Branch branch) { this.branch = branch; }
    public String getBatchNumber() { return batchNumber; }
    public void setBatchNumber(String batchNumber) { this.batchNumber = batchNumber; }
    public InvRecipe getRecipe() { return recipe; }
    public void setRecipe(InvRecipe recipe) { this.recipe = recipe; }
    public Dish getDish() { return dish; }
    public void setDish(Dish dish) { this.dish = dish; }
    public BigDecimal getPlannedQty() { return plannedQty; }
    public void setPlannedQty(BigDecimal plannedQty) { this.plannedQty = plannedQty; }
    public BigDecimal getProducedQty() { return producedQty; }
    public void setProducedQty(BigDecimal producedQty) { this.producedQty = producedQty; }
    public BigDecimal getTotalMaterialCost() { return totalMaterialCost; }
    public void setTotalMaterialCost(BigDecimal totalMaterialCost) { this.totalMaterialCost = totalMaterialCost; }
    public String getYieldUnit() { return yieldUnit; }
    public void setYieldUnit(String yieldUnit) { this.yieldUnit = yieldUnit; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public String getConfirmedBy() { return confirmedBy; }
    public void setConfirmedBy(String confirmedBy) { this.confirmedBy = confirmedBy; }
    public Long getFinishedLocationId() { return finishedLocationId; }
    public void setFinishedLocationId(Long finishedLocationId) { this.finishedLocationId = finishedLocationId; }
    public BigDecimal getExpectedTotalCost() { return expectedTotalCost; }
    public void setExpectedTotalCost(BigDecimal expectedTotalCost) { this.expectedTotalCost = expectedTotalCost; }
    public BigDecimal getActualTotalCost() { return actualTotalCost; }
    public void setActualTotalCost(BigDecimal actualTotalCost) { this.actualTotalCost = actualTotalCost; }
    public BigDecimal getTotalVarianceCost() { return totalVarianceCost; }
    public void setTotalVarianceCost(BigDecimal totalVarianceCost) { this.totalVarianceCost = totalVarianceCost; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }
    public List<InvProductionBatchItem> getItems() { return items; }
    public void setItems(List<InvProductionBatchItem> items) { this.items = items; }
}
