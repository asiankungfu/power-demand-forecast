package com.asiankungfu.powerforecast.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.asiankungfu.powerforecast.config.AppProperties;
import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import com.asiankungfu.powerforecast.support.Fixtures;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.Charset;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TepcoSourcesTest {

    private static final AppProperties PROPS = Fixtures.defaultProperties();

    @Test
    void parsesDemandAndSkipsFutureZeros() {
        List<Observation> rows = TepcoAreaCsvParser.parse(Fixtures.SAMPLE_CSV, Series.TEPCO_ACTUAL);
        assertThat(rows).extracting(Observation::slot).containsExactly(1, 2);
        assertThat(rows.get(0).value()).isEqualTo(12_345_678.0);
        assertThat(rows.get(0).date()).isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test
    void decodesShiftJis() {
        byte[] sjis = Fixtures.SAMPLE_CSV.getBytes(Charset.forName("windows-31j"));
        assertThat(TepcoAreaCsvParser.decode(sjis)).isEqualTo(Fixtures.SAMPLE_CSV);
    }

    @Test
    void missingHeaderIsAnError() {
        assertThatThrownBy(() -> TepcoAreaCsvParser.parse("a,b\n1,2\n", Series.TEPCO_ACTUAL))
                .isInstanceOf(SourceException.class);
    }

    @Test
    void classifiesFilesByName() {
        assertThat(TepcoMonthlyZipSource.classify("20261127_AREA_JISEKI.csv")).contains(Series.TEPCO_ACTUAL);
        assertThat(TepcoMonthlyZipSource.classify("20261127_AREA_YOSOKU.csv")).contains(Series.TEPCO_FORECAST);
        assertThat(TepcoMonthlyZipSource.classify("20261127_AREA_BGKEI.csv")).isEmpty();
    }

    @Test
    void monthlyZipSourceFetchesEveryMonthInRangeAndFilters() {
        List<URI> requested = new ArrayList<>();
        HttpFetcher fake = uri -> {
            requested.add(uri);
            if (uri.toString().contains("AREA_202611")) {
                return Optional.of(Fixtures.monthZip(LocalDate.of(2026, 11, 20), 10));
            }
            return Optional.empty(); // 12月はまだ公開されていない
        };
        var source = new TepcoMonthlyZipSource(fake, PROPS);
        List<Observation> rows = source.fetch(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 2));
        assertThat(requested).extracting(URI::toString)
                .containsExactly("https://www4.tepco.co.jp/forecast/html/images/AREA_202611.zip",
                        "https://www4.tepco.co.jp/forecast/html/images/AREA_202612.zip");
        assertThat(rows).allMatch(o -> !o.date().isBefore(LocalDate.of(2026, 11, 25)));
        assertThat(rows).filteredOn(o -> o.series() == Series.TEPCO_ACTUAL).hasSize(5 * 48);
        assertThat(rows).filteredOn(o -> o.series() == Series.TEPCO_FORECAST).hasSize(5 * 48);
    }

    @Test
    void openMeteoMapsEachHourToTwoSlotsAndSkipsNulls() {
        HttpFetcher fake = uri -> Optional.of("""
                {"hourly":{"time":["2026-12-01T00:00","2026-12-01T01:00","2026-12-01T02:00"],
                 "temperature_2m_previous_day2":[5.5,6.0,null]}}
                """.getBytes());
        var source = new OpenMeteoTemperatureSource(fake, PROPS, new ObjectMapper());
        List<Observation> rows = source.fetch(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1));
        assertThat(rows).extracting(Observation::slot).containsExactly(1, 2, 3, 4);
        assertThat(rows).extracting(Observation::value).containsExactly(5.5, 5.5, 6.0, 6.0);
    }

    @Test
    void openMeteoSplitsLongRangesIntoChunks() {
        List<URI> requested = new ArrayList<>();
        HttpFetcher fake = uri -> {
            requested.add(uri);
            return Optional.of("{\"hourly\":{\"time\":[],\"temperature_2m_previous_day2\":[]}}".getBytes());
        };
        new OpenMeteoTemperatureSource(fake, PROPS, new ObjectMapper())
                .fetch(LocalDate.of(2022, 4, 1), LocalDate.of(2023, 3, 31));
        assertThat(requested).hasSize(3); // 365日 ÷ 180日 → 3回
        assertThat(requested.get(0).toString()).contains("start_date=2022-04-01", "end_date=2022-09-27");
    }

    @Test
    void holidayCsv() {
        var map = HolidaySource.parse("国民の祝日・休日月日,国民の祝日・休日名称\n2026/1/1,元日\n2026/1/12,成人の日\n");
        assertThat(map).containsKeys(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 12)).hasSize(2);
    }
}
