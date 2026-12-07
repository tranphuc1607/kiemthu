package com.fitshoes.service;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.*;
import com.fitshoes.exception.ApiException;
import com.fitshoes.repository.CustomerOrderRepository;
import com.fitshoes.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.TreeMap;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    public static final String ZALOPAY = "ZALOPAY";
    public static final String COD = "COD";

    private final CustomerOrderRepository orders;
    private final ProductRepository products;
    private final LogService logs;

    // ------------------------------------------------------------------ tạo đơn
    /**
     * Kiểm tra tồn kho, trừ kho (khóa dòng sản phẩm để tránh bán vượt) và lưu đơn.
     * Giá lấy từ DB, không tin giá do client gửi.
     */
    @Transactional
    public CustomerOrder createOrder(User user, CheckoutRequest req, String paymentMethod) {
        // gộp các dòng trùng sản phẩm + kích cỡ; TreeMap sắp theo productId để khóa theo thứ tự cố định (tránh deadlock)
        Map<String, Integer> merged = new TreeMap<>();
        for (CheckoutItem it : req.items()) {
            String key = String.format("%020d|%s", it.productId(), it.size().trim());
            merged.merge(key, it.quantity(), Integer::sum);
        }

        CustomerOrder order = new CustomerOrder();
        order.setUser(user);
        order.setPaymentMethod(paymentMethod);
        order.setStatus(ZALOPAY.equals(paymentMethod) ? OrderStatus.PENDING : OrderStatus.PROCESSING);
        order.setReceiverName(req.receiverName().trim());
        order.setReceiverPhone(req.receiverPhone().trim());
        order.setShippingAddress(req.shippingAddress().trim());
        order.setNote(StringUtils.hasText(req.note()) ? req.note().trim() : null);

        long total = 0;
        for (Map.Entry<String, Integer> e : merged.entrySet()) {
            String[] parts = e.getKey().split("\\|", 2);
            Long productId = Long.parseLong(parts[0]);
            String size = parts[1];
            int qty = e.getValue();

            Product p = products.findByIdForUpdate(productId)
                    .orElseThrow(() -> ApiException.notFound("Sản phẩm #" + productId + " không còn tồn tại"));
            SizeStock ss = p.getSizes().stream().filter(s -> s.getShoeSize().equals(size)).findFirst()
                    .orElseThrow(() -> ApiException.badRequest("Sản phẩm \"" + p.getTitle() + "\" không có kích cỡ " + size));
            if (ss.getStock() < qty) {
                throw ApiException.badRequest("Sản phẩm \"" + p.getTitle() + "\" size " + size
                        + " chỉ còn " + ss.getStock() + " đôi");
            }
            ss.setStock(ss.getStock() - qty);

            long unit = p.effectivePrice();
            total += unit * qty;

            OrderItem item = new OrderItem();
            item.setProductId(p.getId());
            item.setProductTitle(p.getTitle());
            item.setImageUrl(p.getImageUrl());
            item.setShoeSize(size);
            item.setQuantity(qty);
            item.setUnitPrice(unit);
            order.addItem(item);
        }
        order.setAmount(total);
        orders.save(order);
        logs.log("ORDER", "create", user.getEmail(), "orderId=" + order.getId() + ", amount=" + total + ", method=" + paymentMethod);
        return order;
    }

    @Transactional
    public void attachTransaction(Long orderId, String transactionId) {
        CustomerOrder o = orders.findById(orderId).orElseThrow(() -> ApiException.notFound("Không tìm thấy đơn hàng"));
        o.setTransactionId(transactionId);
    }

    // ------------------------------------------------------------------ cập nhật theo thanh toán
    @Transactional
    public void markPaid(String transactionId, String zpTransId, Long gatewayAmount) {
        CustomerOrder o = orders.findByTransactionIdForUpdate(transactionId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch " + transactionId));
        if (o.isPaid()) return; // idempotent: callback có thể gửi lặp
        if (gatewayAmount != null && !gatewayAmount.equals(o.getAmount())) {
            logs.log("PAYMENT", "amount_mismatch", o.getUser().getEmail(),
                    "orderId=" + o.getId() + ", expected=" + o.getAmount() + ", got=" + gatewayAmount);
            throw ApiException.badRequest("Số tiền thanh toán không khớp với đơn hàng");
        }
        o.setPaid(true);
        o.setZpTransId(zpTransId);
        if (o.getStatus() == OrderStatus.PENDING) {
            o.setStatus(OrderStatus.PAID);
        } else {
            logs.log("PAYMENT", "paid_on_closed_order", o.getUser().getEmail(),
                    "orderId=" + o.getId() + ", status=" + o.getStatus() + " -> cần đối soát/hoàn tiền thủ công");
        }
        logs.log("PAYMENT", "paid", o.getUser().getEmail(), "orderId=" + o.getId() + ", zpTransId=" + zpTransId);
    }

    /** Thanh toán thất bại/hết hạn: chỉ áp dụng cho đơn PENDING, hoàn lại tồn kho. */
    @Transactional
    public void markFailed(Long orderId, String reason) {
        CustomerOrder o = orders.findByIdForUpdate(orderId).orElse(null);
        if (o == null || o.getStatus() != OrderStatus.PENDING) return;
        o.setStatus(OrderStatus.FAILED);
        restoreStock(o);
        logs.log("PAYMENT", "failed", o.getUser().getEmail(), "orderId=" + orderId + ", reason=" + reason);
    }

    // ------------------------------------------------------------------ người dùng
    @Transactional
    public OrderDto cancelByUser(User user, Long orderId) {
        CustomerOrder o = orders.findByIdForUpdate(orderId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy đơn hàng"));
        if (!o.getUser().getId().equals(user.getId())) {
            throw ApiException.forbidden("Bạn không có quyền với đơn hàng này");
        }
        boolean cancellable = o.getStatus() == OrderStatus.PENDING
                || (o.getStatus() == OrderStatus.PROCESSING && !o.isPaid());
        if (!cancellable) {
            throw ApiException.badRequest("Đơn hàng ở trạng thái này không thể hủy");
        }
        o.setStatus(OrderStatus.CANCELLED);
        restoreStock(o);
        logs.log("ORDER", "cancel", user.getEmail(), "orderId=" + orderId);
        return OrderDto.of(o);
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderDto> listForUser(User requester, Long userId, int page, int limit) {
        if (!requester.getId().equals(userId) && requester.getRole() != Role.ADMIN) {
            throw ApiException.forbidden("Bạn không có quyền xem đơn hàng của người dùng khác");
        }
        return PageResponse.of(orders.findByUserId(userId, pageable(page, limit)).map(OrderDto::of));
    }

    @Transactional(readOnly = true)
    public OrderDto getForUser(User requester, Long orderId) {
        CustomerOrder o = orders.findById(orderId).orElseThrow(() -> ApiException.notFound("Không tìm thấy đơn hàng"));
        if (!o.getUser().getId().equals(requester.getId()) && requester.getRole() != Role.ADMIN) {
            throw ApiException.forbidden("Bạn không có quyền xem đơn hàng này");
        }
        return OrderDto.of(o);
    }

    @Transactional(readOnly = true)
    public OrderDto getByTransactionForUser(User requester, String transactionId) {
        CustomerOrder o = orders.findByTransactionId(transactionId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy giao dịch"));
        if (!o.getUser().getId().equals(requester.getId()) && requester.getRole() != Role.ADMIN) {
            throw ApiException.forbidden("Bạn không có quyền xem giao dịch này");
        }
        return OrderDto.of(o);
    }

    // ------------------------------------------------------------------ quản trị
    @Transactional(readOnly = true)
    public PageResponse<OrderDto> adminList(String status, int page, int limit) {
        Pageable p = pageable(page, limit);
        if (StringUtils.hasText(status)) {
            return PageResponse.of(orders.findByStatus(parseStatus(status), p).map(OrderDto::of));
        }
        return PageResponse.of(orders.findAll(p).map(OrderDto::of));
    }

    @Transactional
    public OrderDto adminUpdateStatus(Long orderId, String statusText, String adminEmail) {
        OrderStatus next = parseStatus(statusText);
        CustomerOrder o = orders.findByIdForUpdate(orderId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy đơn hàng"));
        if (o.getStatus().isTerminal()) {
            throw ApiException.badRequest("Đơn hàng đã kết thúc (" + o.getStatus() + "), không thể đổi trạng thái");
        }
        if (next == OrderStatus.PENDING) {
            throw ApiException.badRequest("Không thể chuyển đơn về trạng thái chờ thanh toán");
        }
        boolean needsPayment = next == OrderStatus.PROCESSING || next == OrderStatus.SHIPPING;
        if (o.getStatus() == OrderStatus.PENDING && ZALOPAY.equals(o.getPaymentMethod())
                && (needsPayment || next == OrderStatus.COMPLETED)) {
            throw ApiException.badRequest("Đơn ZaloPay chưa thanh toán, không thể xử lý/giao hàng");
        }
        OrderStatus prev = o.getStatus();
        o.setStatus(next);
        if (next == OrderStatus.PAID || next == OrderStatus.COMPLETED) {
            o.setPaid(true); // COD hoàn thành = đã thu tiền
        }
        if (next == OrderStatus.CANCELLED || next == OrderStatus.FAILED) {
            restoreStock(o);
        }
        logs.log("ADMIN", "order_status", adminEmail, "orderId=" + orderId + ", " + prev + " -> " + next);
        return OrderDto.of(o);
    }

    // ------------------------------------------------------------------ nội bộ
    private void restoreStock(CustomerOrder o) {
        for (OrderItem it : o.getItems()) {
            products.findByIdForUpdate(it.getProductId()).ifPresent(p ->
                    p.getSizes().stream().filter(s -> s.getShoeSize().equals(it.getShoeSize())).findFirst()
                            .ifPresent(s -> s.setStock(s.getStock() + it.getQuantity())));
        }
    }

    private static OrderStatus parseStatus(String s) {
        try {
            return OrderStatus.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Trạng thái không hợp lệ: " + s);
        }
    }

    private static Pageable pageable(int page, int limit) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(limit, 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
    }
}
