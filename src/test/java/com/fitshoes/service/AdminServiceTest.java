package com.fitshoes.service;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.*;
import com.fitshoes.repository.CustomerOrderRepository;
import com.fitshoes.repository.LogEntryRepository;
import com.fitshoes.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.fitshoes.TestData.assertApiError;
import static com.fitshoes.TestData.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Kiểm thử hộp trắng AdminService: phân quyền tự thao tác, ràng buộc xóa, điền khuyết dữ liệu doanh thu. */
@ExtendWith(MockitoExtension.class)
class AdminServiceTest {

    @Mock UserRepository users;
    @Mock CustomerOrderRepository orders;
    @Mock LogEntryRepository logRepo;
    @Mock LogService logs;

    AdminService service;
    final User admin = user(1L, "admin@x.com", Role.ADMIN);

    @BeforeEach
    void setUp() {
        service = new AdminService(users, orders, logRepo, logs);
    }

    private static List<Object[]> rows(Object[]... r) {
        return Arrays.asList(r);
    }

    // ------------------------------------------------------------- updateRole
    @Test
    @DisplayName("updateRole: vai trò không hợp lệ -> 400, chưa chạm DB")
    void updateRole_invalidRole() {
        assertApiError(() -> service.updateRole(2L, "SUPER", admin), HttpStatus.BAD_REQUEST);
        verifyNoInteractions(users);
    }

