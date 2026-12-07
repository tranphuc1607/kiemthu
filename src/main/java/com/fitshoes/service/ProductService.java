package com.fitshoes.service;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.Product;
import com.fitshoes.entity.SizeStock;
import com.fitshoes.exception.ApiException;
import com.fitshoes.repository.ProductRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final Set<String> GENDERS = Set.of("MEN", "WOMEN", "UNISEX");

    private final ProductRepository repo;
    private final LogService logs;

    @Transactional(readOnly = true)
    public PageResponse<ProductDto> search(String category, String gender, String size, Boolean onSale,
                                           String q, String sort, int page, int limit) {
        Sort order = switch (sort == null ? "" : sort) {
            case "price_asc" -> Sort.by(Sort.Direction.ASC, "price").and(Sort.by(Sort.Direction.DESC, "id"));
            case "price_desc" -> Sort.by(Sort.Direction.DESC, "price").and(Sort.by(Sort.Direction.DESC, "id"));
            default -> Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));
        };
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(limit, 1), 100), order);

        Specification<Product> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (StringUtils.hasText(category)) {
                ps.add(cb.equal(cb.lower(root.<String>get("category")), category.trim().toLowerCase(Locale.ROOT)));
            }
            if (StringUtils.hasText(gender)) {
                ps.add(cb.equal(root.<String>get("gender"), gender.trim().toUpperCase(Locale.ROOT)));
            }
            if (StringUtils.hasText(q)) {
                String pattern = "%" + escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
                ps.add(cb.like(cb.lower(root.<String>get("title")), pattern, '\\'));
            }
            if (Boolean.TRUE.equals(onSale)) {
                ps.add(cb.isNotNull(root.<Long>get("salePrice")));
                ps.add(cb.lessThan(root.<Long>get("salePrice"), root.<Long>get("price")));
            }
            if (StringUtils.hasText(size)) {
                Join<Product, SizeStock> j = root.join("sizes", JoinType.INNER);
                ps.add(cb.equal(j.<String>get("shoeSize"), size.trim()));
                ps.add(cb.greaterThan(j.<Integer>get("stock"), 0));
                query.distinct(true);
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        return PageResponse.of(repo.findAll(spec, pageable).map(ProductDto::of));
    }

    @Transactional(readOnly = true)
    public ProductDto get(Long id) {
        return ProductDto.of(find(id));
    }

    @Transactional(readOnly = true)
    public List<String> categories() {
        return repo.findCategories();
    }

    @Transactional
    public ProductDto create(ProductRequest r, String adminEmail) {
        Product p = new Product();
        apply(p, r);
        repo.save(p);
        logs.log("ADMIN", "product_create", adminEmail, "id=" + p.getId() + ", title=" + p.getTitle());
        return ProductDto.of(p);
    }

    @Transactional
    public ProductDto update(Long id, ProductRequest r, String adminEmail) {
        Product p = find(id);
        apply(p, r);
        logs.log("ADMIN", "product_update", adminEmail, "id=" + id);
        return ProductDto.of(p);
    }

    @Transactional
    public void delete(Long id, String adminEmail) {
        Product p = find(id);
        repo.delete(p);
        logs.log("ADMIN", "product_delete", adminEmail, "id=" + id + ", title=" + p.getTitle());
    }

    /** percent = 0 để bỏ khuyến mãi. */
    @Transactional
    public ProductDto discount(Long id, int percent, String adminEmail) {
        Product p = find(id);
        p.setSalePrice(percent == 0 ? null : p.getPrice() * (100 - percent) / 100);
        logs.log("ADMIN", "product_discount", adminEmail, "id=" + id + ", percent=" + percent);
        return ProductDto.of(p);
    }

    private Product find(Long id) {
        return repo.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy sản phẩm #" + id));
    }

    private void apply(Product p, ProductRequest r) {
        String gender = r.gender().trim().toUpperCase(Locale.ROOT);
        if (!GENDERS.contains(gender)) {
            throw ApiException.badRequest("Giới tính không hợp lệ (MEN, WOMEN hoặc UNISEX)");
        }
        if (r.salePrice() != null && r.salePrice() >= r.price()) {
            throw ApiException.badRequest("Giá khuyến mãi phải nhỏ hơn giá gốc");
        }
        String img = StringUtils.hasText(r.imageUrl()) ? r.imageUrl().trim() : null;
        if (img != null && !(img.startsWith("/uploads/") || img.startsWith("/images/") || img.startsWith("https://") || img.startsWith("http://"))) {
            throw ApiException.badRequest("Đường dẫn ảnh không hợp lệ");
        }
        Set<String> seen = new HashSet<>();
        List<SizeStock> sizes = new ArrayList<>();
        for (SizeStockDto s : r.sizes()) {
            String label = s.size().trim();
            if (!seen.add(label)) throw ApiException.badRequest("Kích cỡ bị trùng: " + label);
            sizes.add(new SizeStock(label, s.stock()));
        }
        p.setTitle(r.title().trim());
        p.setDescription(StringUtils.hasText(r.description()) ? r.description().trim() : null);
        p.setPrice(r.price());
        p.setSalePrice(r.salePrice());
        p.setCategory(r.category().trim());
        p.setGender(gender);
        p.setImageUrl(img);
        p.getSizes().clear();
        p.getSizes().addAll(sizes);
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
