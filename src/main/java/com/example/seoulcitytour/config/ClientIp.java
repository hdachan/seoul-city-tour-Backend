package com.example.seoulcitytour.config;

import jakarta.servlet.http.HttpServletRequest;

// 접속한 IP – 요청에 적힌 IP 정보는 아무나 바꿔 보낼 수 있으므로
//   같은 서버의 앞단 프록시(nginx 등)를 거쳐 온 요청일 때만 프록시가 붙인 값을 씀
//   (X-Forwarded-For 는 프록시가 맨 뒤에 붙인 값 = 실제 접속 IP)
public final class ClientIp {

    private ClientIp() {}

    public static String of(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        if (!isLocal(remote)) return remote;
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] parts = xff.split(",");
            return parts[parts.length - 1].trim();
        }
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) return real.trim();
        return remote;
    }

    private static boolean isLocal(String ip) {
        return ip != null && (ip.startsWith("127.") || "0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip));
    }
}
