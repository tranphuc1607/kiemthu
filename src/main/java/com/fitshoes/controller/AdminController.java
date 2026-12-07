package com.fitshoes.controller;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.LogEntry;
import com.fitshoes.entity.User;
import com.fitshoes.service.AdminService;
import com.fitshoes.service.FileStorageService;
import com.fitshoes.service.OrderService;
import com.fitshoes.service.ProductService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/** Toàn bộ /api/admin/** yêu cầu ROLE_ADMIN (cấu hình trong SecurityConfig) — tài khoản thường nhận 403. */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final ProductService products;
    private final OrderService orders;
    private final AdminService admin;
    private final FileStorageService files;

    // ---------- sản phẩm ----------
    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductDto createProduct(@AuthenticationPrincipal User me, @Valid @RequestBody ProductRequest req) {
        return products.create(req, me.getEmail());
    }

    @PutMapping("/products/{id}")
    public ProductDto updateProduct(@AuthenticationPrincipal User me, @PathVariable Long id,
                                    @Valid @RequestBody ProductRequest req) {
        return products.update(id, req, me.getEmail());
    }

    @DeleteMapping("/products/{id}")
    public Map<String, Object> deleteProduct(@AuthenticationPrincipal User me, @PathVariable Long id) {
        products.delete(id, me.getEmail());
        return Map.of("deleted", true);
    }

    @PutMapping("/products/{id}/discount")
    public ProductDto discount(@AuthenticationPrincipal User me, @PathVariable Long id,
                               @Valid @RequestBody DiscountRequest req) {
        return products.discount(id, req.percent(), me.getEmail());
    }

    @PostMapping("/uploads")
    public Map<String, String> upload(@RequestParam("file") MultipartFile file) {
        return Map.of("url", files.storeImage(file, "products"));
    }

    // ---------- đơn hàng ----------
    @GetMapping("/orders")
    public PageResponse<OrderDto> listOrders(@RequestParam(required = false) String status,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int limit) {
        return orders.adminList(status, page, limit);
    }

    @PutMapping("/orders/{id}/status")
    public OrderDto updateOrderStatus(@AuthenticationPrincipal User me, @PathVariable Long id,
                                      @Valid @RequestBody StatusRequest req) {
        return orders.adminUpdateStatus(id, req.status(), me.getEmail());
    }

    // ---------- người dùng ----------
    @GetMapping("/users")
    public PageResponse<UserDto> listUsers(@RequestParam(required = false) String q,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int limit) {
        return admin.listUsers(q, page, limit);
    }

    @PutMapping("/users/{id}/role")
    public UserDto updateRole(@AuthenticationPrincipal User me, @PathVariable Long id,
                              @Valid @RequestBody RoleRequest req) {
        return admin.updateRole(id, req.role(), me);
    }

    @DeleteMapping("/users/{id}")
    public Map<String, Object> deleteUser(@AuthenticationPrincipal User me, @PathVariable Long id) {
        admin.deleteUser(id, me);
        return Map.of("deleted", true);
    }

    // ---------- doanh thu & nhật ký ----------
    @GetMapping("/revenue")
    public RevenueStats revenue() {
        return admin.revenue();
    }

    @GetMapping("/logs")
    public PageResponse<LogEntry> logs(@RequestParam(required = false) String type,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "50") int limit) {
        return admin.listLogs(type, page, limit);
    }
}
