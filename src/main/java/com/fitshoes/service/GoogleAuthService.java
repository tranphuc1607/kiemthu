package com.fitshoes.service;

import com.fitshoes.config.AppProperties;
import com.fitshoes.exception.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;

/** Xác thực Google ID token (credential) qua endpoint tokeninfo của Google. */
@Service
@RequiredArgsConstructor
public class GoogleAuthService {

    public record GoogleProfile(String email, String name, String picture) {
    }

    private final AppProperties props;
    private final RestClient http;

    public GoogleProfile verify(String credential) {
        String clientId = props.getGoogleClientId();
        if (clientId == null || clientId.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Chưa cấu hình GOOGLE_CLIENT_ID trên máy chủ");
        }
        Map<String, Object> body;
        try {
            body = http.get()
                    .uri("https://oauth2.googleapis.com/tokeninfo?id_token={t}", credential)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
        } catch (RestClientException e) {
            throw ApiException.unauthorized("Google credential không hợp lệ hoặc đã hết hạn");
        }
        if (body == null) throw ApiException.unauthorized("Google credential không hợp lệ");

        String iss = String.valueOf(body.get("iss"));
        boolean issOk = iss.equals("accounts.google.com") || iss.equals("https://accounts.google.com");
        boolean audOk = clientId.equals(String.valueOf(body.get("aud")));
        boolean verified = "true".equals(String.valueOf(body.get("email_verified")));
        Object email = body.get("email");
        if (!issOk || !audOk || !verified || email == null) {
            throw ApiException.unauthorized("Google credential không hợp lệ");
        }
        String name = body.get("name") != null ? String.valueOf(body.get("name")) : String.valueOf(email);
        String picture = body.get("picture") != null ? String.valueOf(body.get("picture")) : null;
        return new GoogleProfile(String.valueOf(email).toLowerCase(), name, picture);
    }
}
