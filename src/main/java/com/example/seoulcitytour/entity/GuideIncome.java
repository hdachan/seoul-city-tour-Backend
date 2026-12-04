package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Entity
@EntityListeners(com.example.seoulcitytour.service.AuditListener.class) // 📜 바뀔 때마다 기록
@Table(name = "guide_income")
@Getter
@NoArgsConstructor
public class GuideIncome {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String guideUsername;

    @Column(nullable = false)
    private String tourName;

    @Column
    private String representativeName;

    @Column
    private Long amount;            // 1인 금액 (현금)

    @Column
    private Integer headcount;      // 총 인원 (기존 호환)

    @Column
    private Integer adult;          // 어른 인원

    @Column
    private Integer child;          // 아이 인원

    @Column
    private Long childAmount;       // 아이 1인 금액

    @Column
    private Integer infant;         // 유아 인원

    @Column
    private Long totalAmount;       // 합계

    @Column
    private Long cashAmount;        // 그외-교차 현금 금액

    @Column
    private Long cardAmount;        // 그외-교차 카드 금액

    @Column
    private Long optionCash;        // 옵션 중 현금 몫 (교차는 현금 부분). 총액에도 포함됨

    @Column
    private Long optionCard;        // 옵션 중 카드 몫 (교차는 카드 부분). 총액에도 포함됨

    @Column(nullable = false)
    private String paymentType;     // 현금 / 카드 / 그외 / 완불 / 그외-교차

    @Column
    private String note;            // 항목 선택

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