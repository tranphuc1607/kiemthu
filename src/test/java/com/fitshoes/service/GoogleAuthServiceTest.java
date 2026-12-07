package com.fitshoes.service;

import com.fitshoes.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static com.fitshoes.TestData.assertApiError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** Kiểm thử hộp trắng GoogleAuthService.verify: mỗi điều kiện của (iss, aud, email_verified, email) được đảo riêng lẻ. */
class GoogleAuthServiceTest {

    static final String URL = "https://oauth2.googleapis.com/tokeninfo?id_token=cred";

    final AppProperties props = new AppProperties();
    MockRestServiceServer server;
    GoogleAuthService service;

    @BeforeEach
    void setUp() {
        props.setGoogleClientId("CID");
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new GoogleAuthService(props, builder.build());
    }

    private void respond(String json) {
        server.expect(requestTo(URL)).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private static String token(String iss, String aud, String verified, String emailField, String extra) {
        return "{\"iss\":\"" + iss + "\",\"aud\":\"" + aud + "\",\"email_verified\":" + verified
                + (emailField == null ? "" : ",\"email\":\"" + emailField + "\"") + (extra == null ? "" : "," + extra) + "}";
    }

    @Test
    @DisplayName("chưa cấu hình GOOGLE_CLIENT_ID (rỗng) -> 503, không gọi Google")
    void blankClientId() {
        props.setGoogleClientId("  ");
        assertApiError(() -> service.verify("cred"), SERVICE_UNAVAILABLE);
        server.verify();
    }

    @Test
    @DisplayName("chưa cấu hình GOOGLE_CLIENT_ID (null) -> 503")
    void nullClientId() {
        props.setGoogleClientId(null);
        assertApiError(() -> service.verify("cred"), SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("Google từ chối token (HTTP 400) -> 401")
    void googleRejects() {
        server.expect(requestTo(URL)).andRespond(withBadRequest());
        assertApiError(() -> service.verify("cred"), UNAUTHORIZED);
    }

    @Test
    @DisplayName("Google trả thân rỗng -> 401")
    void emptyBody() {
        server.expect(requestTo(URL)).andRespond(withSuccess());
        assertApiError(() -> service.verify("cred"), UNAUTHORIZED);
    }

    @Test
    @DisplayName("hợp lệ: chuẩn hóa email về chữ thường, lấy tên và ảnh")
    void valid() {
        respond(token("accounts.google.com", "CID", "\"true\"", "G@X.Com", "\"name\":\"Gia\",\"picture\":\"http://p\""));
        GoogleAuthService.GoogleProfile p = service.verify("cred");
        assertThat(p.email()).isEqualTo("g@x.com");
        assertThat(p.name()).isEqualTo("Gia");
        assertThat(p.picture()).isEqualTo("http://p");
    }

    @Test
    @DisplayName("hợp lệ: iss dạng URL, email_verified kiểu boolean; thiếu name -> dùng email; thiếu picture -> null")
    void validAlternativeForms() {
        respond(token("https://accounts.google.com", "CID", "true", "g@x.com", null));
        GoogleAuthService.GoogleProfile p = service.verify("cred");
        assertThat(p.name()).isEqualTo("g@x.com");
        assertThat(p.picture()).isNull();
    }

    @Test
    @DisplayName("iss lạ -> 401")
    void wrongIssuer() {
        respond(token("evil.com", "CID", "\"true\"", "g@x.com", null));
        assertApiError(() -> service.verify("cred"), UNAUTHORIZED);
    }

    @Test
    @DisplayName("aud không khớp client id (token cấp cho ứng dụng khác) -> 401")
    void wrongAudience() {
        respond(token("accounts.google.com", "OTHER", "\"true\"", "g@x.com", null));
        assertApiError(() -> service.verify("cred"), UNAUTHORIZED);
    }

    @Test
    @DisplayName("email chưa xác minh -> 401")
    void emailNotVerified() {
        respond(token("accounts.google.com", "CID", "\"false\"", "g@x.com", null));
        assertApiError(() -> service.verify("cred"), UNAUTHORIZED);
    }

    @Test
    @DisplayName("thiếu email -> 401")
    void missingEmail() {
        respond(token("accounts.google.com", "CID", "\"true\"", null, null));
        assertApiError(() -> service.verify("cred"), UNAUTHORIZED);
    }
}
