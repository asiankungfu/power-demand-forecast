package com.asiankungfu.powerforecast.forecast;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 特徴量の作成。Python 側 ml/forecast_ml/features.py の build_feature_row と1対1で対応する。
 *
 * <p>どちらかを変えたら FEATURE_SPEC_VERSION を上げ、照合テスト（FeatureBuilderParityTest）を通すこと。
 * 並び順も意味を持つ（係数の並びと一致させるため）。
 */
public final class FeatureBuilder {

    public static final int FEATURE_SPEC_VERSION = 1;
    public static final double HDD_BASE_C = 18.0;
    public static final double CDD_BASE_C = 22.0;
    /** 日中とみなすコマ（9:00〜18:00 = コマ19〜36）。 */
    public static final int DAYTIME_FIRST_SLOT = 19;
    public static final int DAYTIME_LAST_SLOT = 36;

    public static final List<String> FEATURE_NAMES = buildNames();

    private FeatureBuilder() {
    }

    private static List<String> buildNames() {
        List<String> names = new ArrayList<>(List.of(
                "lag2", "lag7", "hdd", "cdd", "hdd_daytime", "cdd_daytime", "is_holiday", "is_year_end"));
        for (int i = 1; i <= 6; i++) {
            names.add("dow_" + i);
        }
        for (int k = 2; k <= 48; k++) {
            names.add("slot_" + k);
        }
        return Collections.unmodifiableList(names);
    }

    /** 1コマ分の入力。lag2 は2日前、lag7 は7日前の同じコマの実績。 */
    public record Inputs(LocalDate targetDate, int slot, double lag2, double lag7, double tempC, boolean holiday) {
    }

    public static double[] build(Inputs in) {
        double[] x = new double[FEATURE_NAMES.size()];
        double hdd = Math.max(0.0, HDD_BASE_C - in.tempC());
        double cdd = Math.max(0.0, in.tempC() - CDD_BASE_C);
        double daytime = (in.slot() >= DAYTIME_FIRST_SLOT && in.slot() <= DAYTIME_LAST_SLOT) ? 1.0 : 0.0;
        x[0] = in.lag2();
        x[1] = in.lag7();
        x[2] = hdd;
        x[3] = cdd;
        x[4] = hdd * daytime;
        x[5] = cdd * daytime;
        x[6] = in.holiday() ? 1.0 : 0.0;
        x[7] = isYearEnd(in.targetDate()) ? 1.0 : 0.0;
        // 曜日：月曜を基準（すべて0）にして、火〜日を dow_1〜dow_6 に置く。Python の weekday() と同じ。
        int dow = in.targetDate().getDayOfWeek().getValue() - DayOfWeek.MONDAY.getValue(); // 月=0 … 日=6
        if (dow >= 1) {
            x[8 + dow - 1] = 1.0;
        }
        // 時間帯：コマ1を基準にして、コマ2〜48を slot_2〜slot_48 に置く。
        if (in.slot() >= 2) {
            x[14 + in.slot() - 2] = 1.0;
        }
        return x;
    }

    /** 年末年始（12/29〜1/3）。 */
    public static boolean isYearEnd(LocalDate d) {
        return (d.getMonthValue() == 12 && d.getDayOfMonth() >= 29)
                || (d.getMonthValue() == 1 && d.getDayOfMonth() <= 3);
    }
}
