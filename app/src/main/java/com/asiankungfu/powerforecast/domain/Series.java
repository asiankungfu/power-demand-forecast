package com.asiankungfu.powerforecast.domain;

/**
 * DB に保存する時系列の種類。
 *
 * <p>DB の列は文字列（code）なので、電力以外のデータ（例：ガス需要）を足すときも
 * テーブルを変えずに種類を増やすだけで済む。
 */
public enum Series {
    /** 東京エリアの需要の実績（30分kWh）。 */
    TEPCO_ACTUAL("tepco_actual"),
    /** 東京電力が前日夕方に公表する予測（30分kWh）。比較の参考値。 */
    TEPCO_FORECAST("tepco_forecast"),
    /** 予報気温（対象時刻の48時間前に出た予報、℃）。 */
    TEMP_FORECAST_D2("temp_forecast_d2"),
    /** 本サービスの予測（30分kWh）。 */
    MODEL_FORECAST("model_forecast"),
    /** ベースライン：1週間前の同じコマ。 */
    BASELINE_LAG7("baseline_lag7");

    private final String code;

    Series(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static Series fromCode(String code) {
        for (Series s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        throw new IllegalArgumentException("未知の系列です: " + code);
    }
}
