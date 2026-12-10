package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.entity.User;
import com.example.seoulcitytour.entity.UserRequest;
import com.example.seoulcitytour.repository.UserRepository;
import com.example.seoulcitytour.repository.UserRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 요청사항
 *  - 관리자(요청사항 탭 권한): 영업·가이드에게 보내기 / 목록 / 삭제
 *  - 받는 사람: 내 요청 보기 → 확인 → 수정 완료
 */
@RestController
@RequestMapping("/api/requests")
@RequiredArgsConstructor
public class UserRequestController {

    private static final Set<String> SENDER_ROLES = Set.of("ROLE_ADMIN", "ROLE_DEV");

    private final UserRequestRepository requestRepository;
    private final UserRepository        userRepository;

    // ── 관리자: 받을 수 있는 사람 (관리자·개발자 제외한 사용 중 계정) ──
    @GetMapping("/admin/targets")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'requests')")
    public ResponseEntity<?> getTargets() {
        return ResponseEntity.ok(userRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(u -> !SENDER_ROLES.contains(u.getRole()))
                .filter(u -> !u.isResigned())
                .map(u -> Map.of(
                        "username", u.getUsername(),
                        "name",     u.getName() != null ? u.getName() : u.getUsername(),
                        "role",     u.getRole()))
                .toList());
    }

    // ── 관리자: 보낸 공지 · 요청 목록 (최신순, 받는 사람 1명당 1줄 – 화면에서 batchId 로 묶음) ──
    @GetMapping("/admin")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'requests')")
    public ResponseEntity<?> getAll() {
        Map<String, User> users = userRepository.findAll().stream()
                .collect(Collectors.toMap(User::getUsername, u -> u, (a, b) -> a));
        return ResponseEntity.ok(requestRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(r -> toMap(r, users::get))
                .toList());
    }

    // ── 관리자: 보내기 (여러 명에게 한 번에) ──
    @PostMapping("/admin")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'requests')")
    public ResponseEntity<?> send(@RequestBody Map<String, Object> body, Authentication auth) {
        String type    = "NOTICE".equals(body.get("type")) ? "NOTICE" : "REQUEST";
        String title   = body.get("title") == null ? "" : String.valueOf(body.get("title")).trim();
        String content = body.get("content") == null ? "" : String.valueOf(body.get("content")).trim();
        if ("NOTICE".equals(type) && title.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "제목을 입력해주세요."));
        if (title.length() > 100) return ResponseEntity.badRequest().body(Map.of("error", "제목은 100자까지 입력할 수 있습니다."));
        if (content.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "내용을 입력해주세요."));
        if (content.length() > 1000) return ResponseEntity.badRequest().body(Map.of("error", "내용은 1000자까지 입력할 수 있습니다."));

        List<String> to = body.get("toUsernames") instanceof List<?> l
                ? l.stream().map(String::valueOf).distinct().toList()
                : List.of();
        if (to.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error", "받는 사람을 선택해주세요."));

        try {
            for (String username : to) {
                User user = userRepository.findByUsername(username).orElse(null);
                if (user == null || !Boolean.TRUE.equals(user.getActive()) || SENDER_ROLES.contains(user.getRole()))
                    return ResponseEntity.badRequest().body(Map.of("error", "보낼 수 없는 사람입니다: " + username));
            }
            LocalDateTime now = LocalDateTime.now();
            String batchId = UUID.randomUUID().toString();
            for (String username : to) {
                UserRequest r = new UserRequest();
                setField(r, "type",         type);
                setField(r, "title",        title.isEmpty() ? null : title);
                setField(r, "batchId",      batchId);
                setField(r, "fromUsername", auth.getName());
                setField(r, "toUsername",   username);
                setField(r, "content",      content);
                setField(r, "status",       "SENT");
                setField(r, "createdAt",    now);
                requestRepository.save(r);
            }
            return ResponseEntity.ok(Map.of("message", to.size() + "명에게 보냈습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 관리자: 공지 한 건 삭제 (같이 보낸 모든 사람 공지함에서 사라짐) ──
    @DeleteMapping("/admin/batch/{batchId}")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'requests')")
    public ResponseEntity<?> deleteBatch(@PathVariable String batchId) {
        var rows = requestRepository.findByBatchId(batchId);
        requestRepository.deleteAll(rows);
        return ResponseEntity.ok(Map.of("message", rows.size() + "명에게서 삭제되었습니다."));
    }

    // ── 관리자: 삭제 (잘못 보낸 요청 취소) ──
    @DeleteMapping("/admin/{id}")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'requests')")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        requestRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }

    // ── 받는 사람: 내 공지 (전부, 지울 수 없음) + 아직 완료 안 된 요청 – 최신순 ──
    @GetMapping("/mine")
    public ResponseEntity<?> getMine(Authentication auth) {
        Map<String, Optional<User>> cache = new HashMap<>();
        Function<String, User> userOf = u -> cache.computeIfAbsent(u, userRepository::findByUsername).orElse(null);
        return ResponseEntity.ok(requestRepository
                .findByToUsernameOrderByCreatedAtDesc(auth.getName()).stream()
                .filter(r -> r.isNotice() || !"DONE".equals(r.getStatus()))
                .map(r -> toMap(r, userOf))
                .toList());
    }

    // ── 받는 사람: 확인 ──
    @PostMapping("/{id}/read")
    public ResponseEntity<?> markRead(@PathVariable Long id, Authentication auth) {
        return changeStatus(id, auth, "READ");
    }

    // ── 받는 사람: 수정 완료 ──
    @PostMapping("/{id}/done")
    public ResponseEntity<?> markDone(@PathVariable Long id, Authentication auth) {
        return changeStatus(id, auth, "DONE");
    }

    private ResponseEntity<?> changeStatus(Long id, Authentication auth, String status) {
        UserRequest r = requestRepository.findById(id).orElse(null);
        if (r == null || !r.getToUsername().equals(auth.getName()))
            return ResponseEntity.badRequest().body(Map.of("error", "요청을 찾을 수 없습니다."));
        if (r.isNotice() && "DONE".equals(status))
            return ResponseEntity.badRequest().body(Map.of("error", "공지는 읽음만 표시됩니다."));
        try {
            LocalDateTime now = LocalDateTime.now();
            // 완료를 바로 눌러도 확인 시간은 남김
            if (r.getReadAt() == null) setField(r, "readAt", now);
            if ("DONE".equals(status)) setField(r, "doneAt", now);
            if (!"DONE".equals(r.getStatus())) setField(r, "status", status);
            requestRepository.save(r);
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    private Map<String, Object> toMap(UserRequest r, Function<String, User> userOf) {
        User from = userOf.apply(r.getFromUsername());
        User to   = userOf.apply(r.getToUsername());
        var m = new LinkedHashMap<String, Object>();
        m.put("id",           r.getId());
        m.put("type",         r.isNotice() ? "NOTICE" : "REQUEST");
        m.put("title",        r.getTitle() != null ? r.getTitle() : "");
        m.put("batchId",      r.getBatchId() != null ? r.getBatchId() : "");
        m.put("fromUsername", r.getFromUsername());
        m.put("fromName",     from != null && from.getName() != null ? from.getName() : r.getFromUsername());
        m.put("toUsername",   r.getToUsername());
        m.put("toName",       to != null && to.getName() != null ? to.getName() : r.getToUsername());
        m.put("toRole",       to != null && to.getRole() != null ? to.getRole() : "");
        m.put("content",      r.getContent());
        m.put("status",       r.getStatus());
        m.put("createdAt",    r.getCreatedAt().toString());
        m.put("readAt",       r.getReadAt() != null ? r.getReadAt().toString() : "");
        m.put("doneAt",       r.getDoneAt() != null ? r.getDoneAt().toString() : "");
        return m;
    }

    private void setField(Object obj, String fn, Object val) throws Exception { Field f = obj.getClass().getDeclaredField(fn); f.setAccessible(true); f.set(obj, val); }
}
