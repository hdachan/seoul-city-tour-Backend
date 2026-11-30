package com.example.seoulcitytour.repository;

import com.example.seoulcitytour.entity.UserRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserRequestRepository extends JpaRepository<UserRequest, Long> {

    // 관리자 목록 (최신순)
    List<UserRequest> findAllByOrderByCreatedAtDesc();

    // 받는 사람: 내 공지 · 요청 전부 (최신순) – 컨트롤러에서 완료된 요청만 뺌
    List<UserRequest> findByToUsernameOrderByCreatedAtDesc(String toUsername);

    // 관리자: 같이 보낸 묶음 (공지 한 건 삭제)
    List<UserRequest> findByBatchId(String batchId);
}
