package com.example.seoulcitytour.service;

import com.example.seoulcitytour.config.ClientIp;
import com.example.seoulcitytour.entity.GuideDailyFee;
import com.example.seoulcitytour.entity.GuideExpense;
import com.example.seoulcitytour.entity.GuideIncome;
import com.example.seoulcitytour.entity.GuideMonthLock;
import com.example.seoulcitytour.entity.User;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 📜 기록 남기기 (개발자만 봄)
 *  - CHANGE (6개월): 수입 · 지출 · 일비 · 옵션 · 달 잠금 · 계정이 바뀐 것 – 누가 · 누구 것을 · 전 값 → 바뀐 값
 *  - ACCESS (30일): 로그인 실패 · 막힘, 권한 없는 요청, 잘못된 · 만료된 토큰
 *  - 기록이 실패해도 원래 저장은 그대로 되게 (예외는 삼킴)
 *  - 비밀번호 · 카드번호는 값 없이 "바뀜"만
 */
@Slf4j
@Service
public class AuditService {

    public static final String CHANGE = "CHANGE";
    public static final String ACCESS = "ACCESS";

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final long DEDUPE_MS = 10 * 60_000L;

    private static AuditService instance;

    public static AuditService get() { return instance; }

    private final JdbcTemplate jdbc;
    private final Map<String, Long> recentAccess = new ConcurrentHashMap<>();

    public AuditService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @PostConstruct
    void init() { instance = this; }

    // ── 화면에 보일 이름 (순서대로 비교) ──
    private static final Map<String, String> LABELS = new LinkedHashMap<>();
    static {
        LABELS.put("date", "날짜");
        LABELS.put("tourName", "투어");
        LABELS.put("representativeName", "대표자");
        LABELS.put("expenseType", "항목");
        LABELS.put("paymentType", "결제");
        LABELS.put("amount", "금액");
        LABELS.put("adult", "어른");
        LABELS.put("child", "아이");
        LABELS.put("childAmount", "아이 금액");
        LABELS.put("infant", "유아");
        LABELS.put("headcount", "인원");
        LABELS.put("cashAmount", "현금");
        LABELS.put("cardAmount", "카드");
        LABELS.put("optionCash", "옵션 현금");
        LABELS.put("optionCard", "옵션 카드");
        LABELS.put("totalAmount", "합계");
        LABELS.put("note", "항목");
        LABELS.put("memo", "비고");
        LABELS.put("guideUsername", "가이드");
        LABELS.put("locked", "잠금");
        LABELS.put("username", "아이디");
        LABELS.put("name", "이름");
        LABELS.put("role", "역할");
        LABELS.put("active", "사용");
        LABELS.put("password", "비밀번호");
        LABELS.put("cardNumber", "카드번호");
    }
    private static final Set<String> MONEY = Set.of(
            "amount", "childAmount", "totalAmount", "cashAmount", "cardAmount", "optionCash", "optionCard");
    private static final Set<String> SECRET = Set.of("password", "cardNumber");
    private static final Set<String> BOOL = Set.of("locked", "active");

    // ── 엔티티 → 종류 · 표 ──
    private static String typeOf(Object e) {
        if (e instanceof GuideIncome) return "수입";
        if (e instanceof GuideExpense) return "지출";
        if (e instanceof GuideDailyFee) return "일비";
        if (e instanceof GuideMonthLock) return "잠금";
        if (e instanceof User) return "계정";
        return null;
    }
    private static String tableOf(Object e) {
        if (e instanceof GuideIncome) return "guide_income";
        if (e instanceof GuideExpense) return "guide_expense";
        if (e instanceof GuideDailyFee) return "guide_daily_fee";
        if (e instanceof GuideMonthLock) return "guide_month_lock";
        if (e instanceof User) return "users";
        return null;
    }

    // ── JPA 콜백에서 부름 (AuditListener) ──
    public void entityCreated(Object e) {
        try {
            String type = typeOf(e);
            if (type == null) return;
            Map<String, Object> f = fields(e);
            String action = switch (type) {
                case "잠금" -> isTrue(f.get("locked")) ? "잠금" : "잠금 풀기";
                case "계정" -> "계정 만들기";
                default -> "추가";
            };
            change(targetOf(type, f), action, type, idOf(f), summary(type, f), null);
        } catch (Exception ex) { log.warn("기록 실패 (추가): {}", ex.getMessage()); }
    }

