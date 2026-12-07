package com.fitshoes.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "order_items")
@Getter
@Setter
@NoArgsConstructor
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private CustomerOrder order;

    /** Không đặt FK để xóa sản phẩm không làm mất lịch sử đơn */
    @Column(nullable = false)
    private Long productId;

    @Column(nullable = false, length = 200)
    private String productTitle;

    @Column(length = 255)
    private String imageUrl;

    @Column(name = "shoe_size", nullable = false, length = 10)
    private String shoeSize;

    @Column(nullable = false)
    private Integer quantity;

    /** Đơn giá tại thời điểm đặt */
    @Column(nullable = false)
    private Long unitPrice;
}
