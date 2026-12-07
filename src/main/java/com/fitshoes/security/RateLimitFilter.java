package com.fitshoes.security;

import com.fitshoes.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Giới hạn tần suất theo IP (cửa sổ cố định 1 phút). Đăng nhập/đăng ký bị giới hạn chặt hơn.
 * Lưu ý: dùng getRemoteAddr(); khi chạy sau reverse proxy hãy bật server.forward-headers-strategy.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;
    private static final Set<String> AUTH_PATHS = Set.of("/api/login", "/api/register", "/api/login-google");

    private static final class Counter {
        long windowStart;
        int count;
    }

    private final AppProperties props;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    public RateLimitFilter(AppProperties props) {
        this.props = props;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/")
                || "OPTIONS".equals(request.getMethod())
                || path.equals("/api/pay/zalopay/callback");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean authEndpoint = "POST".equals(request.getMethod()) && AUTH_PATHS.contains(request.getRequestURI());
        String key = (authEndpoint ? "a:" : "g:") + request.getRemoteAddr();
        int limit = authEndpoint ? props.getRateLimit().getAuthPerMinute() : props.getRateLimit().getGeneralPerMinute();

        if (!allow(key, limit)) {
            response.setStatus(429);
            response.setCharacterEncoding("UTF-8");
            response.setContentType("application/json;charset=UTF-8");
            response.setHeader("Retry-After", "60");
            response.getWriter().write("{\"status\":429,\"message\":\"Bạn gửi yêu cầu quá nhanh, vui lòng thử lại sau ít phút\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean allow(String key, int limit) {
        long now = System.currentTimeMillis();
        if (counters.size() > 50_000) {
            counters.entrySet().removeIf(e -> now - e.getValue().windowStart > WINDOW_MS);
        }
        Counter c = counters.computeIfAbsent(key, k -> new Counter());
        synchronized (c) {
            if (now - c.windowStart >= WINDOW_MS) {
                c.windowStart = now;
                c.count = 0;
            }
            c.count++;
            return c.count <= limit;
        }
    }
}
