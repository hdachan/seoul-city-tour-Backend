package com.example.seoulcitytour.service;

import java.util.Map;

/** 지출 입력 검사 (가이드 화면 · 관리자 화면 공용): 투어 · 항목은 필수 */
public final class GuideExpenseCheck {

    private GuideExpenseCheck() {}

    /** 빠진 칸이 있으면 안내 문구, 없으면 null */
    public static String error(Map<String, Object> body) {
        if (blank(body.get("tourName"))) return "투어를 선택해주세요.";
        if (blank(body.get("expenseType"))) return "지출 항목을 선택해주세요.";
        return null;
    }

    private static boolean blank(Object v) { return v == null || v.toString().isBlank(); }
}
