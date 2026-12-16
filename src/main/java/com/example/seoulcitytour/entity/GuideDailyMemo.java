package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 📝 가이드 정산 – 하루 전체 비고 (한 가이드가 하루에 하나, 수입 · 지출 한 건마다 있는 비고와 다름)
@Entity
@EntityListeners(com.example.seoulcitytour.service.AuditListener.class) // 📜 바뀔 때마다 기록
@Table(name = "guide_daily_memo",
        uniqueConstraints = @UniqueConstraint(columnNames = {"guide_username", "date"}))
@Getter
@NoArgsConstructor
public class GuideDailyMemo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String guideUsername;

    @Column(nullable = false)
    private LocalDate date;

    @Column(nullable = false, length = 500)
    private String memo;

    private LocalDateTime updatedAt;

    public GuideDailyMemo(String guideUsername, LocalDate date) {
        this.guideUsername = guideUsername;
        this.date = date;
    }

    public void write(String memo, LocalDateTime now) {
        this.memo = memo;
        this.updatedAt = now;
    }
}
