package com.fitshoes.security;

import com.fitshoes.config.AppProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.lang.reflect.Field;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm thử hộp trắng RateLimitFilter:
 *  - shouldNotFilter: 3 điều kiện (không phải /api/, OPTIONS, callback ZaloPay)
 *  - allow(): nhánh dọn dẹp (size > 50 000) và nhánh reset cửa sổ 60 giây (dùng reflection để lùi đồng hồ)
 */
class RateLimitFilterTest {

    private static RateLimitFilter filter(int general, int auth) {
        AppProperties p = new AppProperties();
        p.getRateLimit().setGeneralPerMinute(general);
        p.getRateLimit().setAuthPerMinute(auth);
        return new RateLimitFilter(p);
    }

    private record Result(MockHttpServletResponse res, boolean chainInvoked) { }

    private static Result call(RateLimitFilter f, String method, String uri, String ip) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, uri);
        req.setRemoteAddr(ip);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        f.doFilter(req, res, chain);
        return new Result(res, chain.getRequest() != null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> counters(RateLimitFilter f) throws Exception {
        Field fld = RateLimitFilter.class.getDeclaredField("counters");
        fld.setAccessible(true);
        return (Map<String, Object>) fld.get(f);
    }

    private static void setWindowStart(Object counter, long value) throws Exception {
        Field w = counter.getClass().getDeclaredField("windowStart");
        w.setAccessible(true);
        w.setLong(counter, value);
    }

    @Test
    @DisplayName("đường dẫn không phải /api/ -> không tính vào giới hạn")
    void nonApiPathSkipped() throws Exception {
        RateLimitFilter f = filter(1, 1);
        for (int i = 0; i < 5; i++) assertThat(call(f, "GET", "/index.html", "1.1.1.1").chainInvoked()).isTrue();
        assertThat(counters(f)).isEmpty();
    }

    @Test
    @DisplayName("OPTIONS (preflight CORS) và callback ZaloPay không bị giới hạn")
    void optionsAndCallbackSkipped() throws Exception {
        RateLimitFilter f = filter(1, 1);
        for (int i = 0; i < 5; i++) {
            assertThat(call(f, "OPTIONS", "/api/products", "1.1.1.1").chainInvoked()).isTrue();
            assertThat(call(f, "POST", "/api/pay/zalopay/callback", "1.1.1.1").chainInvoked()).isTrue();
        }
        assertThat(counters(f)).isEmpty();
    }

    @Test
    @DisplayName("giới hạn chung: biên N yêu cầu qua, yêu cầu N+1 bị 429 kèm Retry-After")
    void generalLimitBoundary() throws Exception {
        RateLimitFilter f = filter(3, 10);
        for (int i = 0; i < 3; i++) assertThat(call(f, "GET", "/api/products", "1.1.1.1").res().getStatus()).isEqualTo(200);
        Result blocked = call(f, "GET", "/api/products", "1.1.1.1");
        assertThat(blocked.res().getStatus()).isEqualTo(429);
        assertThat(blocked.chainInvoked()).isFalse();
        assertThat(blocked.res().getHeader("Retry-After")).isEqualTo("60");
        assertThat(blocked.res().getContentAsString()).contains("429");
    }

    @Test
    @DisplayName("mỗi IP có bộ đếm riêng")
    void perIpCounters() throws Exception {
        RateLimitFilter f = filter(1, 10);
        assertThat(call(f, "GET", "/api/x", "1.1.1.1").chainInvoked()).isTrue();
        assertThat(call(f, "GET", "/api/x", "1.1.1.1").chainInvoked()).isFalse();
        assertThat(call(f, "GET", "/api/x", "2.2.2.2").chainInvoked()).isTrue();
    }

    @Test
    @DisplayName("đăng nhập/đăng ký/Google bị giới hạn chặt hơn và đếm riêng với giới hạn chung")
    void authLimitIsStricterAndSeparate() throws Exception {
        RateLimitFilter f = filter(100, 2);
        for (String path : new String[]{"/api/login", "/api/register"}) {
            assertThat(call(f, "POST", path, "9.9.9.9").chainInvoked()).isTrue();
        }
        assertThat(call(f, "POST", "/api/login-google", "9.9.9.9").res().getStatus()).isEqualTo(429);   // chung 1 bộ đếm auth
        assertThat(call(f, "GET", "/api/products", "9.9.9.9").chainInvoked()).isTrue();                  // bộ đếm chung còn nguyên
    }

    @Test
    @DisplayName("GET /api/login không phải điểm cuối xác thực -> dùng giới hạn chung")
    void getLoginUsesGeneralLimit() throws Exception {
        RateLimitFilter f = filter(100, 1);
        for (int i = 0; i < 5; i++) assertThat(call(f, "GET", "/api/login", "3.3.3.3").chainInvoked()).isTrue();
    }

    @Test
    @DisplayName("hết cửa sổ 60 giây -> bộ đếm được reset")
    void windowReset() throws Exception {
        RateLimitFilter f = filter(1, 10);
        assertThat(call(f, "GET", "/api/x", "1.1.1.1").chainInvoked()).isTrue();
        assertThat(call(f, "GET", "/api/x", "1.1.1.1").chainInvoked()).isFalse();
        setWindowStart(counters(f).get("g:1.1.1.1"), 0L);            // lùi đồng hồ: cửa sổ đã quá 60 giây
        assertThat(call(f, "GET", "/api/x", "1.1.1.1").chainInvoked()).isTrue();
    }

    @Test
    @DisplayName("dọn dẹp bộ nhớ: khi > 50 000 khóa, các bộ đếm đã hết hạn bị xóa")
    void cleanupBranch() throws Exception {
        RateLimitFilter f = filter(1_000_000, 10);
        for (int i = 0; i <= 50_000; i++) call(f, "GET", "/api/x", "ip-" + i);     // 50 001 khóa
        Map<String, Object> map = counters(f);
        assertThat(map).hasSize(50_001);
        for (int i = 0; i < 10; i++) setWindowStart(map.get("g:ip-" + i), 0L);      // 10 khóa đã hết hạn

        call(f, "GET", "/api/x", "ip-new");                                         // kích hoạt dọn dẹp

        assertThat(map).hasSize(50_001 - 10 + 1);
        assertThat(map).doesNotContainKey("g:ip-0").containsKey("g:ip-new");
    }
}
