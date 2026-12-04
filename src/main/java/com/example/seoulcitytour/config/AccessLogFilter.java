package com.example.seoulcitytour.config;

import com.example.seoulcitytour.service.AuditService;
import io.jsonwebtoken.ExpiredJwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

// 🔐 접근 시도 기록 – 로그인 토큰을 들고 왔는데 거절된 요청 (401 · 403)
//   - 권한 없음: 진짜 로그인한 사람이 남의 것 · 막힌 메뉴를 건드림
//   - 로그인 만료 / 잘못된 토큰: 기간 지난 토큰, 위조 토큰
//   토큰 없이 아무 주소나 찔러보는 로봇은 너무 많아서 안 남김. 로그인 실패는 AuthController 에서 남김
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class AccessLogFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        chain.doFilter(request, response);
        try {
            int status = response.getStatus();
            String uri = request.getRequestURI();
            if (status != 401 && status != 403) return;
            if (!uri.startsWith("/api/") || uri.startsWith("/api/auth/")) return;
            String header = request.getHeader("Authorization");
            if (header == null || !header.startsWith("Bearer ")) return;

            String who = null, why;
            try {
                who = jwtUtil.extractUsername(header.substring(7));
                why = "권한 없음";
            } catch (ExpiredJwtException e) {
                who = e.getClaims() != null ? e.getClaims().getSubject() : null;
                why = "로그인 만료";
            } catch (Exception e) {
                why = "잘못된 토큰";
            }
            AuditService audit = AuditService.get();
            if (audit == null) return;
            String what = request.getMethod() + " " + uri;
            // 만료는 열어둔 화면이 계속 불러서 생기는 경우가 많아 주소 상관없이 10분에 한 번만
            audit.access(who, why, what, ClientIp.of(request), "로그인 만료".equals(why) ? why : why + what);
        } catch (Exception ignored) {
            // 기록 실패는 응답에 영향 없음
        }
    }
}
