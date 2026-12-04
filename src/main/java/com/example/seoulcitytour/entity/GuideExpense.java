package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Entity
@EntityListeners(com.example.seoulcitytour.service.AuditListener.class) // 📜 바뀔 때마다 기록
@Table(name = "guide_expense")
@Getter
@NoArgsConstructor
public class GuideExpense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String guideUsername;

    @Column
    private String tourName;        // 투어 이름

    @Column(nullable = false)
    private String expenseType;     // 북한관수수료 / 가이드입장료

    @Column(nullable = false)
    private Long amount;            // 1인 금액

    @Column
    private Integer headcount;      // 인원

    @Column
    private Long totalAmount;       // 합계 (금액 × 인원)

    @Column(nullable = false)
    private String paymentType;     // 현금 / 카드

    @Column
    private String memo;            // 비고

    @Column(nullable = false)
    private LocalDate date;

    @Column(nullable = false)
    private Integer year;

    @Column(nullable = false)
    private Integer month;

    @Column(nullable = false)
    private Boolean locked = false;
}