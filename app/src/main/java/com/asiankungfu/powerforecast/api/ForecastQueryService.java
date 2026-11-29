package com.asiankungfu.powerforecast.api;

import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import com.asiankungfu.powerforecast.persistence.ObservationRepository;
import com.asiankungfu.powerforecast.persistence.ObservationRepository.ErrorSummary;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 画面と参照用 API に出すデータを組み立てる（読み取り専用）。 */
@Service
public class ForecastQueryService {

    /** 30分間の電力量[kWh] を、その30分の平均電力[万kW] に直す（×2 で kW、÷10000 で 万kW）。 */
    public static double toManKw(double kwhPer30min) {
        return kwhPer30min * 2 / 10_000;
    }

    private final ObservationRepository observations;

    public ForecastQueryService(ObservationRepository observations) {
        this.observations = observations;
    }

    public DayView day(LocalDate date) {
        Map<Series, Double[]> all = observations.findDayAllSeries(date);
        List<SlotView> slots = new ArrayList<>();
        for (int k = 1; k <= Observation.SLOTS_PER_DAY; k++) {
            slots.add(new SlotView(k, Observation.slotStart(k),
                    manKw(all.get(Series.TEPCO_ACTUAL)[k]),
                    manKw(all.get(Series.MODEL_FORECAST)[k]),
                    manKw(all.get(Series.TEPCO_FORECAST)[k]),
                    manKw(all.get(Series.BASELINE_LAG7)[k]),
                    all.get(Series.TEMP_FORECAST_D2)[k]));
        }
        String method = observations.findMethod(Series.MODEL_FORECAST, date).orElse(null);
        return new DayView(date, "万kW（30分平均）", method, slots, accuracy(date, date));
    }

    public AccuracyView accuracy(LocalDate from, LocalDate to) {
        return new AccuracyView(from, to,
                observations.meanAbsolutePercentError(Series.MODEL_FORECAST, from, to).orElse(null),
                observations.meanAbsolutePercentError(Series.BASELINE_LAG7, from, to).orElse(null),
                observations.meanAbsolutePercentError(Series.TEPCO_FORECAST, from, to).orElse(null));
    }

    private static Double manKw(Double v) {
        return v == null ? null : Math.round(toManKw(v) * 10) / 10.0;
    }

    public record SlotView(int slot, String start, Double actual, Double model, Double tepcoForecast,
                           Double baselineLag7, Double tempC) {
    }

    public record DayView(LocalDate date, String unit, String method, List<SlotView> slots, AccuracyView accuracy) {
    }

    /** 実績がまだ無い期間は null。件数（日数・コマ数）も一緒に返し、数字だけが一人歩きしないようにする。 */
    public record AccuracyView(LocalDate from, LocalDate to, ErrorSummary model, ErrorSummary baselineLag7,
                               ErrorSummary tepcoForecast) {
    }
}
