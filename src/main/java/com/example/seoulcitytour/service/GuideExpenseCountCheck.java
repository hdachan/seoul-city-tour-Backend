package com.example.seoulcitytour.service;

import com.example.seoulcitytour.entity.GuideExpense;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

// 🔁 지출 금액 · 인원 "맞아요" 확인 표시
//  가이드 · 관리자가 금액 · 인원이 바뀐 것 같다는 경고에 "맞아요(제대로 적음)"라고 하면 true + 누가 · 언제
//  저장할 때: body 에 countChecked=true 가 오면 확인함(누른 사람 · 시간 새로),
//            아니면 원래 확인한 줄이고 금액 · 인원이 그대로일 때만 유지, 바뀌면 풀림(셋 다 null)
public final class GuideExpenseCountCheck {
    private GuideExpenseCountCheck() {}

    // 저장(추가 · 수정) 때 – 금액 · 인원을 엔티티에 넣기 전에 부름 (원래 값과 비교)
    public static void apply(GuideExpense e, boolean isNew, long amount, int headcount, Map<String, Object> body, String actor) {
        Object v = body.get("countChecked");
        boolean asked = Boolean.TRUE.equals(v) || "true".equals(String.valueOf(v));
        if (asked) { mark(e, actor); return; }
        boolean kept = !isNew && Boolean.TRUE.equals(e.getCountChecked())
                && e.getAmount() != null && e.getAmount() == amount
                && e.getHeadcount() != null && e.getHeadcount() == headcount;
        if (!kept) clear(e);
    }

    // [✔ 맞아요]
    public static void mark(GuideExpense e, String actor) {
        set(e, "countChecked", true);
        set(e, "countCheckedBy", actor);
        set(e, "countCheckedAt", LocalDateTime.now(ZoneId.of("Asia/Seoul")).withNano(0));
    }

    public static void clear(GuideExpense e) {
        set(e, "countChecked", null);
        set(e, "countCheckedBy", null);
        set(e, "countCheckedAt", null);
    }

    // 지출 한 줄 응답에 넣기
    public static void put(Map<String, Object> m, GuideExpense e) {
        boolean on = Boolean.TRUE.equals(e.getCountChecked());
        m.put("countChecked", on);
        m.put("countCheckedBy", on && e.getCountCheckedBy() != null ? e.getCountCheckedBy() : "");
        m.put("countCheckedAt", on && e.getCountCheckedAt() != null ? e.getCountCheckedAt().toString() : "");
    }

    private static void set(GuideExpense e, String name, Object value) {
        try {
            Field f = GuideExpense.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(e, value);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
