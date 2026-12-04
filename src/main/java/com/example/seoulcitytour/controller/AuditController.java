package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// 📜 변경 기록 · 🔐 접근 시도 – 개발자만
@RestController
@RequestMapping("/api/dev/audit")
@PreAuthorize("hasRole('DEV')")
@RequiredArgsConstructor
public class AuditController {

    private static final int LIMIT = 3000;

    private final JdbcTemplate jdbc;

    @GetMapping
    public ResponseEntity<?> list(@RequestParam String kind,
                                  @RequestParam int year, @RequestParam int month,
                                  @RequestParam(required = false) String who,
                                  @RequestParam(required = false) String type) {
        if (!AuditService.CHANGE.equals(kind) && !AuditService.ACCESS.equals(kind))
            return ResponseEntity.badRequest().body(Map.of("error", "kind 는 CHANGE / ACCESS"));
        LocalDateTime from = LocalDate.of(year, month, 1).atStartOfDay();

        StringBuilder sql = new StringBuilder(
                "select id, created_at, actor, target, action, entity_type, summary, detail, ip from audit_log"
                        + " where kind = ? and created_at >= ? and created_at < ?");
        List<Object> args = new ArrayList<>(List.of(kind, Timestamp.valueOf(from), Timestamp.valueOf(from.plusMonths(1))));
        if (who != null && !who.isBlank()) {
            sql.append(" and (target = ? or actor = ?)");
            args.add(who.trim());
            args.add(who.trim());
        }
        if (type != null && !type.isBlank()) {
            sql.append(" and entity_type = ?");
            args.add(type.trim());
        }
        sql.append(" order by id desc limit ").append(LIMIT);

        List<Map<String, Object>> rows = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            Timestamp t = rs.getTimestamp("created_at");
            m.put("createdAt", t == null ? "" : t.toLocalDateTime().toString().replace('T', ' ').substring(0, 16));
            m.put("actor", nz(rs.getString("actor")));
            m.put("target", nz(rs.getString("target")));
            m.put("action", nz(rs.getString("action")));
            m.put("type", nz(rs.getString("entity_type")));
            m.put("summary", nz(rs.getString("summary")));
            m.put("detail", nz(rs.getString("detail")));
            m.put("ip", nz(rs.getString("ip")));
            return m;
        }, args.toArray());
        return ResponseEntity.ok(Map.of("rows", rows, "limited", rows.size() >= LIMIT));
    }

    private static String nz(String v) { return v == null ? "" : v; }
}
