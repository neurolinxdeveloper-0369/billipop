package com.tech.source.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "inv_recipe_items")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class InvRecipeItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipe_id", nullable = false)
    @JsonIgnore
    private InvRecipe recipe;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "material_id")
    @JsonIgnore
    private InvMaterial material;

    @Column(length = 160)
    private String ingredientName;

    @Column(precision = 14, scale = 4)
    private BigDecimal estimatedUnitPrice;

    @Column(length = 40)
    private String priceSource = "ACTUAL_COST";

    @Column(length = 40)
    private String mappingStatus = "MAPPED";

    @Column(length = 300)
    private String mappingNote;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal quantity;

    @Column(nullable = false, length = 40)
    private String unit;

    @Column(precision = 14, scale = 4)
    private BigDecimal quantityPerServing;

    @Column(nullable = false, precision = 6, scale = 2)
    private BigDecimal prepLossPercent = BigDecimal.ZERO;

    @Column(length = 300)
    private String preparationNotes;

    @Column(precision = 6, scale = 2)
    private BigDecimal acceptableVariancePercent;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public InvRecipe getRecipe() { return recipe; }
    public void setRecipe(InvRecipe recipe) { this.recipe = recipe; }
    public InvMaterial getMaterial() { return material; }
    public void setMaterial(InvMaterial material) { this.material = material; }
    public String getIngredientName() { return ingredientName; }
    public void setIngredientName(String ingredientName) { this.ingredientName = ingredientName; }
    public BigDecimal getEstimatedUnitPrice() { return estimatedUnitPrice; }
    public void setEstimatedUnitPrice(BigDecimal estimatedUnitPrice) { this.estimatedUnitPrice = estimatedUnitPrice; }
    public String getPriceSource() { return priceSource; }
    public void setPriceSource(String priceSource) { this.priceSource = priceSource; }
    public String getMappingStatus() { return mappingStatus; }
    public void setMappingStatus(String mappingStatus) { this.mappingStatus = mappingStatus; }
    public String getMappingNote() { return mappingNote; }
    public void setMappingNote(String mappingNote) { this.mappingNote = mappingNote; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public BigDecimal getQuantityPerServing() { return quantityPerServing; }
    public void setQuantityPerServing(BigDecimal quantityPerServing) { this.quantityPerServing = quantityPerServing; }
    public BigDecimal getPrepLossPercent() { return prepLossPercent; }
    public void setPrepLossPercent(BigDecimal prepLossPercent) { this.prepLossPercent = prepLossPercent; }
    public String getPreparationNotes() { return preparationNotes; }
    public void setPreparationNotes(String preparationNotes) { this.preparationNotes = preparationNotes; }
    public BigDecimal getAcceptableVariancePercent() { return acceptableVariancePercent; }
    public void setAcceptableVariancePercent(BigDecimal acceptableVariancePercent) { this.acceptableVariancePercent = acceptableVariancePercent; }
}
