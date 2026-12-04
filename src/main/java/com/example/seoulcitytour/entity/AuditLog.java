package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// 📜 기록 (개발자만 봄)
//  - CHANGE: 정산 데이터 · 계정이 바뀐 것 (누가 · 언제 · 무엇을 · 전 값 → 바뀐 값) – 6개월 보관
//  - ACCESS: 로그인 실패 · 막힘 · 권한 없는 요청 · 잘못된 토큰 – 30일 보관
//  저장은 AuditService (JdbcTemplate), 이 클래스는 표 만들기용
@Entity
@Table(name = "audit_log", indexes = @Index(name = "idx_audit_kind_time", columnList = "kind, created_at"))
@Getter
@NoArgsConstructor
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(length = 10, nullable = false)
    private String kind;

    @Column(length = 50)
    private String actor;       // 한 사람 (접근 시도는 시도한 아이디)

    @Column(length = 50)
    private String target;      // 데이터 주인 (가이드 아이디)

    @Column(length = 30)
    private String action;      // 추가 / 수정 / 삭제 / 잠금 / 로그인 실패 ...

    @Column(name = "entity_type", length = 20)
    private String entityType;  // 수입 / 지출 / 일비 / 잠금 / 계정

    @Column(name = "entity_id")
    private Long entityId;

    @Column(length = 500)
    private String summary;

    @Column(columnDefinition = "TEXT")
    private String detail;      // 수정: "금액: 70,000원 → 7,000원" 줄마다, 삭제: 지워진 내용

    @Column(length = 64)
    private String ip;
}
