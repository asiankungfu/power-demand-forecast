package com.asiankungfu.powerforecast.ingest;

import com.asiankungfu.powerforecast.observability.RequestIdFilter;
import com.asiankungfu.powerforecast.persistence.JobRunRepository;
import java.time.Clock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * ジョブの開始・終了・失敗を job_run テーブルとログに必ず残すための共通処理。
 * 障害のとき「いつ・どのジョブが・なぜ失敗したか」を DB とログの両方から追えるようにする。
 */
@Component
public class JobRecorder {

    private static final Logger log = LoggerFactory.getLogger(JobRecorder.class);

    private final JobRunRepository repository;
    private final Clock clock;

    public JobRecorder(JobRunRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public <T> T run(String jobName, Supplier<T> body) {
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        long id = repository.start(jobName, clock.instant(), requestId);
        long started = System.nanoTime();
        log.info("ジョブ開始 job={} job_run_id={}", jobName, id);
        try {
            T result = body.get();
            repository.finish(id, "SUCCEEDED", String.valueOf(result), clock.instant());
            log.info("ジョブ成功 job={} job_run_id={} elapsed_ms={} result={}",
                    jobName, id, (System.nanoTime() - started) / 1_000_000, result);
            return result;
        } catch (RuntimeException e) {
            repository.finish(id, "FAILED", e.getClass().getSimpleName() + ": " + e.getMessage(), clock.instant());
            log.error("ジョブ失敗 job={} job_run_id={} elapsed_ms={}",
                    jobName, id, (System.nanoTime() - started) / 1_000_000, e);
            throw e;
        }
    }
}
