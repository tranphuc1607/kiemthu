package com.fitshoes.service;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.Product;
import com.fitshoes.repository.ProductRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static com.fitshoes.TestData.assertApiError;
import static com.fitshoes.TestData.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Kiểm thử hộp trắng ProductService.
 *  - apply() (private, kiểm thử qua create/update): V(G)=12 -> phủ từng điều kiện đơn
 *  - search(): switch 3 nhánh sắp xếp, kẹp tham số phân trang, và 5 điều kiện của Specification
 */
@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock ProductRepository repo;
    @Mock LogService logs;
    @Captor ArgumentCaptor<Specification<Product>> specCaptor;

    ProductService service;

    @BeforeEach
    void setUp() {
        service = new ProductService(repo, logs);
    }

    private static List<SizeStockDto> sizes(String... pairs) {
        return java.util.Arrays.stream(pairs).map(p -> {
            String[] kv = p.split(":");
            return new SizeStockDto(kv[0], Integer.parseInt(kv[1]));
        }).toList();
    }

    private static ProductRequest req(String gender, Long sale, String img, List<SizeStockDto> sizes, String desc) {
        return new ProductRequest("  Giay A ", desc, 2_000_000L, sale, " Running ", gender, img, sizes);
    }

    // ================================================================= create / apply
    @Test
    @DisplayName("create: dữ liệu hợp lệ -> chuẩn hóa (trim, gender in hoa), lưu và ghi log")
    void create_ok() {
        ProductDto dto = service.create(req(" men ", 1_500_000L, "/uploads/products/a.png",
                sizes(" 40:5", "41:3"), "  mo ta "), "admin@x.com");

        ArgumentCaptor<Product> cap = ArgumentCaptor.forClass(Product.class);
        verify(repo).save(cap.capture());
        Product p = cap.getValue();
        assertThat(p.getTitle()).isEqualTo("Giay A");
        assertThat(p.getCategory()).isEqualTo("Running");
        assertThat(p.getGender()).isEqualTo("MEN");
        assertThat(p.getDescription()).isEqualTo("mo ta");
        assertThat(p.getSizes()).extracting("shoeSize").containsExactly("40", "41");
        assertThat(dto.totalStock()).isEqualTo(8);
        assertThat(dto.onSale()).isTrue();
        assertThat(dto.effectivePrice()).isEqualTo(1_500_000L);
        verify(logs).log(eq("ADMIN"), eq("product_create"), eq("admin@x.com"), contains("Giay A"));
    }

    @Test
    @DisplayName("apply: mô tả rỗng -> null; giá khuyến mãi null hợp lệ; ảnh null -> null")
    void create_optionalFieldsEmpty() {
        service.create(req("UNISEX", null, null, sizes("40:1"), "   "), "a");
        ArgumentCaptor<Product> cap = ArgumentCaptor.forClass(Product.class);
        verify(repo).save(cap.capture());
        assertThat(cap.getValue().getDescription()).isNull();
        assertThat(cap.getValue().getSalePrice()).isNull();
        assertThat(cap.getValue().getImageUrl()).isNull();
    }

    @Test
    @DisplayName("apply: ảnh chỉ có khoảng trắng -> null")
    void create_blankImage() {
        service.create(req("MEN", null, "   ", sizes("40:1"), null), "a");
        ArgumentCaptor<Product> cap = ArgumentCaptor.forClass(Product.class);
        verify(repo).save(cap.capture());
        assertThat(cap.getValue().getImageUrl()).isNull();
    }

    @Test
    @DisplayName("apply: giới tính ngoài MEN/WOMEN/UNISEX -> 400")
    void create_invalidGender() {
        assertApiError(() -> service.create(req("KID", null, null, sizes("40:1"), null), "a"), HttpStatus.BAD_REQUEST);
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("apply: biên giá khuyến mãi - bằng giá gốc và lớn hơn đều bị từ chối")
    void create_salePriceBoundary() {
        assertApiError(() -> service.create(req("MEN", 2_000_000L, null, sizes("40:1"), null), "a"), HttpStatus.BAD_REQUEST);
        assertApiError(() -> service.create(req("MEN", 2_000_001L, null, sizes("40:1"), null), "a"), HttpStatus.BAD_REQUEST);
        service.create(req("MEN", 1_999_999L, null, sizes("40:1"), null), "a");   // nhỏ hơn 1 đồng: hợp lệ
        verify(repo, times(1)).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "ftp://x/a.png", "data:image/png;base64,AAA", "//evil.com/a.png", "uploads/a.png", "images/a.png"})
    @DisplayName("apply: URL ảnh không hợp lệ (chống javascript:/data:) -> 400")
    void create_badImageUrl(String url) {
        assertApiError(() -> service.create(req("MEN", null, url, sizes("40:1"), null), "a"), HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/uploads/products/a.png", "/images/products/a.svg", "https://cdn.x/a.png", "http://cdn.x/a.png"})
    @DisplayName("apply: bốn tiền tố ảnh hợp lệ (/uploads/, /images/, https, http) đều được chấp nhận")
    void create_goodImageUrl(String url) {
        service.create(req("MEN", null, url, sizes("40:1"), null), "a");
        ArgumentCaptor<Product> cap = ArgumentCaptor.forClass(Product.class);
        verify(repo).save(cap.capture());
        assertThat(cap.getValue().getImageUrl()).isEqualTo(url);
    }

    @Test
    @DisplayName("apply: kích cỡ trùng (kể cả sau khi trim) -> 400")
    void create_duplicateSizes() {
        assertApiError(() -> service.create(req("MEN", null, null, sizes("40:1", "40:2"), null), "a"), HttpStatus.BAD_REQUEST);
        assertApiError(() -> service.create(req("MEN", null, null, sizes(" 40:1", "40:2"), null), "a"), HttpStatus.BAD_REQUEST);
    }

    // ================================================================= update / get / delete / discount
    @Test
    @DisplayName("update: thay toàn bộ danh sách size, ghi log")
    void update_replacesSizes() {
        Product existing = product(1L, "Old", 100, null, "MEN", "38:9");
        when(repo.findById(1L)).thenReturn(Optional.of(existing));
        ProductDto dto = service.update(1L, req("WOMEN", null, null, sizes("36:2", "37:4"), null), "admin@x.com");
        assertThat(existing.getSizes()).extracting("shoeSize").containsExactly("36", "37");
        assertThat(dto.gender()).isEqualTo("WOMEN");
        verify(logs).log("ADMIN", "product_update", "admin@x.com", "id=1");
    }

    @Test
    @DisplayName("update/get/delete/discount: không tìm thấy -> 404")
    void notFoundPaths() {
        when(repo.findById(9L)).thenReturn(Optional.empty());
        assertApiError(() -> service.update(9L, req("MEN", null, null, sizes("40:1"), null), "a"), HttpStatus.NOT_FOUND);
        assertApiError(() -> service.get(9L), HttpStatus.NOT_FOUND);
        assertApiError(() -> service.delete(9L, "a"), HttpStatus.NOT_FOUND);
        assertApiError(() -> service.discount(9L, 10, "a"), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("get / categories / delete: thành công")
    void get_categories_delete() {
        Product p = product(1L, "A", 100, null, "MEN", "40:1");
        when(repo.findById(1L)).thenReturn(Optional.of(p));
        when(repo.findCategories()).thenReturn(List.of("Running", "Trail"));
        assertThat(service.get(1L).title()).isEqualTo("A");
        assertThat(service.categories()).containsExactly("Running", "Trail");
        service.delete(1L, "admin@x.com");
        verify(repo).delete(p);
    }

    @Test
    @DisplayName("discount: 0% xóa khuyến mãi; 10% tính theo số nguyên (làm tròn xuống)")
    void discount_branches() {
        Product p = product(1L, "A", 1_999_999, 1_000L, "MEN", "40:1");
        when(repo.findById(1L)).thenReturn(Optional.of(p));

        assertThat(service.discount(1L, 10, "a").salePrice()).isEqualTo(1_799_999L);
        assertThat(service.discount(1L, 0, "a").salePrice()).isNull();
        assertThat(p.getSalePrice()).isNull();
    }

    // ================================================================= search: sắp xếp + phân trang
    @SuppressWarnings("unchecked")
    private Pageable captureSearch(String sort, int page, int limit) {
        when(repo.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
        service.search(null, null, null, null, null, sort, page, limit);
        ArgumentCaptor<Pageable> c = ArgumentCaptor.forClass(Pageable.class);
        verify(repo).findAll(any(Specification.class), c.capture());
        return c.getValue();
    }

    @Test
    @DisplayName("search: sort=price_asc -> price tăng dần")
    void search_sortPriceAsc() {
        Sort.Order o = captureSearch("price_asc", 0, 12).getSort().getOrderFor("price");
        assertThat(o).isNotNull();
        assertThat(o.getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    @DisplayName("search: sort=price_desc -> price giảm dần")
    void search_sortPriceDesc() {
        Sort.Order o = captureSearch("price_desc", 0, 12).getSort().getOrderFor("price");
        assertThat(o).isNotNull();
        assertThat(o.getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    @DisplayName("search: sort rỗng hoặc lạ -> mới nhất (createdAt giảm dần)")
    void search_sortDefault() {
        Pageable p = captureSearch("whatever", 0, 12);
        assertThat(p.getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(p.getSort().getOrderFor("id")).isNotNull();
    }

    @Test
    @DisplayName("search: sort=null (nhánh toán tử ba ngôi) -> mặc định")
    void search_sortNull() {
        assertThat(captureSearch(null, 0, 12).getSort().getOrderFor("createdAt")).isNotNull();
    }

    @Test
    @DisplayName("search: page âm -> 0; limit > 100 -> 100; limit < 1 -> 1")
    void search_pageClamp() {
        Pageable p = captureSearch(null, -3, 1000);
        assertThat(p.getPageNumber()).isZero();
        assertThat(p.getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("search: limit = 0 -> 1")
    void search_limitLowerBound() {
        assertThat(captureSearch(null, 2, 0).getPageSize()).isEqualTo(1);
    }

    // ================================================================= search: Specification (từng điều kiện)
    @SuppressWarnings("unchecked")
    private Specification<Product> capturedSpec(String category, String gender, String size, Boolean onSale, String q) {
        when(repo.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
        service.search(category, gender, size, onSale, q, null, 0, 12);
        verify(repo).findAll(specCaptor.capture(), any(Pageable.class));
        return specCaptor.getValue();
    }

    @Test
    @DisplayName("Specification: không có bộ lọc -> không join, không distinct, không LIKE")
    @SuppressWarnings("unchecked")
    void spec_noFilters() {
        Specification<Product> spec = capturedSpec(null, "  ", "", null, null);
        Root<Product> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        spec.toPredicate(root, query, cb);
        verify(root, never()).join(anyString(), any(JoinType.class));
        verify(query, never()).distinct(anyBoolean());
        verify(cb, never()).isNotNull(any());
    }

    @Test
    @DisplayName("Specification: category (không phân biệt hoa thường, trim) và gender (in hoa)")
    @SuppressWarnings("unchecked")
    void spec_categoryAndGender() {
        Specification<Product> spec = capturedSpec(" Running ", "men", null, null, null);
        Root<Product> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        spec.toPredicate(root, query, cb);
        verify(cb).equal(any(), eq("running"));
        verify(cb).equal(any(), eq("MEN"));
    }

    @Test
    @DisplayName("Specification: q được escape ký tự đại diện LIKE (% và _)")
    @SuppressWarnings("unchecked")
    void spec_queryEscapesWildcards() {
        Specification<Product> spec = capturedSpec(null, null, null, null, " 50%_Off ");
        Root<Product> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        spec.toPredicate(root, query, cb);
        ArgumentCaptor<String> pattern = ArgumentCaptor.forClass(String.class);
        verify(cb).like(any(), pattern.capture(), eq('\\'));   // any(): khớp cả null do mock cb.lower() trả về null
        assertThat(pattern.getValue()).isEqualTo("%50\\%\\_off%");
    }

    @Test
    @DisplayName("Specification: onSale=true thêm điều kiện; onSale=false thì không")
    @SuppressWarnings("unchecked")
    void spec_onSale() {
        Specification<Product> spec = capturedSpec(null, null, null, true, null);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        spec.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb);
        verify(cb).isNotNull(any());
        // điều kiện thứ hai: salePrice < price (giá KM bằng/lớn hơn giá gốc không tính là đang giảm)
        verify(cb).lessThan(ArgumentMatchers.<Expression<? extends Long>>any(), ArgumentMatchers.<Expression<? extends Long>>any());
    }

    @Test
    @DisplayName("Specification: onSale=false -> không lọc khuyến mãi")
    @SuppressWarnings("unchecked")
    void spec_onSaleFalse() {
        Specification<Product> spec = capturedSpec(null, null, null, false, null);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        spec.toPredicate(mock(Root.class), mock(CriteriaQuery.class), cb);
        verify(cb, never()).isNotNull(any());
    }

    @Test
    @DisplayName("Specification: size -> INNER JOIN sizes, so khớp size đã trim, CHỈ size còn hàng (stock > 0), bật DISTINCT (AT-04)")
    @SuppressWarnings("unchecked")
    void spec_size() {
        Specification<Product> spec = capturedSpec(null, null, " 41 ", null, null);
        Root<Product> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Join<Product, com.fitshoes.entity.SizeStock> join = mock(Join.class);
        when(root.<Product, com.fitshoes.entity.SizeStock>join("sizes", JoinType.INNER)).thenReturn(join);
        spec.toPredicate(root, query, cb);
        verify(cb).equal(any(), eq("41"));
        verify(cb).greaterThan(ArgumentMatchers.<Expression<? extends Integer>>any(), eq(0));   // còn hàng
        verify(query).distinct(true);
    }
}
