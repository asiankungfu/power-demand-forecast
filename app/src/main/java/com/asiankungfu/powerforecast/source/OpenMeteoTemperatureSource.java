package com.asiankungfu.powerforecast.source;

import com.asiankungfu.powerforecast.config.AppProperties;
import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Open-Meteo の Previous Runs API から「対象時刻の48時間前に出た予報気温」を取る。
 *
 * <p>学習（Python）と同じ変数を使うので、学習時と本番で入力の性質がずれない。
 * 48時間前の予報は、翌日のどの時刻についても前日12時より前に発表済みなので、
 * 予測の締め時刻のルールも自然に守られる。1時間ごとの値を30分コマ2つに割り当てる。
 * 出典：Open-Meteo.com（CC BY 4.0）。
 */
@Component
@Order(3)
public class OpenMeteoTemperatureSource implements TimeSeriesSource {

    private final HttpFetcher fetcher;
    private final AppProperties.Weather cfg;
    private final ObjectMapper mapper;

    public OpenMeteoTemperatureSource(HttpFetcher fetcher, AppProperties props, ObjectMapper mapper) {
        this.fetcher = fetcher;
        this.cfg = props.weather();
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "open-meteo-temperature";
    }

    /** 1回の問い合わせで頼む最大日数（長期間の取り直しでも応答が大きくなりすぎないように分ける）。 */
    static final int MAX_DAYS_PER_REQUEST = 180;

    @Override
    public List<Observation> fetch(LocalDate from, LocalDate to) {
        List<Observation> result = new ArrayList<>();
        for (LocalDate a = from; !a.isAfter(to); a = a.plusDays(MAX_DAYS_PER_REQUEST)) {
            LocalDate b = a.plusDays(MAX_DAYS_PER_REQUEST - 1L);
            result.addAll(fetchChunk(a, b.isAfter(to) ? to : b));
        }
        return result;
    }

    private List<Observation> fetchChunk(LocalDate from, LocalDate to) {
        URI uri = UriComponentsBuilder.fromUriString(cfg.url())
                .queryParam("latitude", cfg.latitude())
                .queryParam("longitude", cfg.longitude())
                .queryParam("hourly", cfg.variable())
                .queryParam("models", cfg.model())
                .queryParam("timezone", "Asia/Tokyo")
                .queryParam("start_date", from)
                .queryParam("end_date", to)
                .build().toUri();
        return fetcher.get(uri).map(this::parse).orElse(List.of());
    }

    List<Observation> parse(byte[] json) {
        try {
            JsonNode hourly = mapper.readTree(json).path("hourly");
            JsonNode times = hourly.path("time");
            JsonNode values = null;
            for (Map.Entry<String, JsonNode> e : hourly.properties()) {
                if (e.getKey().startsWith(cfg.variable())) {
                    values = e.getValue();
                    break;
                }
            }
            if (values == null || !times.isArray()) {
                throw new SourceException("Open-Meteo: 応答に " + cfg.variable() + " がありません");
            }
            List<Observation> result = new ArrayList<>();
            for (int i = 0; i < times.size(); i++) {
                JsonNode v = values.get(i);
                if (v == null || v.isNull()) {
                    continue; // まだ予報が無い時刻は推測で埋めない
                }
                LocalDateTime t = LocalDateTime.parse(times.get(i).asText());
                int firstSlot = t.getHour() * 2 + 1;
                result.add(new Observation(Series.TEMP_FORECAST_D2, t.toLocalDate(), firstSlot, v.asDouble()));
                result.add(new Observation(Series.TEMP_FORECAST_D2, t.toLocalDate(), firstSlot + 1, v.asDouble()));
            }
            return result;
        } catch (IOException e) {
            throw new SourceException("Open-Meteo: JSON を読めません", e);
        }
    }
}
