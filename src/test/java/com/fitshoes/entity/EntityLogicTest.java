package com.fitshoes.entity;

import com.fitshoes.exception.ApiException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

import java.util.Set;

import static com.fitshoes.TestData.product;
import static org.assertj.core.api.Assertions.assertThat;

/** Kiểm thử hộp trắng logic nhỏ trong entity: Product.isOnSale/effectivePrice (biên), OrderStatus.isTerminal, mặc định của User. */
class EntityLogicTest {

    // ------------------------------------------------------------- Product.isOnSale: salePrice != null && salePrice < price
    @Test
    @DisplayName("isOnSale: salePrice null -> false")
    void onSale_nullSale() {
        Product p = product(1L, "A", 1000, null, "MEN", "40:1");
        assertThat(p.isOnSale()).isFalse();
        assertThat(p.effectivePrice()).isEqualTo(1000);
    }

    @Test
    @DisplayName("isOnSale: biên - salePrice = price - 1 -> true")
    void onSale_justBelow() {
        Product p = product(1L, "A", 1000, 999L, "MEN", "40:1");
        assertThat(p.isOnSale()).isTrue();
        assertThat(p.effectivePrice()).isEqualTo(999);
    }

    @Test
    @DisplayName("isOnSale: biên - salePrice = price -> false (dùng giá gốc)")
    void onSale_equal() {
        Product p = product(1L, "A", 1000, 1000L, "MEN", "40:1");
        assertThat(p.isOnSale()).isFalse();
        assertThat(p.effectivePrice()).isEqualTo(1000);
    }

    @Test
    @DisplayName("isOnSale: salePrice > price (dữ liệu bẩn) -> false, không bao giờ bán đắt hơn giá niêm yết")
    void onSale_above() {
        Product p = product(1L, "A", 1000, 1500L, "MEN", "40:1");
        assertThat(p.isOnSale()).isFalse();
        assertThat(p.effectivePrice()).isEqualTo(1000);
    }

    // ------------------------------------------------------------- OrderStatus.isTerminal
    @ParameterizedTest
    @EnumSource(OrderStatus.class)
    @DisplayName("isTerminal: đúng với COMPLETED, CANCELLED, FAILED; sai với các trạng thái còn lại")
    void isTerminal(OrderStatus status) {
        Set<OrderStatus> terminal = Set.of(OrderStatus.COMPLETED, OrderStatus.CANCELLED, OrderStatus.FAILED);
        assertThat(status.isTerminal()).isEqualTo(terminal.contains(status));
    }

    // ------------------------------------------------------------- mặc định
    @Test
    @DisplayName("User mới: role USER, provider LOCAL (mặc định an toàn - không tự có quyền admin)")
    void userDefaults() {
        User u = new User();
        assertThat(u.getRole()).isEqualTo(Role.USER);
        assertThat(u.getProvider()).isEqualTo(AuthProvider.LOCAL);
    }

    @Test
    @DisplayName("CustomerOrder.addItem: thiết lập quan hệ hai chiều; đơn mới chưa thanh toán")
    void orderAddItem() {
        CustomerOrder o = new CustomerOrder();
        OrderItem i = new OrderItem();
        o.addItem(i);
        assertThat(o.getItems()).containsExactly(i);
        assertThat(i.getOrder()).isSameAs(o);
        assertThat(o.isPaid()).isFalse();
    }

    // ------------------------------------------------------------- ApiException
    @Test
    @DisplayName("ApiException: các factory ánh xạ đúng mã HTTP")
    void apiExceptionFactories() {
        assertThat(ApiException.badRequest("m").getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(ApiException.unauthorized("m").getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(ApiException.forbidden("m").getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ApiException.notFound("m").getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(ApiException.conflict("m").getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ApiException.conflict("noi dung").getMessage()).isEqualTo("noi dung");
    }
}
