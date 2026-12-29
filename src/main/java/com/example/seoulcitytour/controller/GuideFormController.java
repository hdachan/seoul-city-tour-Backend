package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.entity.GuideDailyFee;
import com.example.seoulcitytour.entity.GuideExpense;
import com.example.seoulcitytour.entity.GuideIncome;
import com.example.seoulcitytour.entity.GuideMonthLock;
import com.example.seoulcitytour.entity.TourName;
import com.example.seoulcitytour.repository.GuideDailyFeeRepository;
import com.example.seoulcitytour.repository.GuideExpenseRepository;
import com.example.seoulcitytour.repository.GuideIncomeRepository;
import com.example.seoulcitytour.repository.GuideMonthLockRepository;
import com.example.seoulcitytour.repository.TourNameRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/guide-form")
@RequiredArgsConstructor
public class GuideFormController {

    private final GuideIncomeRepository    incomeRepository;
    // 👤 관리자가 가이드 화면 그대로 쓸 때 (X-View-As) – 평소엔 로그인한 본인
    private final com.example.seoulcitytour.service.GuideViewAs viewAs;
    private final com.example.seoulcitytour.service.GuideIncomeOptionService incomeOptions;
    private final com.example.seoulcitytour.repository.TourOptionRepository tourOptionRepository;
    private final GuideExpenseRepository   expenseRepository;
    private final GuideDailyFeeRepository  dailyFeeRepository;
    private final TourNameRepository       tourNameRepository;
    private final com.example.seoulcitytour.repository.GuideExpenseCategoryRepository expenseCategoryRepository;
    private final GuideMonthLockRepository lockRepository;

    private final com.example.seoulcitytour.service.GuideMonthLockService monthLock;
    private final com.example.seoulcitytour.service.GuideDailyMemoService dailyMemo;
    private final com.example.seoulcitytour.service.GuideDailyFeeOptionService feeOptions;

    // 잠금은 그 기록이 속한 달 기준 (body 의 date, 없으면 오늘)
    private boolean isLocked(Authentication auth, Map<String, Object> body) {
        return monthLock.isLocked(viewAs.who(auth), bodyDate(body));
    }
    private LocalDate bodyDate(Map<String, Object> body) {
        Object v = body.get("date");
        return (v != null && !v.toString().isBlank()) ? LocalDate.parse(v.toString()) : null;
    }
    // 수정: 원래 날짜의 달, 새 날짜의 달 둘 다 열려 있어야 함
    private boolean isLockedForUpdate(Authentication auth, LocalDate current, Map<String, Object> body) {
        LocalDate next = bodyDate(body);
        return monthLock.isLocked(viewAs.who(auth), current)
                || (next != null && monthLock.isLocked(viewAs.who(auth), next));
    }
    private ResponseEntity<?> lockedResponse() {
        return ResponseEntity.badRequest().body(Map.of("error", "잠긴 달이라 입력 · 수정할 수 없습니다."));
    }

    // ── 투어이름 ──
    @GetMapping("/expense-categories")
    public ResponseEntity<?> getExpenseCategories(
            @RequestParam(required = false) Long tourNameId,
            @RequestParam(required = false) String tourName) {
        if (tourName != null && !tourName.isBlank()) {
            var tour = tourNameRepository.findByName(tourName);
            if (tour.isPresent()) tourNameId = tour.get().getId();
        }
        var list = tourNameId != null
                ? expenseCategoryRepository.findByTourNameIdAndActiveTrueOrderByNameAsc(tourNameId)
                : expenseCategoryRepository.findByActiveTrueOrderByNameAsc();
        return ResponseEntity.ok(list.stream()
                .map(c -> Map.of("id", c.getId(), "name", c.getName(),
                        "tourNameId", c.getTourNameId() != null ? c.getTourNameId() : 0L,
                        "keywords", c.getKeywords() != null ? c.getKeywords() : ""))
                .toList());
    }

