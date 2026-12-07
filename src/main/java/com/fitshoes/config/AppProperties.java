package com.fitshoes.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private String adminEmail = "";
    private String googleClientId = "";
    private List<String> corsAllowedOrigins = new ArrayList<>(List.of("http://localhost:5173"));
    private String uploadDir = "uploads";
    private ZaloPay zalopay = new ZaloPay();
    private Gemini gemini = new Gemini();
    private RateLimit rateLimit = new RateLimit();

    @Getter
    @Setter
    public static class Jwt {
        private String secret = "";
        private long expirationHours = 24;
    }

    @Getter
    @Setter
    public static class ZaloPay {
        private String appId = "";
        private String key1 = "";
        private String key2 = "";
        private String endpoint = "https://sb-openapi.zalopay.vn/v2";
        private String callbackUrl = "";
        private String redirectUrl = "";

        public boolean isConfigured() {
            return !appId.isBlank() && !key1.isBlank() && !key2.isBlank();
        }
    }

    @Getter
    @Setter
    public static class Gemini {
        private String apiKey = "";
        private String model = "gemini-2.0-flash";
    }

    @Getter
    @Setter
    public static class RateLimit {
        private int generalPerMinute = 120;
        private int authPerMinute = 10;
    }
}
