package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 일비 옵션 (일비 금액이 왜 나왔는지 고르는 목록 · 정산관리 > 일비 관리에서 추가 / 삭제) */
@Entity
@Table(name = "guide_daily_fee_option",
        uniqueConstraints = @UniqueConstraint(columnNames = "name"))
@Getter
@NoArgsConstructor
public class GuideDailyFeeOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String name;

    public GuideDailyFeeOption(String name) {
        this.name = name;
    }
}
