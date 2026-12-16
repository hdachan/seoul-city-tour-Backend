package com.example.seoulcitytour.repository;

import com.example.seoulcitytour.entity.GuideDailyMemo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface GuideDailyMemoRepository extends JpaRepository<GuideDailyMemo, Long> {

    Optional<GuideDailyMemo> findByGuideUsernameAndDate(String guideUsername, LocalDate date);

    List<GuideDailyMemo> findByGuideUsernameAndDateBetweenOrderByDateAsc(
            String guideUsername, LocalDate start, LocalDate end);

    // 한 달치 전체 가이드 (🔎 가이드 상세 통계)
    List<GuideDailyMemo> findByDateBetweenOrderByDateAsc(LocalDate start, LocalDate end);
}
