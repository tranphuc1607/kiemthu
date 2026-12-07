package com.fitshoes.config;

import com.fitshoes.entity.Product;
import com.fitshoes.entity.Role;
import com.fitshoes.entity.SizeStock;
import com.fitshoes.repository.ProductRepository;
import com.fitshoes.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Nạp dữ liệu mẫu khi bảng sản phẩm trống và đảm bảo tài khoản ADMIN_EMAIL (nếu đã tồn tại) có quyền admin. */
@Component
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements ApplicationRunner {

    /** Ảnh minh họa đóng gói sẵn trong jar (static/images/products) → chép dự án sang máy khác vẫn hiển thị. */
    static final Map<String, String> SEED_IMAGES = Map.of(
            "FitRun Air 1", "/images/products/fitrun-air-1.svg",
            "FitRun Lite W", "/images/products/fitrun-lite-w.svg",
            "Street Classic Low", "/images/products/street-classic-low.svg",
            "Court Master Pro", "/images/products/court-master-pro.svg",
            "Urban Walk Knit", "/images/products/urban-walk-knit.svg",
            "Trail Blazer X", "/images/products/trail-blazer-x.svg",
            "Cloud Slip-On", "/images/products/cloud-slip-on.svg",
            "Studio Train W", "/images/products/studio-train-w.svg");

    private final ProductRepository products;
    private final UserRepository users;
    private final AppProperties props;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String adminEmail = props.getAdminEmail();
        if (StringUtils.hasText(adminEmail)) {
            users.findByEmail(adminEmail.trim().toLowerCase(Locale.ROOT)).ifPresent(u -> {
                if (u.getRole() != Role.ADMIN) {
                    u.setRole(Role.ADMIN);
                    log.info("Đã cấp quyền ADMIN cho {}", u.getEmail());
                }
            });
        }
        if (products.count() == 0) {
            seed();
            log.info("Đã nạp {} sản phẩm mẫu", products.count());
        } else {
            backfillImages();
        }
    }

    /** CSDL tạo từ phiên bản cũ: sản phẩm mẫu chưa có ảnh → gán ảnh minh họa tương ứng (không đụng ảnh admin đã đặt). */
    private void backfillImages() {
        int n = 0;
        for (Product p : products.findAll()) {
            String img = SEED_IMAGES.get(p.getTitle());
            if (img != null && !StringUtils.hasText(p.getImageUrl())) {
                p.setImageUrl(img);
                n++;
            }
        }
        if (n > 0) log.info("Đã gán ảnh minh họa cho {} sản phẩm mẫu", n);
    }

    private void seed() {
        add("FitRun Air 1", "Giày chạy bộ êm nhẹ, đế đệm khí, thân giày lưới thoáng.", 1_890_000L, 1_490_000L, "Running", "MEN", "39:8,40:10,41:12,42:10,43:6");
        add("FitRun Lite W", "Giày chạy bộ nữ siêu nhẹ, ôm chân, phù hợp tập luyện hằng ngày.", 1_690_000L, null, "Running", "WOMEN", "36:6,37:10,38:12,39:8");
        add("Street Classic Low", "Sneaker cổ thấp phong cách tối giản, dễ phối đồ.", 1_290_000L, null, "Sneaker", "UNISEX", "37:5,38:8,39:10,40:10,41:8,42:6");
        add("Court Master Pro", "Giày bóng rổ cổ cao, hỗ trợ cổ chân, đế chống trượt.", 2_390_000L, 1_990_000L, "Basketball", "MEN", "40:6,41:8,42:8,43:6,44:4");
        add("Urban Walk Knit", "Giày đi bộ dệt kim co giãn, đế êm cho ngày dài.", 990_000L, 790_000L, "Casual", "WOMEN", "36:10,37:12,38:12,39:8,40:4");
        add("Trail Blazer X", "Giày chạy địa hình, đế bám đường, chống nước nhẹ.", 2_190_000L, null, "Trail", "MEN", "40:5,41:7,42:9,43:7,44:3");
        add("Cloud Slip-On", "Giày lười không dây, đế đúc nhẹ, thích hợp đi chơi.", 850_000L, null, "Casual", "UNISEX", "36:6,37:8,38:10,39:10,40:8,41:6,42:4");
        add("Studio Train W", "Giày tập gym nữ, đế phẳng ổn định khi nâng tạ.", 1_590_000L, 1_290_000L, "Training", "WOMEN", "36:5,37:8,38:9,39:6");
    }

    private void add(String title, String desc, long price, Long sale, String category, String gender, String sizesCsv) {
        Product p = new Product();
        p.setTitle(title);
        p.setDescription(desc);
        p.setPrice(price);
        p.setSalePrice(sale);
        p.setCategory(category);
        p.setGender(gender);
        p.setImageUrl(SEED_IMAGES.get(title));
        List<SizeStock> sizes = new ArrayList<>();
        for (String part : sizesCsv.split(",")) {
            String[] kv = part.split(":");
            sizes.add(new SizeStock(kv[0], Integer.parseInt(kv[1])));
        }
        p.setSizes(sizes);
        products.save(p);
    }
}
