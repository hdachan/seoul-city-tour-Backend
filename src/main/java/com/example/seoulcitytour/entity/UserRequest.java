package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 공지 · 요청 (관리자 → 영업·가이드)  – 받는 사람 1명당 1줄
 *  - 받는 사람이 접속하면 팝업으로 뜸
 *  - type: NOTICE(공지 – 읽으면 끝, 공지함에 계속 남음) / REQUEST(요청, 예전 기록은 null = 요청)
 *  - status: SENT(안 읽음) → READ(확인) → DONE(수정 완료, 요청만)
 *  - batchId: 한 번에 같이 보낸 줄들 묶음 (관리자 목록에서 공지 1건 = 1줄)
 */
@Entity
@Table(name = "user_request")
@Getter
@NoArgsConstructor
public class UserRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String fromUsername;

    @Column(nullable = false)
    private String toUsername;

    @Column(nullable = false, length = 1000)
    private String content;

    @Column(nullable = false)
    private String status = "SENT";

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column
    private LocalDateTime readAt;

    @Column
    private LocalDateTime doneAt;

    @Column(length = 20)
    private String type;

    @Column(length = 100)
    private String title;

    @Column(name = "batch_id", length = 40)
    private String batchId;

    public boolean isNotice() { return "NOTICE".equals(type); }
}
