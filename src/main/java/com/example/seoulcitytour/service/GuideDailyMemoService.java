package com.example.seoulcitytour.service;

import com.example.seoulcitytour.entity.GuideDailyMemo;
import com.example.seoulcitytour.repository.GuideDailyMemoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** 가이드 정산 하루 비고 (가이드 화면 · 관리자 화면 공용). 잠금 검사는 부르는 쪽에서 */
@Service
@RequiredArgsConstructor
public class GuideDailyMemoService {

    public static final int MAX = 500;

    private final GuideDailyMemoRepository repository;

    /** 한 달치: [{ date, memo }] */
    public List<Map<String, String>> month(String guideUsername, int year, int month) {
        YearMonth ym = YearMonth.of(year, month);
        return repository.findByGuideUsernameAndDateBetweenOrderByDateAsc(guideUsername, ym.atDay(1), ym.atEndOfMonth())
                .stream().map(m -> Map.of("date", m.getDate().toString(), "memo", m.getMemo())).toList();
    }

    /** 모든 가이드 한 달치 (조회용) */
    public List<GuideDailyMemo> monthAll(int year, int month) {
        YearMonth ym = YearMonth.of(year, month);
        return repository.findByDateBetweenOrderByDateAsc(ym.atDay(1), ym.atEndOfMonth());
    }

    /** 저장. 비워서 저장하면 그날 비고를 지움 */
    public void save(String guideUsername, LocalDate date, Object value) {
        String memo = value == null ? "" : value.toString().strip();
        if (memo.length() > MAX) throw new IllegalArgumentException("비고는 " + MAX + "자까지 쓸 수 있어요.");
        var found = repository.findByGuideUsernameAndDate(guideUsername, date);
        if (memo.isEmpty()) {
            found.ifPresent(repository::delete);
            return;
        }
        GuideDailyMemo m = found.orElseGet(() -> new GuideDailyMemo(guideUsername, date));
        m.write(memo, LocalDateTime.now(ZoneId.of("Asia/Seoul")));
        repository.save(m);
    }
}
