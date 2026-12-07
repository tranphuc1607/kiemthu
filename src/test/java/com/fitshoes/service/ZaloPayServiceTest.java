package com.fitshoes.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitshoes.config.AppProperties;
import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.CustomerOrder;
import com.fitshoes.entity.OrderStatus;
import com.fitshoes.entity.Role;
import com.fitshoes.entity.User;
import com.fitshoes.exception.ApiException;
import com.fitshoes.repository.CustomerOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.fitshoes.TestData.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/**
 * Kiểm thử hộp trắng ZaloPayService với máy chủ ZaloPay giả (MockRestServiceServer):
 *  - createPayment: 5 đường (thành công, từ chối, không phản hồi, lỗi mạng, lỗi nội bộ) + chưa cấu hình
 *  - handleCallback: V(G)=4 (chưa cấu hình / sai MAC / thành công / ngoại lệ)
 *  - syncStatus: các nhánh return_code 1 / 2 / 3 / null / không phải số
 */
@ExtendWith(MockitoExtension.class)
class ZaloPayServiceTest {

    @Mock OrderService orderService;
    @Mock CustomerOrderRepository orders;
    @Mock LogService logs;

    final AppProperties props = new AppProperties();
    final ObjectMapper mapper = new ObjectMapper();
    MockRestServiceServer server;
    ZaloPayService service;

    final User user = user(5L, "u5@x.com", Role.USER);
    final CheckoutRequest req = checkout(null, line(3, "40", 2));

    @BeforeEach
    void setUp() {
        props.getZalopay().setAppId("APP");
        props.getZalopay().setKey1("K1");
        props.getZalopay().setKey2("K2");
        props.getZalopay().setEndpoint("https://zalo.test/v2");
        props.getZalopay().setCallbackUrl("https://shop.test/api/pay/zalopay/callback");
        props.getZalopay().setRedirectUrl("http://localhost:8081/");

        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new ZaloPayService(props, orderService, orders, logs, mapper, builder.build());
    }

    // ----------------------------------------------------------------- tiện ích
    private CustomerOrder pendingOrder() {
        return addItem(order(7L, user, OrderStatus.PENDING, "ZALOPAY", false, 300_000), 3L, "40", 2);
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String pair : body.split("&")) {
            String[] kv = pair.split("=", 2);
            m.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return m;
    }

    private static void assertCreateForm(ClientHttpRequest request, boolean withCallback) {
        Map<String, String> f = parseForm(((MockClientHttpRequest) request).getBodyAsString());
        assertThat(f).containsEntry("app_id", "APP")
                .containsEntry("amount", "300000")
                .containsEntry("app_user", "user5")
                .containsEntry("expire_duration_seconds", "900");
        assertThat(f.get("app_trans_id")).matches("\\d{6}_FS7");
        assertThat(f.containsKey("callback_url")).isEqualTo(withCallback);
        assertThat(f.get("embed_data")).contains("\"redirecturl\":\"http://localhost:8081/\"").contains("\"orderId\":7");
        assertThat(f.get("item")).contains("\"itemname\":\"Item 3 - 40\"").contains("\"itemquantity\":2");
        // chữ ký phải được tính đúng theo công thức ZaloPay bằng key1
        String raw = String.join("|", f.get("app_id"), f.get("app_trans_id"), f.get("app_user"), f.get("amount"),
                f.get("app_time"), f.get("embed_data"), f.get("item"));
        assertThat(f.get("mac")).isEqualTo(ZaloPayService.hmacSha256("K1", raw));
    }

    private Map<String, Object> callbackBody(String data, String mac) {
        Map<String, Object> m = new HashMap<>();
        m.put("data", data);
        m.put("mac", mac);
        return m;
    }

