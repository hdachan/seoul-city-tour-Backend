package com.example.seoulcitytour.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

// 🔌 연결 확인 (로그인 없이 – /api/public/** 은 SecurityConfig 에서 허용)
//   화면이 서버와 끊겼을 때 3초마다 불러서 다시 켜졌는지 봄
//   startedAt: 서버가 켜진 시각 – 끊기기 전과 다르면 "서버가 다시 켜짐(업데이트)" 으로 봄
//   DB 를 안 건드려서 아주 가벼움, 개인 정보 없음
@RestController
@RequestMapping("/api/public")
public class HealthController {

    private static final String STARTED_AT = Instant.now().toString();

    @GetMapping("/health")
    public ResponseEntity<?> health() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("ok", true, "startedAt", STARTED_AT));
    }
}
