package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.entity.SalesDailyNote;
import com.example.seoulcitytour.entity.SalesDriving;
import com.example.seoulcitytour.entity.SalesMonthLock;
import com.example.seoulcitytour.entity.SalesReceipt;
import com.example.seoulcitytour.repository.SalesCategoryRepository;
import com.example.seoulcitytour.repository.SalesDailyNoteRepository;
import com.example.seoulcitytour.repository.SalesDrivingRepository;
import com.example.seoulcitytour.repository.SalesMonthLockRepository;
import com.example.seoulcitytour.repository.SalesReceiptRepository;
import com.example.seoulcitytour.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.time.LocalDate;
import com.example.seoulcitytour.scheduler.SalesWeekLockScheduler;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/sales-form")
@RequiredArgsConstructor
public class SalesFormController {

    private final SalesDrivingRepository   drivingRepository;
    private final SalesReceiptRepository   receiptRepository;
    private final SalesMonthLockRepository lockRepository;
    private final com.example.seoulcitytour.repository.SalesDrivingNoteRepository noteRepository;
    private final SalesCategoryRepository  categoryRepository;
    private final SalesDailyNoteRepository dailyNoteRepository;
    private final UserRepository           userRepository;
    private final com.example.seoulcitytour.service.PersonalFuelService personalFuelService;
    private final com.example.seoulcitytour.service.StartMeterService startMeterService;
    private final com.example.seoulcitytour.service.SalesCardService salesCardService;
    // 👤 관리자가 영업 사원 화면을 그 사람 그대로 쓸 때 (X-View-As) – 아니면 로그인한 본인
    private final com.example.seoulcitytour.service.SalesViewAs viewAs;
    private final com.example.seoulcitytour.repository.SalesHolidayRepository holidayRepository;

    // 🏖 휴무로 적은 날은 업무 · 주유(법인) 못 넣음 – 개인사용 · 개인주유는 됨
    private String holidayError(String username, LocalDate date, Object type) {
        String t = type == null ? "업무" : type.toString();
        if (!"업무".equals(t) && !"주유".equals(t)) return null;
        if (holidayRepository.findBySalesUsernameAndDate(username, date).isEmpty()) return null;
        return date + " 은 휴무로 적은 날이라 " + t + "를 넣을 수 없어요. 일했다면 영업 휴무에서 먼저 지워 주세요.";
    }

    private long calcSupplyAmount(long total) { return Math.round(total / 1.1); }
    private long calcVat(long total)          { return total - calcSupplyAmount(total); }

    private boolean isLocked(String username, LocalDate date) {
        int year  = date.getYear();
        int month = date.getMonthValue();

        var allLocks = lockRepository.findBySalesUsernameAndYearAndMonth(username, year, month);

        // 월 전체 잠금 체크
        boolean monthLocked = allLocks.stream()
                .filter(l -> l.getWeekNum() == 0).findFirst()
                .map(SalesMonthLock::getLocked).orElse(false);
        if (monthLocked) return true;

        // 이번 주 번호
        int currentWeekNum = SalesWeekLockScheduler.getCurrentWeekNum(year, month);

        // 해당 날짜의 주 잠금 체크
        var weeks = SalesWeekLockScheduler.getWeeksOfMonth(year, month);
        for (var week : weeks) {
            if (!date.isBefore(week.start()) && !date.isAfter(week.end())) {
                var record = allLocks.stream().filter(l -> l.getWeekNum() == week.weekNum()).findFirst();
                if (record.isPresent()) {
                    return record.get().getLocked();
                } else {
                    // DB 없으면 이번 주=열림, 나머지=잠김 (getLockInfo와 동일)
                    return week.weekNum() != currentWeekNum;
                }
            }
        }
        return true;
    }

