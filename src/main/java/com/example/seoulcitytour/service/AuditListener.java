package com.example.seoulcitytour.service;

import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PreUpdate;

// 📜 수입 · 지출 · 일비 · 달 잠금 · 계정이 저장될 때마다 AuditService 로 기록
//   (가이드 화면 · 정산관리 · 대신 입력 어디서 바꿔도 빠짐없이 남음)
public class AuditListener {

    @PostPersist
    public void created(Object entity) {
        AuditService s = AuditService.get();
        if (s != null) s.entityCreated(entity);
    }

    @PreUpdate
    public void updating(Object entity) {
        AuditService s = AuditService.get();
        if (s != null) s.entityUpdating(entity);
    }

    @PostRemove
    public void removed(Object entity) {
        AuditService s = AuditService.get();
        if (s != null) s.entityRemoved(entity);
    }
}
