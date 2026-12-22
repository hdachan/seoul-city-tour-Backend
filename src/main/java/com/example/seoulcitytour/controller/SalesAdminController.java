package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.entity.*;
import com.example.seoulcitytour.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.time.LocalDate;
import com.example.seoulcitytour.scheduler.SalesWeekLockScheduler;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/sales-admin")
@PreAuthorize("@tabPermissionService.hasAccess(authentication, 'sales-admin')")
@RequiredArgsConstructor
public class SalesAdminController {

    // 영업 정산 통계 탭에서 쓰는 조회 (영업 정산관리 또는 영업 정산 통계 권한)
    private static final String CAN_VIEW_STATS =
            "@tabPermissionService.hasAccess(authentication, 'sales-admin')"
            + " or @tabPermissionService.hasAccess(authentication, 'sales-admin-stats')";

    private final UserRepository            userRepository;
    private final SalesReceiptRepository    receiptRepository;
    private final SalesDrivingRepository    drivingRepository;
    private final com.example.seoulcitytour.repository.SalesDrivingNoteRepository noteRepository;
    private final SalesMonthLockRepository  lockRepository;
    private final SalesCategoryRepository   categoryRepository;
    private final SalesDailyNoteRepository  dailyNoteRepository;
    private final SalesHolidayRepository    holidayRepository;
    private final com.example.seoulcitytour.service.PersonalFuelService personalFuelService;
    private final com.example.seoulcitytour.service.StartMeterService startMeterService;
    private final com.example.seoulcitytour.service.SalesCardService salesCardService;

    private long calcSupplyAmount(long total) { return Math.round(total / 1.1); }
    private long calcVat(long total)          { return total - calcSupplyAmount(total); }

    @GetMapping("/sales-users")
    public ResponseEntity<?> getSalesUsers() {
        return ResponseEntity.ok(userRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(u -> "ROLE_SALES".equals(u.getRole()))
                .filter(u -> !u.isResigned())
                .map(u -> Map.of(
                        "username",   u.getUsername(),
                        "name",       u.getName() != null ? u.getName() : u.getUsername(),
                        "cardNumber", u.getCardNumber() != null ? u.getCardNumber() : ""
                )).toList());
    }