    // ----------------------------------------------------------------- hmacSha256
    @Test
    @DisplayName("hmacSha256: khớp vector kiểm thử chuẩn của HMAC-SHA256")
    void hmac_knownVector() {
        assertThat(ZaloPayService.hmacSha256("key", "The quick brown fox jumps over the lazy dog"))
                .isEqualTo("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }

    // ----------------------------------------------------------------- createPayment
    @Test
    @DisplayName("createPayment: chưa cấu hình ZaloPay -> 503, không tạo đơn")
    void create_notConfigured() {
        props.getZalopay().setAppId("");
        assertApiError(() -> service.createPayment(user, req), SERVICE_UNAVAILABLE);
        verify(orderService, never()).createOrder(any(), any(), any());
    }

    @Test
    @DisplayName("createPayment: thành công -> form đúng + MAC đúng + trả orderUrl, gắn mã giao dịch (AT-05)")
    void create_success() {
        when(orderService.createOrder(user, req, OrderService.ZALOPAY)).thenReturn(pendingOrder());
        server.expect(requestTo("https://zalo.test/v2/create"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> assertCreateForm(request, true))
                .andRespond(withSuccess("{\"return_code\":1,\"return_message\":\"ok\","
                        + "\"order_url\":\"https://gateway.test/pay?o=abc\",\"qr_code\":\"000201\"}", MediaType.APPLICATION_JSON));

        PaymentResponse res = service.createPayment(user, req);

        server.verify();
        assertThat(res.orderId()).isEqualTo(7L);
        assertThat(res.transactionId()).matches("\\d{6}_FS7");
        assertThat(res.orderUrl()).isEqualTo("https://gateway.test/pay?o=abc");
        assertThat(res.qrCode()).isEqualTo("000201");
        verify(orderService).attachTransaction(eq(7L), matches("\\d{6}_FS7"));
        verify(logs).log(eq("PAYMENT"), eq("create"), eq("u5@x.com"), contains("orderId=7"));
    }

    @Test
    @DisplayName("createPayment: callback_url để trống -> không gửi tham số callback_url; thiếu qr_code -> null")
    void create_withoutCallbackUrl() {
        props.getZalopay().setCallbackUrl("");
        when(orderService.createOrder(user, req, OrderService.ZALOPAY)).thenReturn(pendingOrder());
        server.expect(requestTo("https://zalo.test/v2/create"))
                .andExpect(request -> assertCreateForm(request, false))
                .andRespond(withSuccess("{\"return_code\":1,\"order_url\":\"https://g.test/x\"}", MediaType.APPLICATION_JSON));
        PaymentResponse res = service.createPayment(user, req);
        assertThat(res.qrCode()).isNull();
    }

    @Test
    @DisplayName("createPayment: return_code != 1 -> hủy đơn (hoàn kho) + 502 kèm lý do")
    void create_gatewayRejects() {
        when(orderService.createOrder(user, req, OrderService.ZALOPAY)).thenReturn(pendingOrder());
        server.expect(requestTo("https://zalo.test/v2/create"))
                .andRespond(withSuccess("{\"return_code\":2,\"return_message\":\"invalid amount\"}", MediaType.APPLICATION_JSON));

        ApiException ex = (ApiException) catchThrowable(() -> service.createPayment(user, req));

        assertThat(ex.getStatus()).isEqualTo(BAD_GATEWAY);
        assertThat(ex.getMessage()).contains("invalid amount");
        verify(orderService).markFailed(eq(7L), contains("zalopay_create_error"));
    }

    @Test
    @DisplayName("createPayment: ZaloPay trả về thân rỗng -> 502 + hủy đơn")
    void create_emptyResponse() {
        when(orderService.createOrder(user, req, OrderService.ZALOPAY)).thenReturn(pendingOrder());
        server.expect(requestTo("https://zalo.test/v2/create")).andRespond(withSuccess());
        ApiException ex = (ApiException) catchThrowable(() -> service.createPayment(user, req));
        assertThat(ex.getStatus()).isEqualTo(BAD_GATEWAY);
        assertThat(ex.getMessage()).contains("không có phản hồi");
        verify(orderService).markFailed(eq(7L), anyString());
    }

    @Test
    @DisplayName("createPayment: lỗi HTTP 5xx từ ZaloPay -> 502 + hủy đơn")
    void create_serverError() {
        when(orderService.createOrder(user, req, OrderService.ZALOPAY)).thenReturn(pendingOrder());
        server.expect(requestTo("https://zalo.test/v2/create")).andRespond(withServerError());
        assertApiError(() -> service.createPayment(user, req), BAD_GATEWAY);
        verify(orderService).markFailed(7L, "zalopay_unreachable");
    }

    @Test
    @DisplayName("createPayment: lỗi nội bộ khi dựng dữ liệu -> 500 + hủy đơn, không gọi ZaloPay")
    void create_internalError() throws Exception {
        ObjectMapper badMapper = mock(ObjectMapper.class);
        when(badMapper.writeValueAsString(any())).thenThrow(new JsonProcessingException("boom") { });
        ZaloPayService svc = new ZaloPayService(props, orderService, orders, logs, badMapper, RestClient.create());
        when(orderService.createOrder(user, req, OrderService.ZALOPAY)).thenReturn(pendingOrder());

        assertApiError(() -> svc.createPayment(user, req), INTERNAL_SERVER_ERROR);
        verify(orderService).markFailed(7L, "internal_error");
        verify(orderService, never()).attachTransaction(any(), any());
    }

    // ----------------------------------------------------------------- handleCallback (V(G)=4)
    @Test
    @DisplayName("callback: chưa cấu hình -> return_code 0 (cho ZaloPay gọi lại)")
    void callback_notConfigured() {
        props.getZalopay().setKey2("");
        assertThat(service.handleCallback(callbackBody("{}", "x")).get("return_code")).isEqualTo(0);
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("callback: sai MAC -> return_code -1, không cập nhật đơn")
    void callback_wrongMac() {
        Map<String, Object> res = service.handleCallback(callbackBody("{\"app_trans_id\":\"t\"}", "deadbeef"));
        assertThat(res.get("return_code")).isEqualTo(-1);
        assertThat(res.get("return_message")).isEqualTo("mac not equal");
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("callback: thiếu data/mac -> bị coi là sai MAC")
    void callback_missingFields() {
        assertThat(service.handleCallback(new HashMap<>()).get("return_code")).isEqualTo(-1);
    }

    @Test
    @DisplayName("callback: MAC hợp lệ -> markPaid với đúng mã giao dịch, zpTransId, số tiền")
    void callback_success() {
        String data = "{\"app_trans_id\":\"261105_FS7\",\"zp_trans_id\":123,\"amount\":300000}";
        Map<String, Object> res = service.handleCallback(callbackBody(data, ZaloPayService.hmacSha256("K2", data)));
        assertThat(res.get("return_code")).isEqualTo(1);
        assertThat(res.get("return_message")).isEqualTo("success");
        verify(orderService).markPaid("261105_FS7", "123", 300000L);
    }

    @Test
    @DisplayName("callback: markPaid ném lỗi (vd. lệch số tiền) -> return_code 0")
    void callback_markPaidFails() {
        String data = "{\"app_trans_id\":\"t\",\"zp_trans_id\":1,\"amount\":1}";
        doThrow(ApiException.badRequest("lech tien")).when(orderService).markPaid(any(), any(), any());
        assertThat(service.handleCallback(callbackBody(data, ZaloPayService.hmacSha256("K2", data))).get("return_code"))
                .isEqualTo(0);
    }

    @Test
    @DisplayName("callback: data không phải JSON dù MAC đúng -> return_code 0")
    void callback_malformedJson() {
        String data = "not-json";
        assertThat(service.handleCallback(callbackBody(data, ZaloPayService.hmacSha256("K2", data))).get("return_code"))
                .isEqualTo(0);
        verifyNoInteractions(orderService);
    }

    // ----------------------------------------------------------------- syncStatus
    private void expectQuery(String json) {
        server.expect(requestTo("https://zalo.test/v2/query"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    Map<String, String> f = parseForm(((MockClientHttpRequest) request).getBodyAsString());
                    assertThat(f).containsEntry("app_id", "APP").containsEntry("app_trans_id", "tx");
                    assertThat(f.get("mac")).isEqualTo(ZaloPayService.hmacSha256("K1", "APP|tx|K1"));
                })
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("syncStatus: đã thanh toán -> trả luôn, không gọi ZaloPay")
    void sync_alreadyPaid() {
        OrderDto paid = orderDto(7L, "PAID", true);
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(paid);
        assertThat(service.syncStatus(user, "tx")).isSameAs(paid);
        server.verify();
    }

    @Test
    @DisplayName("syncStatus: trạng thái không còn PENDING -> trả luôn")
    void sync_notPending() {
        OrderDto failed = orderDto(7L, "FAILED", false);
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(failed);
        assertThat(service.syncStatus(user, "tx")).isSameAs(failed);
    }

    @Test
    @DisplayName("syncStatus: chưa cấu hình ZaloPay -> trả nguyên trạng")
    void sync_notConfigured() {
        props.getZalopay().setKey1("");
        OrderDto pending = orderDto(7L, "PENDING", false);
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(pending);
        assertThat(service.syncStatus(user, "tx")).isSameAs(pending);
    }

    @Test
    @DisplayName("syncStatus: return_code=1 -> markPaid(tx, zpTransId, null) rồi đọc lại đơn")
    void sync_paidAtGateway() {
        OrderDto pending = orderDto(7L, "PENDING", false);
        OrderDto paid = orderDto(7L, "PAID", true);
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(pending, paid);
        expectQuery("{\"return_code\":1,\"zp_trans_id\":999}");

        assertThat(service.syncStatus(user, "tx")).isSameAs(paid);
        verify(orderService).markPaid(eq("tx"), eq("999"), isNull());
    }

    @Test
    @DisplayName("syncStatus: return_code dạng chuỗi \"1\" vẫn được hiểu là thành công; thiếu zp_trans_id -> null")
    void sync_stringCode() {
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(orderDto(7L, "PENDING", false));
        expectQuery("{\"return_code\":\"1\"}");
        service.syncStatus(user, "tx");
        verify(orderService).markPaid(eq("tx"), isNull(), isNull());
    }

    @Test
    @DisplayName("syncStatus: return_code=2 -> markFailed (hoàn kho)")
    void sync_failedAtGateway() {
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(orderDto(7L, "PENDING", false));
        expectQuery("{\"return_code\":2}");
        service.syncStatus(user, "tx");
        verify(orderService).markFailed(7L, "zalopay_query_failed");
        verify(orderService, never()).markPaid(any(), any(), any());
    }

    @Test
    @DisplayName("syncStatus: return_code=3 (đang xử lý) -> giữ nguyên")
    void sync_processing() {
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(orderDto(7L, "PENDING", false));
        expectQuery("{\"return_code\":3}");
        service.syncStatus(user, "tx");
        verify(orderService, never()).markPaid(any(), any(), any());
        verify(orderService, never()).markFailed(any(), any());
    }

    @Test
    @DisplayName("syncStatus: thiếu return_code hoặc không phải số -> không đổi gì")
    void sync_unknownCode() {
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(orderDto(7L, "PENDING", false));
        // MockRestServiceServer không cho thêm expectation sau khi đã có request -> khai báo cả hai trước
        expectQuery("{}");
        expectQuery("{\"return_code\":\"abc\"}");
        service.syncStatus(user, "tx");
        service.syncStatus(user, "tx");
        server.verify();
        verify(orderService, never()).markPaid(any(), any(), any());
        verify(orderService, never()).markFailed(any(), any());
    }

    @Test
    @DisplayName("syncStatus: ZaloPay trả thân rỗng (res == null) -> không đổi gì")
    void sync_emptyBody() {
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(orderDto(7L, "PENDING", false));
        server.expect(requestTo("https://zalo.test/v2/query")).andRespond(withSuccess());
        service.syncStatus(user, "tx");
        verify(orderService, never()).markPaid(any(), any(), any());
        verify(orderService, never()).markFailed(any(), any());
    }

    @Test
    @DisplayName("syncStatus: ZaloPay lỗi 5xx -> 502")
    void sync_gatewayDown() {
        when(orderService.getByTransactionForUser(user, "tx")).thenReturn(orderDto(7L, "PENDING", false));
        server.expect(requestTo("https://zalo.test/v2/query")).andRespond(withServerError());
        assertApiError(() -> service.syncStatus(user, "tx"), BAD_GATEWAY);
    }
}
