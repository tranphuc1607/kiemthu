package com.fitshoes.service;

import com.fitshoes.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.fitshoes.TestData.assertApiError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;

/**
 * Kiểm thử hộp trắng FileStorageService.
 * detectExtension() có 4 nhánh chữ ký; mỗi nhánh được kiểm thử tại BIÊN độ dài (đủ / thiếu 1 byte) và
 * tại từng byte của chữ ký (boundary + condition coverage).
 */
class FileStorageServiceTest {

    static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    static final byte[] JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    static final byte[] GIF = "GIF89a".getBytes(StandardCharsets.US_ASCII);
    static final byte[] WEBP = "RIFF\0\0\0\0WEBP".getBytes(StandardCharsets.ISO_8859_1);

    @TempDir Path tmp;
    FileStorageService service;

    @BeforeEach
    void setUp() throws IOException {
        AppProperties props = new AppProperties();
        props.setUploadDir(tmp.toString());
        service = new FileStorageService(props);
    }

    private static MultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "image/png", bytes);
    }

    @Test
    @DisplayName("tệp null hoặc rỗng -> 400")
    void nullOrEmpty() {
        assertApiError(() -> service.storeImage(null, "avatars"), BAD_REQUEST);
        assertApiError(() -> service.storeImage(file("a.png", new byte[0]), "avatars"), BAD_REQUEST);
    }

    @Test
    @DisplayName("đọc tệp lỗi IOException -> 400")
    void readFailure() throws IOException {
        MultipartFile f = mock(MultipartFile.class);
        when(f.isEmpty()).thenReturn(false);
        when(f.getBytes()).thenThrow(new IOException("disk"));
        assertApiError(() -> service.storeImage(f, "avatars"), BAD_REQUEST);
    }

    @Test
    @DisplayName("4 định dạng ảnh hợp lệ được lưu với đuôi theo NỘI DUNG, tên là UUID")
    void validImages() throws IOException {
        Map<String, byte[]> cases = new LinkedHashMap<>();
        cases.put("png", PNG);
        cases.put("jpg", JPG);
        cases.put("gif", GIF);
        cases.put("webp", WEBP);
        for (Map.Entry<String, byte[]> e : cases.entrySet()) {
            // tên gốc cố tình sai đuôi để chứng minh đuôi lấy từ nội dung
            String url = service.storeImage(file("anh-gia-mao.txt", e.getValue()), "products");
            assertThat(url).as(e.getKey()).matches("/uploads/products/[0-9a-f\\-]{36}\\." + e.getKey());
            Path saved = tmp.resolve(url.substring("/uploads/".length()));
            assertThat(Files.readAllBytes(saved)).as(e.getKey()).isEqualTo(e.getValue());
        }
    }

    @Test
    @DisplayName("biên độ dài: thiếu 1 byte so với chữ ký tối thiểu -> bị từ chối")
    void lengthBoundaries() {
        Map<String, byte[]> tooShort = new LinkedHashMap<>();
        tooShort.put("png 7 byte", Arrays.copyOf(PNG, 7));
        tooShort.put("jpg 2 byte", Arrays.copyOf(JPG, 2));
        tooShort.put("gif 5 byte", Arrays.copyOf(GIF, 5));
        tooShort.put("webp 11 byte", Arrays.copyOf(WEBP, 11));
        tooShort.put("1 byte", new byte[]{1});
        tooShort.forEach((name, bytes) ->
                assertApiError(() -> service.storeImage(file("a.png", bytes), "avatars"), BAD_REQUEST));
    }

    private record SigCase(String name, byte[] sig, int[] positions) { }

    @Test
    @DisplayName("đổi RIÊNG TỪNG byte của chữ ký -> bị từ chối (phủ từng điều kiện đơn của detectExtension)")
    void signatureEachByteMismatch() {
        java.util.List<SigCase> cases = java.util.List.of(
                new SigCase("png", PNG, new int[]{0, 1, 2, 3}),
                new SigCase("jpg", JPG, new int[]{0, 1, 2}),
                new SigCase("gif", GIF, new int[]{0, 1, 2, 3}),
                new SigCase("webp", WEBP, new int[]{0, 1, 2, 3, 8, 9, 10, 11}));
        for (SigCase c : cases) {
            for (int pos : c.positions()) {
                final byte[] mutated = c.sig().clone();
                mutated[pos] = (byte) (mutated[pos] ^ 0x55);
                assertApiError(() -> service.storeImage(file("a.png", mutated), "avatars"), BAD_REQUEST);
            }
        }
    }

    @Test
    @DisplayName("RIFF nhưng không phải WEBP (WAVE) -> bị từ chối")
    void riffButNotWebp() {
        byte[] wave = "RIFF\0\0\0\0WAVE".getBytes(StandardCharsets.ISO_8859_1);
        assertApiError(() -> service.storeImage(file("a.webp", wave), "avatars"), BAD_REQUEST);
    }

    @Test
    @DisplayName("tệp giả mạo: nội dung HTML/script đặt tên .png + Content-Type image/png -> 400 (AT-07)")
    void spoofedFile() {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        assertApiError(() -> service.storeImage(file("evil.png", html), "avatars"), BAD_REQUEST);
        assertThat(tmp.resolve("avatars")).doesNotExist();
    }

    @Test
    @DisplayName("không tạo được thư mục lưu (tên thư mục trùng một tệp) -> 500")
    void writeFailure() throws IOException {
        Files.writeString(tmp.resolve("avatars"), "x");
        assertApiError(() -> service.storeImage(file("a.png", PNG), "avatars"), INTERNAL_SERVER_ERROR);
    }

    // ------------------------------------------------------------- deleteQuietly
    @Test
    @DisplayName("deleteQuietly: null / không bắt đầu bằng /uploads/ -> bỏ qua")
    void delete_ignored() throws IOException {
        Path f = Files.writeString(tmp.resolve("keep.txt"), "x");
        service.deleteQuietly(null);
        service.deleteQuietly("https://other.site/uploads/keep.txt");
        service.deleteQuietly("keep.txt");
        assertThat(f).exists();
    }

    @Test
    @DisplayName("deleteQuietly: xóa tệp hợp lệ; tệp không tồn tại không gây lỗi")
    void delete_existingAndMissing() throws IOException {
        Files.createDirectories(tmp.resolve("avatars"));
        Path f = Files.writeString(tmp.resolve("avatars/a.png"), "x");
        service.deleteQuietly("/uploads/avatars/a.png");
        assertThat(f).doesNotExist();
        service.deleteQuietly("/uploads/avatars/missing.png");   // không ném lỗi
    }

    @Test
    @DisplayName("deleteQuietly: chặn path traversal (../) -> tệp ngoài thư mục uploads vẫn còn")
    void delete_pathTraversal() throws IOException {
        Path outside = Files.writeString(tmp.getParent().resolve("outside-" + System.nanoTime() + ".txt"), "secret");
        try {
            service.deleteQuietly("/uploads/../" + outside.getFileName());
            assertThat(outside).exists();
        } finally {
            Files.deleteIfExists(outside);
        }
    }
}
