package com.tech.source.model;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@Entity
@Table(name = "dishes")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class Dish {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String name;
    private String description;
    @Column(nullable = false)
    private BigDecimal price;
    @Column(nullable = false)
    private Boolean isAvailable = true;
    private String stockLevel;
    @Column(columnDefinition = "TEXT")
    private String imageBase64;
    @Column(name = "image_url", length = 1000)
    private String imageUrl;
    @Column(name = "image_source", length = 50)
    private String imageSource = "NONE";
    @Column(name = "image_verification_status", length = 50)
    private String imageVerificationStatus = "UNVERIFIED";
    @Column(name = "image_attribution", length = 500)
    private String imageAttribution;
    @Column(name = "image_checksum", length = 64)
    private String imageChecksum;
    @Column(name = "image_updated_at")
    private LocalDateTime imageUpdatedAt;
    @Column(name = "image_version")
    private Integer imageVersion = 1;
    private Boolean isTodaysSpecial = false;
    private BigDecimal discountPercentage = BigDecimal.ZERO;
    @Column(length = 100)
    private String barcode;

    
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private DishCategory category;
    
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "company_id", nullable = false)
    @JsonIgnore
    private Company company;

    public Dish() {}
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public Boolean getIsAvailable() { return isAvailable; }
    public void setIsAvailable(Boolean isAvailable) { this.isAvailable = isAvailable; }
    public String getStockLevel() { return stockLevel; }
    public void setStockLevel(String stockLevel) { this.stockLevel = stockLevel; }
    public DishCategory getCategory() { return category; }
    public void setCategory(DishCategory category) { this.category = category; }
    
    public String getImageBase64() { return imageBase64; }
    public void setImageBase64(String imageBase64) { this.imageBase64 = imageBase64; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public String getImageSource() { return imageSource; }
    public void setImageSource(String imageSource) { this.imageSource = imageSource; }
    public String getImageVerificationStatus() { return imageVerificationStatus; }
    public void setImageVerificationStatus(String imageVerificationStatus) { this.imageVerificationStatus = imageVerificationStatus; }
    public String getImageAttribution() { return imageAttribution; }
    public void setImageAttribution(String imageAttribution) { this.imageAttribution = imageAttribution; }
    public String getImageChecksum() { return imageChecksum; }
    public void setImageChecksum(String imageChecksum) { this.imageChecksum = imageChecksum; }
    public LocalDateTime getImageUpdatedAt() { return imageUpdatedAt; }
    public void setImageUpdatedAt(LocalDateTime imageUpdatedAt) { this.imageUpdatedAt = imageUpdatedAt; }
    public Integer getImageVersion() { return imageVersion; }
    public void setImageVersion(Integer imageVersion) { this.imageVersion = imageVersion; }
    public Boolean getIsTodaysSpecial() { return isTodaysSpecial; }
    public void setIsTodaysSpecial(Boolean isTodaysSpecial) { this.isTodaysSpecial = isTodaysSpecial; }
    public BigDecimal getDiscountPercentage() { return discountPercentage; }
    public void setDiscountPercentage(BigDecimal discountPercentage) { this.discountPercentage = discountPercentage; }
    public Company getCompany() { return company; }
    public void setCompany(Company company) { this.company = company; }

    public String getBarcode() { return barcode; }
    public void setBarcode(String barcode) { this.barcode = barcode; }
}