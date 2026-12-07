package com.fitshoes.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitshoes.config.AppProperties;
import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.CustomerOrder;
import com.fitshoes.entity.OrderItem;
import com.fitshoes.entity.User;
import com.fitshoes.exception.ApiException;
import com.fitshoes.repository.CustomerOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Tích hợp ZaloPay (sandbox): tạo giao dịch, nhận callback (xác thực MAC bằng key2), truy vấn trạng thái. */
@Service
@RequiredArgsConstructor
@Slf4j
public class ZaloPayService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final AppProperties props;
    private final OrderService orderService;
    private final CustomerOrderRepository orders;
    private final LogService logs;
    private final ObjectMapper mapper;
    private final RestClient http;

    // ------------------------------------------------------------------ tạo giao dịch
    public PaymentResponse createPayment(User user, CheckoutRequest req) {
        AppProperties.ZaloPay cfg = props.getZalopay();
        if (!cfg.isConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Chưa cấu hình ZaloPay (ZALOPAY_APP_ID, ZALOPAY_KEY1, ZALOPAY_KEY2)");
        }

        CustomerOrder order = orderService.createOrder(user, req, OrderService.ZALOPAY);
        Long orderId = order.getId();
        String appTransId = ZonedDateTime.now(VN).format(DateTimeFormatter.ofPattern("yyMMdd")) + "_FS" + orderId;

        try {
            long appTime = System.currentTimeMillis();
            String embedData = mapper.writeValueAsString(Map.of("redirecturl", cfg.getRedirectUrl(), "orderId", orderId));
            List<Map<String, Object>> itemList = new ArrayList<>();
            for (OrderItem it : order.getItems()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("itemid", it.getProductId());
                m.put("itemname", it.getProductTitle() + " - " + it.getShoeSize());
                m.put("itemprice", it.getUnitPrice());
                m.put("itemquantity", it.getQuantity());
                itemList.add(m);
            }
            String item = mapper.writeValueAsString(itemList);
            String appUser = "user" + user.getId();
            long amount = order.getAmount();

            String rawMac = cfg.getAppId() + "|" + appTransId + "|" + appUser + "|" + amount + "|" + appTime
                    + "|" + embedData + "|" + item;

            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("app_id", cfg.getAppId());
            form.add("app_user", appUser);
            form.add("app_time", String.valueOf(appTime));
            form.add("amount", String.valueOf(amount));
            form.add("app_trans_id", appTransId);
            form.add("embed_data", embedData);
            form.add("item", item);
            form.add("description", "FitShoes - Thanh toan don hang #" + orderId);
            form.add("bank_code", "");
            form.add("expire_duration_seconds", "900");
            if (!cfg.getCallbackUrl().isBlank()) form.add("callback_url", cfg.getCallbackUrl());
            form.add("mac", hmacSha256(cfg.getKey1(), rawMac));

            // Gắn mã giao dịch trước khi gọi ZaloPay để callback đến sớm vẫn tìm thấy đơn
            orderService.attachTransaction(orderId, appTransId);

            Map<String, Object> res = http.post()
                    .uri(cfg.getEndpoint() + "/create")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });

            if (res == null || !Integer.valueOf(1).equals(toInt(res.get("return_code")))) {
                String msg = res == null ? "không có phản hồi" : String.valueOf(res.get("return_message"));
                orderService.markFailed(orderId, "zalopay_create_error: " + msg);
                throw new ApiException(HttpStatus.BAD_GATEWAY, "ZaloPay từ chối tạo giao dịch: " + msg);
            }
            logs.log("PAYMENT", "create", user.getEmail(), "orderId=" + orderId + ", tx=" + appTransId);
            return new PaymentResponse(orderId, appTransId,
                    String.valueOf(res.get("order_url")),
                    res.get("qr_code") == null ? null : String.valueOf(res.get("qr_code")));
        } catch (ApiException e) {
            throw e;
        } catch (RestClientException e) {
            orderService.markFailed(orderId, "zalopay_unreachable");
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không kết nối được ZaloPay, vui lòng thử lại sau");
        } catch (Exception e) {
            log.error("Lỗi tạo giao dịch ZaloPay", e);
            orderService.markFailed(orderId, "internal_error");
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Không tạo được giao dịch thanh toán");
        }
    }

    // ------------------------------------------------------------------ callback từ ZaloPay
    public Map<String, Object> handleCallback(Map<String, Object> body) {
        AppProperties.ZaloPay cfg = props.getZalopay();
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            if (!cfg.isConfigured()) throw new IllegalStateException("not configured");
            String data = String.valueOf(body.get("data"));
            String reqMac = String.valueOf(body.get("mac"));
            String mac = hmacSha256(cfg.getKey2(), data);
            if (!MessageDigest.isEqual(mac.getBytes(StandardCharsets.UTF_8), reqMac.getBytes(StandardCharsets.UTF_8))) {
                result.put("return_code", -1);
                result.put("return_message", "mac not equal");
                return result;
            }
            JsonNode d = mapper.readTree(data);
            String appTransId = d.path("app_trans_id").asText();
            String zpTransId = d.path("zp_trans_id").asText();
            long amount = d.path("amount").asLong();
            orderService.markPaid(appTransId, zpTransId, amount);
            result.put("return_code", 1);
            result.put("return_message", "success");
        } catch (Exception e) {
            log.warn("Callback ZaloPay lỗi: {}", e.getMessage());
            // return_code = 0 để ZaloPay gọi lại
            result.put("return_code", 0);
            result.put("return_message", "exception");
        }
        return result;
    }

    // ------------------------------------------------------------------ truy vấn trạng thái
    /** Dùng khi callback không tới được (chạy local) — frontend gọi sau khi ZaloPay chuyển hướng về. */
    public OrderDto syncStatus(User requester, String transactionId) {
        OrderDto current = orderService.getByTransactionForUser(requester, transactionId); // kiểm tra quyền
        AppProperties.ZaloPay cfg = props.getZalopay();
        if (current.paid() || !"PENDING".equals(current.status()) || !cfg.isConfigured()) {
            return current;
        }
        try {
            String mac = hmacSha256(cfg.getKey1(), cfg.getAppId() + "|" + transactionId + "|" + cfg.getKey1());
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("app_id", cfg.getAppId());
            form.add("app_trans_id", transactionId);
            form.add("mac", mac);
            Map<String, Object> res = http.post()
                    .uri(cfg.getEndpoint() + "/query")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
            Integer code = res == null ? null : toInt(res.get("return_code"));
            if (Integer.valueOf(1).equals(code)) {
                String zp = res.get("zp_trans_id") == null ? null : String.valueOf(res.get("zp_trans_id"));
                orderService.markPaid(transactionId, zp, null);
            } else if (Integer.valueOf(2).equals(code)) {
                Long orderId = current.id();
                orderService.markFailed(orderId, "zalopay_query_failed");
            }
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Không truy vấn được trạng thái từ ZaloPay");
        }
        return orderService.getByTransactionForUser(requester, transactionId);
    }

    // ------------------------------------------------------------------ tiện ích
    private static Integer toInt(Object o) {
        if (o instanceof Number n) return n.intValue();
        try {
            return o == null ? null : Integer.valueOf(String.valueOf(o));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String hmacSha256(String key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("Không tính được HMAC", e);
        }
    }
}