    public void entityUpdating(Object e) {
        try {
            String type = typeOf(e);
            Map<String, Object> now = fields(e);
            Long id = idOf(now);
            if (type == null || id == null) return;
            Map<String, Object> before = oldRow(tableOf(e), id);
            if (before == null) return;
            List<String> lines = new ArrayList<>();
            for (String key : LABELS.keySet()) {
                if (!now.containsKey(key) || !before.containsKey(key)) continue;
                Object a = before.get(key), b = now.get(key);
                if (norm(a).equals(norm(b))) continue;
                lines.add(SECRET.contains(key)
                        ? LABELS.get(key) + ": 바뀜"
                        : LABELS.get(key) + ": " + show(key, a) + " → " + show(key, b));
            }
            if (lines.isEmpty()) return;
            String action = "수정";
            if ("잠금".equals(type)) action = isTrue(now.get("locked")) ? "잠금" : "잠금 풀기";
            if ("계정".equals(type) && isTrue(before.get("active")) && !isTrue(now.get("active"))) action = "계정 삭제";
            change(targetOf(type, now), action, type, id, summary(type, now), String.join("\n", lines));
        } catch (Exception ex) { log.warn("기록 실패 (수정): {}", ex.getMessage()); }
    }

    public void entityRemoved(Object e) {
        try {
            String type = typeOf(e);
            if (type == null) return;
            Map<String, Object> f = fields(e);
            List<String> lines = new ArrayList<>();
            for (String key : LABELS.keySet()) {
                if (!f.containsKey(key) || SECRET.contains(key) || norm(f.get(key)).isEmpty()) continue;
                lines.add(LABELS.get(key) + ": " + show(key, f.get(key)));
            }
            change(targetOf(type, f), "삭제", type, idOf(f), summary(type, f), String.join("\n", lines));
        } catch (Exception ex) { log.warn("기록 실패 (삭제): {}", ex.getMessage()); }
    }

    // ── 수입 옵션 (옵션은 지우고 다시 넣는 방식이라 전 / 후 글자로 비교) ──
    public void optionsChanged(GuideIncome income, String before, String after) {
        try {
            if (before.equals(after)) return;
            Map<String, Object> f = fields(income);
            change(income.getGuideUsername(), "옵션 변경", "수입", income.getId(), summary("수입", f),
                    "옵션: " + before + " → " + after);
        } catch (Exception ex) { log.warn("기록 실패 (옵션): {}", ex.getMessage()); }
    }

    // ── 직접 부르는 기록 ──
    public void change(String target, String action, String type, Long entityId, String summary, String detail) {
        // 저장 한 번에 같은 항목이 여러 번 잡히면 (flush 여러 번) 새 줄 대신 마지막 값으로 덮어씀
        String key = type + "|" + entityId + "|" + action;
        Map<String, Long> rows = entityId == null ? null : rowsInThisRequest();
        Long prev = rows == null ? null : rows.get(key);
        if (prev != null) {
            try {
                jdbc.update("update audit_log set summary = ?, detail = ? where id = ?", cut(summary, 500), cut(detail, 60000), prev);
            } catch (Exception ex) { log.warn("기록 덮어쓰기 실패: {}", ex.getMessage()); }
            return;
        }
        Long id = write(CHANGE, currentActor(), target, action, type, entityId, summary, detail, currentIp());
        if (rows != null && id != null) rows.put(key, id);
    }

    /** 접근 시도. dedupeKey 가 있으면 같은 IP · 같은 키는 10분에 한 번만 (만료된 화면이 계속 부르는 것 등) */
    public void access(String actor, String action, String summary, String ip, String dedupeKey) {
        if (dedupeKey != null) {
            long now = System.currentTimeMillis();
            String key = ip + "|" + actor + "|" + dedupeKey;
            Long last = recentAccess.get(key);
            if (last != null && now - last < DEDUPE_MS) return;
            recentAccess.put(key, now);
            if (recentAccess.size() > 5000) recentAccess.values().removeIf(t -> now - t > DEDUPE_MS);
        }
        write(ACCESS, actor, null, action, null, null, summary, null, ip);
    }

