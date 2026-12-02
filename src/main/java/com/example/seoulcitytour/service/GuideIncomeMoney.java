package com.example.seoulcitytour.service;

import com.example.seoulcitytour.entity.GuideIncome;

import java.util.Set;

/**
 * 수입 한 건에서 현금 / 카드로 들어온 돈 (통계 · 입력창 합계 공용)
 *  - 옵션 중 인삼 · 책만 빼고 셈 (그 돈은 🎟️ 옵션별 통계에서 따로 봄). JSA · 북한관 같은 다른 옵션은 합계에 넣음
 *  - 투어 금액: 현금 · 그외-현금 → 현금, 카드 · 그외-카드 → 카드, 그외-교차 → 적은 현금 / 카드, 완불 · 그외 → 0
 *  - 넣는 옵션은 그 옵션이 고른 결제 (현금 / 카드 / 교차) 대로 현금 · 카드에 더함
 *  - totalAmount 는 투어 금액 + 옵션 합계라서, 투어 금액 = totalAmount - 그 수입의 옵션금액 합 (Opt.all)
 */
public final class GuideIncomeMoney {

    private GuideIncomeMoney() {}

    /** 합계에서 빼고 옵션별 통계에서만 보는 옵션 (이름이 정확히 같을 때) */
    public static final Set<String> SEPARATE_OPTIONS = Set.of("인삼", "책");

    public static boolean isSeparate(String optionName) {
        return optionName != null && SEPARATE_OPTIONS.contains(optionName.trim());
    }

    /**
     * 수입 한 건의 옵션 합
     *  all       : 옵션 전부 금액
     *  separate  : 인삼 · 책 금액
     *  keptCash  : 인삼 · 책 빼고 남은 옵션 중 현금으로 받은 돈
     *  keptCard  : 인삼 · 책 빼고 남은 옵션 중 카드로 받은 돈
     */
    public record Opt(long all, long separate, long keptCash, long keptCard) {
        public static final Opt NONE = new Opt(0, 0, 0, 0);
    }

    /** 수입 금액 (인삼 · 책만 뺌) – 투어별 통계 · 수입 합계 */
    public static long tour(GuideIncome i, Opt o) {
        return n(i.getTotalAmount()) - o.separate();
    }

    public static long cash(GuideIncome i, Opt o) {
        String pt = i.getPaymentType();
        long base = 0L;
        if ("현금".equals(pt) || "그외-현금".equals(pt)) base = n(i.getTotalAmount()) - o.all();
        else if ("그외-교차".equals(pt)) base = n(i.getCashAmount());
        return base + o.keptCash();
    }

    public static long card(GuideIncome i, Opt o) {
        String pt = i.getPaymentType();
        long base = 0L;
        if ("카드".equals(pt) || "그외-카드".equals(pt)) base = n(i.getTotalAmount()) - o.all();
        else if ("그외-교차".equals(pt)) base = n(i.getCardAmount());
        return base + o.keptCard();
    }

    private static long n(Long v) {
        return v != null ? v : 0L;
    }
}
