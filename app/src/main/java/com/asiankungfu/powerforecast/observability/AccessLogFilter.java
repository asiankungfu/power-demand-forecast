package com.asiankungfu.powerforecast.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * アクセスログ。method・path・status・処理時間・送信元 IP を1行で出す。
 * 本番では構造化ログ（JSON）として出るので、後から status=500 の行だけ数える、といった集計ができる。
 * クエリ文字列や API キーは出さない（秘密情報をログに残さない）。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class AccessLogFilter extends OncePerRequestFilter {

    private static final Logger access = LoggerFactory.getLogger("access");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long started = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            access.info("method={} path={} status={} elapsed_ms={} client_ip={}",
                    request.getMethod(), request.getRequestURI(), response.getStatus(), elapsedMs,
                    ClientIp.of(request));
        }
    }
}
