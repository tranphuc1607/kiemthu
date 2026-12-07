package com.fitshoes.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Nhật ký hoạt động: AUTH, ADMIN, PAYMENT, ORDER */
@Entity
@Table(name = "log_entries", indexes = {
        @Index(name = "idx_log_type", columnList = "type"),
        @Index(name = "idx_log_time", columnList = "timestamp")
})
@Getter
@Setter
@NoArgsConstructor
public class LogEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String type;

    @Column(nullable = false, length = 100)
    private String action;

    @Column(length = 150)
    private String userEmail;

    @Column(length = 2000)
    private String metadata;

    @Column(nullable = false, updatable = false)
    private LocalDateTime timestamp;

    @PrePersist
    void onCreate() {
        timestamp = LocalDateTime.now();
    }
}
