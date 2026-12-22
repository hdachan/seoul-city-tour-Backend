package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "guide_expense_category",
        uniqueConstraints = @UniqueConstraint(columnNames = {"name", "tour_name_id"}))
@Getter
@NoArgsConstructor
public class GuideExpenseCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(name = "tour_name_id")
    private Long tourNameId;

    @Column(nullable = false)
    private Boolean active = true;

    // 찾는 말 (쉼표로 구분). 가이드가 "기타"로 적은 비고에 이 말이 들어 있으면 이 항목을 추천
    @Column(length = 500)
    private String keywords;
}