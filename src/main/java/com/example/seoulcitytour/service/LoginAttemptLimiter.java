package com.example.seoulcitytour.service;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// 🔐 아이디별 로그인 실패 제한 – IP를 바꿔가며 한 계정 비밀번호를 계속 맞혀 보는 것 막기
//   5분 안에 5번 틀리면 그 아이디는 5분 동안 로그인 못 함 (맞게 로그인하면 바로 초기화)
@Component
public class LoginAttemptLimiter {

    private static final int  MAX_FAILS = 5;
    private static final long WINDOW    = 5 * 60_000L;
    private static final long BLOCK     = 5 * 60_000L;

    private record State(int fails, long firstFailAt, long blockedUntil) {}

    private final Map<String, State> states = new ConcurrentHashMap<>();

    // 막혀 있으면 남은 초, 아니면 0
    public long blockedSeconds(String username) {
        State s = states.get(username);
        long now = System.currentTimeMillis();
        return s != null && s.blockedUntil() > now ? (s.blockedUntil() - now + 999) / 1000 : 0;
    }

    public void fail(String username) {
        long now = System.currentTimeMillis();
        states.compute(username, (k, s) -> {
            if (s == null || now - s.firstFailAt() > WINDOW || (s.blockedUntil() > 0 && s.blockedUntil() <= now))
                s = new State(0, now, 0);
            int fails = s.fails() + 1;
            return new State(fails, s.firstFailAt(), fails >= MAX_FAILS ? now + BLOCK : 0);
        });
    }

    public void reset(String username) {
        states.remove(username);
    }
}
