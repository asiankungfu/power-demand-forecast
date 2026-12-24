package com.asiankungfu.powerforecast.source;

import com.asiankungfu.powerforecast.config.AppProperties;
import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 東京電力の月別 ZIP（1日あたり 予測・BG計画・実績 の3ファイル）から、
 * 実績と東京電力の予測を取り出す。当月分の ZIP も日々更新されている。
 *
 * <p>利用条件：非営利・出典と著作権表示・元データを再配布しない・低頻度で取得（docs/terms 参照）。
 */
@Component
@Order(1)
public class TepcoMonthlyZipSource implements TimeSeriesSource {

    private static final Logger log = LoggerFactory.getLogger(TepcoMonthlyZipSource.class);
    private static final DateTimeFormatter YYYYMM = DateTimeFormatter.ofPattern("yyyyMM");

    private final HttpFetcher fetcher;
    private final String urlTemplate;

    public TepcoMonthlyZipSource(HttpFetcher fetcher, AppProperties props) {
        this.fetcher = fetcher;
        this.urlTemplate = props.tepco().monthlyZipUrl();
    }

    /** 取得先の名前。DB の method 列にも入る。 */
    public static final String NAME = "tepco-monthly-zip";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Observation> fetch(LocalDate from, LocalDate to) {
        List<Observation> result = new ArrayList<>();
        for (YearMonth ym = YearMonth.from(from); !ym.isAfter(YearMonth.from(to)); ym = ym.plusMonths(1)) {
            URI uri = URI.create(urlTemplate.replace("{yyyymm}", ym.format(YYYYMM)));
            Optional<byte[]> zip = fetcher.get(uri);
            if (zip.isEmpty()) {
                continue;
            }
            for (Observation o : parseZip(zip.get())) {
                if (!o.date().isBefore(from) && !o.date().isAfter(to)) {
                    result.add(o);
                }
            }
        }
        return result;
    }

    /** ファイル名に含まれる語（JISEKI / YOSOKU）で種類を判定する。BG計画は使わない。 */
    static Optional<Series> classify(String fileName) {
        String upper = fileName.toUpperCase(Locale.ROOT);
        if (upper.contains("JISEKI")) {
            return Optional.of(Series.TEPCO_ACTUAL);
        }
        if (upper.contains("YOSOKU")) {
            return Optional.of(Series.TEPCO_FORECAST);
        }
        return Optional.empty();
    }

    /** ZIP の中身を読む。手元の Mac から送られた ZIP の取り込み（管理用 API）でも使う。 */
    public static List<Observation> parseZip(byte[] raw) {
        List<Observation> result = new ArrayList<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(raw))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || !name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
                    continue;
                }
                Optional<Series> series = classify(name);
                byte[] content = zin.readAllBytes();
                if (series.isEmpty()) {
                    log.debug("使わないファイルを読み飛ばしました: {}", name);
                    continue;
                }
                result.addAll(TepcoAreaCsvParser.parse(TepcoAreaCsvParser.decode(content), series.get()));
            }
        } catch (IOException e) {
            throw new SourceException("東京電力ZIPの展開に失敗しました", e);
        }
        return result;
    }
}
