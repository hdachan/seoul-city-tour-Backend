package com.example.seoulcitytour.controller;

import com.example.seoulcitytour.entity.GuideDailyFee;
import com.example.seoulcitytour.entity.GuideExpense;
import com.example.seoulcitytour.entity.GuideIncome;
import com.example.seoulcitytour.entity.GuideMonthLock;
import com.example.seoulcitytour.repository.GuideDailyFeeRepository;
import com.example.seoulcitytour.repository.GuideExpenseRepository;
import com.example.seoulcitytour.repository.GuideIncomeRepository;
import com.example.seoulcitytour.repository.GuideMonthLockRepository;
import com.example.seoulcitytour.repository.TourNameRepository;
import com.example.seoulcitytour.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.Map;

@RestController
@RequestMapping("/api/guide-admin")
@PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-admin')")
@RequiredArgsConstructor
public class GuideFormAdminController {

    private final UserRepository           userRepository;
    private final GuideIncomeRepository    incomeRepository;
    private final com.example.seoulcitytour.service.GuideIncomeOptionService incomeOptions;
    private final com.example.seoulcitytour.repository.TourOptionRepository tourOptionRepository;
    private final com.example.seoulcitytour.repository.GuideIncomeOptionRepository incomeOptionRepository;
    private final GuideExpenseRepository   expenseRepository;
    private final GuideDailyFeeRepository  dailyFeeRepository;
    private final GuideMonthLockRepository lockRepository;
    private final com.example.seoulcitytour.service.GuideMonthLockService monthLock;
    private final com.example.seoulcitytour.service.GuideDailyMemoService dailyMemo;
    private final com.example.seoulcitytour.service.GuideDailyFeeOptionService feeOptions;
    private final TourNameRepository       tourNameRepository;
    private final com.example.seoulcitytour.repository.GuideExpenseCategoryRepository expenseCategoryRepository;

    // ── 가이드 목록 (active=true만) ──
    @GetMapping("/guides")
    public ResponseEntity<?> getGuides() {
        return ResponseEntity.ok(userRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(u -> "ROLE_GUIDE".equals(u.getRole()))
                .filter(u -> !u.isResigned())
                .map(u -> Map.of(
                        "username", u.getUsername(),
                        "name",     u.getName() != null ? u.getName() : u.getUsername()
                )).toList());
    }

    // ── 투어이름 목록 (guide-admin 에서도 접근 가능) ──
    @GetMapping("/tour-names")
    public ResponseEntity<?> getTourNames() {
        return ResponseEntity.ok(tourNameRepository.findByActiveTrueOrderByNameAsc().stream()
                .map(t -> Map.of("id", t.getId(), "name", t.getName()))
                .toList());
    }

    @GetMapping("/tour-names/all")
    public ResponseEntity<?> getAllTourNames() {
        return ResponseEntity.ok(tourNameRepository.findAll().stream()
                .filter(t -> t.getActive())
                .sorted((a, b) -> a.getName().compareTo(b.getName()))
                .map(t -> Map.of("id", t.getId(), "name", t.getName()))
                .toList());
    }

