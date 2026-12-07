package com.fitshoes.controller;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.CustomerOrder;
import com.fitshoes.entity.User;
import com.fitshoes.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orders;

    @GetMapping("/user/{userId}")
    public PageResponse<OrderDto> listByUser(@AuthenticationPrincipal User user, @PathVariable Long userId,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int limit) {
        return orders.listForUser(user, userId, page, limit);
    }

    @GetMapping("/{id}")
    public OrderDto get(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return orders.getForUser(user, id);
    }

    /** Đặt hàng thanh toán khi nhận hàng (COD). Thanh toán ZaloPay dùng POST /api/pay/zalopay. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderDto createCod(@AuthenticationPrincipal User user, @Valid @RequestBody CheckoutRequest req) {
        CustomerOrder o = orders.createOrder(user, req, OrderService.COD);
        return orders.getForUser(user, o.getId());
    }

    @PostMapping("/{id}/cancel")
    public OrderDto cancel(@AuthenticationPrincipal User user, @PathVariable Long id) {
        return orders.cancelByUser(user, id);
    }
}
