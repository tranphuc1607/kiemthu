package com.fitshoes.controller;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.service.ProductService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService products;

    /** Lọc theo danh mục, giới tính, kích cỡ, khuyến mãi; phân trang bằng page/limit. */
    @GetMapping
    public PageResponse<ProductDto> list(@RequestParam(required = false) String category,
                                         @RequestParam(required = false) String gender,
                                         @RequestParam(required = false) String size,
                                         @RequestParam(required = false) Boolean onSale,
                                         @RequestParam(required = false) String q,
                                         @RequestParam(required = false) String sort,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "12") int limit) {
        return products.search(category, gender, size, onSale, q, sort, page, limit);
    }

    @GetMapping("/categories")
    public List<String> categories() {
        return products.categories();
    }

    @GetMapping("/{id}")
    public ProductDto get(@PathVariable Long id) {
        return products.get(id);
    }
}
