package com.asiankungfu.powerforecast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 電力需要予測Webサービスの起動クラス。
 *
 * <p>役割の全体像:
 * <ul>
 *   <li>source   … 外部データの取得（{@link com.asiankungfu.powerforecast.source.TimeSeriesSource} で差し替え可能）</li>
 *   <li>ingest   … 取得したデータを DB に保存するジョブ</li>
 *   <li>forecast … 特徴量の作成と推論（Python で学習した係数を使う）</li>
 *   <li>api/web  … REST API と画面</li>
 *   <li>security/audit/observability/health … 認証・操作ログ・アクセスログ・ヘルスチェック</li>
 * </ul>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PowerForecastApplication {

    public static void main(String[] args) {
        SpringApplication.run(PowerForecastApplication.class, args);
    }
}
