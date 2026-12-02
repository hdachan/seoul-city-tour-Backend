package com.example.seoulcitytour.service;

import com.example.seoulcitytour.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

// 👤 가이드 정산관리 – 관리자가 가이드 한 명의 📝 가이드 정산 화면을 "그 사람 그대로" 쓸 때
//   요청 머리에 X-View-As: 가이드아이디 를 붙이면 /api/guide-form 이 그 사람으로 동작
//   (잠금 · 입력 규칙 · 오류가 가이드 본인과 완전히 같음, 추가 · 수정 · 삭제도 실제로 저장)
//   가이드 정산관리(guide-admin) 권한이 있는 사람만, 대상은 ROLE_GUIDE 사용자만
@Component("guideViewAs")
@RequiredArgsConstructor
public class GuideViewAs {

    public static final String HEADER = "X-View-As";

    private final TabPermissionService tabPermissionService;
    private final UserRepository       userRepository;

    private String target() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) return null;
        String t = attrs.getRequest().getHeader(HEADER);
        return t == null || t.isBlank() ? null : t.trim();
    }

    private boolean canViewAs(Authentication auth, String target) {
        return tabPermissionService.hasAccess(auth, "guide-admin")
                && userRepository.findByUsername(target)
                        .map(u -> "ROLE_GUIDE".equals(u.getRole())).orElse(false);
    }

    // @PreAuthorize 용: 평소엔 가이드 정산(guide-form) 권한, 대신 보기면 가이드 정산관리 권한 (📊 내 통계도 같음)
    public boolean allowed(Authentication auth) {
        String t = target();
        return t == null ? tabPermissionService.hasAccess(auth, "guide-form") : canViewAs(auth, t);
    }

    // 지금 요청의 "가이드" 아이디 (대신 보기면 그 사람, 아니면 로그인한 본인)
    public String who(Authentication auth) {
        String t = target();
        if (t == null) return auth.getName();
        if (!canViewAs(auth, t)) throw new AccessDeniedException("권한 없음");
        return t;
    }
}
