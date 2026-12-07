package com.fitshoes.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Tồn kho theo kích cỡ của một sản phẩm. */
@Embeddable
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class SizeStock {

    @Column(name = "shoe_size", nullable = false, length = 10)
    private String shoeSize;

    @Column(nullable = false)
    private Integer stock;
}
