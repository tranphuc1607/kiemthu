package com.fitshoes.controller;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.User;
import com.fitshoes.service.ZaloPayService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/pay")
@RequiredArgsConstructor
public class PaymentController {

    private final ZaloPayService zaloPay;

    /** Tạo đơn + giao dịch ZaloPay sandbox; trả orderUrl để chuyển hướng người dùng. */
    @PostMapping("/zalopay")
    public PaymentResponse create(@AuthenticationPrincipal User user, @Valid @RequestBody CheckoutRequest req) {
        return zaloPay.createPayment(user, req);
    }

    /** ZaloPay gọi server-to-server (công khai, được bảo vệ bằng MAC key2). */
    @PostMapping("/zalopay/callback")
    public Map<String, Object> callback(@RequestBody Map<String, Object> body) {
        return zaloPay.handleCallback(body);
    }

    /** Truy vấn/đồng bộ trạng thái thanh toán của một giao dịch. */
    @GetMapping("/zalopay/status/{transactionId}")
    public OrderDto status(@AuthenticationPrincipal User user, @PathVariable String transactionId) {
        return zaloPay.syncStatus(user, transactionId);
    }
}
