package com.fitshoes.service;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.*;
import com.fitshoes.repository.CustomerOrderRepository;
import com.fitshoes.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static com.fitshoes.TestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Kiểm thử hộp trắng OrderService.
 *  - createOrder      V(G)=8  (2 vòng lặp, 2 toán tử ba ngôi, 2 orElseThrow, 1 if tồn kho)
 *  - markPaid         V(G)=6
 *  - cancelByUser     V(G)=7 (6 đường khả thi; 1 đường bất khả thi do if(!cancellable) phụ thuộc dữ liệu)
 *  - adminUpdateStatus V(G)=14 -> 14 test case (AO-01..AO-14)
 *  - restoreStock     (qua markFailed/cancel): ifPresent có/không, filter size có/không
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock CustomerOrderRepository orders;
    @Mock ProductRepository products;
    @Mock LogService logs;

    OrderService service;
    final User owner = user(10L, "owner@x.com", Role.USER);
    final User other = user(11L, "other@x.com", Role.USER);
    final User admin = user(1L, "admin@x.com", Role.ADMIN);

    @BeforeEach
    void setUp() {
        service = new OrderService(orders, products, logs);
    }

    // ================================================================= createOrder
    @Test
    @DisplayName("createOrder: sản phẩm không tồn tại -> 404")
    void createOrder_productNotFound() {
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.empty());
        assertApiError(() -> service.createOrder(owner, checkout(null, line(1, "40", 1)), OrderService.ZALOPAY),
                HttpStatus.NOT_FOUND);
        verify(orders, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: kích cỡ không có -> 400")
    void createOrder_sizeNotFound() {
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(product(1L, "A", 100_000, null, "MEN", "40:5")));
        assertApiError(() -> service.createOrder(owner, checkout(null, line(1, "99", 1)), OrderService.ZALOPAY),
                HttpStatus.BAD_REQUEST);
        verify(orders, never()).save(any());
    }

    @Test
    @DisplayName("createOrder: biên tồn kho - yêu cầu = tồn kho thì được, nhiều hơn 1 thì bị từ chối")
    void createOrder_stockBoundary() {
        Product p = product(1L, "A", 100_000, null, "MEN", "40:2");
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));

        assertApiError(() -> service.createOrder(owner, checkout(null, line(1, "40", 3)), OrderService.COD),
                HttpStatus.BAD_REQUEST);
        assertThat(stock(p, "40")).isEqualTo(2);        // không bị trừ khi thất bại

        service.createOrder(owner, checkout(null, line(1, "40", 2)), OrderService.COD);
        assertThat(stock(p, "40")).isZero();            // đúng bằng tồn kho: hợp lệ
    }

    @Test
    @DisplayName("createOrder: thông báo thiếu hàng nêu rõ số còn lại")
    void createOrder_insufficientStockMessage() {
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(product(1L, "Giay A", 100_000, null, "MEN", "40:1")));
        assertThat(org.assertj.core.api.Assertions.catchThrowable(
                () -> service.createOrder(owner, checkout(null, line(1, "40", 2)), OrderService.COD)))
                .hasMessageContaining("chỉ còn 1 đôi");
    }

    @Test
    @DisplayName("createOrder ZaloPay: tính giá theo giá khuyến mãi từ DB, trừ kho, trạng thái PENDING")
    void createOrder_zalopay_usesSalePrice() {
        Product p = product(1L, "FitRun", 2_000_000, 1_500_000L, "MEN", "40:5");
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));

        CustomerOrder o = service.createOrder(owner, checkout("  giao gio hanh chinh ", line(1, "40", 2)), OrderService.ZALOPAY);

        assertThat(o.getAmount()).isEqualTo(3_000_000L);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(o.getPaymentMethod()).isEqualTo("ZALOPAY");
        assertThat(o.getNote()).isEqualTo("giao gio hanh chinh");
        assertThat(o.getReceiverName()).isEqualTo("Nguoi nhan");     // đã trim
        assertThat(stock(p, "40")).isEqualTo(3);
        assertThat(o.getItems()).hasSize(1);
        assertThat(o.getItems().get(0).getUnitPrice()).isEqualTo(1_500_000L);
        assertThat(o.getItems().get(0).getOrder()).isSameAs(o);
        verify(orders).save(o);
        verify(logs).log(eq("ORDER"), eq("create"), eq("owner@x.com"), contains("amount=3000000"));
    }

    @Test
    @DisplayName("createOrder COD: PROCESSING, ghi chú trống -> null, giá gốc khi không giảm")
    void createOrder_cod_noNote() {
        Product p = product(1L, "A", 500_000, null, "MEN", "40:5");
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));
        CustomerOrder o = service.createOrder(owner, checkout("   ", line(1, "40", 1)), OrderService.COD);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PROCESSING);
        assertThat(o.getNote()).isNull();
        assertThat(o.getAmount()).isEqualTo(500_000L);
    }

    @Test
    @DisplayName("createOrder: gộp dòng trùng (cùng sản phẩm + size), chỉ khóa sản phẩm một lần")
    void createOrder_mergesDuplicateLines() {
        Product p = product(1L, "A", 100_000, null, "MEN", "40:10");
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));
        CustomerOrder o = service.createOrder(owner, checkout(null, line(1, "40", 1), line(1, "40", 2)), OrderService.COD);
        assertThat(o.getItems()).hasSize(1);
        assertThat(o.getItems().get(0).getQuantity()).isEqualTo(3);
        assertThat(stock(p, "40")).isEqualTo(7);
        verify(products, times(1)).findByIdForUpdate(1L);
    }

    @Test
    @DisplayName("createOrder: cùng sản phẩm khác size tạo 2 dòng; nhiều sản phẩm được khóa theo thứ tự id tăng dần")
    void createOrder_lockOrderByProductId() {
        Product p1 = product(1L, "A", 100_000, null, "MEN", "40:5", "41:5");
        Product p2 = product(2L, "B", 200_000, null, "MEN", "41:5");
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p1));
        when(products.findByIdForUpdate(2L)).thenReturn(Optional.of(p2));

        CustomerOrder o = service.createOrder(owner,
                checkout(null, line(2, "41", 1), line(1, "41", 1), line(1, "40", 1)), OrderService.COD);

        assertThat(o.getItems()).hasSize(3);
        assertThat(o.getAmount()).isEqualTo(100_000L + 100_000L + 200_000L);
        InOrder inOrder = inOrder(products);
        inOrder.verify(products, atLeastOnce()).findByIdForUpdate(1L);   // mỗi dòng (sản phẩm+size) khóa một lần
        inOrder.verify(products).findByIdForUpdate(2L);
    }

    // ================================================================= markPaid (V(G)=6)
    @Test
    @DisplayName("markPaid: không thấy giao dịch -> 404")
    void markPaid_notFound() {
        when(orders.findByTransactionIdForUpdate("tx")).thenReturn(Optional.empty());
        assertApiError(() -> service.markPaid("tx", "zp", 1L), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("markPaid: đã thanh toán -> idempotent, không ghi log/không đổi")
    void markPaid_alreadyPaid() {
        CustomerOrder o = order(1L, owner, OrderStatus.PAID, "ZALOPAY", true, 100);
        o.setZpTransId("old");
        when(orders.findByTransactionIdForUpdate("tx")).thenReturn(Optional.of(o));
        service.markPaid("tx", "new", 100L);
        assertThat(o.getZpTransId()).isEqualTo("old");
        verifyNoInteractions(logs);
    }

    @Test
    @DisplayName("markPaid: sai số tiền -> 400, đơn không bị đánh dấu đã thanh toán")
    void markPaid_amountMismatch() {
        CustomerOrder o = order(1L, owner, OrderStatus.PENDING, "ZALOPAY", false, 100);
        when(orders.findByTransactionIdForUpdate("tx")).thenReturn(Optional.of(o));
        assertApiError(() -> service.markPaid("tx", "zp", 99L), HttpStatus.BAD_REQUEST);
        assertThat(o.isPaid()).isFalse();
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PENDING);
        verify(logs).log(eq("PAYMENT"), eq("amount_mismatch"), eq("owner@x.com"), contains("expected=100"));
    }

    @Test
    @DisplayName("markPaid: số tiền = null (truy vấn trạng thái) bỏ qua kiểm tra -> PAID")
    void markPaid_nullAmountSkipsCheck() {
        CustomerOrder o = order(1L, owner, OrderStatus.PENDING, "ZALOPAY", false, 100);
        when(orders.findByTransactionIdForUpdate("tx")).thenReturn(Optional.of(o));
        service.markPaid("tx", "zp1", null);
        assertThat(o.isPaid()).isTrue();
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(o.getZpTransId()).isEqualTo("zp1");
    }

    @Test
    @DisplayName("markPaid: số tiền khớp, đơn PENDING -> PAID")
    void markPaid_matchingAmount() {
        CustomerOrder o = order(1L, owner, OrderStatus.PENDING, "ZALOPAY", false, 100);
        when(orders.findByTransactionIdForUpdate("tx")).thenReturn(Optional.of(o));
        service.markPaid("tx", "zp1", 100L);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PAID);
        verify(logs).log(eq("PAYMENT"), eq("paid"), eq("owner@x.com"), contains("zpTransId=zp1"));
    }

    @Test
    @DisplayName("markPaid: đơn đã bị hủy nhưng tiền về -> paid=true, giữ CANCELLED, ghi log đối soát")
    void markPaid_onClosedOrder() {
        CustomerOrder o = order(1L, owner, OrderStatus.CANCELLED, "ZALOPAY", false, 100);
        when(orders.findByTransactionIdForUpdate("tx")).thenReturn(Optional.of(o));
        service.markPaid("tx", "zp1", 100L);
        assertThat(o.isPaid()).isTrue();
        assertThat(o.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(logs).log(eq("PAYMENT"), eq("paid_on_closed_order"), eq("owner@x.com"), any());
    }

    // ================================================================= markFailed + restoreStock
    @Test
    @DisplayName("markFailed: không có đơn -> không làm gì")
    void markFailed_notFound() {
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.empty());
        service.markFailed(5L, "x");
        verifyNoInteractions(products, logs);
    }

    @Test
    @DisplayName("markFailed: đơn không còn PENDING -> giữ nguyên, không hoàn kho")
    void markFailed_notPending() {
        CustomerOrder o = addItem(order(5L, owner, OrderStatus.PAID, "ZALOPAY", true, 100), 1L, "40", 2);
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        service.markFailed(5L, "x");
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PAID);
        verifyNoInteractions(products);
    }

    @Test
    @DisplayName("markFailed: PENDING -> FAILED và hoàn lại tồn kho")
    void markFailed_restoresStock() {
        CustomerOrder o = addItem(order(5L, owner, OrderStatus.PENDING, "ZALOPAY", false, 100), 1L, "40", 2);
        Product p = product(1L, "A", 100_000, null, "MEN", "40:3");
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));
        service.markFailed(5L, "expired");
        assertThat(o.getStatus()).isEqualTo(OrderStatus.FAILED);
        assertThat(stock(p, "40")).isEqualTo(5);
        verify(logs).log(eq("PAYMENT"), eq("failed"), eq("owner@x.com"), contains("expired"));
    }

    @Test
    @DisplayName("restoreStock: sản phẩm đã bị xóa hoặc size không còn thì bỏ qua, không lỗi")
    void restoreStock_missingProductOrSize() {
        CustomerOrder o = order(5L, owner, OrderStatus.PENDING, "ZALOPAY", false, 100);
        addItem(o, 1L, "40", 2);   // sản phẩm đã xóa
        addItem(o, 2L, "99", 1);   // size không còn
        Product p2 = product(2L, "B", 100_000, null, "MEN", "41:4");
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.empty());
        when(products.findByIdForUpdate(2L)).thenReturn(Optional.of(p2));
        service.markFailed(5L, "x");
        assertThat(stock(p2, "41")).isEqualTo(4);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.FAILED);
    }

    // ================================================================= cancelByUser (V(G)=7, 6 đường khả thi)
    @Test
    @DisplayName("cancelByUser: không tìm thấy -> 404")
    void cancel_notFound() {
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.empty());
        assertApiError(() -> service.cancelByUser(owner, 5L), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("cancelByUser: không phải chủ đơn -> 403")
    void cancel_notOwner() {
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(order(5L, owner, OrderStatus.PENDING, "ZALOPAY", false, 1)));
        assertApiError(() -> service.cancelByUser(other, 5L), HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("cancelByUser: PENDING -> CANCELLED, hoàn kho")
    void cancel_pending() {
        CustomerOrder o = addItem(order(5L, owner, OrderStatus.PENDING, "ZALOPAY", false, 1), 1L, "40", 2);
        Product p = product(1L, "A", 1, null, "MEN", "40:1");
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));
        assertThat(service.cancelByUser(owner, 5L).status()).isEqualTo("CANCELLED");
        assertThat(stock(p, "40")).isEqualTo(3);
        verify(logs).log("ORDER", "cancel", "owner@x.com", "orderId=5");
    }

    @Test
    @DisplayName("cancelByUser: PROCESSING chưa thanh toán (COD) -> được hủy")
    void cancel_processingUnpaid() {
        CustomerOrder o = order(5L, owner, OrderStatus.PROCESSING, "COD", false, 1);
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        assertThat(service.cancelByUser(owner, 5L).status()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("cancelByUser: PROCESSING đã thanh toán -> 400")
    void cancel_processingPaid() {
        CustomerOrder o = addItem(order(5L, owner, OrderStatus.PROCESSING, "ZALOPAY", true, 1), 1L, "40", 2);
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        assertApiError(() -> service.cancelByUser(owner, 5L), HttpStatus.BAD_REQUEST);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PROCESSING);   // không đổi trạng thái
        verifyNoInteractions(products);                                  // không hoàn kho
    }

    @Test
    @DisplayName("cancelByUser: SHIPPING -> 400, không hoàn kho")
    void cancel_shipping() {
        CustomerOrder o = addItem(order(5L, owner, OrderStatus.SHIPPING, "COD", false, 1), 1L, "40", 2);
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        assertApiError(() -> service.cancelByUser(owner, 5L), HttpStatus.BAD_REQUEST);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.SHIPPING);
        verifyNoInteractions(products);
    }

    @Test
    @DisplayName("cancelByUser: không phải chủ đơn -> đơn giữ nguyên, không hoàn kho")
    void cancel_notOwner_noSideEffects() {
        CustomerOrder o = addItem(order(5L, owner, OrderStatus.PENDING, "ZALOPAY", false, 1), 1L, "40", 2);
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        assertApiError(() -> service.cancelByUser(other, 5L), HttpStatus.FORBIDDEN);
        assertThat(o.getStatus()).isEqualTo(OrderStatus.PENDING);
        verifyNoInteractions(products, logs);
    }

    // ================================================================= attachTransaction
    @Test
    @DisplayName("attachTransaction: gắn mã giao dịch vào đơn; không thấy đơn -> 404")
    void attachTransaction_paths() {
        CustomerOrder o = order(5L, owner, OrderStatus.PENDING, "ZALOPAY", false, 1);
        when(orders.findById(5L)).thenReturn(Optional.of(o));
        when(orders.findById(6L)).thenReturn(Optional.empty());
        service.attachTransaction(5L, "261207_FS5");
        assertThat(o.getTransactionId()).isEqualTo("261207_FS5");
        assertApiError(() -> service.attachTransaction(6L, "x"), HttpStatus.NOT_FOUND);
    }

    // ================================================================= truy vấn + phân quyền
    @Test
    @DisplayName("listForUser: xem đơn người khác (không phải admin) -> 403")
    void listForUser_forbidden() {
        assertApiError(() -> service.listForUser(other, 10L, 0, 20), HttpStatus.FORBIDDEN);
        verifyNoInteractions(orders);
    }

    @Test
    @DisplayName("listForUser: chủ sở hữu và admin đều xem được; giới hạn phân trang được chặn")
    void listForUser_ownerAndAdmin() {
        CustomerOrder o = order(5L, owner, OrderStatus.PAID, "ZALOPAY", true, 1);
        when(orders.findByUserId(eq(10L), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(o)));

        assertThat(service.listForUser(owner, 10L, -5, 1000).content()).hasSize(1);
        assertThat(service.listForUser(admin, 10L, 0, 0).content()).hasSize(1);

        ArgumentCaptor<Pageable> cap = ArgumentCaptor.forClass(Pageable.class);
        verify(orders, times(2)).findByUserId(eq(10L), cap.capture());
        assertThat(cap.getAllValues().get(0).getPageNumber()).isZero();      // page âm -> 0
        assertThat(cap.getAllValues().get(0).getPageSize()).isEqualTo(100);  // limit > 100 -> 100
        assertThat(cap.getAllValues().get(1).getPageSize()).isEqualTo(1);    // limit < 1 -> 1
    }

    @Test
    @DisplayName("getForUser: 404 / 403 / chủ đơn / admin")
    void getForUser_paths() {
        when(orders.findById(5L)).thenReturn(Optional.of(order(5L, owner, OrderStatus.PAID, "COD", true, 1)));
        when(orders.findById(6L)).thenReturn(Optional.empty());
        assertApiError(() -> service.getForUser(owner, 6L), HttpStatus.NOT_FOUND);
        assertApiError(() -> service.getForUser(other, 5L), HttpStatus.FORBIDDEN);
        assertThat(service.getForUser(owner, 5L).id()).isEqualTo(5L);
        assertThat(service.getForUser(admin, 5L).id()).isEqualTo(5L);
    }

    @Test
    @DisplayName("getByTransactionForUser: 404 / 403 / chủ đơn / admin")
    void getByTransaction_paths() {
        when(orders.findByTransactionId("tx")).thenReturn(Optional.of(order(5L, owner, OrderStatus.PAID, "ZALOPAY", true, 1)));
        when(orders.findByTransactionId("none")).thenReturn(Optional.empty());
        assertApiError(() -> service.getByTransactionForUser(owner, "none"), HttpStatus.NOT_FOUND);
        assertApiError(() -> service.getByTransactionForUser(other, "tx"), HttpStatus.FORBIDDEN);
        assertThat(service.getByTransactionForUser(owner, "tx").id()).isEqualTo(5L);
        assertThat(service.getByTransactionForUser(admin, "tx").id()).isEqualTo(5L);
    }

    @Test
    @DisplayName("adminList: không lọc / lọc theo trạng thái (không phân biệt hoa thường) / trạng thái sai")
    void adminList_paths() {
        when(orders.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        when(orders.findByStatus(eq(OrderStatus.PAID), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        service.adminList("  ", 0, 20);
        service.adminList("paid", 0, 20);
        verify(orders).findAll(any(Pageable.class));
        verify(orders).findByStatus(eq(OrderStatus.PAID), any(Pageable.class));
        assertApiError(() -> service.adminList("WRONG", 0, 20), HttpStatus.BAD_REQUEST);
    }

    // ================================================================= adminUpdateStatus (V(G)=14)
    private CustomerOrder stub(OrderStatus status, String method, boolean paid) {
        CustomerOrder o = addItem(order(5L, owner, status, method, paid, 200_000), 1L, "40", 2);
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.of(o));
        return o;
    }

    @Test
    @DisplayName("AO-01 không tìm thấy đơn -> 404")
    void ao01_notFound() {
        when(orders.findByIdForUpdate(5L)).thenReturn(Optional.empty());
        assertApiError(() -> service.adminUpdateStatus(5L, "PAID", "a"), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("AO-02 đơn đã kết thúc (COMPLETED) -> 400")
    void ao02_terminal() {
        stub(OrderStatus.COMPLETED, "COD", true);
        assertApiError(() -> service.adminUpdateStatus(5L, "SHIPPING", "a"), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("AO-03 chuyển về PENDING -> 400")
    void ao03_backToPending() {
        stub(OrderStatus.PROCESSING, "COD", false);
        assertApiError(() -> service.adminUpdateStatus(5L, "PENDING", "a"), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("AO-04 ZaloPay chưa trả tiền -> PROCESSING bị chặn")
    void ao04_zaloPendingToProcessing() {
        stub(OrderStatus.PENDING, "ZALOPAY", false);
        assertApiError(() -> service.adminUpdateStatus(5L, "PROCESSING", "a"), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("AO-05 ZaloPay chưa trả tiền -> SHIPPING bị chặn (vế thứ 2 của needsPayment)")
    void ao05_zaloPendingToShipping() {
        stub(OrderStatus.PENDING, "ZALOPAY", false);
        assertApiError(() -> service.adminUpdateStatus(5L, "SHIPPING", "a"), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("AO-06 ZaloPay chưa trả tiền -> COMPLETED bị chặn (vế next==COMPLETED)")
    void ao06_zaloPendingToCompleted() {
        stub(OrderStatus.PENDING, "ZALOPAY", false);
        assertApiError(() -> service.adminUpdateStatus(5L, "COMPLETED", "a"), HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("AO-07 đơn COD ở PENDING (ZALOPAY.equals = false) -> cho phép PROCESSING")
    void ao07_codPendingAllowed() {
        CustomerOrder o = stub(OrderStatus.PENDING, "COD", false);
        assertThat(service.adminUpdateStatus(5L, "PROCESSING", "a").status()).isEqualTo("PROCESSING");
        assertThat(o.isPaid()).isFalse();
    }

    @Test
    @DisplayName("AO-08 ZaloPay đã PAID (status != PENDING) -> PROCESSING được phép")
    void ao08_zaloPaidToProcessing() {
        stub(OrderStatus.PAID, "ZALOPAY", true);
        assertThat(service.adminUpdateStatus(5L, "processing", "a").status()).isEqualTo("PROCESSING");
    }

    @Test
    @DisplayName("AO-09 ZaloPay PENDING -> PAID (đối soát thủ công) được phép, đánh dấu paid, không hoàn kho")
    void ao09_zaloPendingToPaid() {
        CustomerOrder o = stub(OrderStatus.PENDING, "ZALOPAY", false);
        service.adminUpdateStatus(5L, "PAID", "admin@x.com");
        assertThat(o.isPaid()).isTrue();
        verifyNoInteractions(products);
        verify(logs).log(eq("ADMIN"), eq("order_status"), eq("admin@x.com"), contains("PENDING -> PAID"));
    }

    @Test
    @DisplayName("AO-10 COD PROCESSING -> COMPLETED: đã thu tiền (paid = true)")
    void ao10_codCompleted() {
        CustomerOrder o = stub(OrderStatus.PROCESSING, "COD", false);
        service.adminUpdateStatus(5L, "COMPLETED", "a");
        assertThat(o.isPaid()).isTrue();
    }

    @Test
    @DisplayName("AO-11 PROCESSING -> SHIPPING: không đổi paid, không hoàn kho")
    void ao11_shippingNoSideEffects() {
        CustomerOrder o = stub(OrderStatus.PROCESSING, "COD", false);
        service.adminUpdateStatus(5L, "SHIPPING", "a");
        assertThat(o.isPaid()).isFalse();
        verifyNoInteractions(products);
    }

    @Test
    @DisplayName("AO-12 PROCESSING -> CANCELLED: hoàn kho")
    void ao12_cancelRestoresStock() {
        stub(OrderStatus.PROCESSING, "COD", false);
        Product p = product(1L, "A", 1, null, "MEN", "40:1");
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));
        service.adminUpdateStatus(5L, "CANCELLED", "a");
        assertThat(stock(p, "40")).isEqualTo(3);
    }

    @Test
    @DisplayName("AO-13 ZaloPay PENDING -> FAILED (vế next==FAILED): hoàn kho")
    void ao13_failedRestoresStock() {
        stub(OrderStatus.PENDING, "ZALOPAY", false);
        Product p = product(1L, "A", 1, null, "MEN", "40:0");
        when(products.findByIdForUpdate(1L)).thenReturn(Optional.of(p));
        service.adminUpdateStatus(5L, "FAILED", "a");
        assertThat(stock(p, "40")).isEqualTo(2);
    }

    @Test
    @DisplayName("AO-14 trạng thái không hợp lệ -> 400 ngay, chưa chạm DB")
    void ao14_invalidStatus() {
        assertApiError(() -> service.adminUpdateStatus(5L, "FOO", "a"), HttpStatus.BAD_REQUEST);
        verifyNoInteractions(orders);
    }
}
