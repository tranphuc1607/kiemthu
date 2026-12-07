package com.fitshoes.repository;

import com.fitshoes.entity.CustomerOrder;
import com.fitshoes.entity.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {

    Page<CustomerOrder> findByUserId(Long userId, Pageable pageable);

    Page<CustomerOrder> findByStatus(OrderStatus status, Pageable pageable);

    boolean existsByUserId(Long userId);

    Optional<CustomerOrder> findByTransactionId(String transactionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<CustomerOrder> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.transactionId = :tx")
    Optional<CustomerOrder> findByTransactionIdForUpdate(@Param("tx") String transactionId);

    @Query("select o.id from CustomerOrder o where o.status = :status and o.paymentMethod = :method and o.createdAt < :before")
    List<Long> findIdsByStatusAndMethodBefore(@Param("status") OrderStatus status,
                                              @Param("method") String method,
                                              @Param("before") LocalDateTime before);

    // ---- thống kê ----
    @Query("select coalesce(sum(o.amount), 0) from CustomerOrder o where o.paid = true")
    long totalRevenue();

    long countByPaidTrue();

    @Query("select o.status, count(o) from CustomerOrder o group by o.status")
    List<Object[]> countGroupedByStatus();

    @Query("select year(o.createdAt), month(o.createdAt), day(o.createdAt), sum(o.amount), count(o) " +
            "from CustomerOrder o where o.paid = true and o.createdAt >= :from " +
            "group by year(o.createdAt), month(o.createdAt), day(o.createdAt) " +
            "order by year(o.createdAt), month(o.createdAt), day(o.createdAt)")
    List<Object[]> dailyRevenue(@Param("from") LocalDateTime from);

    @Query("select year(o.createdAt), month(o.createdAt), sum(o.amount), count(o) " +
            "from CustomerOrder o where o.paid = true and o.createdAt >= :from " +
            "group by year(o.createdAt), month(o.createdAt) " +
            "order by year(o.createdAt), month(o.createdAt)")
    List<Object[]> monthlyRevenue(@Param("from") LocalDateTime from);
}
