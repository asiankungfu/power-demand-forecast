package com.asiankungfu.powerforecast.source;

import com.asiankungfu.powerforecast.config.AppProperties;
import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 東京電力が前日夕方に公表する「翌日の予測」CSV。画面で本サービスの予測と並べる参考値。 */
@Component
@Order(2)
public class TepcoNextDayForecastSource implements TimeSeriesSource {

    private final HttpFetcher fetcher;
    private final URI uri;

    public TepcoNextDayForecastSource(HttpFetcher fetcher, AppProperties props) {
        this.fetcher = fetcher;
        this.uri = URI.create(props.tepco().nextDayForecastUrl());
    }

    @Override
    public String name() {
        return "tepco-next-day-forecast";
    }

    @Override
    public List<Observation> fetch(LocalDate from, LocalDate to) {
        return fetcher.get(uri)
                .map(raw -> TepcoAreaCsvParser.parse(TepcoAreaCsvParser.decode(raw), Series.TEPCO_FORECAST))
                .orElse(List.of())
                .stream()
                .filter(o -> !o.date().isBefore(from) && !o.date().isAfter(to))
                .toList();
    }
}
