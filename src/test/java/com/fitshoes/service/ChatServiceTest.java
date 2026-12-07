package com.fitshoes.service;

import com.fitshoes.config.AppProperties;
import com.fitshoes.entity.Product;
import com.fitshoes.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

import static com.fitshoes.TestData.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/**
 * Kiểm thử hộp trắng ChatService:
 *  - Nhánh trả lời theo luật (ruleBased): khuyến mãi, giới tính, khớp tên, không khớp, ngôn ngữ vi/en, giới hạn 5 kết quả
 *  - Nhánh Gemini: thành công (có ngữ cảnh sản phẩm + lịch sử), thân rỗng, lỗi HTTP -> quay về luật
 *  - Lịch sử hội thoại bị cắt còn 8 tin nhắn
 */
@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    static final String GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent";

    @Mock ProductRepository products;

    final AppProperties props = new AppProperties();
    MockRestServiceServer server;
    ChatService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new ChatService(props, products, builder.build());
    }

    private void catalog(Product... ps) {
        when(products.findLatest(any(Pageable.class))).thenReturn(new ArrayList<>(List.of(ps)));
    }

    private static String gemini(String text) {
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + text + "\"}]}}]}";
    }

    // ================================================================= theo luật (không có API key)
    @Test
    @DisplayName("luật: hỏi khuyến mãi -> chỉ liệt kê sản phẩm đang giảm giá (AT-06)")
    void rule_onSaleOnly() {
        catalog(product(1L, "FitRun Sale", 2_000_000, 1_500_000L, "MEN", "40:1"),
                product(2L, "Court Full", 1_000_000, null, "MEN", "40:1"));
        String reply = service.chat("s1", "sản phẩm giảm giá");
        assertThat(reply).contains("Mình gợi ý").contains("FitRun Sale").doesNotContain("Court Full");
    }

    @Test
    @DisplayName("luật: hỏi giày nữ -> gồm nữ và unisex, loại bỏ nam")
    void rule_genderWomen() {
        catalog(product(1L, "Studio W", 1, null, "WOMEN", "36:1"),
                product(2L, "Slip Unisex", 1, null, "UNISEX", "36:1"),
                product(3L, "Court Men", 1, null, "MEN", "40:1"));
        String reply = service.chat("s1", "giày nữ");
        assertThat(reply).contains("Studio W").contains("Slip Unisex").doesNotContain("Court Men");
    }

    @Test
    @DisplayName("luật: hỏi giày nam -> chỉ nam/unisex, tối đa 5 kết quả")
    void rule_maxFiveResults() {
        List<Product> list = new ArrayList<>();
        for (long i = 1; i <= 7; i++) list.add(product(i, "Nam " + i, 1, null, "MEN", "40:1"));
        catalog(list.toArray(new Product[0]));
        String reply = service.chat("s1", "giày nam");
        assertThat(reply.chars().filter(c -> c == '•').count()).isEqualTo(5);
    }

    @Test
    @DisplayName("luật (tiếng Anh): women + sale -> trả lời tiếng Anh, có nhãn 'was'")
    void rule_englishWomenOnSale() {
        catalog(product(1L, "Studio W", 1_000_000, 800_000L, "WOMEN", "36:1"),
                product(2L, "Court Men", 1_000_000, 500_000L, "MEN", "40:1"));
        String reply = service.chat("s1", "do you have women shoes on sale");
        assertThat(reply).startsWith("Here are some suggestions").contains("Studio W").contains("was").doesNotContain("Court Men");
    }

    @Test
    @DisplayName("luật: khớp theo tên sản phẩm")
    void rule_matchByTitle() {
        catalog(product(1L, "FitRunner", 1, null, "MEN", "40:1"),
                product(2L, "Court Master", 1, null, "MEN", "40:1"));
        String reply = service.chat("s1", "I want a runner");
        assertThat(reply).contains("FitRunner").doesNotContain("Court Master");
    }

    @Test
    @DisplayName("luật: không khớp (tiếng Việt) -> câu trả lời gợi ý bằng tiếng Việt")
    void rule_noMatchVietnamese() {
        catalog(product(1L, "FitRunner", 1, null, "MEN", "40:1"));
        assertThat(service.chat("s1", "tìm giày xyzabc")).startsWith("Mình chưa tìm thấy");
    }

    @Test
    @DisplayName("luật: không khớp (tiếng Anh) -> trả lời tiếng Anh")
    void rule_noMatchEnglish() {
        catalog(product(1L, "FitRunner", 1, null, "MEN", "40:1"));
        assertThat(service.chat("s1", "xyzabc")).startsWith("I couldn't find");
    }

    @Test
    @DisplayName("luật: cửa hàng chưa có sản phẩm -> thông báo không tìm thấy")
    void rule_emptyCatalog() {
        catalog();
        assertThat(service.chat("s1", "giày nam")).startsWith("Mình chưa tìm thấy");
    }

    // ================================================================= Gemini
    @Test
    @DisplayName("Gemini: gửi API key ở header, ngữ cảnh sản phẩm (kèm khuyến mãi) và trả về nội dung model")
    void gemini_success() {
        props.getGemini().setApiKey("KEY");
        catalog(product(1L, "Giay A", 2_000_000, 1_500_000L, "MEN", "40:1"));
        server.expect(requestTo(GEMINI_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "KEY"))
                .andExpect(content().string(containsString("systemInstruction")))
                .andExpect(content().string(containsString("Giay A")))
                .andExpect(content().string(containsString("khuyến mãi")))
                .andRespond(withSuccess(gemini("Xin chao"), MediaType.APPLICATION_JSON));

        assertThat(service.chat("s1", "cau hoi dau tien")).isEqualTo("Xin chao");
        server.verify();
    }

    @Test
    @DisplayName("Gemini: lượt sau mang theo lịch sử của lượt trước")
    void gemini_historyIsSent() {
        props.getGemini().setApiKey("KEY");
        catalog(product(1L, "Giay A", 1, null, "MEN", "40:1"));
        server.expect(requestTo(GEMINI_URL)).andRespond(withSuccess(gemini("tra loi mot"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(GEMINI_URL))
                .andExpect(content().string(containsString("hoi lan mot")))
                .andExpect(content().string(containsString("tra loi mot")))
                .andExpect(content().string(containsString("\"role\":\"model\"")))
                .andRespond(withSuccess(gemini("tra loi hai"), MediaType.APPLICATION_JSON));

        service.chat("s1", "hoi lan mot");
        assertThat(service.chat("s1", "hoi lan hai")).isEqualTo("tra loi hai");
        server.verify();
    }

    @Test
    @DisplayName("lịch sử: mỗi phiên chỉ giữ 8 tin nhắn gần nhất; phiên khác không bị lẫn")
    void history_isCappedAndIsolated() {
        props.getGemini().setApiKey("KEY");
        catalog(product(1L, "Giay A", 1, null, "MEN", "40:1"));
        for (int i = 1; i <= 4; i++) {
            server.expect(requestTo(GEMINI_URL)).andRespond(withSuccess(gemini("ok"), MediaType.APPLICATION_JSON));
        }
        // lượt 5 vẫn còn lượt 1 trong lịch sử (8 tin nhắn); lượt 6 thì lượt 1 đã bị cắt
        server.expect(requestTo(GEMINI_URL))
                .andExpect(content().string(containsString("first-question-xyz")))
                .andRespond(withSuccess(gemini("ok"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(GEMINI_URL))
                .andExpect(content().string(not(containsString("first-question-xyz"))))
                .andRespond(withSuccess(gemini("ok"), MediaType.APPLICATION_JSON));
        // phiên khác: không thấy lịch sử của s1
        server.expect(requestTo(GEMINI_URL))
                .andExpect(content().string(not(containsString("question"))))
                .andRespond(withSuccess(gemini("ok"), MediaType.APPLICATION_JSON));

        service.chat("s1", "first-question-xyz");
        for (int i = 2; i <= 6; i++) service.chat("s1", "question " + i);
        service.chat("s2", "hello there");
        server.verify();
    }

    @Test
    @DisplayName("Gemini trả danh sách rỗng -> quay về trả lời theo luật")
    void gemini_emptyCandidates_fallsBack() {
        props.getGemini().setApiKey("KEY");
        catalog(product(1L, "FitRunner", 1, null, "MEN", "40:1"));
        server.expect(requestTo(GEMINI_URL)).andRespond(withSuccess("{\"candidates\":[]}", MediaType.APPLICATION_JSON));
        assertThat(service.chat("s1", "runner")).contains("FitRunner");
    }

    @Test
    @DisplayName("Gemini trả thân rỗng -> quay về trả lời theo luật")
    void gemini_nullBody_fallsBack() {
        props.getGemini().setApiKey("KEY");
        catalog(product(1L, "FitRunner", 1, null, "MEN", "40:1"));
        server.expect(requestTo(GEMINI_URL)).andRespond(withSuccess());
        assertThat(service.chat("s1", "runner")).contains("FitRunner");
    }

    @Test
    @DisplayName("Gemini lỗi HTTP -> quay về trả lời theo luật, không ném lỗi cho người dùng")
    void gemini_httpError_fallsBack() {
        props.getGemini().setApiKey("KEY");
        catalog(product(1L, "FitRunner", 1, null, "MEN", "40:1"));
        server.expect(requestTo(GEMINI_URL)).andRespond(withServerError());
        assertThat(service.chat("s1", "runner")).contains("FitRunner");
    }

    @Test
    @DisplayName("API key chỉ có khoảng trắng -> coi như chưa cấu hình, không gọi Gemini")
    void gemini_blankKey_notCalled() {
        props.getGemini().setApiKey("   ");
        catalog(product(1L, "FitRunner", 1, null, "MEN", "40:1"));
        assertThat(service.chat("s1", "runner")).contains("FitRunner");
        server.verify();
    }
}