    @PreAuthorize(CAN_VIEW_STATS)
    @GetMapping("/summary")
    public ResponseEntity<?> getSummary(@RequestParam Integer year, @RequestParam Integer month) {
        var users = userRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(u -> "ROLE_SALES".equals(u.getRole()))
                .filter(u -> u.workedIn(year, month))   // 퇴사자는 퇴사한 달까지만
                .toList();
        return ResponseEntity.ok(users.stream().map(u -> {
            var driving = drivingRepository.findBySalesUsernameAndYearAndMonthOrderByDateAscIdAsc(u.getUsername(), year, month);
            var receipts = receiptRepository.findBySalesUsernameAndYearAndMonthOrderByDateAsc(u.getUsername(), year, month);
            int receiptCount = receipts.size();
            long receiptTotal = receipts.stream().mapToLong(r -> r.getTotalAmount() != null ? r.getTotalAmount() : 0L).sum();
            long receiptPersonal = receipts.stream()
                    .filter(r -> "개인사용".equals(r.getCategory()))
                    .mapToLong(r -> r.getTotalAmount() != null ? r.getTotalAmount() : 0L).sum();
            int drivingCount = driving.size();
            boolean locked = false;

            // 미터기 기반 운행거리 계산 (전월 마지막 미터기 포함)
            // 날짜 → 미터기 순 (시간 없는 개인사용도 순서가 맞도록)
            var sorted = driving.stream()
                    .filter(d -> d.getMeterReading() != null && d.getMeterReading() > 0)
                    .sorted(java.util.Comparator.comparing(com.example.seoulcitytour.entity.SalesDriving::getDate)
                            .thenComparing(com.example.seoulcitytour.entity.SalesDriving::getMeterReading))
                    .toList();
            // 이번 달 첫 날 이전 마지막 미터기 가져오기
            java.time.LocalDate firstDay = java.time.LocalDate.of(year, month, 1);
            long totalDist = 0, workDist = 0, personalDist = 0;
            int lastMeter = startMeterService.prevMeter(u.getUsername(), firstDay); // 기록 없으면 시작 미터기
            var personalKmByDate = new java.util.TreeMap<String, Long>(); // 날짜별 개인사용 거리 (통계 휴무 칸 설명용)
            for (var d : sorted) {
                int m = d.getMeterReading();
                if (lastMeter > 0 && m > lastMeter) {
                    long seg = m - lastMeter;
                    totalDist += seg;
                    // 구간 거리는 뒤쪽 기록의 구분에 붙임
                    if ("개인사용".equals(d.getType())) {
                        personalDist += seg;
                        personalKmByDate.merge(d.getDate().toString(), seg, Long::sum);
                    }
                    else workDist += seg;
                }
                lastMeter = Math.max(lastMeter, m);
            }
            double totalFuelL = driving.stream().mapToDouble(d -> d.getFuelAmount() != null ? d.getFuelAmount() : 0).sum();
            long   totalFuelC = driving.stream().mapToLong(d -> d.getFuelCost() != null ? d.getFuelCost() : 0).sum();
            double personalFuelL = driving.stream().filter(d -> "개인주유".equals(d.getType()))
                    .mapToDouble(d -> d.getFuelAmount() != null ? d.getFuelAmount() : 0).sum();
            long   personalFuelC = driving.stream().filter(d -> "개인주유".equals(d.getType()))
                    .mapToLong(d -> d.getFuelCost() != null ? d.getFuelCost() : 0).sum();
            String avgKmL = totalFuelL > 0 ? String.format("%.1f", totalDist / totalFuelL) : "-";

            var m = new java.util.LinkedHashMap<String, Object>();
            m.put("username",     u.getUsername());
            m.put("name",         u.getName() != null ? u.getName() : u.getUsername());
            m.put("cardNumber",   u.getCardNumber() != null ? u.getCardNumber() : "");
            var startStatus = startMeterService.status(u.getUsername());
            m.put("startMeter",       startStatus.get("startMeter"));
            m.put("startMeterNeeded", startStatus.get("needed"));
            m.put("currentMeter",     lastMeter > 0 ? lastMeter : null); // 현재(그 달 마지막) 미터기
            m.put("receiptCount", receiptCount);
            m.put("receiptTotal", receiptTotal);
            m.put("receiptPersonal", receiptPersonal);
            m.put("drivingCount", drivingCount);
            m.put("hasData",      (receiptCount + drivingCount) > 0);
            m.put("locked",       locked);
            m.put("totalDist",    totalDist);
            m.put("workDist",     workDist);
            m.put("personalDist", personalDist);
            m.put("companyFuelL", totalFuelL - personalFuelL);
            m.put("companyFuelC", totalFuelC - personalFuelC);
            m.put("personalFuelL", personalFuelL);
            m.put("personalFuelC", personalFuelC);
            m.put("totalFuelL",   totalFuelL);
            m.put("totalFuelC",   totalFuelC);
            m.put("avgKmL",       avgKmL);
            // 주 단위 잠금 상태
            var wLocks = new java.util.LinkedHashMap<Integer, Boolean>();
            var weeks2 = com.example.seoulcitytour.scheduler.SalesWeekLockScheduler.getWeeksOfMonth(year, month);
            int currentWeekNum2 = com.example.seoulcitytour.scheduler.SalesWeekLockScheduler.getCurrentWeekNum(year, month);
            var userLocks = lockRepository.findBySalesUsernameAndYearAndMonth(u.getUsername(), year, month);
            for (var w : weeks2) {
                var wRecord = userLocks.stream().filter(l -> l.getWeekNum() == w.weekNum()).findFirst();
                boolean wLocked;
                if (wRecord.isPresent()) {
                    wLocked = wRecord.get().getLocked();
                } else {
                    wLocked = (w.weekNum() != currentWeekNum2);
                }
                wLocks.put(w.weekNum(), wLocked);
            }
            m.put("weekLocks", wLocks);
            // 입력된 날짜 목록 (distinct date 기준)
            var enteredDates = driving.stream()
                    .map(d -> d.getDate().toString())
                    .distinct()
                    .sorted()
                    .toList();
            m.put("enteredDates", enteredDates);
            m.put("enteredDays",  (long) enteredDates.size());
            // 업무 · 주유(법인) 기록이 있는 날 – 개인사용 · 개인주유만 있는 날은 빠짐 (휴무와 겹치면 ⚠)
            m.put("workDates", driving.stream()
                    .filter(d -> !"개인사용".equals(d.getType()) && !"개인주유".equals(d.getType()))
                    .map(d -> d.getDate().toString())
                    .distinct().sorted().toList());
            m.put("personalKmByDate", personalKmByDate);
            // 🏖 휴무 (영업 휴무 탭에서 본인이 적은 날 · 사유)
            var ym = YearMonth.of(year, month);
            m.put("holidays", holidayRepository
                    .findBySalesUsernameAndDateBetweenOrderByDateAsc(u.getUsername(), ym.atDay(1), ym.atEndOfMonth())
                    .stream().map(SalesHolidayController::row).toList());
            return m;
        }).toList());
    }

