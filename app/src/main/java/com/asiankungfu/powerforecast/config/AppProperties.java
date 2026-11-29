package com.asiankungfu.powerforecast.config;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * application.yml の app.* をまとめた設定。秘密情報（API キーのハッシュ）は環境変数から渡す。
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        @DefaultValue Tepco tepco,
        @DefaultValue Weather weather,
        @DefaultValue Holidays holidays,
        @DefaultValue Security security,
        @DefaultValue Http http) {

    /** 東京電力パワーグリッド「でんき予報」のファイルの場所。 */
    public record Tepco(
            @DefaultValue("https://www4.tepco.co.jp/forecast/html/images/AREA_{yyyymm}.zip") @NotBlank String monthlyZipUrl,
            @DefaultValue("https://www4.tepco.co.jp/forecast/html/images/AREA_ONCE_YOSOKU.csv") @NotBlank String nextDayForecastUrl) {
    }

    /** Open-Meteo の過去予報 API。学習時と同じく「48時間前の予報」を使う。 */
    public record Weather(
            @DefaultValue("https://previous-runs-api.open-meteo.com/v1/forecast") @NotBlank String url,
            @DefaultValue("35.6895") double latitude,
            @DefaultValue("139.6917") double longitude,
            @DefaultValue("jma_seamless") String model,
            @DefaultValue("temperature_2m_previous_day2") String variable) {
    }

    public record Holidays(
            @DefaultValue("https://www8.cao.go.jp/chosei/shukujitsu/syukujitsu.csv") @NotBlank String url) {
    }

    /**
     * API キーは平文を保存せず、SHA-256 のハッシュ（16進）だけを環境変数で渡す。
     * adminKeySha256 が空なら管理用 API は誰も使えない（安全側に倒す）。
     */
    public record Security(
            @DefaultValue("") String adminKeySha256) {
    }

    public record Http(
            @DefaultValue("power-demand-forecast/1.0 (student portfolio; non-commercial)") String userAgent,
            @DefaultValue("30s") Duration timeout) {
    }
}
