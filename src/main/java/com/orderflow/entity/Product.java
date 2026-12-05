package com.orderflow.entity;

import com.orderflow.exception.BusinessRuleException;
import com.orderflow.exception.InsufficientStockException;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku", nullable = false, unique = true, length = 50)
    private String sku;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 1000)
    private String description;

    @Column(name = "price", nullable = false, precision = 18, scale = 2)
    private BigDecimal price;

    @Column(name = "stock_quantity", nullable = false)
    private Integer stockQuantity;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Product() {
        // Required by JPA
    }

    public Product(
            final String sku,
            final String name,
            final String description,
            final BigDecimal price,
            final Integer stockQuantity,
            final Category category) {
        this.sku = sku;
        this.name = name;
        this.description = description;
        this.price = price;
        this.stockQuantity = stockQuantity;
        this.category = category;
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now(ZoneOffset.UTC);
    }

    public void deductStock(final int quantity) {
        if (quantity <= 0) {
            throw new BusinessRuleException("Quantity to deduct must be greater than zero");
        }
        if (this.stockQuantity < quantity) {
            throw new InsufficientStockException(this.sku, quantity, this.stockQuantity);
        }
        this.stockQuantity -= quantity;
    }

    public void restoreStock(final int quantity) {
        if (quantity <= 0) {
            throw new BusinessRuleException("Quantity to restore must be greater than zero");
        }
        this.stockQuantity += quantity;
    }

    public void adjustStock(final int delta) {
        if (delta == 0) {
            throw new BusinessRuleException("Stock adjustment delta must not be zero");
        }
        int updated = this.stockQuantity + delta;
        if (updated < 0) {
            throw new InsufficientStockException(this.sku, Math.abs(delta), this.stockQuantity);
        }
        this.stockQuantity = updated;
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public void setSku(final String sku) {
        this.sku = sku;
    }

    public String getName() {
        return name;
    }

    public void setName(final String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(final String description) {
        this.description = description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(final BigDecimal price) {
        this.price = price;
    }

    public Integer getStockQuantity() {
        return stockQuantity;
    }

    public void setStockQuantity(final Integer stockQuantity) {
        this.stockQuantity = stockQuantity;
    }

    public Category getCategory() {
        return category;
    }

    public void setCategory(final Category category) {
        this.category = category;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