    @Test
    @DisplayName("updateRole: không tìm thấy -> 404")
    void updateRole_notFound() {
        when(users.findById(2L)).thenReturn(Optional.empty());
        assertApiError(() -> service.updateRole(2L, "ADMIN", admin), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("updateRole: admin tự hạ quyền chính mình -> 400")
    void updateRole_selfDemote() {
        when(users.findById(1L)).thenReturn(Optional.of(admin));
        assertApiError(() -> service.updateRole(1L, "user", admin), HttpStatus.BAD_REQUEST);
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    @DisplayName("updateRole: admin tự gán lại ADMIN cho mình -> hợp lệ")
    void updateRole_selfKeepAdmin() {
        when(users.findById(1L)).thenReturn(Optional.of(admin));
        assertThat(service.updateRole(1L, "ADMIN", admin).role()).isEqualTo("ADMIN");
    }

    @Test
    @DisplayName("updateRole: nâng người khác lên ADMIN (chữ thường được chấp nhận) + log")
    void updateRole_promoteOther() {
        User u = user(2L, "u@x.com", Role.USER);
        when(users.findById(2L)).thenReturn(Optional.of(u));
        assertThat(service.updateRole(2L, "admin", admin).role()).isEqualTo("ADMIN");
        verify(logs).log(eq("ADMIN"), eq("user_role"), eq("admin@x.com"), contains("USER -> ADMIN"));
    }

    // ------------------------------------------------------------- deleteUser
    @Test
    @DisplayName("deleteUser: không tìm thấy -> 404")
    void deleteUser_notFound() {
        when(users.findById(2L)).thenReturn(Optional.empty());
        assertApiError(() -> service.deleteUser(2L, admin), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("deleteUser: tự xóa mình -> 400")
    void deleteUser_self() {
        when(users.findById(1L)).thenReturn(Optional.of(admin));
        assertApiError(() -> service.deleteUser(1L, admin), HttpStatus.BAD_REQUEST);
        verify(users, never()).delete(any());
    }

    @Test
    @DisplayName("deleteUser: người dùng đã có đơn hàng -> 409")
    void deleteUser_hasOrders() {
        User u = user(2L, "u@x.com", Role.USER);
        when(users.findById(2L)).thenReturn(Optional.of(u));
        when(orders.existsByUserId(2L)).thenReturn(true);
        assertApiError(() -> service.deleteUser(2L, admin), HttpStatus.CONFLICT);
        verify(users, never()).delete(any());
    }

    @Test
    @DisplayName("deleteUser: thành công -> xóa và ghi log")
    void deleteUser_ok() {
        User u = user(2L, "u@x.com", Role.USER);
        when(users.findById(2L)).thenReturn(Optional.of(u));
        when(orders.existsByUserId(2L)).thenReturn(false);
        service.deleteUser(2L, admin);
        verify(users).delete(u);
        verify(logs).log(eq("ADMIN"), eq("user_delete"), eq("admin@x.com"), contains("u@x.com"));
    }

    // ------------------------------------------------------------- listUsers / listLogs
    @Test
    @DisplayName("listUsers: có từ khóa -> tìm theo tên/email (đã trim); không có -> findAll; limit tối đa 100")
    void listUsers_branches() {
        when(users.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        when(users.findByNameContainingIgnoreCaseOrEmailContainingIgnoreCase(eq("an"), eq("an"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(user(2L, "an@x.com", Role.USER))));

        assertThat(service.listUsers(null, 0, 500).content()).isEmpty();
        assertThat(service.listUsers("  ", 0, 20).content()).isEmpty();
        assertThat(service.listUsers(" an ", 0, 20).content()).hasSize(1);

        ArgumentCaptor<Pageable> cap = ArgumentCaptor.forClass(Pageable.class);
        verify(users, times(2)).findAll(cap.capture());
        assertThat(cap.getAllValues().get(0).getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("listLogs: lọc theo loại (in hoa) hoặc tất cả; limit tối đa 200")
    void listLogs_branches() {
        when(logRepo.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        when(logRepo.findByType(eq("AUTH"), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
        service.listLogs(null, 0, 1000);
        service.listLogs(" auth ", 0, 10);
        ArgumentCaptor<Pageable> cap = ArgumentCaptor.forClass(Pageable.class);
        verify(logRepo).findAll(cap.capture());
        assertThat(cap.getValue().getPageSize()).isEqualTo(200);
        verify(logRepo).findByType(eq("AUTH"), any(Pageable.class));
    }

    // ------------------------------------------------------------- revenue
    @Test
    @DisplayName("revenue: điền 0 cho ngày/tháng thiếu, bỏ dữ liệu ngoài khoảng, gộp trạng thái")
    void revenue_fillsGaps() {
        LocalDate today = LocalDate.now();
        LocalDate old = today.minusDays(40);
        when(orders.totalRevenue()).thenReturn(900_000L);
        when(orders.countByPaidTrue()).thenReturn(3L);
        when(orders.countGroupedByStatus()).thenReturn(rows(
                new Object[]{OrderStatus.PAID, 2L}, new Object[]{OrderStatus.PENDING, 1L}));
        when(orders.dailyRevenue(any(LocalDateTime.class))).thenReturn(rows(
                new Object[]{today.getYear(), today.getMonthValue(), today.getDayOfMonth(), 500_000L, 2L},
                new Object[]{old.getYear(), old.getMonthValue(), old.getDayOfMonth(), 777L, 1L}));  // ngoài 30 ngày
        when(orders.monthlyRevenue(any(LocalDateTime.class))).thenReturn(rows(
                new Object[]{today.getYear(), today.getMonthValue(), 900_000L, 3L}));

        RevenueStats r = service.revenue();

        assertThat(r.totalRevenue()).isEqualTo(900_000L);
        assertThat(r.paidOrders()).isEqualTo(3L);
        assertThat(r.totalOrders()).isEqualTo(3L);
        assertThat(r.ordersByStatus()).hasSize(OrderStatus.values().length);
        assertThat(r.ordersByStatus().get("PAID")).isEqualTo(2L);
        assertThat(r.ordersByStatus().get("PENDING")).isEqualTo(1L);
        assertThat(r.ordersByStatus().get("FAILED")).isZero();          // trạng thái không có đơn -> 0

        assertThat(r.daily()).hasSize(30);
        assertThat(r.daily().get(0).label()).isEqualTo(today.minusDays(29).toString());
        RevenuePoint last = r.daily().get(29);
        assertThat(last.label()).isEqualTo(today.toString());
        assertThat(last.revenue()).isEqualTo(500_000L);
        assertThat(last.orders()).isEqualTo(2L);
        assertThat(r.daily().subList(0, 29)).allMatch(p -> p.revenue() == 0);   // ngày thiếu -> 0, dòng "old" bị bỏ

        assertThat(r.monthly()).hasSize(12);
        RevenuePoint lastMonth = r.monthly().get(11);
        assertThat(lastMonth.label()).isEqualTo(String.format("%04d-%02d", today.getYear(), today.getMonthValue()));
        assertThat(lastMonth.revenue()).isEqualTo(900_000L);
        assertThat(r.monthly().get(0).revenue()).isZero();

        ArgumentCaptor<LocalDateTime> from = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(orders).dailyRevenue(from.capture());
        assertThat(from.getValue()).isEqualTo(today.minusDays(29).atStartOfDay());
    }

    @Test
    @DisplayName("revenue: không có dữ liệu -> toàn số 0, đủ 30 ngày và 12 tháng")
    void revenue_empty() {
        when(orders.totalRevenue()).thenReturn(0L);
        when(orders.countByPaidTrue()).thenReturn(0L);
        when(orders.countGroupedByStatus()).thenReturn(List.of());
        when(orders.dailyRevenue(any(LocalDateTime.class))).thenReturn(List.of());
        when(orders.monthlyRevenue(any(LocalDateTime.class))).thenReturn(List.of());
        RevenueStats r = service.revenue();
        assertThat(r.totalOrders()).isZero();
        assertThat(r.daily()).hasSize(30).allMatch(p -> p.revenue() == 0 && p.orders() == 0);
        assertThat(r.monthly()).hasSize(12);
    }
}
