package com.fitshoes.service;

import com.fitshoes.config.AppProperties;
import com.fitshoes.exception.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Lưu ảnh vào thư mục uploads. Loại tệp được xác định bằng chữ ký (magic bytes) chứ không tin tên tệp/Content-Type
 * do client gửi; tên tệp lưu là UUID nên không có nguy cơ path traversal.
 */
@Service
public class FileStorageService {

    private final Path root;

    public FileStorageService(AppProperties props) throws IOException {
        this.root = Path.of(props.getUploadDir()).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    /** @param folder "avatars" hoặc "products" @return đường dẫn công khai, ví dụ /uploads/avatars/xxx.png */
    public String storeImage(MultipartFile file, String folder) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Chưa chọn tệp");
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("Không đọc được tệp tải lên");
        }
        String ext = detectExtension(data);
        if (ext == null) {
            throw ApiException.badRequest("Chỉ chấp nhận tệp hình ảnh (JPEG, PNG, GIF, WEBP)");
        }
        try {
            Path dir = root.resolve(folder).normalize();
            Files.createDirectories(dir);
            String name = UUID.randomUUID() + "." + ext;
            Files.write(dir.resolve(name), data);
            return "/uploads/" + folder + "/" + name;
        } catch (IOException e) {
            throw new ApiException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR, "Không lưu được tệp");
        }
    }

    /** Xóa tệp cũ (chỉ trong thư mục uploads), bỏ qua mọi lỗi. */
    public void deleteQuietly(String publicUrl) {
        if (publicUrl == null || !publicUrl.startsWith("/uploads/")) return;
        try {
            Path p = root.resolve(publicUrl.substring("/uploads/".length())).normalize();
            if (p.startsWith(root)) Files.deleteIfExists(p);
        } catch (Exception ignored) {
            // không quan trọng
        }
    }

    private static String detectExtension(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpg";
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) return "png";
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "gif";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "webp";
        return null;
    }
}
