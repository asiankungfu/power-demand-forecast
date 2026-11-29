package com.asiankungfu.powerforecast.source;

import com.asiankungfu.powerforecast.domain.Observation;
import java.time.LocalDate;
import java.util.List;

/**
 * 外部の時系列データを取得する部品の共通の窓口。
 *
 * <p>取り込み処理（{@link com.asiankungfu.powerforecast.ingest.IngestionService}）は
 * このインターフェースだけを知っていて、具体的な取得先（東京電力・Open-Meteo・CSV ファイルなど）を知らない。
 * 取得先を増やすときは、このインターフェースを実装したクラスを1つ作って Spring の Bean にすればよく、
 * 呼び出し側のコードは変えなくて済む（Strategy パターン）。
 */
public interface TimeSeriesSource {

    /** ログやジョブ記録に出す名前。 */
    String name();

    /**
     * 指定した期間（両端を含む）のデータを返す。
     * 取得先にまだ無い日は、例外にせず結果に含めないこと。
     *
     * @throws SourceException 通信エラーや形式の異常など、取得そのものに失敗したとき
     */
    List<Observation> fetch(LocalDate from, LocalDate to);
}