    // lock-status API (프론트용)
    private java.util.Map<String, Object> getLockInfo(String username, int year, int month) {
        var allLocks = lockRepository.findBySalesUsernameAndYearAndMonth(username, year, month);
        boolean monthLocked = allLocks.stream().filter(l -> l.getWeekNum() == 0).findFirst()
                .map(SalesMonthLock::getLocked).orElse(false);
        int currentWeekNum = SalesWeekLockScheduler.getCurrentWeekNum(year, month);
        var weekLocks = new java.util.LinkedHashMap<Integer, Boolean>();
        var weeks = SalesWeekLockScheduler.getWeeksOfMonth(year, month);
        for (var w : weeks) {
            var record = allLocks.stream().filter(l -> l.getWeekNum() == w.weekNum()).findFirst();
            boolean wLocked = record.isPresent()
                    ? record.get().getLocked()
                    : (w.weekNum() != currentWeekNum); // DB 없으면 이번주=열림, 나머지=잠김
            weekLocks.put(w.weekNum(), wLocked);
        }
        return Map.of("locked", monthLocked, "weekLocks", weekLocks);
    }

    // ── 잠금 상태 ──
    @GetMapping("/lock-status")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getLockStatus(@RequestParam Integer year,
                                           @RequestParam Integer month,
                                           Authentication auth) {
        return ResponseEntity.ok(getLockInfo(viewAs.who(auth), year, month));
    }

    // ── 카테고리 ──
    @GetMapping("/categories")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getCategories() {
        return ResponseEntity.ok(categoryRepository.findAllByOrderByNameAsc().stream()
                .map(c -> Map.of("id", c.getId(), "name", c.getName()))
                .toList());
    }

    // ── 내 카드번호 ──
    @GetMapping("/my-card")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getMyCard(Authentication auth) {
        var user = userRepository.findByUsername(viewAs.who(auth)).orElse(null);
        return ResponseEntity.ok(Map.of("cardNumber",
                user != null && user.getCardNumber() != null ? user.getCardNumber() : ""));
    }

