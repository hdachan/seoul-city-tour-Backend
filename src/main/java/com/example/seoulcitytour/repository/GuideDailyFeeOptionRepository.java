package com.example.seoulcitytour.repository;

import com.example.seoulcitytour.entity.GuideDailyFeeOption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GuideDailyFeeOptionRepository extends JpaRepository<GuideDailyFeeOption, Long> {
    List<GuideDailyFeeOption> findAllByOrderByIdAsc();   // 추가한 순서
    boolean existsByName(String name);
}
