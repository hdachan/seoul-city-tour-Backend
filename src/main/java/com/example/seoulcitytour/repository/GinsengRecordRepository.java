package com.example.seoulcitytour.repository;

import com.example.seoulcitytour.entity.GinsengRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface GinsengRecordRepository extends JpaRepository<GinsengRecord, Long> {
    List<GinsengRecord> findByDateBetweenOrderByGuideNameAsc(LocalDate start, LocalDate end);
    Optional<GinsengRecord> findByGuideNameAndDate(String guideName, LocalDate date);

    // 판매 기록(0개 제외)이 있는 가이드 이름 – 이 가이드는 삭제 불가
    @Query("select distinct r.guideName from GinsengRecord r where r.count <> 0")
    List<String> findGuideNamesWithSales();

    boolean existsByGuideNameAndCountNot(String guideName, Double count);
    void deleteByGuideName(String guideName);
}