    // ── 내 카드번호 등록 (처음 한 번만, 이후 수정은 관리자) ──
    @PostMapping("/my-card")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> saveMyCard(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            String err = salesCardService.save(viewAs.who(auth), body.get("cardNumber"), true);
            if (err != null) return ResponseEntity.badRequest().body(Map.of("error", err));
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 비고 목록 조회 ──
    @GetMapping("/driving/{drivingId}/notes")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getNotes(@PathVariable Long drivingId, Authentication auth) {
        // 본인 운행 (대신 보기면 그 사람 운행) 비고만 – 번호만 바꿔서 남의 비고를 보지 못하게
        var driving = drivingRepository.findById(drivingId).orElse(null);
        if (driving == null || !driving.getSalesUsername().equals(viewAs.who(auth)))
            return ResponseEntity.status(403).body(Map.of("error", "권한이 없습니다."));
        var notes = noteRepository.findByDrivingIdOrderBySortOrderAsc(drivingId);
        return ResponseEntity.ok(notes.stream()
                .map(n -> Map.of("id", n.getId(), "content", n.getContent(), "time", n.getTime() != null ? n.getTime() : "", "sortOrder", n.getSortOrder()))
                .toList());
    }

    // ── 비고 저장 (전체 교체) ──
    @PostMapping("/driving/{drivingId}/notes")
    @jakarta.transaction.Transactional
    public ResponseEntity<?> saveNotes(@PathVariable Long drivingId,
                                       @RequestBody java.util.List<Map<String, String>> items,
                                       Authentication auth) {
        var driving = drivingRepository.findById(drivingId).orElse(null);
        if (driving == null || !driving.getSalesUsername().equals(viewAs.who(auth)))
            return ResponseEntity.badRequest().body(Map.of("error", "권한이 없습니다."));

        String before = com.example.seoulcitytour.service.AuditService.notesText(noteRepository.findByDrivingIdOrderBySortOrderAsc(drivingId));
        noteRepository.deleteByDrivingId(drivingId);
        try {
            for (int i = 0; i < items.size(); i++) {
                String content2 = items.get(i).getOrDefault("content", "");
                if (content2 == null || content2.isBlank()) continue;
                var note = new com.example.seoulcitytour.entity.SalesDrivingNote();
                setField(note, "drivingId", drivingId);
                setField(note, "content",   content2.trim());
                setField(note, "time",      items.get(i).getOrDefault("time", ""));
                setField(note, "sortOrder", i);
                noteRepository.save(note);
            }
            // 📜 비고 전 → 후 기록
            var audit = com.example.seoulcitytour.service.AuditService.get();
            if (audit != null) audit.drivingNotesChanged(driving, before,
                    com.example.seoulcitytour.service.AuditService.notesText(noteRepository.findByDrivingIdOrderBySortOrderAsc(drivingId)));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", e.getMessage()));
        }
        return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
    }

    // ── 용무 자동완성 ──
    @GetMapping("/purposes")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getPurposes(Authentication auth) {
        return ResponseEntity.ok(drivingRepository.findDistinctPurposes(viewAs.who(auth)));
    }

    // ── 도착지 자동완성 ──
    @GetMapping("/destinations")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getDestinations(Authentication auth) {
        return ResponseEntity.ok(drivingRepository.findDistinctDestinations(viewAs.who(auth)));
    }

    // ────────────────────────────────────────
    // 일별 비고
    // ────────────────────────────────────────

    @GetMapping("/daily-note")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getDailyNote(@RequestParam String date, Authentication auth) {
        var note = dailyNoteRepository.findBySalesUsernameAndDate(viewAs.who(auth), LocalDate.parse(date));
        return ResponseEntity.ok(Map.of("note", note.map(SalesDailyNote::getNote).orElse("")));
    }

    @PostMapping("/daily-note")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> saveDailyNote(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            LocalDate date = LocalDate.parse((String) body.get("date"));
            String    note = (String) body.getOrDefault("note", "");
            if (isLocked(viewAs.who(auth), date))
                return ResponseEntity.badRequest().body(Map.of("error", "잠긴 달입니다."));

            SalesDailyNote n = dailyNoteRepository
                    .findBySalesUsernameAndDate(viewAs.who(auth), date)
                    .orElse(new SalesDailyNote());
            setField(n, "salesUsername", viewAs.who(auth));
            setField(n, "date", date);
            setField(n, "note", note);
            dailyNoteRepository.save(n);
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @GetMapping("/daily-notes")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getDailyNotes(@RequestParam Integer year,
                                           @RequestParam Integer month,
                                           Authentication auth) {
        YearMonth ym = YearMonth.of(year, month);
        var list = dailyNoteRepository.findBySalesUsernameAndDateBetween(
                viewAs.who(auth), ym.atDay(1), ym.atEndOfMonth());
        return ResponseEntity.ok(list.stream()
                .map(n -> Map.of("date", n.getDate().toString(), "note", n.getNote()))
                .toList());
    }

    // ────────────────────────────────────────
    // 운행일지
    // ────────────────────────────────────────

    @GetMapping("/driving")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getDriving(@RequestParam Integer year,
                                        @RequestParam Integer month,
                                        Authentication auth) {
        var list = drivingRepository.findBySalesUsernameAndYearAndMonthOrderByDateAscIdAsc(
                viewAs.who(auth), year, month);
        return ResponseEntity.ok(list.stream().map(d -> buildDrivingMap(d)).toList());
    }

    @GetMapping("/driving/date")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getDrivingByDate(@RequestParam String date, Authentication auth) {
        var list = drivingRepository.findBySalesUsernameAndDateOrderByIdAsc(
                viewAs.who(auth), LocalDate.parse(date));
        return ResponseEntity.ok(list.stream().map(d -> buildDrivingMap(d)).toList());
    }

    @GetMapping("/driving/prev-meter")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getPrevMeter(@RequestParam String date, Authentication auth) {
        // 이전 기록이 없으면 시작 미터기
        return ResponseEntity.ok(Map.of("prevMeter",
                startMeterService.prevMeter(viewAs.who(auth), LocalDate.parse(date))));
    }

    // ── 시작 미터기 (처음 1회 입력, 이후 수정은 관리자) ──
    @GetMapping("/start-meter")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getStartMeter(Authentication auth) {
        return ResponseEntity.ok(startMeterService.status(viewAs.who(auth)));
    }

    @PostMapping("/start-meter")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> saveStartMeter(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            String err = startMeterService.save(viewAs.who(auth), body.get("startMeter"), true);
            if (err != null) return ResponseEntity.badRequest().body(Map.of("error", err));
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // 개인주유 잔액(이월) - 저장 없이 운행 기록으로 계산
    @GetMapping("/personal-fuel-balance")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getPersonalFuelBalance(@RequestParam Integer year,
                                                    @RequestParam Integer month,
                                                    Authentication auth) {
        return ResponseEntity.ok(personalFuelService.calcBalance(viewAs.who(auth), year, month));
    }

    // 운행일지 추가 - 날짜 범위 지원 (startDate ~ endDate 동일 기록 저장)
    @PostMapping("/driving")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> addDriving(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            LocalDate startDate = LocalDate.parse((String) body.get("startDate"));
            LocalDate endDate   = body.get("endDate") != null && !((String)body.get("endDate")).isBlank()
                    ? LocalDate.parse((String) body.get("endDate")) : startDate;

            if (endDate.isBefore(startDate))
                return ResponseEntity.badRequest().body(Map.of("error", "종료일이 시작일보다 이전입니다."));

            // 날짜 범위 순회하며 저장
            List<LocalDate> dates = new ArrayList<>();
            LocalDate cur = startDate;
            while (!cur.isAfter(endDate)) {
                dates.add(cur);
                cur = cur.plusDays(1);
            }

            Integer newMeter = body.get("meterReading") != null && !body.get("meterReading").toString().isBlank()
                    ? Integer.parseInt(body.get("meterReading").toString()) : null;
            Long lastSavedId = null;

            // 휴무인 날이 하나라도 있으면 아무것도 저장하지 않음
            for (LocalDate date : dates) {
                if (isLocked(viewAs.who(auth), date)) continue;
                String hErr = holidayError(viewAs.who(auth), date, body.get("type"));
                if (hErr != null) return ResponseEntity.badRequest().body(Map.of("error", hErr));
            }

            for (LocalDate date : dates) {
                if (isLocked(viewAs.who(auth), date))
                    continue; // 잠긴 주는 건너뜀

                // 미터기 중복/역주행 체크 (미터기 있을 때만)
                if (newMeter != null) {
                    var existing = drivingRepository.findBySalesUsernameAndDateOrderByIdAsc(viewAs.who(auth), date);
                    int maxExisting = existing.stream()
                            .mapToInt(d -> d.getMeterReading() != null ? d.getMeterReading() : 0)
                            .max().orElse(0);
                    if (maxExisting > 0 && newMeter < maxExisting) {
                        return ResponseEntity.badRequest().body(Map.of("error",
                                "이미 더 높은 미터기 값(" + maxExisting + "km)이 존재합니다. 입력값: " + newMeter + "km"));
                    }
                    String rangeError = validateMeterRange(viewAs.who(auth), date, newMeter, null);
                    if (rangeError != null)
                        return ResponseEntity.badRequest().body(Map.of("error", rangeError));
                }

                SalesDriving d = new SalesDriving();
                saveDriving(d, body, viewAs.who(auth), date);
                var saved = drivingRepository.save(d);
                lastSavedId = saved.getId();
            }

            return ResponseEntity.ok(Map.of("message",
                    dates.size() == 1 ? "추가되었습니다." : dates.size() + "일 추가되었습니다.",
                    "id", lastSavedId != null ? lastSavedId : 0));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @PutMapping("/driving/{id}")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> updateDriving(@PathVariable Long id,
                                           @RequestBody Map<String, Object> body,
                                           Authentication auth) {
        try {
            SalesDriving d = drivingRepository.findById(id).orElseThrow();
            if (!d.getSalesUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "권한 없음"));

            LocalDate date = LocalDate.parse((String) body.getOrDefault("startDate",
                    body.getOrDefault("date", d.getDate().toString())));

            if (isLocked(viewAs.who(auth), date))
                return ResponseEntity.badRequest().body(Map.of("error", "잠긴 달입니다."));
            String hErr = holidayError(viewAs.who(auth), date, body.getOrDefault("type", d.getType()));
            if (hErr != null) return ResponseEntity.badRequest().body(Map.of("error", hErr));

            Integer newMeter = body.get("meterReading") != null && !body.get("meterReading").toString().isBlank()
                    ? Integer.parseInt(body.get("meterReading").toString()) : null;
            String rangeError = validateMeterRange(viewAs.who(auth), date, newMeter, d.getId());
            if (rangeError != null)
                return ResponseEntity.badRequest().body(Map.of("error", rangeError));

            saveDriving(d, body, viewAs.who(auth), date);
            drivingRepository.save(d);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다.", "id", d.getId()));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @DeleteMapping("/driving/{id}")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> deleteDriving(@PathVariable Long id, Authentication auth) {
        try {
            SalesDriving d = drivingRepository.findById(id).orElseThrow();
            if (!d.getSalesUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "권한 없음"));
            if (isLocked(viewAs.who(auth), d.getDate()))
                return ResponseEntity.badRequest().body(Map.of("error", "잠긴 달입니다."));
            drivingRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ────────────────────────────────────────
    // 법인카드
    // ────────────────────────────────────────

    @GetMapping("/receipt")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> getReceipts(@RequestParam Integer year,
                                         @RequestParam Integer month,
                                         Authentication auth) {
        var list = receiptRepository.findBySalesUsernameAndYearAndMonthOrderByDateAsc(
                viewAs.who(auth), year, month);
        return ResponseEntity.ok(list.stream().map(r -> buildReceiptMap(r)).toList());
    }

    @PostMapping("/receipt")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> addReceipt(@RequestBody Map<String, Object> body, Authentication auth) {
        LocalDate date = LocalDate.parse((String) body.get("date"));
        if (isLocked(viewAs.who(auth), date))
            return ResponseEntity.badRequest().body(Map.of("error", "잠긴 달입니다."));
        try {
            SalesReceipt r = new SalesReceipt();
            saveReceipt(r, body, viewAs.who(auth), date);
            receiptRepository.save(r);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @PutMapping("/receipt/{id}")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> updateReceipt(@PathVariable Long id,
                                           @RequestBody Map<String, Object> body,
                                           Authentication auth) {
        try {
            SalesReceipt r = receiptRepository.findById(id).orElseThrow();
            if (!r.getSalesUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "권한 없음"));
            LocalDate date = LocalDate.parse((String) body.get("date"));
            if (isLocked(viewAs.who(auth), date))
                return ResponseEntity.badRequest().body(Map.of("error", "잠긴 달입니다."));
            saveReceipt(r, body, viewAs.who(auth), date);
            receiptRepository.save(r);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @DeleteMapping("/receipt/{id}")
    @PreAuthorize("@salesViewAs.allowed(authentication)")
    public ResponseEntity<?> deleteReceipt(@PathVariable Long id, Authentication auth) {
        try {
            SalesReceipt r = receiptRepository.findById(id).orElseThrow();
            if (!r.getSalesUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "권한 없음"));
            if (isLocked(viewAs.who(auth), r.getDate()))
                return ResponseEntity.badRequest().body(Map.of("error", "잠긴 달입니다."));
            receiptRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ────────────────────────────────────────
    // 헬퍼
    // ────────────────────────────────────────

    // 미터기 범위 검증: 이전 날짜 최대값 이상, 이후 날짜 최소값 이하
    // excludeId: 수정 시 자기 자신 제외
    private String validateMeterRange(String username, LocalDate date, Integer meter, Long excludeId) {
        if (meter == null || meter <= 0) return null;

        int lower = drivingRepository
                .findBySalesUsernameAndDateBeforeAndMeterReadingIsNotNullOrderByMeterReadingDesc(username, date)
                .stream()
                .filter(x -> excludeId == null || !x.getId().equals(excludeId))
                .mapToInt(x -> x.getMeterReading())
                .filter(m -> m > 0)
                .max().orElse(0);
        // 이전 기록이 없으면 시작 미터기가 기준
        String lowerName = "이전 날짜 미터기";
        if (lower == 0) {
            lower = startMeterService.get(username);
            lowerName = "시작 미터기";
        }
        if (lower > 0 && meter < lower)
            return lowerName + "(" + lower + "km)보다 작을 수 없습니다. 입력값: " + meter + "km";

        int upper = drivingRepository
                .findBySalesUsernameAndDateAfterAndMeterReadingIsNotNullOrderByMeterReadingAsc(username, date)
                .stream()
                .filter(x -> excludeId == null || !x.getId().equals(excludeId))
                .mapToInt(x -> x.getMeterReading())
                .filter(m -> m > 0)
                .min().orElse(0);
        if (upper > 0 && meter > upper)
            return "이후 날짜 미터기(" + upper + "km)보다 클 수 없습니다. 입력값: " + meter + "km";

        return null;
    }

    private void saveDriving(SalesDriving d, Map<String, Object> body, String username, LocalDate date) throws Exception {
        String type = (String) body.getOrDefault("type", "업무");

        if (!java.util.Set.of("업무", "주유", "개인주유", "개인사용").contains(type))
            throw new IllegalArgumentException("알 수 없는 구분입니다: " + type);

        Integer meter = body.get("meterReading") != null && !body.get("meterReading").toString().isBlank()
                ? Integer.parseInt(body.get("meterReading").toString()) : null;
        if ("개인주유".equals(type)) meter = null; // 개인주유는 미터기 없음

        setField(d, "salesUsername", username);
        setField(d, "date",         date);
        setField(d, "type",         type);
        setField(d, "year",         date.getYear());
        setField(d, "month",        date.getMonthValue());
        setField(d, "locked",       false);
        setField(d, "meterReading", meter);

        if ("업무".equals(type)) {
            setField(d, "destination",   body.getOrDefault("destination", ""));
            setField(d, "departureTime", body.getOrDefault("departureTime", ""));
            setField(d, "arrivalTime",   body.getOrDefault("arrivalTime", ""));
            setField(d, "purpose",       body.getOrDefault("purpose", ""));
            setField(d, "fuelAmount",    0.0);
            setField(d, "fuelCost",      0L);
            setField(d, "fuelUnitPrice", 0);
        } else if ("주유".equals(type)) {
            setField(d, "destination",   "");
            setField(d, "departureTime", "");
            setField(d, "arrivalTime",   body.getOrDefault("arrivalTime", ""));
            setField(d, "purpose",       "");
            setField(d, "fuelAmount",    parseDouble(body, "fuelAmount"));
            setField(d, "fuelCost",      parseL(body, "fuelCost"));
            setField(d, "fuelUnitPrice", parseI(body, "fuelUnitPrice"));
        } else if ("개인주유".equals(type)) {
            setField(d, "destination",   "");
            setField(d, "departureTime", "");
            setField(d, "arrivalTime",   "");
            setField(d, "purpose",       "");
            setField(d, "fuelAmount",    parseDouble(body, "fuelAmount"));
            setField(d, "fuelCost",      parseL(body, "fuelCost"));
            setField(d, "fuelUnitPrice", parseI(body, "fuelUnitPrice"));
        } else { // 개인사용 - 미터기만
            setField(d, "destination",   "");
            setField(d, "departureTime", "");
            setField(d, "arrivalTime",   "");
            setField(d, "purpose",       "");
            setField(d, "fuelAmount",    0.0);
            setField(d, "fuelCost",      0L);
            setField(d, "fuelUnitPrice", 0);
        }
    }

    private void saveReceipt(SalesReceipt r, Map<String, Object> body, String username, LocalDate date) throws Exception {
        double amount = parseDouble(body, "amount");
        long   total  = (long) amount;
        setField(r, "salesUsername",  username);
        setField(r, "date",           date);
        setField(r, "category",       body.getOrDefault("category", ""));
        setField(r, "unit",           "원");
        setField(r, "content",        body.getOrDefault("content", ""));
        setField(r, "amount",         amount);
        setField(r, "totalAmount",    total);
        setField(r, "supplyAmount",   calcSupplyAmount(total));
        setField(r, "vat",            calcVat(total));
        setField(r, "businessNumber", body.getOrDefault("businessNumber", ""));
        setField(r, "companyName",    body.getOrDefault("companyName", ""));
        setField(r, "note",           body.getOrDefault("note", ""));
        setField(r, "year",           date.getYear());
        setField(r, "month",          date.getMonthValue());
        setField(r, "locked",         false);
    }

    private Map<String, Object> buildDrivingMap(SalesDriving d) {
        var m = new LinkedHashMap<String, Object>();
        m.put("id",            d.getId());
        m.put("date",          d.getDate().toString());
        m.put("type",          d.getType() != null ? d.getType() : "업무");
        m.put("destination",   d.getDestination() != null ? d.getDestination() : "");
        m.put("departureTime", d.getDepartureTime() != null ? d.getDepartureTime() : "");
        m.put("arrivalTime",   d.getArrivalTime() != null ? d.getArrivalTime() : "");
        m.put("meterReading",  d.getMeterReading() != null ? d.getMeterReading() : 0);
        m.put("purpose",       d.getPurpose() != null ? d.getPurpose() : "");
        var notes = noteRepository.findByDrivingIdOrderBySortOrderAsc(d.getId());
        m.put("notes", notes.stream().map(n -> Map.of("id", n.getId(), "content", n.getContent(), "time", n.getTime() != null ? n.getTime() : "")).toList());
        m.put("fuelAmount",    d.getFuelAmount() != null ? d.getFuelAmount() : 0.0);
        m.put("fuelCost",      d.getFuelCost() != null ? d.getFuelCost() : 0L);
        m.put("fuelUnitPrice", d.getFuelUnitPrice() != null ? d.getFuelUnitPrice() : 0);
        return m;
    }

    private Map<String, Object> buildReceiptMap(SalesReceipt r) {
        var m = new LinkedHashMap<String, Object>();
        m.put("id",             r.getId());
        m.put("date",           r.getDate().toString());
        m.put("category",       r.getCategory() != null ? r.getCategory() : "");
        m.put("unit",           r.getUnit() != null ? r.getUnit() : "원");
        m.put("content",        r.getContent() != null ? r.getContent() : "");
        m.put("amount",         r.getAmount() != null ? r.getAmount() : 0.0);
        m.put("totalAmount",    r.getTotalAmount() != null ? r.getTotalAmount() : 0L);
        m.put("supplyAmount",   r.getSupplyAmount() != null ? r.getSupplyAmount() : 0L);
        m.put("vat",            r.getVat() != null ? r.getVat() : 0L);
        m.put("businessNumber", r.getBusinessNumber() != null ? r.getBusinessNumber() : "");
        m.put("companyName",    r.getCompanyName() != null ? r.getCompanyName() : "");
        m.put("note",           r.getNote() != null ? r.getNote() : "");
        return m;
    }

    private double parseDouble(Map<String, Object> b, String k) { Object v = b.get(k); return (v != null && !v.toString().isBlank()) ? Double.parseDouble(v.toString()) : 0.0; }
    private long   parseL(Map<String, Object> b, String k)      { Object v = b.get(k); return (v != null && !v.toString().isBlank()) ? Long.parseLong(v.toString()) : 0L; }
    private int    parseI(Map<String, Object> b, String k)      { Object v = b.get(k); return (v != null && !v.toString().isBlank()) ? Integer.parseInt(v.toString()) : 0; }
    private void setField(Object obj, String fn, Object val) throws Exception { Field f = obj.getClass().getDeclaredField(fn); f.setAccessible(true); f.set(obj, val); }
}