    @PostMapping("/tour-names")
    public ResponseEntity<?> addTourName(@RequestBody Map<String, Object> body) {
        try {
            String name = ((String) body.get("name")).trim();
            if (name.isBlank())
                return ResponseEntity.badRequest().body(Map.of("error", "이름을 입력해주세요."));
            if (tourNameRepository.existsByName(name))
                return ResponseEntity.badRequest().body(Map.of("error", "이미 존재하는 투어입니다."));
            com.example.seoulcitytour.entity.TourName t = new com.example.seoulcitytour.entity.TourName();
            setField(t, "name",   name);
            setField(t, "active", true);
            tourNameRepository.save(t);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 투어 옵션 ──
    @GetMapping("/tour-options")
    public ResponseEntity<?> getTourOptions(@RequestParam Long tourNameId) {
        return ResponseEntity.ok(tourOptionRepository.findByTourNameIdOrderByNameAsc(tourNameId).stream()
                .map(o -> Map.of("id", o.getId(), "name", o.getName()))
                .toList());
    }

    @PostMapping("/tour-options")
    public ResponseEntity<?> addTourOption(@RequestBody Map<String, Object> body) {
        try {
            String name = body.get("name") != null ? body.get("name").toString().trim() : "";
            Long tourNameId = Long.parseLong(body.get("tourNameId").toString());
            if (name.isBlank()) return ResponseEntity.badRequest().body(Map.of("error", "이름을 입력해주세요."));
            if (!tourNameRepository.existsById(tourNameId)) return ResponseEntity.badRequest().body(Map.of("error", "투어를 찾을 수 없습니다."));
            if (tourOptionRepository.existsByNameAndTourNameId(name, tourNameId))
                return ResponseEntity.badRequest().body(Map.of("error", "이미 존재하는 옵션입니다."));
            tourOptionRepository.save(new com.example.seoulcitytour.entity.TourOption(name, tourNameId));
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @DeleteMapping("/tour-options/{id}")
    public ResponseEntity<?> deleteTourOption(@PathVariable Long id) {
        try {
            tourOptionRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @DeleteMapping("/tour-names/{id}")
    public ResponseEntity<?> deleteTourName(@PathVariable Long id) {
        try {
            tourOptionRepository.deleteByTourNameId(id);
            tourNameRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 월별 입력 현황 요약 (카드뷰 - active=true만) ──
    @GetMapping("/summary")
    public ResponseEntity<?> getSummary(@RequestParam Integer year, @RequestParam Integer month) {
        var guides = userRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(u -> "ROLE_GUIDE".equals(u.getRole()))
                .filter(u -> u.workedIn(year, month))   // 퇴사자는 퇴사한 달까지만
                .toList();

        var result = guides.stream().map(g -> {
            int incomeCount   = incomeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(g.getUsername(), year, month).size();
            int expenseCount  = expenseRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(g.getUsername(), year, month).size();
            int dailyFeeCount = dailyFeeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(g.getUsername(), year, month).size();
            boolean locked    = monthLock.isLocked(g.getUsername(), year, month);
            return Map.of(
                    "username",      g.getUsername(),
                    "name",          g.getName() != null ? g.getName() : g.getUsername(),
                    "incomeCount",   incomeCount,
                    "expenseCount",  expenseCount,
                    "dailyFeeCount", dailyFeeCount,
                    "hasData",       (incomeCount + expenseCount + dailyFeeCount) > 0,
                    "locked",        locked,
                    "resignedAt",    g.getResignedAt() != null ? g.getResignedAt().toString() : ""
            );
        }).toList();

        return ResponseEntity.ok(result);
    }

    // ── 잠금 상태 ──
    @GetMapping("/lock-status")
    public ResponseEntity<?> getLockStatus(@RequestParam String guideUsername,
                                           @RequestParam Integer year,
                                           @RequestParam Integer month) {
        boolean locked = monthLock.isLocked(guideUsername, year, month);
        return ResponseEntity.ok(Map.of("locked", locked));
    }

    // ── 월 잠금 토글 ──
    @PostMapping("/lock")
    public ResponseEntity<?> toggleLock(@RequestBody Map<String, Object> body) {
        try {
            String  guideUsername = (String)  body.get("guideUsername");
            Integer year          = (Integer) body.get("year");
            Integer month         = (Integer) body.get("month");
            Boolean locked        = (Boolean) body.get("locked");

            GuideMonthLock lock = lockRepository
                    .findByGuideUsernameAndYearAndMonth(guideUsername, year, month)
                    .orElse(new GuideMonthLock());
            setField(lock, "guideUsername", guideUsername);
            setField(lock, "year",          year);
            setField(lock, "month",         month);
            setField(lock, "locked",        locked);
            lockRepository.save(lock);
            return ResponseEntity.ok(Map.of("locked", locked));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 수입 조회 ──
    @GetMapping("/income")
    public ResponseEntity<?> getIncome(@RequestParam String guideUsername,
                                       @RequestParam Integer year, @RequestParam Integer month) {
        var list = incomeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(guideUsername, year, month);
        var options = incomeOptions.byIncome(list);
        var optSum = incomeOptions.sumByIncome(list);
        return ResponseEntity.ok(list.stream().map(i -> incomeRow(i, options, optSum)).toList());
    }

    // 수입 한 줄 (정산관리 · 🔎 가이드 상세 통계 공용)
    private java.util.Map<String, Object> incomeRow(GuideIncome i,
                                                    java.util.Map<Long, java.util.List<java.util.Map<String, Object>>> options,
                                                    java.util.Map<Long, com.example.seoulcitytour.service.GuideIncomeMoney.Opt> optSum) {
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
        m.put("date",               i.getDate().toString());
        return m;
    }

    // ── 수입 추가 ──
    @PostMapping("/income")
    public ResponseEntity<?> addIncome(@RequestBody Map<String, Object> body) {
        try {
            String    guideUsername = (String) body.get("guideUsername");
            long      amount        = parseL(body, "amount");
            long      childAmount   = parseL(body, "childAmount");
            int       headcount     = parseI(body, "headcount");
            int       adult         = parseI(body, "adult");
            int       child         = parseI(body, "child");
            int       infant        = parseI(body, "infant");
            if (adult > 0 || child > 0 || infant > 0) headcount = adult + child + infant;
            String    payType       = (String) body.get("paymentType");

            String dateStr = (String) body.get("date");
            LocalDate date = (dateStr != null && !dateStr.isBlank())
                    ? LocalDate.parse(dateStr)
                    : LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));

            GuideIncome income = new GuideIncome();
            setField(income, "guideUsername",      guideUsername);
            setField(income, "tourName",           (String) body.get("tourName"));
            setField(income, "representativeName", body.getOrDefault("representativeName", ""));
            setField(income, "paymentType",        payType);
            setField(income, "date",               date);
            setField(income, "year",               date.getYear());
            setField(income, "month",              date.getMonthValue());
            setField(income, "locked",             false);
            setField(income, "note",               body.getOrDefault("note", ""));
            setField(income, "memo",               body.getOrDefault("memo", ""));
            if ("그외-교차".equals(payType)) {
                long cashAmt = parseL(body, "cashAmount");
                long cardAmt = parseL(body, "cardAmount");
                setField(income, "cashAmount",  cashAmt);
                setField(income, "cardAmount",  cardAmt);
                setField(income, "amount",      0L);
                setField(income, "childAmount", 0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", cashAmt + cardAmt);
            } else if ("완불".equals(payType) || "그외".equals(payType)) {
                setField(income, "amount",      0L);
                setField(income, "childAmount", 0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", 0L);
            } else {
                long totalAmt = com.example.seoulcitytour.service.GuideIncomeCalc.total((String) body.get("tourName"), amount, adult, childAmount, child);
                setField(income, "amount",      amount);
                setField(income, "childAmount", childAmount);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", totalAmt);
            }
            incomeOptions.save(income, body);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다.", "id", income.getId()));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    // ── 완불 수입 추가 (대표자 여러 명, 사람마다 한 건 · 전부 저장되거나 전부 안 됨) ──
    @PostMapping("/income/wanbul")
    public ResponseEntity<?> addWanbulIncome(@RequestBody Map<String, Object> body) {
        try {
            incomeOptions.saveWanbul((String) body.get("guideUsername"), body);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    // ── 수입 수정 ──
    @PutMapping("/income/{id}")
    public ResponseEntity<?> updateIncome(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        try {
            GuideIncome income = incomeRepository.findById(id).orElseThrow();
            long   amount      = parseL(body, "amount");
            long   childAmount = parseL(body, "childAmount");
            int    headcount   = parseI(body, "headcount");
            int    adult       = parseI(body, "adult");
            int    child       = parseI(body, "child");
            int    infant      = parseI(body, "infant");
            if (adult > 0 || child > 0 || infant > 0) headcount = adult + child + infant;
            String payType     = (String) body.get("paymentType");
            String dateStr2    = (String) body.get("date");
            if (dateStr2 != null && !dateStr2.isBlank()) {
                LocalDate newDate = LocalDate.parse(dateStr2);
                setField(income, "date",  newDate);
                setField(income, "year",  newDate.getYear());
                setField(income, "month", newDate.getMonthValue());
            }
            setField(income, "tourName",           (String) body.get("tourName"));
            setField(income, "representativeName", body.getOrDefault("representativeName", ""));
            setField(income, "paymentType",        payType);
            setField(income, "note",               body.getOrDefault("note", ""));
            setField(income, "memo",               body.getOrDefault("memo", ""));
            if ("그외-교차".equals(payType)) {
                long cashAmt = parseL(body, "cashAmount");
                long cardAmt = parseL(body, "cardAmount");
                setField(income, "cashAmount",  cashAmt);
                setField(income, "cardAmount",  cardAmt);
                setField(income, "amount",      0L);
                setField(income, "childAmount", 0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", cashAmt + cardAmt);
            } else if ("완불".equals(payType) || "그외".equals(payType)) {
                setField(income, "amount",      0L);
                setField(income, "childAmount", 0L);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", 0L);
            } else {
                long totalAmt = com.example.seoulcitytour.service.GuideIncomeCalc.total((String) body.get("tourName"), amount, adult, childAmount, child);
                setField(income, "amount",      amount);
                setField(income, "childAmount", childAmount);
                setField(income, "headcount",   headcount);
                setField(income, "adult",       adult);
                setField(income, "child",       child);
                setField(income, "infant",      infant);
                setField(income, "totalAmount", totalAmt);
            }
            incomeOptions.save(income, body);
            return ResponseEntity.ok(Map.of("message", "수정되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "수정 실패: " + e.getMessage())); }
    }

    // ── 수입 삭제 ──
    @DeleteMapping("/income/{id}")
    public ResponseEntity<?> deleteIncome(@PathVariable Long id) {
        incomeOptions.delete(id);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }

    // ── 지출 카테고리 조회 ──
    @GetMapping("/expense-categories")
    public ResponseEntity<?> getExpenseCategories(@RequestParam(required = false) Long tourNameId) {
        var list = tourNameId != null
                ? expenseCategoryRepository.findByTourNameIdAndActiveTrueOrderByNameAsc(tourNameId)
                : expenseCategoryRepository.findByActiveTrueOrderByNameAsc();
        return ResponseEntity.ok(list.stream()
                .map(c -> Map.of("id", c.getId(), "name", c.getName(),
                        "tourNameId", c.getTourNameId() != null ? c.getTourNameId() : 0L,
                        "keywords", c.getKeywords() != null ? c.getKeywords() : ""))
                .toList());
    }

    // 찾는 말 정리: 쉼표 · 줄바꿈으로 나누고, 앞뒤 공백 · 빈 칸 · 중복 제거. 한 말 20자, 최대 30개
    static String cleanKeywords(Object raw) {
        if (raw == null) return null;
        var set = new java.util.LinkedHashSet<String>();
        for (String w : raw.toString().split("[,，\\n]")) {
            String t = w.trim();
            if (t.isEmpty()) continue;
            if (t.length() > 20) throw new IllegalArgumentException("찾는 말은 한 개에 20자까지예요: " + t);
            set.add(t);
        }
        if (set.size() > 30) throw new IllegalArgumentException("찾는 말은 30개까지 넣을 수 있어요.");
        return set.isEmpty() ? null : String.join(", ", set);
    }

    // ── 지출 카테고리 찾는 말 수정 (sameName=true면 다른 투어의 같은 이름 항목에도 똑같이) ──
    @PutMapping("/expense-categories/{id}/keywords")
    public ResponseEntity<?> updateExpenseKeywords(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        try {
            var cat = expenseCategoryRepository.findById(id).orElse(null);
            if (cat == null) return ResponseEntity.badRequest().body(Map.of("error", "없는 항목이에요."));
            String keywords = cleanKeywords(body.get("keywords"));
            boolean sameName = Boolean.TRUE.equals(body.get("sameName"));
            var targets = sameName
                    ? expenseCategoryRepository.findByActiveTrueOrderByNameAsc().stream()
                        .filter(c -> c.getName().equals(cat.getName())).toList()
                    : java.util.List.of(cat);
            for (var c : targets) {
                setField(c, "keywords", keywords);
                expenseCategoryRepository.save(c);
            }
            return ResponseEntity.ok(Map.of("message", "저장했어요.", "count", targets.size()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @PostMapping("/expense-categories")
    public ResponseEntity<?> addExpenseCategory(@RequestBody Map<String, Object> body) {
        try {
            String name = ((String) body.get("name")).trim();
            Long tourNameId = body.get("tourNameId") != null ? Long.parseLong(body.get("tourNameId").toString()) : null;
            if (name.isBlank()) return ResponseEntity.badRequest().body(Map.of("error", "이름을 입력해주세요."));
            if (tourNameId != null && expenseCategoryRepository.existsByNameAndTourNameId(name, tourNameId))
                return ResponseEntity.badRequest().body(Map.of("error", "이미 존재하는 카테고리입니다."));
            var cat = new com.example.seoulcitytour.entity.GuideExpenseCategory();
            setField(cat, "name", name);
            setField(cat, "tourNameId", tourNameId);
            setField(cat, "active", true);
            setField(cat, "keywords", cleanKeywords(body.get("keywords")));
            expenseCategoryRepository.save(cat);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    @DeleteMapping("/expense-categories/{id}")
    public ResponseEntity<?> deleteExpenseCategory(@PathVariable Long id) {
        try {
            expenseCategoryRepository.deleteById(id);
            return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage())); }
    }

    // ── 지출 조회 ──
    @GetMapping("/expense")
    public ResponseEntity<?> getExpense(@RequestParam String guideUsername,
                                        @RequestParam Integer year, @RequestParam Integer month) {
        var list = expenseRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(guideUsername, year, month);
        return ResponseEntity.ok(list.stream().map(this::expenseRow).toList());
    }

    // 지출 한 줄 (정산관리 · 🔎 가이드 상세 통계 공용)
    private java.util.Map<String, Object> expenseRow(GuideExpense e) {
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
    }

    // ── 지출 추가 ──
    @PostMapping("/expense")
    public ResponseEntity<?> addExpense(@RequestBody Map<String, Object> body, org.springframework.security.core.Authentication auth) {
        String missing = com.example.seoulcitytour.service.GuideExpenseCheck.error(body);
        if (missing != null) return ResponseEntity.badRequest().body(Map.of("error", missing));
        try {
            String    guideUsername = (String) body.get("guideUsername");
            long      amount        = parseL(body, "amount");
            int       headcount     = parseI(body, "headcount");

            String dateStr = (String) body.get("date");
            LocalDate date2 = (dateStr != null && !dateStr.isBlank())
                    ? LocalDate.parse(dateStr)
                    : LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
            GuideExpense expense = new GuideExpense();
            setField(expense, "guideUsername", guideUsername);
            setField(expense, "tourName",      body.getOrDefault("tourName", ""));
            setField(expense, "expenseType",   (String) body.get("expenseType"));
            setField(expense, "amount",        amount);
            setField(expense, "headcount",     headcount);
            setField(expense, "totalAmount",   amount * headcount);
            setField(expense, "paymentType",   (String) body.get("paymentType"));
            setField(expense, "memo",          body.getOrDefault("memo", ""));
            setField(expense, "date",          date2);
            setField(expense, "year",          date2.getYear());
            setField(expense, "month",         date2.getMonthValue());
            setField(expense, "locked",        false);
            com.example.seoulcitytour.service.GuideExpenseCountCheck.apply(expense, true, amount, headcount, body, auth.getName());
            expenseRepository.save(expense);
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패: " + e.getMessage())); }
    }

    // ── 지출 수정 ──
    @PutMapping("/expense/{id}")
    public ResponseEntity<?> updateExpense(@PathVariable Long id, @RequestBody Map<String, Object> body, org.springframework.security.core.Authentication auth) {
        String missing = com.example.seoulcitytour.service.GuideExpenseCheck.error(body);
        if (missing != null) return ResponseEntity.badRequest().body(Map.of("error", missing));
        try {
            GuideExpense expense = expenseRepository.findById(id).orElseThrow();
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
    public ResponseEntity<?> checkExpenseCount(@PathVariable Long id, org.springframework.security.core.Authentication auth) {
        try {
            GuideExpense e = expenseRepository.findById(id).orElseThrow();
            com.example.seoulcitytour.service.GuideExpenseCountCheck.mark(e, auth.getName());
            expenseRepository.save(e);
            return ResponseEntity.ok(Map.of("message", "확인했어요."));
        } catch (Exception ex) { return ResponseEntity.badRequest().body(Map.of("error", "확인 실패: " + ex.getMessage())); }
    }

    // ── 지출 삭제 ──
    @DeleteMapping("/expense/{id}")
    public ResponseEntity<?> deleteExpense(@PathVariable Long id) {
        expenseRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }

    // ── 일비 옵션 (일비 관리) ──
    @GetMapping("/daily-fee-options")
    public ResponseEntity<?> getDailyFeeOptions() {
        return ResponseEntity.ok(feeOptions.list());
    }

    @PostMapping("/daily-fee-options")
    public ResponseEntity<?> addDailyFeeOption(@RequestBody Map<String, Object> body) {
        try {
            feeOptions.add(body.get("name"));
            return ResponseEntity.ok(Map.of("message", "추가되었습니다."));
        } catch (IllegalArgumentException e) { return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "추가 실패")); }
    }

    @DeleteMapping("/daily-fee-options/{id}")
    public ResponseEntity<?> deleteDailyFeeOption(@PathVariable Long id) {
        feeOptions.delete(id);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }

    // ── 일비 조회 ──
    @GetMapping("/daily-fee")
    public ResponseEntity<?> getDailyFee(@RequestParam String guideUsername,
                                         @RequestParam Integer year, @RequestParam Integer month) {
        var list = dailyFeeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(guideUsername, year, month);
        return ResponseEntity.ok(list.stream().map(d -> Map.of(
                "id",     d.getId(),
                "amount", d.getAmount(),
                "date",   d.getDate().toString(),
                "options", com.example.seoulcitytour.service.GuideDailyFeeOptionService.toList(d.getFeeOptions())
        )).toList());
    }

    // ── 일비 추가 ──
    @PostMapping("/daily-fee")
    public ResponseEntity<?> addDailyFee(@RequestBody Map<String, Object> body) {
        try {
            String    guideUsername = (String) body.get("guideUsername");
            LocalDate date          = LocalDate.parse((String) body.get("date"));

            GuideDailyFee fee = new GuideDailyFee();
            setField(fee, "guideUsername", guideUsername);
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
    public ResponseEntity<?> updateDailyFee(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        try {
            GuideDailyFee fee  = dailyFeeRepository.findById(id).orElseThrow();
            LocalDate     date = LocalDate.parse((String) body.get("date"));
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
    public ResponseEntity<?> deleteDailyFee(@PathVariable Long id) {
        dailyFeeRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("message", "삭제되었습니다."));
    }

    // ── 하루 비고 (한 달치 조회 / 하루 저장 – 비워서 저장하면 지움) ──
    @GetMapping("/daily-memo")
    public ResponseEntity<?> getDailyMemo(@RequestParam String guideUsername,
                                          @RequestParam Integer year, @RequestParam Integer month) {
        return ResponseEntity.ok(dailyMemo.month(guideUsername, year, month));
    }

    @PutMapping("/daily-memo")
    public ResponseEntity<?> saveDailyMemo(@RequestBody Map<String, Object> body) {
        try {
            String guideUsername = (String) body.get("guideUsername");
            if (guideUsername == null || userRepository.findByUsername(guideUsername).isEmpty())
                return ResponseEntity.badRequest().body(Map.of("error", "가이드를 찾을 수 없습니다."));
            dailyMemo.save(guideUsername, LocalDate.parse((String) body.get("date")), body.get("memo"));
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
    // ── 어드민 통계 ──
    @GetMapping("/stats")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-admin-stats')")
    public ResponseEntity<?> getAdminStats(
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {

        LocalDate now = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        int y = year != null ? year : now.getYear();
        int m = month != null ? month : now.getMonthValue();

        var guides = userRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(u -> "ROLE_GUIDE".equals(u.getRole()))
                .filter(u -> u.workedIn(y, m))   // 퇴사자는 퇴사한 달까지만
                .toList();

        var result = guides.stream().map(g -> {
            // 일비
            long totalDailyFee = dailyFeeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(g.getUsername(), y, m)
                    .stream().mapToLong(d -> d.getAmount() != null ? d.getAmount() : 0L).sum();
            long tax = Math.round(totalDailyFee * 0.033);
            long actualDailyFee = totalDailyFee - tax;

            // 현금 수입
            var incomes = incomeRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(g.getUsername(), y, m);
            var optSum = incomeOptions.sumByIncome(incomes);   // 인삼 · 책 옵션만 빼고 (옵션별 통계에서 따로)
            long cashIncome = incomes.stream().mapToLong(i -> com.example.seoulcitytour.service.GuideIncomeMoney.cash(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE))).sum();

            // 현금 지출
            long cashExpense = expenseRepository.findByGuideUsernameAndYearAndMonthOrderByDateAsc(g.getUsername(), y, m)
                    .stream().filter(e -> "현금".equals(e.getPaymentType()))
                    .mapToLong(e -> e.getTotalAmount() != null ? e.getTotalAmount() : 0L).sum();

            long tourNet = cashIncome - cashExpense;

            java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
            map.put("name",         g.getName());
            map.put("username",     g.getUsername());
            map.put("dailyFee",     totalDailyFee);
            map.put("tax",          tax);
            map.put("actualDailyFee", actualDailyFee);
            map.put("tourNet",      tourNet);
            return map;
        }).toList();

        return ResponseEntity.ok(result);
    }

    // ── 옵션별 통계 (전체 합). 카테고리에 없는 이름(기타에 적은 것)은 기타 한 줄로 묶고 적은 이름은 details ──
    @GetMapping("/stats/options")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-admin-stats')")
    public ResponseEntity<?> getOptionStats(
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {

        LocalDate now = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        int y = year != null ? year : now.getYear();
        int m = month != null ? month : now.getMonthValue();

        var incomeIds = incomeRepository.findAll().stream()
                .filter(i -> i.getYear() != null && i.getMonth() != null && i.getYear() == y && i.getMonth() == m)
                .map(GuideIncome::getId).toList();
        var named = tourOptionRepository.findAll().stream()
                .map(com.example.seoulcitytour.entity.TourOption::getName).collect(java.util.stream.Collectors.toSet());

        java.util.Map<String, long[]> byName = new java.util.TreeMap<>();   // 이름 → [건수, 현금, 카드]
        java.util.Map<String, long[]> etc = new java.util.TreeMap<>();
        if (!incomeIds.isEmpty()) {
            for (var o : incomeOptionRepository.findByIncomeIdInOrderByIdAsc(incomeIds)) {
                var target = named.contains(o.getOptionName()) ? byName : etc;
                long[] v = target.computeIfAbsent(o.getOptionName(), k -> new long[3]);
                v[0]++; v[1] += o.cashPart(); v[2] += o.cardPart();
            }
        }
        java.util.function.BiFunction<String, long[], java.util.Map<String, Object>> row = (name, v) -> {
            java.util.Map<String, Object> r = new java.util.LinkedHashMap<>();
            r.put("name", name); r.put("count", v[0]); r.put("cash", v[1]); r.put("card", v[2]); r.put("total", v[1] + v[2]);
            return r;
        };
        java.util.Comparator<java.util.Map<String, Object>> byTotal =
                java.util.Comparator.comparingLong(r -> -(long) r.get("total"));

        var result = new java.util.ArrayList<java.util.Map<String, Object>>();
        byName.entrySet().stream().map(e -> row.apply(e.getKey(), e.getValue())).sorted(byTotal).forEach(result::add);
        if (!etc.isEmpty()) {
            long[] sum = new long[3];
            etc.values().forEach(v -> { sum[0] += v[0]; sum[1] += v[1]; sum[2] += v[2]; });
            var etcRow = row.apply("기타", sum);
            etcRow.put("details", etc.entrySet().stream().map(e -> row.apply(e.getKey(), e.getValue())).sorted(byTotal).toList());
            result.add(etcRow);
        }
        return ResponseEntity.ok(result);
    }

    // ── 날짜별 통계 ──
    @GetMapping("/stats/daily")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-admin-stats')")
    public ResponseEntity<?> getDailyStats(
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) Integer month) {

        LocalDate now = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        int y = year != null ? year : now.getYear();
        int m = month != null ? month : now.getMonthValue();

        // 해당 월 모든 가이드의 수입/지출 조회
        var allIncomes = incomeRepository.findAll().stream()
                .filter(i -> i.getYear() == y && i.getMonth() == m)
                .toList();
        var optSum = incomeOptions.sumByIncome(allIncomes);   // 인삼 · 책 옵션만 빼고
        var allExpenses = expenseRepository.findAll().stream()
                .filter(e -> e.getYear() == y && e.getMonth() == m)
                .toList();

        // 날짜별 그룹핑
        java.util.Map<String, java.util.Map<String, Object>> byDate = new java.util.TreeMap<>();

        for (var i : allIncomes) {
            String date = i.getDate().toString();
            byDate.computeIfAbsent(date, k -> {
                java.util.Map<String, Object> d = new java.util.LinkedHashMap<>();
                d.put("date", k); d.put("cashIncome", 0L); d.put("cardIncome", 0L); d.put("expense", 0L);
                return d;
            });
            var d = byDate.get(date);
            d.put("cashIncome", (long) d.get("cashIncome") + com.example.seoulcitytour.service.GuideIncomeMoney.cash(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE)));
            d.put("cardIncome", (long) d.get("cardIncome") + com.example.seoulcitytour.service.GuideIncomeMoney.card(i, optSum.getOrDefault(i.getId(), com.example.seoulcitytour.service.GuideIncomeMoney.Opt.NONE)));
        }

        for (var e : allExpenses) {
            if (!"현금".equals(e.getPaymentType())) continue;   // 지출은 현금만 (카드 지출은 정산에서 안 뺌)
            String date = e.getDate().toString();
            byDate.computeIfAbsent(date, k -> {
                java.util.Map<String, Object> d = new java.util.LinkedHashMap<>();
                d.put("date", k); d.put("cashIncome", 0L); d.put("cardIncome", 0L); d.put("expense", 0L);
                return d;
            });
            var d = byDate.get(date);
            long amt = e.getTotalAmount() != null ? e.getTotalAmount() : 0L;
            d.put("expense", (long) d.get("expense") + amt);
        }

        var result = byDate.values().stream().map(d -> {
            long cashIncome = (long) d.get("cashIncome");
            long cardIncome = (long) d.get("cardIncome");
            long expense    = (long) d.get("expense");
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>(d);
            row.put("total",   cashIncome + cardIncome - expense);
            row.put("cashNet", cashIncome - expense);
            return row;
        }).toList();

        return ResponseEntity.ok(result);
    }

    // ── 🔎 가이드 상세 통계: 한 달치 모든 가이드의 수입 · 지출 · 일비 (장부 대조용, 조회만) ──
    //  수입 · 지출 한 줄은 정산관리 목록과 같은 모양 + guideUsername
    @GetMapping("/stats/detail")
    @PreAuthorize("@tabPermissionService.hasAccess(authentication, 'guide-detail-stats')")
    public ResponseEntity<?> getDetailStats(@RequestParam Integer year, @RequestParam Integer month) {
        var incomes = incomeRepository.findByYearAndMonthOrderByDateAscIdAsc(year, month);
        var options = incomeOptions.byIncome(incomes);
        var optSum = incomeOptions.sumByIncome(incomes);
        var expenses = expenseRepository.findByYearAndMonthOrderByDateAscIdAsc(year, month);
        var fees = dailyFeeRepository.findByYearAndMonthOrderByDateAscIdAsc(year, month);
        var memos = dailyMemo.monthAll(year, month);

        // 이름: 지금 가이드 전부 + 이 달에 기록이 있는 사람 (퇴사자 포함)
        java.util.Set<String> used = new java.util.HashSet<>();
        incomes.forEach(i -> used.add(i.getGuideUsername()));
        expenses.forEach(e -> used.add(e.getGuideUsername()));
        fees.forEach(f -> used.add(f.getGuideUsername()));
        memos.forEach(m -> used.add(m.getGuideUsername()));
        var guides = userRepository.findAll().stream()
                .filter(u -> used.contains(u.getUsername())
                        || ("ROLE_GUIDE".equals(u.getRole()) && Boolean.TRUE.equals(u.getActive())))
                .map(u -> {
                    java.util.Map<String, Object> g = new java.util.LinkedHashMap<>();
                    g.put("username", u.getUsername());
                    g.put("name", u.getName() != null ? u.getName() : u.getUsername());
                    return g;
                })
                .sorted(java.util.Comparator.comparing(g -> String.valueOf(g.get("name"))))
                .toList();

        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("guides", guides);
        result.put("incomes", incomes.stream().map(i -> {
            var m = incomeRow(i, options, optSum);
            m.put("guideUsername", i.getGuideUsername());
            return m;
        }).toList());
        result.put("expenses", expenses.stream().map(e -> {
            var m = expenseRow(e);
            m.put("guideUsername", e.getGuideUsername());
            return m;
        }).toList());
        result.put("dailyFees", fees.stream().map(f -> {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", f.getId());
            m.put("guideUsername", f.getGuideUsername());
            m.put("amount", f.getAmount() != null ? f.getAmount() : 0L);
            m.put("date", f.getDate().toString());
            m.put("options", com.example.seoulcitytour.service.GuideDailyFeeOptionService.toList(f.getFeeOptions()));
            return m;
        }).toList());
        result.put("dailyMemos", memos.stream().map(m -> Map.of(
                "guideUsername", m.getGuideUsername(),
                "date",          m.getDate().toString(),
                "memo",          m.getMemo()
        )).toList());
        return ResponseEntity.ok(result);
    }
}
