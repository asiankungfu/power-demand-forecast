package com.asiankungfu.powerforecast.ingest;

import com.asiankungfu.powerforecast.forecast.ForecastService;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.stereotype.Service;

/**
 * 毎日のジョブ。GitHub Actions から管理用 API 経由で呼ばれる。
 *
 * <p>無料のサーバーは15分アクセスが無いと止まるため、アプリ内のスケジューラには頼らず、
 * 外から起こして実行してもらう形にしている。
 */
@Service
public class DailyJobService {

    /** 当月の ZIP に入っていない月初の数日に備え、少し前から取り直す。 */
    static final int LOOKBACK_DAYS = 10;

    private final IngestionService ingestion;
    private final ForecastService forecasts;
    private final JobRecorder recorder;
    private final Clock clock;

    public DailyJobService(IngestionService ingestion, ForecastService forecasts, JobRecorder recorder, Clock clock) {
        this.ingestion = ingestion;
        this.forecasts = forecasts;
        this.recorder = recorder;
        this.clock = clock;
    }

    /** 取り込み → 翌日の予測。取り込みで一部失敗しても、予測は手元のデータでできる範囲で行う。 */
    public DailyResult runDaily() {
        return recorder.run("daily", () -> {
            LocalDate today = LocalDate.now(clock);
            int holidays = ingestion.refreshHolidays();
            IngestionService.Summary ingest = ingestion.ingest(today.minusDays(LOOKBACK_DAYS), today.plusDays(2));
            ForecastService.Result forecast = forecasts.forecast(today.plusDays(1));
            if (forecast.modelSlots() + forecast.fallbackSlots() == 0) {
                throw new IllegalStateException("翌日の予測を1コマも作れませんでした: " + ingest.failures());
            }
            return new DailyResult(holidays, ingest, forecast);
        });
    }

    public IngestionService.Summary runIngest(LocalDate from, LocalDate to) {
        return recorder.run("ingest", () -> ingestion.ingest(from, to));
    }

    public IngestionService.ZipImport runImportTepcoZip(byte[] zip) {
        return recorder.run("import-tepco-zip", () -> ingestion.importTepcoZip(zip));
    }

    public ForecastService.Result runForecast(LocalDate target) {
        return recorder.run("forecast", () -> forecasts.forecast(target));
    }

    public record DailyResult(int holidays, IngestionService.Summary ingest, ForecastService.Result forecast) {
    }
}
