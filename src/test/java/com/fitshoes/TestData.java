package com.fitshoes;

import com.fitshoes.dto.Dtos.CheckoutItem;
import com.fitshoes.dto.Dtos.CheckoutRequest;
import com.fitshoes.dto.Dtos.OrderDto;
import com.fitshoes.entity.*;
import com.fitshoes.exception.ApiException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Dữ liệu và hàm hỗ trợ dùng chung cho các bộ kiểm thử. */
public final class TestData {

    private TestData() {
    }

    public static User user(Long id, String email, Role role) {
        User u = new User();
        u.setId(id);
        u.setName("Nguyen Van " + id);
        u.setEmail(email);
        u.setRole(role);
        return u;
    }

    /** sizeStock có dạng "40:5" (kích cỡ:tồn kho). */
    public static Product product(Long id, String title, long price, Long salePrice, String gender, String... sizeStock) {
        Product p = new Product();
        p.setId(id);
        p.setTitle(title);
        p.setPrice(price);
        p.setSalePrice(salePrice);
        p.setCategory("Running");
        p.setGender(gender);
        List<SizeStock> sizes = new ArrayList<>();
        for (String s : sizeStock) {
            String[] kv = s.split(":");
            sizes.add(new SizeStock(kv[0], Integer.parseInt(kv[1])));
        }
        p.setSizes(sizes);
        return p;
    }

    public static int stock(Product p, String size) {
        return p.getSizes().stream().filter(s -> s.getShoeSize().equals(size)).findFirst().orElseThrow().getStock();
    }

    public static CustomerOrder order(Long id, User owner, OrderStatus status, String method, boolean paid, long amount) {
        CustomerOrder o = new CustomerOrder();
        o.setId(id);
        o.setUser(owner);
        o.setStatus(status);
        o.setPaymentMethod(method);
        o.setPaid(paid);
        o.setAmount(amount);
        o.setReceiverName("Nguoi nhan");
        o.setReceiverPhone("0900000000");
        o.setShippingAddress("1 Pho Hue, Ha Noi");
        return o;
    }

    public static CustomerOrder addItem(CustomerOrder o, Long productId, String size, int qty) {
        OrderItem it = new OrderItem();
        it.setProductId(productId);
        it.setProductTitle("Item " + productId);
        it.setShoeSize(size);
        it.setQuantity(qty);
        it.setUnitPrice(100_000L);
        o.addItem(it);
        return o;
    }

    public static CheckoutItem line(long productId, String size, int qty) {
        return new CheckoutItem(productId, size, qty);
    }

    public static CheckoutRequest checkout(String note, CheckoutItem... items) {
        return new CheckoutRequest(List.of(items), "  Nguoi nhan ", " 0900000000 ", " 1 Pho Hue, Ha Noi ", note);
    }

    public static OrderDto orderDto(Long id, String status, boolean paid) {
        return new OrderDto(id, 5L, "Nguyen Van 5", "u5@x.com", List.of(), 300_000L, status, "ZALOPAY",
                "261105_FS" + id, paid, "A", "0900000000", "Ha Noi", null, null);
    }

    /** Khẳng định lời gọi ném ApiException với đúng mã HTTP. */
    public static void assertApiError(ThrowingCallable call, HttpStatus status) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(status));
    }
}