    // ── 고른 투어의 옵션 목록 ──
    @GetMapping("/tour-options")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-form') " +
            "or @tabPermissionService.hasAccess(authentication, 'guide-admin')")
    public ResponseEntity<?> getTourOptions(@RequestParam String tourName) {
        var tour = tourNameRepository.findByName(tourName);
        if (tour.isEmpty()) return ResponseEntity.ok(java.util.List.of());
        return ResponseEntity.ok(tourOptionRepository.findByTourNameIdOrderByNameAsc(tour.get().getId())
                .stream().map(o -> Map.of("id", o.getId(), "name", o.getName())).toList());
    }

    @GetMapping("/tour-names")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-form') " +
            "or @tabPermissionService.hasAccess(authentication, 'guide-admin')")
    public ResponseEntity<?> getTourNames() {
        return ResponseEntity.ok(tourNameRepository.findByActiveTrueOrderByNameAsc()
                .stream().map(t -> Map.of("id", t.getId(), "name", t.getName())).toList());
    }

    @PostMapping("/tour-names")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> addTourName(@RequestBody Map<String, String> body) {
        try {
            TourName t = new TourName();
            setField(t, "name", body.get("name").trim());
            setField(t, "active", true);
            tourNameRepository.save(t);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @DeleteMapping("/tour-names/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> deleteTourName(@PathVariable Long id) {
        try {
            TourName t = tourNameRepository.findById(id).orElseThrow();
            setField(t, "active", false);
            tourNameRepository.save(t);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 잠금 상태 ──
    @GetMapping("/lock-status")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> getLockStatus(Authentication auth,
                                           @RequestParam(required = false) Integer year,
                                           @RequestParam(required = false) Integer month) {
        boolean locked = (year != null && month != null)
                ? monthLock.isLocked(viewAs.who(auth), year, month)
                : monthLock.isLocked(viewAs.who(auth), (LocalDate) null);
        return ResponseEntity.ok(Map.of("locked", locked));
    }

    // ── 수입 조회 ──
    @GetMapping("/records")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> getRecords(Authentication auth,
                                        @RequestParam(required = false) Integer year,
                                        @RequestParam(required = false) Integer month) {
        LocalDate now = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        int y = year != null ? year : now.getYear();
        int mo = month != null ? month : now.getMonthValue();
        System.out.println("=== getRecords: username=" + viewAs.who(auth) + " year=" + y + " month=" + mo + " count=" + incomeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(viewAs.who(auth), y, mo).size());
        var list = incomeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(
                viewAs.who(auth), y, mo);
        var options = incomeOptions.byIncome(list);
        var optSum = incomeOptions.sumByIncome(list);
        return ResponseEntity.ok(list.stream().map(i -> {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id",                 i.getId());
            m.put("tourName",           i.getTourName());
            m.put("representativeName", i.getRepresentativeName() != null ? i.getRepresentativeName() : "");
            m.put("amount",             i.getAmount() != null ? i.getAmount() : 0L);
            m.put("headcount",          i.getHeadcount() != null ? i.getHeadcount() : 0);
            m.put("adult",              i.getAdult() != null ? i.getAdult() : 0);
            m.put("child",              i.getChild() != null ? i.getChild() : 0);
            m.put("childAmount",        i.getChildAmount() != null ? i.getChildAmount() : 0L);
            m.put("infant",             i.getInfant() != null ? i.getInfant() : 0);
            m.put("totalAmount",        i.getTotalAmount() != null ? i.getTotalAmount() : 0L);
            m.put("note",               i.getNote() != null ? i.getNote() : "");
            m.put("memo",               i.getMemo() != null ? i.getMemo() : "");
            m.put("paymentType",        i.getPaymentType());
            m.put("optionCash",         i.getOptionCash() != null ? i.getOptionCash() : 0L);
            m.put("optionCard",         i.getOptionCard() != null ? i.getOptionCard() : 0L);
            m.put("cashIn",             com.example.seoulcitytour.service.GuideIncomeMoney.cash(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE)));
            m.put("cardIn",             com.example.seoulcitytour.service.GuideIncomeMoney.card(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE)));
            m.put("options",            options.getOrDefault(i.getId(), java.util.List.of()));
            m.put("cashAmount",         i.getCashAmount() != null ? i.getCashAmount() : 0L);
            m.put("cardAmount",         i.getCardAmount() != null ? i.getCardAmount() : 0L);
            m.put("date",               i.getDate() != null ? i.getDate().toString() : "");
            return m;
        }).toList());
    }

    // ── 수입 추가 ──
    @PostMapping("/records")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> addRecord(@RequestBody Map<String, Object> body, Authentication auth) {
        if (isLocked(auth, body)) return lockedResponse();
        try {
            LocalDate date = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
            long amount    = parseL(body, "amount");
            int headcount  = parseI(body, "headcount");
            String payType = (String) body.get("paymentType");

            String dateStr = (String) body.get("date");
            LocalDate incomeDate = (dateStr != null && !dateStr.isBlank())
                    ? LocalDate.parse(dateStr)
                    : LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));

            GuideIncome income = new GuideIncome();
            setField(income, "guideUsername",      viewAs.who(auth));
            setField(income, "tourName",           (String) body.get("tourName"));
            setField(income, "representativeName", body.getOrDefault("representativeName", ""));
            setField(income, "paymentType",        payType);
            setField(income, "date",               incomeDate);
            setField(income, "year",               incomeDate.getYear());
            setField(income, "month",              incomeDate.getMonthValue());
            setField(income, "locked",             false);
            int  adult       = parseI(body, "adult");
            int  child       = parseI(body, "child");
            long childAmount = parseL(body, "childAmount");
            int  infant      = parseI(body, "infant");
            if (adult > 0 || child > 0 || infant > 0) headcount = adult + child + infant;

            if ("그외-교차".equals(payType)) {
                long cashAmt = parseL(body, "cashAmount");
                long cardAmt = parseL(body, "cardAmount");
                setField(income, "cashAmount",  cashAmt);
                setField(income, "cardAmount",  cardAmt);
                setField(income, "amount",      0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "childAmount", childAmount);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", cashAmt + cardAmt);
            } else if ("완불".equals(payType) || "그외".equals(payType)) {
                setField(income, "amount",      0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "childAmount", 0L);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", 0L);
            } else {
                long totalAmt = com.example.seoulcitytour.service.GuideIncomeCalc.total((String) body.get("tourName"), amount, adult, childAmount, child);
                setField(income, "amount",      amount);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "childAmount", childAmount);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", totalAmt);
            }
            setField(income, "note", body.getOrDefault("note", ""));
            setField(income, "memo", body.getOrDefault("memo", ""));
            incomeOptions.save(income, body);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    // ── 완불 수입 추가 (대표자 여러 명, 사람마다 한 건 · 전부 저장되거나 전부 안 됨) ──
    @PostMapping("/records/wanbul")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> addWanbulRecords(@RequestBody Map<String, Object> body, Authentication auth) {
        if (isLocked(auth, body)) return lockedResponse();
        try {
            incomeOptions.saveWanbul(viewAs.who(auth), body);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    // ── 수입 수정 ──
    @PutMapping("/records/{id}")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> updateRecord(@PathVariable Long id,
                                          @RequestBody Map<String, Object> body,
                                          Authentication auth) {
        try {
            GuideIncome income = incomeRepository.findById(id).orElseThrow();
            if (!income.getGuideUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "본인 항목만 수정 가능합니다."));
            if (isLockedForUpdate(auth, income.getDate(), body)) return lockedResponse();

            long amount      = parseL(body, "amount");
            long childAmount = parseL(body, "childAmount");
            int  headcount   = parseI(body, "headcount");
            int  adult       = parseI(body, "adult");
            int  child       = parseI(body, "child");
            int  infant      = parseI(body, "infant");
            String payType   = (String) body.get("paymentType");
            if (adult > 0 || child > 0 || infant > 0) headcount = adult + child + infant;

            String dateStr2 = (String) body.get("date");
            if (dateStr2 != null && !dateStr2.isBlank()) {
                LocalDate newDate = LocalDate.parse(dateStr2);
                setField(income, "date",  newDate);
                setField(income, "year",  newDate.getYear());
                setField(income, "month", newDate.getMonthValue());
            }
            setField(income, "tourName",           (String) body.get("tourName"));
            setField(income, "representativeName", body.getOrDefault("representativeName", ""));
            setField(income, "paymentType",        payType);
            if ("그외-교차".equals(payType)) {
                long cashAmt = parseL(body, "cashAmount");
                long cardAmt = parseL(body, "cardAmount");
                setField(income, "cashAmount",  cashAmt);
                setField(income, "cardAmount",  cardAmt);
                setField(income, "amount",      0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "childAmount", childAmount);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", cashAmt + cardAmt);
            } else if ("완불".equals(payType) || "그외".equals(payType)) {
                setField(income, "amount",      0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "childAmount", 0L);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", 0L);
            } else {
                long totalAmt = com.example.seoulcitytour.service.GuideIncomeCalc.total((String) body.get("tourName"), amount, adult, childAmount, child);
                setField(income, "amount",      amount);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "childAmount", childAmount);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", totalAmt);
            }
            setField(income, "note", body.getOrDefault("note", ""));
            setField(income, "memo", body.getOrDefault("memo", ""));
            incomeOptions.save(income, body);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "수정 실패: " + e.getMessage())); }
    }

    // ── 수입 삭제 ──
    @DeleteMapping("/records/{id}")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> deleteRecord(@PathVariable Long id, Authentication auth) {
        try {
            GuideIncome i = incomeRepository.findById(id).orElseThrow();
            if (!i.getGuideUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "본인 항목만 삭제 가능합니다."));
            if (monthLock.isLocked(viewAs.who(auth), i.getDate())) return lockedResponse();
            incomeOptions.delete(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 지출 조회 ──
    @GetMapping("/expense")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> getExpense(Authentication auth,
                                        @RequestParam(required = false) Integer year,
                                        @RequestParam(required = false) Integer month) {
        LocalDate now = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        int y = year != null ? year : now.getYear();
        int mo = month != null ? month : now.getMonthValue();
        var list = expenseRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(
                viewAs.who(auth), y, mo);
        return ResponseEntity.ok(list.stream().map(e -> {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id",          e.getId());
            m.put("tourName",    e.getTourName() != null ? e.getTourName() : "");
            m.put("expenseType", e.getExpenseType());
            m.put("amount",      e.getAmount());
            m.put("headcount",   e.getHeadcount() != null ? e.getHeadcount() : 0);
            m.put("totalAmount", e.getTotalAmount() != null ? e.getTotalAmount() : 0L);
            m.put("paymentType", e.getPaymentType());
            m.put("memo",        e.getMemo() != null ? e.getMemo() : "");
            m.put("date",        e.getDate().toString());
            com.example.seoulcitytour.service.GuideExpenseCountCheck.put(m, e);
            return m;
        }).toList());
    }

    // ── 지출 추가 ──
    @PostMapping("/expense")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> addExpense(@RequestBody Map<String, Object> body, Authentication auth) {
        if (isLocked(auth, body)) return lockedResponse();
        String missing = com.example.seoulcitytour.service.GuideExpenseCheck.error(body);
        if (missing != null) return ResponseEntity.badRequest().body(Map.of("error", missing));
        try {
            String dateStr = (String) body.get("date");
            LocalDate date = (dateStr != null && !dateStr.isBlank())
                    ? LocalDate.parse(dateStr)
                    : LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
            long amount    = parseL(body, "amount");
            int headcount  = parseI(body, "headcount");

            GuideExpense expense = new GuideExpense();
            setField(expense, "guideUsername", viewAs.who(auth));
            setField(expense, "tourName",      body.getOrDefault("tourName", ""));
            setField(expense, "expenseType",   (String) body.get("expenseType"));
            setField(expense, "amount",        amount);
            setField(expense, "headcount",     headcount);
            setField(expense, "totalAmount",   amount * headcount);
            setField(expense, "paymentType",   (String) body.get("paymentType"));
            setField(expense, "memo",          body.getOrDefault("memo", ""));
            setField(expense, "date",          date);
            setField(expense, "year",          date.getYear());
            setField(expense, "month",         date.getMonthValue());
            setField(expense, "locked",        false);
            com.example.seoulcitytour.service.GuideExpenseCountCheck.apply(expense, true, amount, headcount, body, auth.getName());
            expenseRepository.save(expense);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    // ── 지출 수정 ──
    @PutMapping("/expense/{id}")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> updateExpense(@PathVariable Long id,
                                           @RequestBody Map<String, Object> body,
                                           Authentication auth) {
        String missing = com.example.seoulcitytour.service.GuideExpenseCheck.error(body);
        if (missing != null) return ResponseEntity.badRequest().body(Map.of("error", missing));
        try {
            GuideExpense expense = expenseRepository.findById(id).orElseThrow();
            if (!expense.getGuideUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "본인 항목만 수정 가능합니다."));
            if (isLockedForUpdate(auth, expense.getDate(), body)) return lockedResponse();

            long amount   = parseL(body, "amount");
            int headcount = parseI(body, "headcount");
            com.example.seoulcitytour.service.GuideExpenseCountCheck.apply(expense, false, amount, headcount, body, auth.getName());
            setField(expense, "tourName",     body.getOrDefault("tourName", ""));
            setField(expense, "expenseType",  (String) body.get("expenseType"));
            setField(expense, "amount",       amount);
            setField(expense, "headcount",    headcount);
            setField(expense, "totalAmount",  amount * headcount);
            setField(expense, "paymentType",  (String) body.get("paymentType"));
            setField(expense, "memo",         body.getOrDefault("memo", ""));
            expenseRepository.save(expense);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "수정 실패: " + e.getMessage())); }
    }

    // ── 🔁 지출 금액 · 인원 "맞아요" (제대로 적었다고 확인) ──
    @PutMapping("/expense/{id}/count-checked")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> checkExpenseCount(@PathVariable Long id, Authentication auth) {
        try {
            GuideExpense e = expenseRepository.findById(id).orElseThrow();
            if (!e.getGuideUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "본인 항목만 확인할 수 있습니다."));
            if (monthLock.isLocked(viewAs.who(auth), e.getDate())) return lockedResponse();
            com.example.seoulcitytour.service.GuideExpenseCountCheck.mark(e, auth.getName());
            expenseRepository.save(e);
            return ResponseEntity.ok(Map.of("message", "확인했어요."));
        } catch (Exception ex) { return ResponseEntity.badRequest().body(Map.of("error", "확인 실패: " + ex.getMessage())); }
    }

    // ── 지출 삭제 ──
    @DeleteMapping("/expense/{id}")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> deleteExpense(@PathVariable Long id, Authentication auth) {
        try {
            GuideExpense e = expenseRepository.findById(id).orElseThrow();
            if (!e.getGuideUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "본인 항목만 삭제 가능합니다."));
            if (monthLock.isLocked(viewAs.who(auth), e.getDate())) return lockedResponse();
            expenseRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 고를 수 있는 일비 옵션 ──
    @GetMapping("/daily-fee-options")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-form') " +
            "or @tabPermissionService.hasAccess(authentication, 'guide-admin')")
    public ResponseEntity<?> getDailyFeeOptions() {
        return ResponseEntity.ok(feeOptions.list());
    }

    // ── 일비 조회 ──
    @GetMapping("/daily-fee")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> getDailyFee(Authentication auth,
                                         @RequestParam(required = false) Integer year,
                                         @RequestParam(required = false) Integer month) {
        LocalDate now = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        int y = year != null ? year : now.getYear();
        int mo = month != null ? month : now.getMonthValue();
        var list = dailyFeeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(
                viewAs.who(auth), y, mo);
        return ResponseEntity.ok(list.stream().map(d -> Map.of(
                "id",     d.getId(),
                "amount", d.getAmount(),
                "date",   d.getDate().toString(),
                "options", com.example.seoulcitytour.service.GuideDailyFeeOptionService.toList(d.getFeeOptions())
        )).toList());
    }

    // ── 일비 추가 ──
    @PostMapping("/daily-fee")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> addDailyFee(@RequestBody Map<String, Object> body, Authentication auth) {
        if (isLocked(auth, body)) return lockedResponse();
        try {
            LocalDate date = LocalDate.parse((String) body.get("date"));
            GuideDailyFee fee = new GuideDailyFee();
            setField(fee, "guideUsername", viewAs.who(auth));
            setField(fee, "amount",        parseL(body, "amount"));
            setField(fee, "feeOptions",    com.example.seoulcitytour.service.GuideDailyFeeOptionService.toColumn(body.get("options")));
            setField(fee, "date",          date);
            setField(fee, "year",          date.getYear());
            setField(fee, "month",         date.getMonthValue());
            setField(fee, "locked",        false);
            dailyFeeRepository.save(fee);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    // ── 일비 수정 ──
    @PutMapping("/daily-fee/{id}")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> updateDailyFee(@PathVariable Long id,
                                            @RequestBody Map<String, Object> body,
                                            Authentication auth) {
        try {
            GuideDailyFee fee = dailyFeeRepository.findById(id).orElseThrow();
            if (!fee.getGuideUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "본인 항목만 수정 가능합니다."));
            if (isLockedForUpdate(auth, fee.getDate(), body)) return lockedResponse();
            LocalDate date = LocalDate.parse((String) body.get("date"));
            setField(fee, "amount", parseL(body, "amount"));
            // 예전 화면은 options 를 안 보냄 → 있던 옵션 그대로
            if (body.containsKey("options")) setField(fee, "feeOptions", com.example.seoulcitytour.service.GuideDailyFeeOptionService.toColumn(body.get("options")));
            setField(fee, "date",   date);
            setField(fee, "year",   date.getYear());
            setField(fee, "month",  date.getMonthValue());
            dailyFeeRepository.save(fee);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "수정 실패: " + e.getMessage())); }
    }

    // ── 일비 삭제 ──
    @DeleteMapping("/daily-fee/{id}")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> deleteDailyFee(@PathVariable Long id, Authentication auth) {
        try {
            GuideDailyFee d = dailyFeeRepository.findById(id).orElseThrow();
            if (!d.getGuideUsername().equals(viewAs.who(auth)))
                return ResponseEntity.status(403).body(Map.of("error", "본인 항목만 삭제 가능합니다."));
            if (monthLock.isLocked(viewAs.who(auth), d.getDate())) return lockedResponse();
            dailyFeeRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 하루 비고 (한 달치 조회 / 하루 저장 – 비워서 저장하면 지움) ──
    @GetMapping("/daily-memo")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> getDailyMemo(Authentication auth,
                                          @RequestParam Integer year, @RequestParam Integer month) {
        return ResponseEntity.ok(dailyMemo.month(viewAs.who(auth), year, month));
    }

    @PutMapping("/daily-memo")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> saveDailyMemo(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            LocalDate date = LocalDate.parse((String) body.get("date"));
            if (monthLock.isLocked(viewAs.who(auth), date)) return lockedResponse();
            dailyMemo.save(viewAs.who(auth), date, body.get("memo"));
            return ResponseEntity.ok(Map.of("message", "저장되었습니다."));
        } catch (IllegalArgumentException e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "비고 저장 실패")); }
    }

    // 금액 · 인원 – 음수는 거절 (음수 수입으로 현금 합계를 줄이지 못하게)
    private long parseL(Map<String, Object> body, String key) {
        Object v = body.get(key);
        long n = (v != null && !v.toString().isBlank()) ? Long.parseLong(v.toString()) : 0L;
        if (n < 0) throw new IllegalArgumentException("금액 · 인원은 0 이상으로 입력해주세요.");
        return n;
    }
    private int parseI(Map<String, Object> body, String key) {
        Object v = body.get(key);
        int n = (v != null && !v.toString().isBlank()) ? Integer.parseInt(v.toString()) : 0;
        if (n < 0) throw new IllegalArgumentException("금액 · 인원은 0 이상으로 입력해주세요.");
        return n;
    }
    private void setField(Object obj, String fieldName, Object value) throws Exception {
        Field field = obj.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(obj, value);
    }
    // ── 통계 ──
    // 📊 내 통계 – 본인 것만 (대신 보기면 그 가이드). username 은 예전 호출 호환용으로 받기만 하고 안 씀
    @GetMapping("/stats")
    @PreAuthorize("@guideViewAs.allowed(authentication)")
    public ResponseEntity<?> getStats(
            Authentication auth,
            @RequestParam(name = "username", required = false) String ignoredUsername,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {
        String username = viewAs.who(auth);

        var incomes = incomeRepository.findByGuideUsernameAndYearAndMonth(username,
                year != null ? year : LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getYear(),
                month != null ? month : LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getMonthValue());

        var expenses = expenseRepository.findByGuideUsernameAndYearAndMonth(username,
                year != null ? year : LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getYear(),
                month != null ? month : LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getMonthValue());

        var optSum = incomeOptions.sumByIncome(incomes);   // 인삼 · 책 옵션만 빼고 (옵션별 통계에서 따로)
        // 투어별 통계
        java.util.Map<String, java.util.Map<String, Object>> tourStats = new java.util.LinkedHashMap<>();
        for (var i : incomes) {
            tourStats.computeIfAbsent(i.getTourName(), k -> {
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("tourName", k); m.put("count", 0); m.put("totalAdult", 0);
                m.put("totalChild", 0); m.put("totalInfant", 0); m.put("totalAmount", 0L);
                return m;
            });
            var t = tourStats.get(i.getTourName());
            t.put("count", (int) t.get("count") + 1);
            t.put("totalAdult", (int) t.get("totalAdult") + (i.getAdult() != null ? i.getAdult() : 0));
            t.put("totalChild", (int) t.get("totalChild") + (i.getChild() != null ? i.getChild() : 0));
            t.put("totalInfant", (int) t.get("totalInfant") + (i.getInfant() != null ? i.getInfant() : 0));
            t.put("totalAmount", (long) t.get("totalAmount") + com.example.seoulcitytour.service.GuideIncomeMoney.tour(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE)));
        }

        // 결제수단별 합계
        long cashTotal = incomes.stream().mapToLong(i -> com.example.seoulcitytour.service.GuideIncomeMoney.cash(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE))).sum();
        long cardTotal = incomes.stream().mapToLong(i -> com.example.seoulcitytour.service.GuideIncomeMoney.card(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE))).sum();
        long wanbul = incomes.stream().filter(i -> "완불".equals(i.getPaymentType()))
                .mapToLong(i -> com.example.seoulcitytour.service.GuideIncomeMoney.tour(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE))).sum();
        long totalIncome = incomes.stream().mapToLong(i -> com.example.seoulcitytour.service.GuideIncomeMoney.tour(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE))).sum();
        long totalExpense = expenses.stream().mapToLong(e -> e.getTotalAmount() != null ? e.getTotalAmount() : 0L).sum();
        int totalAdult = incomes.stream().mapToInt(i -> i.getAdult() != null ? i.getAdult() : 0).sum();
        int totalChild = incomes.stream().mapToInt(i -> i.getChild() != null ? i.getChild() : 0).sum();
        int totalInfant = incomes.stream().mapToInt(i -> i.getInfant() != null ? i.getInfant() : 0).sum();

        // 일비 목록
        int y2 = year != null ? year : LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getYear();
        int m2 = month != null ? month : LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getMonthValue();
        var dailyFees = dailyFeeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(username, y2, m2);
        var dailyFeeList = dailyFees.stream().map(d -> java.util.Map.of(
                "date", d.getDate().toString(),
                "amount", d.getAmount(),
                "options", com.example.seoulcitytour.service.GuideDailyFeeOptionService.toList(d.getFeeOptions())
        )).toList();

        // 지출 목록
        var expenseList = expenses.stream().map(e -> {
            java.util.Map<String, Object> em = new java.util.LinkedHashMap<>();
            em.put("date",        e.getDate().toString());
            em.put("tourName",    e.getTourName() != null ? e.getTourName() : "");
            em.put("expenseType", e.getExpenseType());
            em.put("paymentType", e.getPaymentType());
            em.put("amount",      e.getAmount() != null ? e.getAmount() : 0L);
            em.put("headcount",   e.getHeadcount() != null ? e.getHeadcount() : 0);
            em.put("totalAmount", e.getTotalAmount() != null ? e.getTotalAmount() : 0L);
            return em;
        }).toList();

        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("totalTours", incomes.size());
        result.put("totalAdult", totalAdult);
        result.put("totalChild", totalChild);
        result.put("totalInfant", totalInfant);
        result.put("totalIncome", totalIncome);
        result.put("cashTotal", cashTotal);
        result.put("cardTotal", cardTotal);
        result.put("wanbul", wanbul);
        result.put("totalExpense", totalExpense);
        result.put("netIncome", totalIncome - totalExpense);
        result.put("tourStats", tourStats.values());
        result.put("dailyFees", dailyFeeList);
        result.put("expenseList", expenseList);
        return ResponseEntity.ok(result);
    }
}