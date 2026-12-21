package com.example.seoulcitytour.service;

import com.example.seoulcitytour.repository.GuideDailyFeeOptionRepository;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GuideDailyFeeOptionServiceTest {

    @Test
    void 여러개_저장하고_그대로_읽음() {
        String column = GuideDailyFeeOptionService.toColumn(List.of("DMZ 종일", " 야간 ", "DMZ 종일", "기타: 비|대기"));
        assertEquals("DMZ 종일|야간|기타: 비/대기", column);
        assertEquals(List.of("DMZ 종일", "야간", "기타: 비/대기"), GuideDailyFeeOptionService.toList(column));
    }

    @Test
    void 안_골라도_됨() {
        assertNull(GuideDailyFeeOptionService.toColumn(null));
        assertNull(GuideDailyFeeOptionService.toColumn(List.of()));
        assertNull(GuideDailyFeeOptionService.toColumn(Arrays.asList(null, " ")));
        assertEquals(List.of(), GuideDailyFeeOptionService.toList(null));
    }

    @Test
    void 기타는_내용_필수_너무_길면_거절() {
        assertThrows(IllegalArgumentException.class, () -> GuideDailyFeeOptionService.toColumn(List.of("기타: ")));
        assertThrows(IllegalArgumentException.class, () -> GuideDailyFeeOptionService.toColumn(List.of("가".repeat(1001))));
    }

    @Test
    void 옵션_추가_검사() {
        var repo = mock(GuideDailyFeeOptionRepository.class);
        var service = new GuideDailyFeeOptionService(repo);
        when(repo.existsByName("야간")).thenReturn(true);
        for (String bad : List.of("", "기타", "기타: x", "야간", "가".repeat(51)))
            assertThrows(IllegalArgumentException.class, () -> service.add(bad));
        verify(repo, never()).save(any());
        service.add(" DMZ 종일 ");
        verify(repo).save(argThat(o -> "DMZ 종일".equals(o.getName())));
    }
}
