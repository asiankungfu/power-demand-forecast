package com.asiankungfu.powerforecast.forecast;

import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import com.asiankungfu.powerforecast.persistence.HolidayRepository;
import com.asiankungfu.powerforecast.persistence.ObservationRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 対象日 D の48コマを予測して保存する。
 *
 * <p>使う情報は「D-2 と D-7 の実績」と「48時間前に出た予報気温」と「祝日」だけ。
 * これらは前日12時の時点で手に入るので、本番でも評価時と同じ条件で予測できる。
 * 入力が欠けたコマや、モデルが無い場合は「1週間前の同じコマ」で代用し、
 * どちらの方法で出したかを method 列に残す。
 */
@Service
public class ForecastService {

    private static final Logger log = LoggerFactory.getLogger(ForecastService.class);
    public static final String METHOD_BASELINE = "baseline:lag7";

    private final ObservationRepository observations;
    private final HolidayRepository holidays;
    private final ModelProvider models;

    public ForecastService(ObservationRepository observations, HolidayRepository holidays, ModelProvider models) {
        this.observations = observations;
        this.holidays = holidays;
        this.models = models;
    }

    public Result forecast(LocalDate target) {
        Double[] lag2 = observations.findDay(Series.TEPCO_ACTUAL, target.minusDays(2));
        Double[] lag7 = observations.findDay(Series.TEPCO_ACTUAL, target.minusDays(7));
        Double[] temp = observations.findDay(Series.TEMP_FORECAST_D2, target);
        boolean holiday = holidays.isHoliday(target);
        var model = models.current();

        List<Observation> modelRows = new ArrayList<>();
        List<Observation> baselineRows = new ArrayList<>();
        List<Observation> fallbackRows = new ArrayList<>();
        for (int slot = 1; slot <= Observation.SLOTS_PER_DAY; slot++) {
            if (lag7[slot] == null) {
                continue; // ベースラインすら出せないコマは予測しない（推測で埋めない）
            }
            baselineRows.add(new Observation(Series.BASELINE_LAG7, target, slot, lag7[slot]));
            if (model.isPresent() && lag2[slot] != null && temp[slot] != null) {
                double[] x = FeatureBuilder.build(new FeatureBuilder.Inputs(
                        target, slot, lag2[slot], lag7[slot], temp[slot], holiday));
                modelRows.add(new Observation(Series.MODEL_FORECAST, target, slot, model.get().predict(x)));
            } else {
                fallbackRows.add(new Observation(Series.MODEL_FORECAST, target, slot, lag7[slot]));
            }
        }

        observations.upsert(baselineRows, METHOD_BASELINE);
        if (!modelRows.isEmpty()) {
            observations.upsert(modelRows, model.get().label());
        }
        if (!fallbackRows.isEmpty()) {
            observations.upsert(fallbackRows, METHOD_BASELINE);
        }
        Result r = new Result(target, modelRows.size(), fallbackRows.size(),
                Observation.SLOTS_PER_DAY - baselineRows.size(), model.map(LinearModel::label).orElse(METHOD_BASELINE));
        log.info("予測を保存しました target={} model_slots={} fallback_slots={} skipped_slots={} method={}",
                r.target(), r.modelSlots(), r.fallbackSlots(), r.skippedSlots(), r.method());
        return r;
    }

    /**
     * @param modelSlots    モデルで予測したコマ数
     * @param fallbackSlots 入力不足などでベースラインで代用したコマ数
     * @param skippedSlots  予測できなかったコマ数
     */
    public record Result(LocalDate target, int modelSlots, int fallbackSlots, int skippedSlots, String method) {

        public boolean complete() {
            return skippedSlots == 0 && fallbackSlots == 0;
        }
    }
}
