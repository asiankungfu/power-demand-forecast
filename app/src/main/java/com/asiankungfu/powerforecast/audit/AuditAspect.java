package com.asiankungfu.powerforecast.audit;

import com.asiankungfu.powerforecast.observability.ClientIp;
import com.asiankungfu.powerforecast.observability.RequestIdFilter;
import com.asiankungfu.powerforecast.persistence.AuditLogRepository;
import com.asiankungfu.powerforecast.persistence.AuditLogRepository.AuditEntry;
import java.time.Clock;
import java.util.Arrays;
import java.util.stream.Collectors;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * {@link Audited} の付いたメソッドの前後で、だれが・いつ・何を・どの対象に行い・成功したかを記録する。
 * 失敗した操作も記録する（不正な試みや障害の調査に必要なため）。
 */
@Aspect
@Component
public class AuditAspect {

    private static final Logger log = LoggerFactory.getLogger(AuditAspect.class);
    private static final int MAX_TEXT = 200;

    private final AuditLogRepository repository;
    private final Clock clock;

    public AuditAspect(AuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Around("@annotation(audited)")
    public Object record(ProceedingJoinPoint pjp, Audited audited) throws Throwable {
        String target = truncate(Arrays.stream(pjp.getArgs()).map(String::valueOf).collect(Collectors.joining(",")));
        try {
            Object result = pjp.proceed();
            write(audited.action(), target, "SUCCESS", null);
            return result;
        } catch (Throwable t) {
            write(audited.action(), target, "FAILURE", truncate(t.getClass().getSimpleName() + ": " + t.getMessage()));
            throw t;
        }
    }

    private void write(String action, String target, String outcome, String detail) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String actor = auth == null ? "anonymous" : auth.getName();
        String ip = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            ip = ClientIp.of(attrs.getRequest());
        }
        try {
            repository.insert(new AuditEntry(clock.instant(), actor, action, target, outcome, detail,
                    MDC.get(RequestIdFilter.MDC_KEY), ip));
        } catch (RuntimeException e) {
            // 操作ログが書けないことで本体の処理まで失敗させない。ただし必ずエラーログに残す。
            log.error("操作ログを書けませんでした action={} outcome={}", action, outcome, e);
        }
    }

    private static String truncate(String s) {
        return s == null || s.length() <= MAX_TEXT ? s : s.substring(0, MAX_TEXT);
    }
}
