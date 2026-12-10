package com.example.seoulcitytour.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@EntityListeners(com.example.seoulcitytour.service.AuditListener.class) // 📜 바뀔 때마다 기록
@Table(name = "users")
@Getter
@NoArgsConstructor
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false)
    private String role;

    @Column
    private String name;

    // 법인카드 번호
    @Column
    private String cardNumber;

    @Column(nullable = false)
    private Boolean active = true;

    // 퇴사일 (null = 재직 중). 퇴사하면 로그인 불가 · 퇴사한 달까지만 정산 목록에 보임
    @Column
    private java.time.LocalDate resignedAt;

    public boolean isResigned() { return resignedAt != null; }

    /** 그 달에 일한 사람인지 – 재직 중이거나, 퇴사한 달 이전 · 같은 달 */
    public boolean workedIn(int year, int month) {
        return resignedAt == null || !java.time.YearMonth.of(year, month).isAfter(java.time.YearMonth.from(resignedAt));
    }

    // 영업: 처음 시작 미터기 (이전 운행 기록이 없을 때 기준이 되는 값)
    @Column
    private Integer startMeter;
}
