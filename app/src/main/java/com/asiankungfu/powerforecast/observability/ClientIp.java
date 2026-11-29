package com.asiankungfu.powerforecast.observability;

import jakarta.servlet.http.HttpServletRequest;

/** 送信元 IP。Render などのロードバランサ経由では X-Forwarded-For の先頭が元の IP になる。 */
public final class ClientIp {

    private ClientIp() {
    }

    public static String of(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String first = forwarded.split(",")[0].strip();
            return first.length() > 64 ? first.substring(0, 64) : first;
        }
        return request.getRemoteAddr();
    }
}
