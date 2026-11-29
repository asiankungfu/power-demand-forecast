package com.asiankungfu.powerforecast.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import com.asiankungfu.powerforecast.persistence.HolidayRepository;
import com.asiankungfu.powerforecast.persistence.ObservationRepository;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ForecastServiceTest {

    private static final LocalDate TARGET = LocalDate.of(2026, 12, 2);

    private ObservationRepository observations;
    private HolidayRepository holidays;
    private ModelProvider models;

    @BeforeEach
    void setUp() {
        observations = mock(ObservationRepository.class);
        holidays = mock(HolidayRepository.class);
        models = mock(ModelProvider.class);
        when(observations.findDay(eq(Series.TEPCO_ACTUAL), eq(TARGET.minusDays(2)))).thenReturn(full(100.0));
        when(observations.findDay(eq(Series.TEPCO_ACTUAL), eq(TARGET.minusDays(7)))).thenReturn(full(200.0));
        when(observations.findDay(eq(Series.TEMP_FORECAST_D2), eq(TARGET))).thenReturn(full(10.0));
    }

    private static Double[] full(double v) {
        Double[] a = new Double[Observation.SLOTS_PER_DAY + 1];
        Arrays.fill(a, 1, a.length, v);
        return a;
    }

    /** lag2 の係数だけ 1、ほかは 0 のモデル → 予測値は lag2 と同じになるはず。 */
    private static LinearModel lag2OnlyModel() {
        double[] coef = new double[FeatureBuilder.FEATURE_NAMES.size()];
        coef[0] = 1.0;
        return new LinearModel(FeatureBuilder.FEATURE_SPEC_VERSION, FeatureBuilder.FEATURE_NAMES, coef, 0.0,
                Map.of("trainedOn", "test"));
    }

    @Test
    void usesTwoDaysAndSevenDaysBeforeAndTheModel() {
        when(models.current()).thenReturn(Optional.of(lag2OnlyModel()));
        var result = new ForecastService(observations, holidays, models).forecast(TARGET);

        assertThat(result.modelSlots()).isEqualTo(48);
        assertThat(result.fallbackSlots()).isZero();
        assertThat(result.complete()).isTrue();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Observation>> rows = ArgumentCaptor.forClass(Collection.class);
        verify(observations).upsert(rows.capture(), eq("Ridge test"));
        assertThat(rows.getValue()).hasSize(48).allMatch(o -> o.value() == 100.0 && o.series() == Series.MODEL_FORECAST);
    }

    @Test
    void fallsBackToLastWeekWhenThereIsNoModel() {
        when(models.current()).thenReturn(Optional.empty());
        var result = new ForecastService(observations, holidays, models).forecast(TARGET);
        assertThat(result.modelSlots()).isZero();
        assertThat(result.fallbackSlots()).isEqualTo(48);
        assertThat(result.method()).isEqualTo(ForecastService.METHOD_BASELINE);
    }

    @Test
    void fallsBackOnlyForSlotsWithMissingInputsAndSkipsWhenNoBaseline() {
        when(models.current()).thenReturn(Optional.of(lag2OnlyModel()));
        Double[] temp = full(10.0);
        temp[5] = null;                 // 気温が無いコマ → ベースラインで代用
        Double[] lag7 = full(200.0);
        lag7[6] = null;                 // 1週間前も無いコマ → 予測しない
        when(observations.findDay(eq(Series.TEMP_FORECAST_D2), eq(TARGET))).thenReturn(temp);
        when(observations.findDay(eq(Series.TEPCO_ACTUAL), eq(TARGET.minusDays(7)))).thenReturn(lag7);

        var result = new ForecastService(observations, holidays, models).forecast(TARGET);
        assertThat(result.modelSlots()).isEqualTo(46);
        assertThat(result.fallbackSlots()).isEqualTo(1);
        assertThat(result.skippedSlots()).isEqualTo(1);
        assertThat(result.complete()).isFalse();
        verify(observations, atLeastOnce()).upsert(anyCollection(), eq(ForecastService.METHOD_BASELINE));
    }
}