    // 이번 요청에서 남긴 기록 줄 번호 (종류|번호|작업 → audit_log.id)
    @SuppressWarnings("unchecked")
    private static Map<String, Long> rowsInThisRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null) return null;
        var rows = (Map<String, Long>) attrs.getAttribute("auditRows", 0);
        if (rows == null) {
            rows = new java.util.HashMap<>();
            attrs.setAttribute("auditRows", rows, 0);
        }
        return rows;
    }

    private Long write(String kind, String actor, String target, String action, String type,
                       Long entityId, String summary, String detail, String ip) {
        try {
            Object[] args = { Timestamp.valueOf(LocalDateTime.now(SEOUL)), kind, cut(actor, 50), cut(target, 50), cut(action, 30),
                    type, entityId, cut(summary, 500), cut(detail, 60000), cut(ip, 64) };
            var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(con -> {
                var ps = con.prepareStatement(
                        "insert into audit_log (created_at, kind, actor, target, action, entity_type, entity_id, summary, detail, ip)"
                                + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", java.sql.Statement.RETURN_GENERATED_KEYS);
                for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
                return ps;
            }, keys);
            Number id = keys.getKey();
            return id == null ? null : id.longValue();
        } catch (Exception ex) {
            log.warn("기록 저장 실패: {}", ex.getMessage());
            return null;
        }
    }

    // ── 보관 기간 지난 것 지우기 (매일 새벽 3시 30분) ──
    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Seoul")
    public void purge() {
        try {
            LocalDateTime now = LocalDateTime.now(SEOUL);
            int a = jdbc.update("delete from audit_log where kind = ? and created_at < ?", CHANGE, Timestamp.valueOf(now.minusMonths(6)));
            int b = jdbc.update("delete from audit_log where kind = ? and created_at < ?", ACCESS, Timestamp.valueOf(now.minusDays(30)));
            log.info("기록 정리: 변경 {}건 · 접근 {}건 지움", a, b);
        } catch (Exception ex) { log.warn("기록 정리 실패: {}", ex.getMessage()); }
    }

    // ── 도우미 ──
    private static String summary(String type, Map<String, Object> f) {
        return switch (type) {
            case "수입" -> join(date(f), s(f, "tourName"), s(f, "representativeName"), s(f, "paymentType"),
                    "합계 " + money(f.get("totalAmount")));
            case "지출" -> join(date(f), s(f, "tourName"), s(f, "expenseType"),
                    money(f.get("amount")) + " × " + s(f, "headcount") + " = " + money(f.get("totalAmount")), s(f, "paymentType"));
            case "일비" -> join(date(f), money(f.get("amount")));
            case "잠금" -> s(f, "year") + "년 " + s(f, "month") + "월 " + (isTrue(f.get("locked")) ? "잠금" : "잠금 풀기");
            case "계정" -> s(f, "username") + (s(f, "name").isEmpty() ? "" : " (" + s(f, "name") + ")") + " · " + s(f, "role");
            default -> "";
        };
    }

    private static String targetOf(String type, Map<String, Object> f) {
        return "계정".equals(type) ? s(f, "username") : s(f, "guideUsername");
    }

    private static String date(Map<String, Object> f) {
        String d = s(f, "date");
        return d.length() >= 10 ? Integer.parseInt(d.substring(5, 7)) + "/" + Integer.parseInt(d.substring(8, 10)) : d;
    }

    private static String join(String... parts) {
        List<String> out = new ArrayList<>();
        for (String p : parts) if (p != null && !p.isBlank()) out.add(p);
        return String.join(" · ", out);
    }

    private static String s(Map<String, Object> f, String key) {
        Object v = f.get(key);
        return v == null ? "" : v.toString();
    }

    private static String money(Object v) {
        if (v == null || v.toString().isBlank()) return "0원";
        try { return String.format("%,d원", new BigDecimal(v.toString()).longValue()); }
        catch (Exception e) { return v + "원"; }
    }

    private static String show(String key, Object v) {
        if (norm(v).isEmpty()) return "(없음)";
        if (MONEY.contains(key)) return money(v);
        if (BOOL.contains(key)) return isTrue(v) ? "예" : "아니오";
        return norm(v);
    }

    private static boolean isTrue(Object v) {
        return v != null && ("1".equals(norm(v)) || "true".equalsIgnoreCase(v.toString()));
    }

    // DB 값과 엔티티 값을 같은 글자로 (날짜 · 숫자 · 참/거짓)
    private static String norm(Object v) {
        if (v == null) return "";
        if (v instanceof Boolean b) return b ? "1" : "0";
        if (v instanceof Number n) {
            try { return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString(); }
            catch (Exception e) { return n.toString(); }
        }
        return v.toString().trim();
    }

    private static Long idOf(Map<String, Object> f) {
        Object id = f.get("id");
        return id instanceof Number n ? n.longValue() : null;
    }

    private static Map<String, Object> fields(Object e) throws IllegalAccessException {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Field field : e.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) continue;
            field.setAccessible(true);
            m.put(field.getName(), field.get(e));
        }
        return m;
    }

    // 바뀌기 전 값 (아직 DB 에 반영 전이라 예전 값이 나옴) – 열 이름 snake_case → camelCase
    private Map<String, Object> oldRow(String table, Long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("select * from " + table + " where id = ?", id);
        if (rows.isEmpty()) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        rows.get(0).forEach((k, v) -> m.put(camel(k), v));
        return m;
    }

    private static String camel(String snake) {
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : snake.toLowerCase().toCharArray()) {
            if (c == '_') { up = true; continue; }
            sb.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        return sb.toString();
    }

    private static String cut(String v, int max) {
        return v == null || v.length() <= max ? v : v.substring(0, max);
    }

    private static String currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null || auth instanceof AnonymousAuthenticationToken ? "(시스템)" : auth.getName();
    }

    private static String currentIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)
            return ClientIp.of(attrs.getRequest());
        return null;
    }
}
