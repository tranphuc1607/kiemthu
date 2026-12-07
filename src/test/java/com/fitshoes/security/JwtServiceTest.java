package com.fitshoes.security;

import com.fitshoes.config.AppProperties;
import com.fitshoes.entity.Role;
import com.fitshoes.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static com.fitshoes.TestData.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Kiểm thử hộp trắng JwtService: ràng buộc độ dài khóa theo BYTE, và mọi nhánh của parseUserId (try/catch). */
class JwtServiceTest {

    static final String SECRET = "0123456789abcdef0123456789abcdef0123456789abcdef";

    private static JwtService service(String secret, long hours) {
        AppProperties p = new AppProperties();
        p.getJwt().setSecret(secret);
        p.getJwt().setExpirationHours(hours);
        return new JwtService(p);
    }

    @Test
    @DisplayName("khóa null hoặc ngắn hơn 32 byte -> từ chối khởi động")
    void constructor_rejectsWeakSecret() {
        assertThatThrownBy(() -> service(null, 24)).isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> service("", 24)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service("x".repeat(31), 24)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("biên 32 byte được chấp nhận; độ dài tính theo byte (16 ký tự 2-byte = 32 byte)")
    void constructor_acceptsBoundary() {
        assertThat(service("x".repeat(32), 24)).isNotNull();
        assertThat(service("ă".repeat(16), 24)).isNotNull();
        assertThatThrownBy(() -> service("ă".repeat(15), 24)).isInstanceOf(IllegalStateException.class);  // 30 byte
    }

    @Test
    @DisplayName("generate + parse: khứ hồi trả đúng id, claim email/role")
    void roundTrip() {
        JwtService svc = service(SECRET, 24);
        String token = svc.generate(user(42L, "a@x.com", Role.ADMIN));
        assertThat(svc.parseUserId(token)).isEqualTo(42L);

        Claims c = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .build().parseSignedClaims(token).getPayload();
        assertThat(c.get("email", String.class)).isEqualTo("a@x.com");
        assertThat(c.get("role", String.class)).isEqualTo("ADMIN");
        assertThat(c.getExpiration()).isAfter(c.getIssuedAt());
    }

    @Test
    @DisplayName("token bị sửa chữ ký -> null")
    void tampered() {
        JwtService svc = service(SECRET, 24);
        String token = svc.generate(user(1L, "a@x.com", Role.USER));
        // đổi ký tự ĐẦU của chữ ký (6 bit dữ liệu đầy đủ); ký tự cuối chỉ chứa bit đệm nên có thể không đổi giá trị giải mã
        int sigStart = token.lastIndexOf('.') + 1;
        char c = token.charAt(sigStart);
        String bad = token.substring(0, sigStart) + (c == 'A' ? 'B' : 'A') + token.substring(sigStart + 1);
        assertThat(svc.parseUserId(bad)).isNull();
    }

    @Test
    @DisplayName("token sửa payload (đổi sub) giữ nguyên chữ ký -> null")
    void tamperedPayload() {
        JwtService svc = service(SECRET, 24);
        String[] parts = svc.generate(user(1L, "a@x.com", Role.USER)).split("\\.");
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"999\",\"role\":\"ADMIN\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(svc.parseUserId(parts[0] + "." + forgedPayload + "." + parts[2])).isNull();
    }

    @Test
    @DisplayName("token ký bằng khóa khác -> null")
    void otherKey() {
        String token = service(SECRET, 24).generate(user(1L, "a@x.com", Role.USER));
        assertThat(service("Z".repeat(40), 24).parseUserId(token)).isNull();
    }

    @Test
    @DisplayName("token hết hạn -> null")
    void expired() throws InterruptedException {
        JwtService svc = service(SECRET, 0);
        String token = svc.generate(user(1L, "a@x.com", Role.USER));
        Thread.sleep(50);
        assertThat(svc.parseUserId(token)).isNull();
    }

    @Test
    @DisplayName("chuỗi rác / rỗng -> null (JwtException và IllegalArgumentException)")
    void garbage() {
        JwtService svc = service(SECRET, 24);
        assertThat(svc.parseUserId("not.a.jwt")).isNull();
        assertThat(svc.parseUserId("")).isNull();
        assertThat(svc.parseUserId("abc")).isNull();
    }

    @Test
    @DisplayName("subject không phải số dù chữ ký đúng -> null (NumberFormatException là IllegalArgumentException)")
    void nonNumericSubject() {
        String token = Jwts.builder().subject("abc")
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
        assertThat(service(SECRET, 24).parseUserId(token)).isNull();
    }

    @Test
    @DisplayName("token không chữ ký (alg=none) -> null")
    void unsignedToken() {
        String token = Jwts.builder().subject("1").compact();
        assertThat(service(SECRET, 24).parseUserId(token)).isNull();
    }
}
