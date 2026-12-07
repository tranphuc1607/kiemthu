package com.fitshoes.service;

import com.fitshoes.entity.OrderStatus;
import com.fitshoes.repository.CustomerOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** Đơn ZaloPay chưa thanh toán sau 20 phút sẽ bị hủy và hoàn lại tồn kho. */
@Component
@RequiredArgsConstructor
@Slf4j
public class OrderExpiryJob {

    private final CustomerOrderRepository orders;
    private final OrderService orderService;

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void expirePendingOrders() {
        List<Long> ids = orders.findIdsByStatusAndMethodBefore(
                OrderStatus.PENDING, OrderService.ZALOPAY, LocalDateTime.now().minusMinutes(20));
        for (Long id : ids) {
            try {
                orderService.markFailed(id, "expired");
            } catch (Exception e) {
                log.warn("Không hủy được đơn hết hạn #{}: {}", id, e.getMessage());
            }
        }
        if (!ids.isEmpty()) log.info("Đã xử lý {} đơn ZaloPay hết hạn", ids.size());
    }
}
