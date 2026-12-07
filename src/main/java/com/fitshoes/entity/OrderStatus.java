package com.fitshoes.entity;

public enum OrderStatus {
    PENDING,     // chờ thanh toán (ZaloPay)
    PAID,        // đã thanh toán, chờ xử lý
    PROCESSING,  // đang xử lý
    SHIPPING,    // đang giao
    COMPLETED,   // hoàn thành
    CANCELLED,   // đã hủy
    FAILED;      // thanh toán thất bại / hết hạn

    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED || this == FAILED;
    }
}
