package com.asiankungfu.powerforecast.ingest;

import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.persistence.HolidayRepository;
import com.asiankungfu.powerforecast.persistence.ObservationRepository;
import com.asiankungfu.powerforecast.source.HolidaySource;
import com.asiankungfu.powerforecast.source.SourceException;
import com.asiankungfu.powerforecast.source.TepcoMonthlyZipSource;
import com.asiankungfu.powerforecast.source.TimeSeriesSource;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 登録されているすべての {@link TimeSeriesSource} からデータを取り、DB に保存する。
 *
 * <p>Spring が TimeSeriesSource を実装した Bean を List で渡してくれるので、
 * 取得先を足してもこのクラスは変えなくてよい。1つの取得先が失敗しても他は続け、
 * 失敗した取得先の名前と理由を結果に残す（全部止めると原因が見えにくくなるため）。
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final List<TimeSeriesSource> sources;
    private final ObservationRepository observations;
    private final HolidaySource holidaySource;
    private final HolidayRepository holidays;

    public IngestionService(List<TimeSeriesSource> sources, ObservationRepository observations,
                            HolidaySource holidaySource, HolidayRepository holidays) {
        this.sources = List.copyOf(sources);
        this.observations = observations;
        this.holidaySource = holidaySource;
        this.holidays = holidays;
    }

    public Summary ingest(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("期間の指定が逆です: " + from + " > " + to);
        }
        Map<String, Integer> saved = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        for (TimeSeriesSource source : sources) {
            try {
                List<Observation> rows = source.fetch(from, to);
                saved.put(source.name(), observations.upsert(rows, source.name()));
            } catch (SourceException e) {
                log.error("取得失敗 source={} from={} to={} reason={}", source.name(), from, to, e.getMessage(), e);
                failures.add(source.name() + ": " + e.getMessage());
            }
        }
        return new Summary(from, to, saved, failures);
    }

    /**
     * 外から送られた東京電力の月別 ZIP を取り込む。
     *
     * <p>東京電力は海外（Render・GitHub Actions）からの ZIP の取得を 403 で拒否するため
     * （2026-12 に確認）、日本の回線にある Mac で取得した ZIP をこの経路で受け取る。
     * 中身の読み方と保存のしかたは、サーバー自身が取得した場合と同じにする。
     */
    public ZipImport importTepcoZip(byte[] zip) {
        List<Observation> rows = TepcoMonthlyZipSource.parseZip(zip);
        if (rows.isEmpty()) {
            throw new SourceException("東京電力の需要データが入っていない ZIP です");
        }
        LocalDate from = rows.stream().map(Observation::date).min(LocalDate::compareTo).orElseThrow();
        LocalDate to = rows.stream().map(Observation::date).max(LocalDate::compareTo).orElseThrow();
        int saved = observations.upsert(rows, TepcoMonthlyZipSource.NAME);
        log.info("ZIP を取り込みました from={} to={} saved={}", from, to, saved);
        return new ZipImport(from, to, saved);
    }

    public int refreshHolidays() {
        try {
            return holidays.replaceAll(holidaySource.fetch());
        } catch (SourceException e) {
            log.error("祝日の取得に失敗しました。既存の祝日データを使い続けます", e);
            return 0;
        }
    }

    public List<String> sourceNames() {
        return sources.stream().map(TimeSeriesSource::name).toList();
    }

    public record Summary(LocalDate from, LocalDate to, Map<String, Integer> savedBySource, List<String> failures) {

        public boolean hasFailures() {
            return !failures.isEmpty();
        }
    }

    public record ZipImport(LocalDate from, LocalDate to, int saved) {
    }
}
