package com.fitshoes.dto;

import com.fitshoes.dto.Dtos.*;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Kiểm thử hộp trắng các ràng buộc Bean Validation tại BIÊN (min-1, min, max, max+1). */
class DtoValidationTest {

    static ValidatorFactory factory;
    static Validator validator;

    @BeforeAll
    static void init() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    private static Set<String> invalid(Object o) {
        return validator.validate(o).stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    private static RegisterRequest reg(String name, String email, String password) {
        return new RegisterRequest(name, email, password, null, null);
    }

    // ------------------------------------------------------------- RegisterRequest
    @Test
    @DisplayName("mật khẩu: 5 ký tự sai; 6 và 72 ký tự đúng; 73 ký tự sai")
    void password_boundaries() {
        assertThat(invalid(reg("A", "a@b.com", "12345"))).contains("password");
        assertThat(invalid(reg("A", "a@b.com", "123456"))).isEmpty();
        assertThat(invalid(reg("A", "a@b.com", "x".repeat(72)))).isEmpty();
        assertThat(invalid(reg("A", "a@b.com", "x".repeat(73)))).contains("password");
    }

    @Test
    @DisplayName("mật khẩu thiếu hoặc rỗng -> không hợp lệ")
    void password_blank() {
        assertThat(invalid(reg("A", "a@b.com", null))).contains("password");
        assertThat(invalid(reg("A", "a@b.com", "  "))).contains("password");
    }

    @Test
    @DisplayName("email: sai định dạng, rỗng; biên độ dài 150 ký tự đúng, 151 sai")
    void email_rules() {
        assertThat(invalid(reg("A", "not-an-email", "123456"))).contains("email");
        assertThat(invalid(reg("A", "", "123456"))).contains("email");
        // Email ĐÚNG định dạng (phần trước @ <= 64, mỗi nhãn tên miền <= 63) để chỉ @Size(max = 150) quyết định kết quả.
        assertThat(invalid(reg("A", longEmail(150), "123456"))).isEmpty();
        assertThat(invalid(reg("A", longEmail(151), "123456"))).contains("email");
    }

    /** Email hợp lệ có đúng {@code length} ký tự: 64 ký tự + "@" + nhãn 63 ký tự + "." + nhãn n ký tự + ".com". */
    private static String longEmail(int length) {
        String email = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(length - 133) + ".com";
        assertThat(email).hasSize(length);
        return email;
    }

    @Test
    @DisplayName("tên: rỗng sai; 100 ký tự đúng; 101 ký tự sai")
    void name_boundaries() {
        assertThat(invalid(reg("", "a@b.com", "123456"))).contains("name");
        assertThat(invalid(reg("n".repeat(100), "a@b.com", "123456"))).isEmpty();
        assertThat(invalid(reg("n".repeat(101), "a@b.com", "123456"))).contains("name");
    }

    // ------------------------------------------------------------- CheckoutItem
    @Test
    @DisplayName("số lượng: 0 sai; 1 và 20 đúng; 21 sai; null sai")
    void quantity_boundaries() {
        assertThat(invalid(new CheckoutItem(1L, "40", 0))).contains("quantity");
        assertThat(invalid(new CheckoutItem(1L, "40", 1))).isEmpty();
        assertThat(invalid(new CheckoutItem(1L, "40", 20))).isEmpty();
        assertThat(invalid(new CheckoutItem(1L, "40", 21))).contains("quantity");
        assertThat(invalid(new CheckoutItem(1L, "40", null))).contains("quantity");
    }

    @Test
    @DisplayName("dòng hàng: thiếu productId / size rỗng")
    void checkoutItem_required() {
        assertThat(invalid(new CheckoutItem(null, "40", 1))).contains("productId");
        assertThat(invalid(new CheckoutItem(1L, " ", 1))).contains("size");
    }

    @Test
    @DisplayName("CheckoutRequest: giỏ hàng rỗng sai; ràng buộc lan xuống từng dòng hàng (@Valid)")
    void checkoutRequest_cascade() {
        assertThat(invalid(new CheckoutRequest(List.of(), "A", "09", "addr", null))).contains("items");
        Set<String> cascaded = invalid(new CheckoutRequest(List.of(new CheckoutItem(1L, "40", 0)), "A", "09", "addr", null));
        assertThat(cascaded).contains("items[0].quantity");
        assertThat(invalid(new CheckoutRequest(List.of(new CheckoutItem(1L, "40", 1)), "", "09", "addr", null)))
                .contains("receiverName");
        assertThat(invalid(new CheckoutRequest(List.of(new CheckoutItem(1L, "40", 1)), "A", "09", "a".repeat(256), null)))
                .contains("shippingAddress");
        assertThat(invalid(new CheckoutRequest(List.of(new CheckoutItem(1L, "40", 1)), "A", "09", "addr", "n".repeat(501))))
                .contains("note");
    }

    // ------------------------------------------------------------- ProductRequest / SizeStockDto / DiscountRequest
    private static ProductRequest product(Long price, Long sale, List<SizeStockDto> sizes) {
        return new ProductRequest("Giay", null, price, sale, "Running", "MEN", null, sizes);
    }

    @Test
    @DisplayName("giá: 0 và âm sai; 1 đúng; null sai; giá khuyến mãi 0 sai")
    void price_boundaries() {
        List<SizeStockDto> ok = List.of(new SizeStockDto("40", 1));
        assertThat(invalid(product(0L, null, ok))).contains("price");
        assertThat(invalid(product(-5L, null, ok))).contains("price");
        assertThat(invalid(product(1L, null, ok))).isEmpty();
        assertThat(invalid(product(null, null, ok))).contains("price");
        assertThat(invalid(product(100L, 0L, ok))).contains("salePrice");
    }

    @Test
    @DisplayName("sizes: rỗng sai; tồn kho âm sai (-1), 0 đúng; size trống sai; size 11 ký tự sai")
    void sizes_rules() {
        assertThat(invalid(product(100L, null, List.of()))).contains("sizes");
        assertThat(invalid(product(100L, null, List.of(new SizeStockDto("40", -1))))).contains("sizes[0].stock");
        assertThat(invalid(product(100L, null, List.of(new SizeStockDto("40", 0))))).isEmpty();
        assertThat(invalid(product(100L, null, List.of(new SizeStockDto(" ", 1))))).contains("sizes[0].size");
        assertThat(invalid(product(100L, null, List.of(new SizeStockDto("1".repeat(11), 1))))).contains("sizes[0].size");
    }

    @Test
    @DisplayName("phần trăm giảm giá: -1 sai; 0 và 90 đúng; 91 sai; null sai")
    void discount_boundaries() {
        assertThat(invalid(new DiscountRequest(-1))).contains("percent");
        assertThat(invalid(new DiscountRequest(0))).isEmpty();
        assertThat(invalid(new DiscountRequest(90))).isEmpty();
        assertThat(invalid(new DiscountRequest(91))).contains("percent");
        assertThat(invalid(new DiscountRequest(null))).contains("percent");
    }

    // ------------------------------------------------------------- ChatRequest / ProfileRequest
    @Test
    @DisplayName("chat: rỗng sai; 1000 ký tự đúng; 1001 sai")
    void chat_boundaries() {
        assertThat(invalid(new ChatRequest("  ", null))).contains("message");
        assertThat(invalid(new ChatRequest("m".repeat(1000), null))).isEmpty();
        assertThat(invalid(new ChatRequest("m".repeat(1001), null))).contains("message");
        assertThat(invalid(new ChatRequest("hi", "u".repeat(65)))).contains("userId");
    }

    @Test
    @DisplayName("hồ sơ: mật khẩu mới 5 ký tự sai, 6 đúng, null được phép (không đổi)")
    void profile_newPassword() {
        assertThat(invalid(new ProfileRequest(null, null, null, null, "12345"))).contains("newPassword");
        assertThat(invalid(new ProfileRequest(null, null, null, null, "123456"))).isEmpty();
        assertThat(invalid(new ProfileRequest(null, null, null, null, null))).isEmpty();
    }

    @Test
    @DisplayName("trường đăng nhập: email/mật khẩu rỗng bị từ chối")
    void login_required() {
        assertThat(invalid(new LoginRequest("", ""))).containsExactlyInAnyOrder("email", "password");
        assertThat(invalid(new GoogleLoginRequest(" "))).contains("credential");
    }
}
