package com.asiankungfu.powerforecast.health;

import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import com.asiankungfu.powerforecast.persistence.ObservationRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 「サーバーは動いているのに予測が古い」という障害を見つけるためのヘルスチェック。
 *
 * <p>毎日のジョブは前日の 12 時ごろに翌日分を作る。猶予を見て 14 時を過ぎたら
 * 翌日分の48コマがそろっていることを求め、それより前は当日分がそろっていればよしとする。
 * そろっていなければ DOWN にし、GitHub Actions の監視が失敗としてメールを送る。
 */
@Component("forecastFreshness")
public class ForecastFreshnessHealthIndicator implements HealthIndicator {

    static final LocalTime DEADLINE = LocalTime.of(14, 0);

    private final ObservationRepository observations;
    private final Clock clock;

    public ForecastFreshnessHealthIndicator(ObservationRepository observations, Clock clock) {
        this.observations = observations;
        this.clock = clock;
    }

    @Override
    public Health health() {
        LocalDate today = LocalDate.now(clock);
        LocalDate required = LocalTime.now(clock).isBefore(DEADLINE) ? today : today.plusDays(1);
        int slots = observations.countDay(Series.MODEL_FORECAST, required);
        Health.Builder b = slots >= Observation.SLOTS_PER_DAY ? Health.up() : Health.down();
        return b.withDetail("requiredDate", required.toString())
                .withDetail("slots", slots)
                .withDetail("latestForecastDate", observations.latestDate(Series.MODEL_FORECAST)
                        .map(LocalDate::toString).orElse("none"))
                .build();
    }
}
