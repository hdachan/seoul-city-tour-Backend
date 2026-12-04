package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.config.JwtUtil;
import com.example.seoulcitytour.config.InputValidator;
import com.example.seoulcitytour.entity.TabPermission;
import com.example.seoulcitytour.repository.TabPermissionRepository;
import com.example.seoulcitytour.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthenticationManager   authenticationManager;
    private final JwtUtil                 jwtUtil;
    private final UserRepository          userRepository;
    private final TabPermissionRepository tabPermissionRepository;
    private final InputValidator          validator;
    private final com.example.seoulcitytour.service.UserService userService;
    private final com.example.seoulcitytour.service.LoginAttemptLimiter loginLimiter;

    // ── 내 비밀번호 변경 (로그인한 누구나, 현재 비밀번호 확인) ──
    @PostMapping("/change-password")
    public ResponseEntity<?> changePassword(@RequestBody Map<String, String> body,
                                            org.springframework.security.core.Authentication auth) {
        if (auth == null) return ResponseEntity.status(401).body(Map.of("error", "로그인이 필요합니다."));
        try {
            userService.changeMyPassword(auth.getName(), body.get("currentPassword"), body.get("newPassword"));
            return ResponseEntity.ok(Map.of("message", "비밀번호가 변경되었습니다."));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> body) {
        String rawUsername = body.get("username");
        String password    = body.get("password");

        if (rawUsername == null || rawUsername.isBlank() || password == null || password.isBlank())
            return ResponseEntity.badRequest().body(Map.of("error", "아이디와 비밀번호를 입력해주세요."));

        // 대소문자 무관하게 항상 소문자로 정규화
        String username = rawUsername.trim().toLowerCase();

        try { validator.validateSafe("username", username); }
        catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "유효하지 않은 입력값입니다."));
        }

        if (!validator.isValidUsername(username))
            return ResponseEntity.badRequest().body(Map.of("error", "아이디 형식이 올바르지 않습니다."));

        // 아이디별 실패 제한 (IP를 바꿔가며 맞혀 보는 것 막기)
        long wait = loginLimiter.blockedSeconds(username);
        if (wait > 0) {
            accessLog(username, "로그인 막힘", "아이디별 5번 틀림 · " + username);
            return ResponseEntity.status(429).body(Map.of("error",
                    "비밀번호를 여러 번 틀려서 잠시 막혔습니다. " + wait + "초 후 다시 시도해주세요."));
        }

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(username, password)
            );
        } catch (BadCredentialsException e) {
            loginLimiter.fail(username);
            accessLog(username, "로그인 실패", "비밀번호 틀림 · " + username);
            return ResponseEntity.status(401).body(Map.of("error", "아이디 또는 비밀번호가 틀렸습니다."));
        }
        loginLimiter.reset(username);

        var user = userRepository.findByUsername(username).orElseThrow();
        // 로그인 유지 체크 → 30일 토큰
        boolean remember = "true".equals(String.valueOf(body.get("remember")));
        String token = jwtUtil.generateToken(username, user.getRole(), remember);

        // 해당 역할의 허용 탭 목록
        List<String> allowedTabs = tabPermissionRepository.findByRoleKey(user.getRole())
                .stream().map(TabPermission::getTabId).toList();

        return ResponseEntity.ok(Map.of(
                "token",       token,
                "username",    username,          // 항상 소문자로 반환
                "role",        user.getRole(),
                "name",        user.getName() != null ? user.getName() : username,
                "allowedTabs", allowedTabs
        ));
    }

    // 🔐 접근 시도 기록 (로그인 실패 · 막힘)
    private void accessLog(String username, String action, String summary) {
        var audit = com.example.seoulcitytour.service.AuditService.get();
        if (audit == null) return;
        var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        String ip = attrs instanceof org.springframework.web.context.request.ServletRequestAttributes sra
                ? com.example.seoulcitytour.config.ClientIp.of(sra.getRequest()) : null;
        audit.access(username, action, summary, ip, null);
    }
}
