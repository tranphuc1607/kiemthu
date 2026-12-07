package com.fitshoes.service;

import com.fitshoes.dto.Dtos.*;
import com.fitshoes.entity.LogEntry;
import com.fitshoes.entity.OrderStatus;
import com.fitshoes.entity.Role;
import com.fitshoes.entity.User;
import com.fitshoes.exception.ApiException;
import com.fitshoes.repository.CustomerOrderRepository;
import com.fitshoes.repository.LogEntryRepository;
import com.fitshoes.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final UserRepository users;
    private final CustomerOrderRepository orders;
    private final LogEntryRepository logRepo;
    private final LogService logs;

    // ------------------------------------------------------------------ người dùng
    @Transactional(readOnly = true)
    public PageResponse<UserDto> listUsers(String q, int page, int limit) {
        Pageable p = PageRequest.of(Math.max(page, 0), Math.min(Math.max(limit, 1), 100),
                Sort.by(Sort.Direction.DESC, "id"));
        Page<User> result = StringUtils.hasText(q)
                ? users.findByNameContainingIgnoreCaseOrEmailContainingIgnoreCase(q.trim(), q.trim(), p)
                : users.findAll(p);
        return PageResponse.of(result.map(UserDto::of));
    }

    @Transactional
    public UserDto updateRole(Long id, String roleText, User admin) {
        Role role;
        try {
            role = Role.valueOf(roleText.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Vai trò không hợp lệ (USER hoặc ADMIN)");
        }
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));
        if (u.getId().equals(admin.getId()) && role != Role.ADMIN) {
            throw ApiException.badRequest("Không thể tự hạ quyền của chính mình");
        }
        Role old = u.getRole();
        u.setRole(role);
        logs.log("ADMIN", "user_role", admin.getEmail(), "userId=" + id + ", " + old + " -> " + role);
        return UserDto.of(u);
    }

    @Transactional
    public void deleteUser(Long id, User admin) {
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));
        if (u.getId().equals(admin.getId())) {
            throw ApiException.badRequest("Không thể tự xóa tài khoản của chính mình");
        }
        if (orders.existsByUserId(id)) {
            throw ApiException.conflict("Người dùng đã có đơn hàng nên không thể xóa");
        }
        users.delete(u);
        logs.log("ADMIN", "user_delete", admin.getEmail(), "userId=" + id + ", email=" + u.getEmail());
    }

    // ------------------------------------------------------------------ nhật ký
    @Transactional(readOnly = true)
    public PageResponse<LogEntry> listLogs(String type, int page, int limit) {
        Pageable p = PageRequest.of(Math.max(page, 0), Math.min(Math.max(limit, 1), 200),
                Sort.by(Sort.Direction.DESC, "timestamp").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<LogEntry> result = StringUtils.hasText(type)
                ? logRepo.findByType(type.trim().toUpperCase(), p)
                : logRepo.findAll(p);
        return PageResponse.of(result);
    }

    // ------------------------------------------------------------------ doanh thu
    @Transactional(readOnly = true)
    public RevenueStats revenue() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (OrderStatus s : OrderStatus.values()) byStatus.put(s.name(), 0L);
        long totalOrders = 0;
        for (Object[] r : orders.countGroupedByStatus()) {
            long c = ((Number) r[1]).longValue();
            byStatus.put(((OrderStatus) r[0]).name(), c);
            totalOrders += c;
        }

        // 30 ngày gần nhất (điền 0 cho ngày không có đơn)
        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(29);
        Map<String, long[]> dayMap = new HashMap<>();
        for (Object[] r : orders.dailyRevenue(from.atStartOfDay())) {
            String label = String.format("%04d-%02d-%02d", ((Number) r[0]).intValue(), ((Number) r[1]).intValue(),
                    ((Number) r[2]).intValue());
            dayMap.put(label, new long[]{((Number) r[3]).longValue(), ((Number) r[4]).longValue()});
        }
        List<RevenuePoint> daily = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            String label = from.plusDays(i).toString();
            long[] v = dayMap.getOrDefault(label, new long[]{0, 0});
            daily.add(new RevenuePoint(label, v[0], v[1]));
        }

        // 12 tháng gần nhất
        LocalDate firstMonth = today.withDayOfMonth(1).minusMonths(11);
        LocalDateTime fromMonth = firstMonth.atStartOfDay();
        Map<String, long[]> monthMap = new HashMap<>();
        for (Object[] r : orders.monthlyRevenue(fromMonth)) {
            String label = String.format("%04d-%02d", ((Number) r[0]).intValue(), ((Number) r[1]).intValue());
            monthMap.put(label, new long[]{((Number) r[2]).longValue(), ((Number) r[3]).longValue()});
        }
        List<RevenuePoint> monthly = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            LocalDate d = firstMonth.plusMonths(i);
            String label = String.format("%04d-%02d", d.getYear(), d.getMonthValue());
            long[] v = monthMap.getOrDefault(label, new long[]{0, 0});
            monthly.add(new RevenuePoint(label, v[0], v[1]));
        }

        return new RevenueStats(orders.totalRevenue(), orders.countByPaidTrue(), totalOrders, byStatus, daily, monthly);
    }
}
