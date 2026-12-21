package com.example.seoulcitytour.service;

import com.example.seoulcitytour.entity.GuideDailyFeeOption;
import com.example.seoulcitytour.repository.GuideDailyFeeOptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 일비 옵션 (가이드 화면 · 관리자 화면 공용).
 * 고른 옵션은 이름을 그대로 guide_daily_fee.fee_options 한 칸에 "DMZ 종일|기타: 대기" 처럼 저장
 * → 목록에서 옵션을 지워도 이미 저장된 일비의 기록은 남음. 기타는 목록에 없어도 늘 고를 수 있음
 */
@Service
@RequiredArgsConstructor
public class GuideDailyFeeOptionService {

    public static final String ETC = "기타";
    private static final int NAME_MAX = 50;
    private static final int TOTAL_MAX = 1000;   // fee_options 칸 길이

    private final GuideDailyFeeOptionRepository repository;

    /** 고를 수 있는 옵션 [{ id, name }] */
    public List<Map<String, Object>> list() {
        return repository.findAllByOrderByIdAsc().stream()
                .map(o -> Map.<String, Object>of("id", o.getId(), "name", o.getName())).toList();
    }

    public void add(Object value) {
        String name = clean(value);
        if (name.isEmpty()) throw new IllegalArgumentException("이름을 입력해주세요.");
        if (name.length() > NAME_MAX) throw new IllegalArgumentException("옵션 이름은 " + NAME_MAX + "자까지 쓸 수 있어요.");
        if (name.equals(ETC) || name.startsWith(ETC + ":"))
            throw new IllegalArgumentException("기타는 기본으로 들어 있어요.");
        if (repository.existsByName(name)) throw new IllegalArgumentException("이미 존재하는 옵션입니다.");
        repository.save(new GuideDailyFeeOption(name));
    }

    public void delete(Long id) { repository.deleteById(id); }

    /** 화면에서 온 이름 목록 → 저장할 글자 (없으면 null) */
    public static String toColumn(Object options) {
        if (!(options instanceof Collection<?> values)) return null;
        var names = new LinkedHashSet<String>();
        for (Object v : values) {
            String name = clean(v);
            if (name.isEmpty()) continue;
            if (name.equals(ETC) || name.equals(ETC + ":"))
                throw new IllegalArgumentException("기타 내용을 입력해주세요.");
            names.add(name);
        }
        String joined = String.join("|", names);
        if (joined.length() > TOTAL_MAX) throw new IllegalArgumentException("일비 옵션 내용이 너무 길어요.");
        return joined.isEmpty() ? null : joined;
    }

    /** 저장된 글자 → 이름 목록 */
    public static List<String> toList(String column) {
        return column == null || column.isBlank() ? List.of() : List.of(column.split("\\|"));
    }

    // | 는 구분 글자라 이름에는 못 씀
    private static String clean(Object v) {
        return v == null ? "" : v.toString().replace('|', '/').replaceAll("\\s+", " ").strip();
    }
}
