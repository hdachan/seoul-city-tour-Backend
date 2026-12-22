package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.entity.SalesHoliday;
import com.example.seoulcitytour.repository.SalesHolidayRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

// 🏖 영업 휴무 (영업 사원 본인): 쉬는 날 + 사유
// 휴무인 날은 영업 정산에 업무 · 주유를 못 넣음 (SalesFormController), 잠금과는 상관없음
@RestController
@RequestMapping("/api/sales-holiday")
@RequiredArgsConstructor
public class SalesHolidayController {

    // 휴무 탭 또는 영업 정산 탭 (영업 정산 화면에서 "휴무" 표시용으로 읽음)
    // 📊 영업 정산관리에서 X-View-As 로 그 사람 휴무를 대신 읽고 적을 수 있음 (영업 정산관리 권한)
    private static final String CAN_READ = "@salesViewAs.holidayAllowed(authentication, false)";
    private static final String CAN_WRITE = "@salesViewAs.holidayAllowed(authentication, true)";

    private final SalesHolidayRepository holidayRepository;
    private final com.example.seoulcitytour.service.SalesViewAs viewAs;
    private final com.example.seoulcitytour.repository.SalesDrivingRepository drivingRepository;

    static Map<String, Object> row(SalesHoliday h) {
        return Map.of("date", h.getDate().toString(), "reason", h.getReason() == null ? "" : h.getReason());
    }

    // 내 휴무 (한 달)
    @GetMapping
    @PreAuthorize(CAN_READ)
    public ResponseEntity<?> list(@RequestParam Integer year, @RequestParam Integer month, Authentication auth) {
        YearMonth ym = YearMonth.of(year, month);
        return ResponseEntity.ok(holidayRepository
                .findBySalesUsernameAndDateBetweenOrderByDateAsc(viewAs.who(auth), ym.atDay(1), ym.atEndOfMonth())
                .stream().map(SalesHolidayController::row).toList());
    }

    // 휴무 저장 (그날 이미 있으면 사유만 고침)
    @PostMapping
    @PreAuthorize(CAN_WRITE)
    public ResponseEntity<?> save(@RequestBody Map<String, Object> body, Authentication auth) {
        LocalDate date;
        try {
            date = LocalDate.parse(String.valueOf(body.get("date")));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "날짜가 올바르지 않습니다."));
        }
        String reason = body.get("reason") == null ? "" : String.valueOf(body.get("reason")).trim();
        if (reason.isEmpty())
            return ResponseEntity.badRequest().body(Map.of("error", "휴무 사유를 적어주세요."));
        if (reason.length() > 500)
            return ResponseEntity.badRequest().body(Map.of("error", "사유는 500자까지 적을 수 있습니다."));

        // 업무 · 주유(법인) 기록이 있는 날은 휴무로 못 적음 (개인사용 · 개인주유만 있으면 됨)
        boolean worked = drivingRepository.findBySalesUsernameAndDateOrderByIdAsc(viewAs.who(auth), date).stream()
                .anyMatch(d -> !"개인사용".equals(d.getType()) && !"개인주유".equals(d.getType()));
        if (worked)
            return ResponseEntity.badRequest().body(Map.of("error", date + " 은 업무 · 주유 기록이 있어 휴무로 적을 수 없어요."));

        SalesHoliday h = holidayRepository.findBySalesUsernameAndDate(viewAs.who(auth), date)
                .orElseGet(SalesHoliday::new);
        h.setSalesUsername(viewAs.who(auth));
        h.setDate(date);
        h.setReason(reason);
        return ResponseEntity.ok(row(holidayRepository.save(h)));
    }

    // 휴무 취소
    @DeleteMapping
    @PreAuthorize(CAN_WRITE)
    public ResponseEntity<?> delete(@RequestParam String date, Authentication auth) {
        LocalDate d;
        try {
            d = LocalDate.parse(date);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", "날짜가 올바르지 않습니다."));
        }
        holidayRepository.findBySalesUsernameAndDate(viewAs.who(auth), d).ifPresent(holidayRepository::delete);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }
}