    // 월 전체 잠금 상태 조회
    @GetMapping("/lock-status")
    public ResponseEntity<?> getLockStatus(@RequestParam String salesUsername,
                                           @RequestParam Integer year,
                                           @RequestParam Integer month) {
        var allLocks = lockRepository.findBySalesUsernameAndYearAndMonth(salesUsername, year, month);
        boolean monthLocked = allLocks.stream().filter(l -> l.getWeekNum() == 0).findFirst()
                .map(SalesMonthLock::getLocked).orElse(false);

        // 이번 주 번호
        int currentWeekNum = SalesWeekLockScheduler.getCurrentWeekNum(year, month);

        var weekLocks = new java.util.LinkedHashMap<Integer, Boolean>();
        var weeks = SalesWeekLockScheduler.getWeeksOfMonth(year, month);
        for (var w : weeks) {
            var record = allLocks.stream().filter(l -> l.getWeekNum() == w.weekNum()).findFirst();
            boolean wLocked;
            if (record.isPresent()) {
                // DB에 레코드 있으면 DB 값 사용
                wLocked = record.get().getLocked();
            } else {
                // DB에 레코드 없으면: 이번 주=열림, 나머지=잠김
                wLocked = (w.weekNum() != currentWeekNum);
            }
            weekLocks.put(w.weekNum(), wLocked);
        }
        return ResponseEntity.ok(Map.of("locked", monthLocked, "weekLocks", weekLocks));
    }

