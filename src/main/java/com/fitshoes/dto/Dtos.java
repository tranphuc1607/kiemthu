package com.fitshoes.dto;

import com.fitshoes.entity.CustomerOrder;
import com.fitshoes.entity.OrderItem;
import com.fitshoes.entity.Product;
import com.fitshoes.entity.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.Page;

import java.time.LocalDateTime;
import java.util.List;

/** Toàn bộ request/response DTO của API. */
public final class Dtos {

    private Dtos() {
    }

    // ---------- chung ----------
    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        public static <T> PageResponse<T> of(Page<T> p) {
            return new PageResponse<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
        }
    }

    // ---------- auth / user ----------
    public record RegisterRequest(
            @NotBlank(message = "Họ tên không được để trống") @Size(max = 100, message = "Họ tên tối đa 100 ký tự") String name,
            @NotBlank(message = "Email không được để trống") @Email(message = "Email không hợp lệ") @Size(max = 150) String email,
            @NotBlank(message = "Mật khẩu không được để trống") @Size(min = 6, max = 72, message = "Mật khẩu từ 6 đến 72 ký tự") String password,
            @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự") String phone,
            @Size(max = 255, message = "Địa chỉ tối đa 255 ký tự") String address) {
    }

    public record LoginRequest(
            @NotBlank(message = "Email không được để trống") String email,
            @NotBlank(message = "Mật khẩu không được để trống") String password) {
    }

    public record GoogleLoginRequest(@NotBlank(message = "Thiếu Google credential") String credential) {
    }

    public record UserDto(Long id, String name, String email, String phone, String address,
                          String avatar, String role, LocalDateTime createdAt) {
        public static UserDto of(User u) {
            return new UserDto(u.getId(), u.getName(), u.getEmail(), u.getPhone(), u.getAddress(),
                    u.getAvatar(), u.getRole().name(), u.getCreatedAt());
        }
    }

    public record AuthResponse(String token, UserDto user) {
    }

    public record ProfileRequest(
            @Size(max = 100, message = "Họ tên tối đa 100 ký tự") String name,
            @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự") String phone,
            @Size(max = 255, message = "Địa chỉ tối đa 255 ký tự") String address,
            String currentPassword,
            @Size(min = 6, max = 72, message = "Mật khẩu mới từ 6 đến 72 ký tự") String newPassword) {
    }

    // ---------- sản phẩm ----------
    public record SizeStockDto(
            @NotBlank(message = "Kích cỡ không được để trống") @Size(max = 10, message = "Kích cỡ tối đa 10 ký tự") String size,
            @NotNull(message = "Tồn kho không được để trống") @Min(value = 0, message = "Tồn kho không được âm") Integer stock) {
    }

    public record ProductRequest(
            @NotBlank(message = "Tên sản phẩm không được để trống") @Size(max = 200) String title,
            @Size(max = 4000, message = "Mô tả tối đa 4000 ký tự") String description,
            @NotNull(message = "Giá không được để trống") @Positive(message = "Giá phải lớn hơn 0") Long price,
            @Positive(message = "Giá khuyến mãi phải lớn hơn 0") Long salePrice,
            @NotBlank(message = "Danh mục không được để trống") @Size(max = 50) String category,
            @NotBlank(message = "Giới tính không được để trống") String gender,
            @Size(max = 255) String imageUrl,
            @NotEmpty(message = "Cần ít nhất một kích cỡ") @Valid List<SizeStockDto> sizes) {
    }

    public record DiscountRequest(
            @NotNull(message = "Thiếu phần trăm giảm") @Min(value = 0, message = "Tối thiểu 0") @Max(value = 90, message = "Tối đa 90") Integer percent) {
    }

    public record ProductDto(Long id, String title, String description, Long price, Long salePrice,
                             long effectivePrice, boolean onSale, String category, String gender,
                             String imageUrl, List<SizeStockDto> sizes, int totalStock) {
        public static ProductDto of(Product p) {
            List<SizeStockDto> sizes = p.getSizes().stream()
                    .map(s -> new SizeStockDto(s.getShoeSize(), s.getStock())).toList();
            int total = sizes.stream().mapToInt(SizeStockDto::stock).sum();
            return new ProductDto(p.getId(), p.getTitle(), p.getDescription(), p.getPrice(),
                    p.isOnSale() ? p.getSalePrice() : null, p.effectivePrice(), p.isOnSale(),
                    p.getCategory(), p.getGender(), p.getImageUrl(), sizes, total);
        }
    }

    // ---------- đơn hàng / thanh toán ----------
    public record CheckoutItem(
            @NotNull(message = "Thiếu mã sản phẩm") Long productId,
            @NotBlank(message = "Thiếu kích cỡ") @Size(max = 10) String size,
            @NotNull(message = "Thiếu số lượng") @Min(value = 1, message = "Số lượng tối thiểu 1") @Max(value = 20, message = "Số lượng tối đa 20 mỗi dòng") Integer quantity) {
    }

    public record CheckoutRequest(
            @NotEmpty(message = "Giỏ hàng trống") @Valid List<CheckoutItem> items,
            @NotBlank(message = "Họ tên người nhận không được để trống") @Size(max = 100) String receiverName,
            @NotBlank(message = "Số điện thoại người nhận không được để trống") @Size(max = 20) String receiverPhone,
            @NotBlank(message = "Địa chỉ giao hàng không được để trống") @Size(max = 255) String shippingAddress,
            @Size(max = 500) String note) {
    }

    public record OrderItemDto(Long productId, String title, String imageUrl, String size, Integer quantity, Long unitPrice) {
        public static OrderItemDto of(OrderItem i) {
            return new OrderItemDto(i.getProductId(), i.getProductTitle(), i.getImageUrl(), i.getShoeSize(),
                    i.getQuantity(), i.getUnitPrice());
        }
    }

    public record OrderDto(Long id, Long userId, String userName, String userEmail, List<OrderItemDto> items,
                           Long amount, String status, String paymentMethod, String transactionId, boolean paid,
                           String receiverName, String receiverPhone, String shippingAddress, String note,
                           LocalDateTime createdAt) {
        /** Gọi trong transaction vì items là lazy. */
        public static OrderDto of(CustomerOrder o) {
            return new OrderDto(o.getId(), o.getUser().getId(), o.getUser().getName(), o.getUser().getEmail(),
                    o.getItems().stream().map(OrderItemDto::of).toList(), o.getAmount(), o.getStatus().name(),
                    o.getPaymentMethod(), o.getTransactionId(), o.isPaid(), o.getReceiverName(), o.getReceiverPhone(),
                    o.getShippingAddress(), o.getNote(), o.getCreatedAt());
        }
    }

    public record StatusRequest(@NotBlank(message = "Thiếu trạng thái") String status) {
    }

    public record RoleRequest(@NotBlank(message = "Thiếu vai trò") String role) {
    }

    public record PaymentResponse(Long orderId, String transactionId, String orderUrl, String qrCode) {
    }

    // ---------- chatbot ----------
    public record ChatRequest(
            @NotBlank(message = "Tin nhắn không được để trống") @Size(max = 1000, message = "Tin nhắn tối đa 1000 ký tự") String message,
            @Size(max = 64) String userId) {
    }

    public record ChatResponse(String reply) {
    }

    // ---------- thống kê ----------
    public record RevenuePoint(String label, long revenue, long orders) {
    }

    public record RevenueStats(long totalRevenue, long paidOrders, long totalOrders,
                               java.util.Map<String, Long> ordersByStatus,
                               List<RevenuePoint> daily, List<RevenuePoint> monthly) {
    }
}
