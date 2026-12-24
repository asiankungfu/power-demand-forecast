package com.asiankungfu.powerforecast.api;

import com.asiankungfu.powerforecast.audit.Audited;
import com.asiankungfu.powerforecast.forecast.ForecastService;
import com.asiankungfu.powerforecast.ingest.DailyJobService;
import com.asiankungfu.powerforecast.ingest.IngestionService;
import com.asiankungfu.powerforecast.persistence.AuditLogRepository;
import com.asiankungfu.powerforecast.source.SourceException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 管理用 API（ROLE_ADMIN のみ）。実行した操作はすべて操作ログに残る。
 * 定期実行は GitHub Actions がこの API を呼ぶ。
 */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "admin", description = "管理用（API キーが必要）")
@SecurityRequirement(name = "apiKey")
public class AdminJobController {

    /** 1回の取り直しで指定できる最大日数（提供元へ一度に大量アクセスしないため）。 */
    static final long MAX_BACKFILL_DAYS = 1_900;

    /** 受け取る ZIP の上限。1か月分はおよそ 80KB なので、十分に余裕を持たせた値。 */
    static final int MAX_ZIP_BYTES = 5 * 1024 * 1024;

    private final DailyJobService jobs;
    private final AuditLogRepository auditLogs;

    public AdminJobController(DailyJobService jobs, AuditLogRepository auditLogs) {
        this.jobs = jobs;
        this.auditLogs = auditLogs;
    }

    @PostMapping("/jobs/daily")
    @Audited(action = "job.daily")
    @Operation(summary = "取り込み＋翌日の予測（毎日の定期ジョブ）")
    public DailyJobService.DailyResult daily() {
        return jobs.runDaily();
    }

    @PostMapping("/jobs/ingest")
    @Audited(action = "job.ingest")
    @Operation(summary = "期間を指定してデータを取り込む（過去分の取り直し）")
    public IngestionService.Summary ingest(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > MAX_BACKFILL_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "期間の指定が正しくありません");
        }
        return jobs.runIngest(from, to);
    }

    @PostMapping(path = "/jobs/import-tepco-zip", consumes = {"application/zip", "application/octet-stream"})
    @Audited(action = "job.import-tepco-zip")
    @Operation(summary = "東京電力の月別 ZIP を受け取って取り込む（日本の回線から取得したもの）")
    public IngestionService.ZipImport importTepcoZip(@RequestBody byte[] zip) {
        if (zip.length == 0 || zip.length > MAX_ZIP_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ZIP の大きさが正しくありません");
        }
        try {
            return jobs.runImportTepcoZip(zip);
        } catch (SourceException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "東京電力の ZIP として読めませんでした");
        }
    }

    @PostMapping("/jobs/forecast")
    @Audited(action = "job.forecast")
    @Operation(summary = "指定日の予測を作り直す")
    public ForecastService.Result forecast(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return jobs.runForecast(date);
    }

    @GetMapping("/audit-logs")
    @Operation(summary = "直近の操作ログ")
    public List<AuditLogRepository.AuditEntry> auditLogs(@RequestParam(defaultValue = "50") int limit) {
        return auditLogs.recent(Math.max(1, Math.min(limit, 500)));
    }
}