    // 월 전체 잠금 토글
    @PostMapping("/lock")
    public ResponseEntity<?> toggleLock(@RequestBody Map<String, Object> body) {
        try {
            String  salesUsername = (String)  body.get("salesUsername");
            Integer year          = (Integer) body.get("year");
            Integer month         = (Integer) body.get("month");
            Boolean locked        = (Boolean) body.get("locked");
            Integer weekNum       = body.get("weekNum") != null ? (Integer) body.get("weekNum") : 0;

            saveLock(salesUsername, year, month, weekNum, locked);
            return ResponseEntity.ok(Map.of("locked", locked, "weekNum", weekNum));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // 🔓 / 🔒 한꺼번에: 그 달의 모든 주
    //   salesUsername 있으면 그 사람만, 없으면 영업 사원 전체
    @Transactional
    @PostMapping("/lock-bulk")
    public ResponseEntity<?> bulkLock(@RequestBody Map<String, Object> body) {
        try {
            Integer year   = (Integer) body.get("year");
            Integer month  = (Integer) body.get("month");
            Boolean locked = (Boolean) body.get("locked");
            String  one    = (String)  body.get("salesUsername");
            if (year == null || month == null || locked == null)
                return ResponseEntity.badRequest().body(Map.of("error", "year · month · locked 가 필요합니다."));
            var users = userRepository.findByActiveTrueOrderByNameAsc().stream()
                    .filter(u -> "ROLE_SALES".equals(u.getRole()))
                    .filter(u -> u.workedIn(year, month))
                    .filter(u -> one == null || one.isBlank() || one.equals(u.getUsername()))
                    .toList();
            if (one != null && !one.isBlank() && users.isEmpty())
                return ResponseEntity.badRequest().body(Map.of("error", "영업 사원이 아닙니다."));
            var weeks = SalesWeekLockScheduler.getWeeksOfMonth(year, month);
            for (var u : users)
                for (var w : weeks) saveLock(u.getUsername(), year, month, w.weekNum(), locked);
            return ResponseEntity.ok(Map.of("locked", locked, "users", users.size(), "weeks", weeks.size()));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // 관리자가 바꾼 잠금 저장 (adminSet = true → 자동 잠금이 안 건드림)
    private void saveLock(String salesUsername, Integer year, Integer month, Integer weekNum, Boolean locked) throws Exception {
        SalesMonthLock lock = lockRepository
                .findBySalesUsernameAndYearAndMonthAndWeekNum(salesUsername, year, month, weekNum)
                .orElse(new SalesMonthLock());
        setField(lock, "salesUsername", salesUsername);
        setField(lock, "year",     year);
        setField(lock, "month",    month);
        setField(lock, "weekNum",  weekNum);
        setField(lock, "locked",   locked);
        setField(lock, "adminSet", true);
        lockRepository.save(lock);
    }

    // ── 비고 목록 조회/저장 (관리자) ──
    @GetMapping("/driving/{drivingId}/notes")
    public ResponseEntity<?> getNotes(@PathVariable Long drivingId) {
        var notes = noteRepository.findByDrivingIdOrderBySortOrderAsc(drivingId);
        return ResponseEntity.ok(notes.stream()
                .map(n -> Map.of("id", n.getId(), "content", n.getContent(), "time", n.getTime() != null ? n.getTime() : "", "sortOrder", n.getSortOrder()))
                .toList());
    }

    @PostMapping("/driving/{drivingId}/notes")
    @jakarta.transaction.Transactional
    public ResponseEntity<?> saveNotes(@PathVariable Long drivingId,
                                       @RequestBody java.util.List<Map<String, String>> items) {
        var driving = drivingRepository.findById(drivingId).orElse(null);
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

    // ── 도착지/용무 자동완성 ──
    @GetMapping("/destinations")
    public ResponseEntity<?> getDestinations() {
        return ResponseEntity.ok(drivingRepository.findDistinctDestinations(null));
    }

    @GetMapping("/purposes")
    public ResponseEntity<?> getPurposes() {
        return ResponseEntity.ok(drivingRepository.findDistinctPurposes(null));
    }

    // ── 카테고리 ──
    @GetMapping("/categories")
    public ResponseEntity<?> getCategories() {
        return ResponseEntity.ok(categoryRepository.findAllByOrderByNameAsc().stream()
                .map(c -> Map.of("id", c.getId(), "name", c.getName()))
                .toList());
    }

    @PostMapping("/categories")
    public ResponseEntity<?> addCategory(@RequestBody Map<String, String> body) {
        try {
            String name = body.get("name");
            if (name == null || name.isBlank())
                return ResponseEntity.badRequest().body(Map.of("error", "카테고리 이름을 입력해주세요."));
            if (categoryRepository.existsByName(name.trim()))
                return ResponseEntity.badRequest().body(Map.of("error", "이미 존재하는 카테고리입니다."));
            SalesCategory c = new SalesCategory();
            setField(c, "name", name.trim());
            categoryRepository.save(c);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @DeleteMapping("/categories/{id}")
    public ResponseEntity<?> deleteCategory(@PathVariable Long id) {
        try {
            categoryRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 운행일지 ──
    @PreAuthorize(CAN_VIEW_STATS)
    @GetMapping("/driving")
    public ResponseEntity<?> getDriving(@RequestParam String salesUsername,
                                        @RequestParam Integer year,
                                        @RequestParam Integer month) {
        var list = drivingRepository.findBySalesUsernameAndYearAndMonthOrderByDateAscIdAsc(salesUsername, year, month);
        return ResponseEntity.ok(list.stream().map(d -> buildDrivingMap(d)).toList());
    }

    // 개인주유 잔액(이월) - 영업 화면과 같은 계산 (PersonalFuelService)
    @PreAuthorize(CAN_VIEW_STATS)
    @GetMapping("/personal-fuel-balance")
    public ResponseEntity<?> getPersonalFuelBalance(@RequestParam String salesUsername,
                                                    @RequestParam Integer year,
                                                    @RequestParam Integer month) {
        return ResponseEntity.ok(personalFuelService.calcBalance(salesUsername, year, month));
    }

    @PreAuthorize(CAN_VIEW_STATS)
    @GetMapping("/driving/prev-meter")
    public ResponseEntity<?> getPrevMeter(@RequestParam String salesUsername,
                                          @RequestParam String date) {
        // 이전 기록이 없으면 시작 미터기
        return ResponseEntity.ok(Map.of("prevMeter",
                startMeterService.prevMeter(salesUsername, LocalDate.parse(date))));
    }

    // 시작 미터기 수정 (관리자는 언제든 가능)
    @PostMapping("/start-meter")
    public ResponseEntity<?> saveStartMeter(@RequestBody Map<String, Object> body) {
        try {
            String err = startMeterService.save((String) body.get("salesUsername"), body.get("startMeter"), false);
            if (err != null) return ResponseEntity.badRequest().body(Map.of("error", err));
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // 카드번호 등록 · 수정 (관리자는 언제든)
    @PostMapping("/card")
    public ResponseEntity<?> saveCard(@RequestBody Map<String, Object> body) {
        try {
            String err = salesCardService.save((String) body.get("salesUsername"), body.get("cardNumber"), false);
            if (err != null) return ResponseEntity.badRequest().body(Map.of("error", err));
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @GetMapping("/driving/date")
    public ResponseEntity<?> getDrivingByDate(@RequestParam String salesUsername,
                                              @RequestParam String date) {
        var list = drivingRepository.findBySalesUsernameAndDateOrderByIdAsc(salesUsername, LocalDate.parse(date));
        return ResponseEntity.ok(list.stream().map(d -> buildDrivingMap(d)).toList());
    }

    @PostMapping("/driving")
    public ResponseEntity<?> addDriving(@RequestBody Map<String, Object> body) {
        try {
            String    salesUsername = (String) body.get("salesUsername");
            LocalDate startDate = body.get("startDate") != null
                    ? LocalDate.parse((String) body.get("startDate"))
                    : LocalDate.parse((String) body.get("date"));
            LocalDate endDate = body.get("endDate") != null && !((String)body.getOrDefault("endDate","")).isBlank()
                    ? LocalDate.parse((String) body.get("endDate")) : startDate;

            Integer newMeter = body.get("meterReading") != null && !body.get("meterReading").toString().isBlank()
                    ? Integer.parseInt(body.get("meterReading").toString()) : null;
            if ("개인주유".equals(body.get("type"))) newMeter = null; // 개인주유는 미터기 검사 제외
            Long lastSavedId = null;

            LocalDate cur = startDate;
            while (!cur.isAfter(endDate)) {
                // 미터기 중복/역주행 체크
                if (newMeter != null) {
                    var existing = drivingRepository.findBySalesUsernameAndDateOrderByIdAsc(salesUsername, cur);
                    int maxExisting = existing.stream()
                            .mapToInt(d -> d.getMeterReading() != null ? d.getMeterReading() : 0)
                            .max().orElse(0);
                    if (maxExisting > 0 && newMeter < maxExisting) {
                        return ResponseEntity.badRequest().body(Map.of("error",
                                "이미 더 높은 미터기 값(" + maxExisting + "km)이 존재합니다. 입력값: " + newMeter + "km"));
                    }
                    String rangeError = validateMeterRange(salesUsername, cur, newMeter, null);
                    if (rangeError != null)
                        return ResponseEntity.badRequest().body(Map.of("error", rangeError));
                }
                SalesDriving d = new SalesDriving();
                saveDriving(d, body, salesUsername, cur);
                var saved = drivingRepository.save(d);
                lastSavedId = saved.getId();
                cur = cur.plusDays(1);
            }
            return ResponseEntity.ok(Map.of("message", "추가되었습니다.", "id", lastSavedId != null ? lastSavedId : 0));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    @PutMapping("/driving/{id}")
    public ResponseEntity<?> updateDriving(@PathVariable Long id,
                                           @RequestBody Map<String, Object> body) {
        try {
            SalesDriving d = drivingRepository.findById(id).orElseThrow();
            LocalDate date = LocalDate.parse((String) body.get("date"));
            Integer newMeter = body.get("meterReading") != null && !body.get("meterReading").toString().isBlank()
                    ? Integer.parseInt(body.get("meterReading").toString()) : null;
            if ("개인주유".equals(body.get("type"))) newMeter = null;
            String rangeError = validateMeterRange(d.getSalesUsername(), date, newMeter, d.getId());
            if (rangeError != null)
                return ResponseEntity.badRequest().body(Map.of("error", rangeError));
            saveDriving(d, body, d.getSalesUsername(), date);
            drivingRepository.save(d);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다.", "id", d.getId()));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "수정 실패: " + e.getMessage())); }
    }

    @DeleteMapping("/driving/{id}")
    public ResponseEntity<?> deleteDriving(@PathVariable Long id) {
        drivingRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }

    // ── 법인카드 ──
    @PreAuthorize(CAN_VIEW_STATS)
    @GetMapping("/receipt")
    public ResponseEntity<?> getReceipts(@RequestParam String salesUsername,
                                         @RequestParam Integer year,
                                         @RequestParam Integer month) {
        var list = receiptRepository.findBySalesUsernameAndYearAndMonthOrderByDateAsc(salesUsername, year, month);
        return ResponseEntity.ok(list.stream().map(r -> buildReceiptMap(r)).toList());
    }

    @PostMapping("/receipt")
    public ResponseEntity<?> addReceipt(@RequestBody Map<String, Object> body) {
        try {
            String    salesUsername = (String) body.get("salesUsername");
            LocalDate date = LocalDate.parse((String) body.get("date"));
            SalesReceipt r = new SalesReceipt();
            buildReceipt(r, body, salesUsername, date);
            receiptRepository.save(r);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    @PutMapping("/receipt/{id}")
    public ResponseEntity<?> updateReceipt(@PathVariable Long id,
                                           @RequestBody Map<String, Object> body) {
        try {
            SalesReceipt r = receiptRepository.findById(id).orElseThrow();
            LocalDate date = LocalDate.parse((String) body.get("date"));
            buildReceipt(r, body, r.getSalesUsername(), date);
            receiptRepository.save(r);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "수정 실패: " + e.getMessage())); }
    }

    @DeleteMapping("/receipt/{id}")
    public ResponseEntity<?> deleteReceipt(@PathVariable Long id) {
        receiptRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }

    // ── 일별 비고 ──
    @GetMapping("/daily-note")
    public ResponseEntity<?> getDailyNote(@RequestParam String salesUsername,
                                          @RequestParam String date) {
        var note = dailyNoteRepository.findBySalesUsernameAndDate(salesUsername, LocalDate.parse(date));
        return ResponseEntity.ok(Map.of("note", note.map(SalesDailyNote::getNote).orElse("")));
    }

    @PreAuthorize(CAN_VIEW_STATS)
    @GetMapping("/daily-notes")
    public ResponseEntity<?> getDailyNotes(@RequestParam String salesUsername,
                                           @RequestParam Integer year,
                                           @RequestParam Integer month) {
        YearMonth ym = YearMonth.of(year, month);
        var list = dailyNoteRepository.findBySalesUsernameAndDateBetween(
                salesUsername, ym.atDay(1), ym.atEndOfMonth());
        return ResponseEntity.ok(list.stream()
                .map(n -> Map.of("date", n.getDate().toString(), "note", n.getNote()))
                .toList());
    }

    @PostMapping("/daily-note")
    public ResponseEntity<?> saveDailyNote(@RequestBody Map<String, Object> body) {
        try {
            String    salesUsername = (String) body.get("salesUsername");
            LocalDate date = LocalDate.parse((String) body.get("date"));
            String    note = (String) body.getOrDefault("note", "");
            SalesDailyNote n = dailyNoteRepository
                    .findBySalesUsernameAndDate(salesUsername, date)
                    .orElse(new SalesDailyNote());
            setField(n, "salesUsername", salesUsername);
            setField(n, "date", date);
            setField(n, "note", note);
            dailyNoteRepository.save(n);
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 헬퍼 ──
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
        boolean hasFuel  = "주유".equals(type) || "개인주유".equals(type);
        boolean isWork   = "업무".equals(type);
        if ("개인주유".equals(type)) meter = null; // 개인주유는 미터기 없음

        setField(d, "salesUsername", username);
        setField(d, "date",          date);
        setField(d, "type",          type);
        setField(d, "destination",   isWork ? body.getOrDefault("destination", "") : "");
        setField(d, "departureTime", isWork ? body.getOrDefault("departureTime", "") : "");
        setField(d, "arrivalTime",   isWork || "주유".equals(type) ? body.getOrDefault("arrivalTime", "") : "");
        setField(d, "meterReading",  meter);
        setField(d, "purpose",       isWork ? body.getOrDefault("purpose", "") : "");
        setField(d, "fuelAmount",    hasFuel ? parseDouble(body, "fuelAmount") : 0.0);
        setField(d, "fuelCost",      hasFuel ? parseL(body, "fuelCost") : 0L);
        setField(d, "fuelUnitPrice", hasFuel ? parseI(body, "fuelUnitPrice") : 0);
        setField(d, "note",          body.getOrDefault("note", ""));
        setField(d, "year",          date.getYear());
        setField(d, "month",         date.getMonthValue());
        setField(d, "locked",        false);
    }

    private void buildReceipt(SalesReceipt r, Map<String, Object> body, String username, LocalDate date) throws Exception {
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
        m.put("note",          d.getNote() != null ? d.getNote() : "");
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