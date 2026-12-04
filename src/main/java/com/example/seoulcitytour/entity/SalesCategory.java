package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@EntityListeners(com.example.seoulcitytour.service.AuditListener.class) // 📜 바뀔 때마다 기록
@Table(name = "sales_category")
@Getter
@NoArgsConstructor
public class SalesCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String name;
}