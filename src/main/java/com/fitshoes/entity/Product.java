package com.fitshoes.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "products", indexes = {
        @Index(name = "idx_products_category", columnList = "category"),
        @Index(name = "idx_products_gender", columnList = "gender")
})
@Getter
@Setter
@NoArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 4000)
    private String description;

    /** Giá niêm yết (VND) */
    @Column(nullable = false)
    private Long price;

    /** Giá khuyến mãi (VND), null nếu không giảm giá */
    private Long salePrice;

    @Column(nullable = false, length = 50)
    private String category;

    /** MEN | WOMEN | UNISEX */
    @Column(nullable = false, length = 20)
    private String gender;

    @Column(length = 255)
    private String imageUrl;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "product_sizes", joinColumns = @JoinColumn(name = "product_id"))
    @OrderBy("shoeSize ASC")
    @BatchSize(size = 100)
    private List<SizeStock> sizes = new ArrayList<>();

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public boolean isOnSale() {
        return salePrice != null && salePrice < price;
    }

    public long effectivePrice() {
        return isOnSale() ? salePrice : price;
    }
}
