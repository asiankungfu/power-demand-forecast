package com.asiankungfu.powerforecast.source;

import com.asiankungfu.powerforecast.config.AppProperties;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 内閣府「国民の祝日」CSV（公共データ利用規約 第1.0版）。 */
@Component
public class HolidaySource {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy/M/d");

    private final HttpFetcher fetcher;
    private final URI uri;

    public HolidaySource(HttpFetcher fetcher, AppProperties props) {
        this.fetcher = fetcher;
        this.uri = URI.create(props.holidays().url());
    }

    /** 日付 → 祝日名。取得できなければ空。 */
    public Map<LocalDate, String> fetch() {
        return fetcher.get(uri).map(raw -> parse(TepcoAreaCsvParser.decode(raw))).orElse(Map.of());
    }

    static Map<LocalDate, String> parse(String text) {
        Map<LocalDate, String> result = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String[] c = line.split(",", -1);
            if (c.length < 2) {
                continue;
            }
            try {
                result.put(LocalDate.parse(c[0].strip(), FORMAT), c[1].strip());
            } catch (DateTimeParseException ignored) {
                // 見出し行
            }
        }
        return result;
    }
}
