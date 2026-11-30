# 設計書

## 1. 目的と範囲

東京エリアの翌日の電力需要を30分ごと（48コマ）に予測し、Web 画面と API で公開する。
無料の範囲でクラウドに置いて継続稼働させ、監視・アラート・ログ・障害対応の記録まで残す。

対象外：商用利用、リアルタイム（当日中）の予測、東京以外のエリア（設計上は差し替え可能）。

## 2. 全体構成

```mermaid
flowchart TB
  subgraph sources[公開データ]
    T[東京電力PG でんき予報]
    O[Open-Meteo 過去予報]
    H[内閣府 祝日CSV]
  end
  subgraph render[Render 無料枠（シンガポール）]
    A[Spring Boot<br>取得・推論・API・画面・認証・操作ログ]
  end
  N[(Neon PostgreSQL<br>シンガポール)]
  G[GitHub Actions<br>CI・定期実行・監視・SLO集計]
  P[Python（手元）<br>学習・評価・係数の書き出し]
  U[利用者<br>PC・スマホ]
  T & O & H --> A
  A <--> N
  G -- 管理用API（APIキー） --> A
  G -- 失敗時 --> M[メール通知]
  P -- model.json --> A
  U --> A
```

| 部品 | 技術 | 役割 |
|---|---|---|
| アプリ | Java 17 / Spring Boot 3.5 | 取得・推論・REST API・画面（Thymeleaf + Chart.js） |
| DB | PostgreSQL（Neon 無料枠） | 実績・予測・祝日・ジョブ記録・操作ログ |
| 学習 | Python（pandas, scikit-learn, LightGBM） | 特徴量・学習・評価・モデルの書き出し |
| CI/運用 | GitHub Actions | テスト・脆弱性チェック・定期ジョブ・外形監視・SLO 集計 |
| 構成管理 | Render Blueprint（`render.yaml`） | サーバー構成をコードで管理 |

## 3. 予測の設計

### 3.1 締め時刻のルール

対象日 D の予測には、**前日 D-1 の 12:00 時点で手に入る情報だけ**を使う。評価でも本番でも同じルールにすることで、評価の数字が本番の実力と一致するようにする。

| 入力 | 中身 | 12:00 に手に入る理由 |
|---|---|---|
| lag2 | D-2 の同じコマの実績 | D-2 は丸1日終わっている |
| lag7 | D-7 の同じコマの実績 | 同上（同じ曜日） |
| 予報気温 | 対象時刻の48時間前に出た予報（Open-Meteo `previous_day2`） | D のどの時刻でも、48時間前は D-1 12:00 より前 |
| 曜日・祝日・年末年始・時刻 | カレンダー | 事前に決まっている |

前日（D-1）の同じ時刻の実績は、D-1 の午後の分がまだ無いので使わない。ベースラインも同じルールで「2日前」「1週間前」とした。

### 3.2 モデル

- 線形回帰（Ridge）。標準化は係数に畳み込んで書き出す（`y = 切片 + Σ 係数×特徴量`）
- 選んだ理由：本番の推論を Java で行うため。係数の掛け算と足し算だけで再現でき、Python と Java の結果が一致することをテストで保証しやすい。LightGBM は評価レポートの比較対象として残す
- 特徴量の定義は Python の `features.py` と Java の `FeatureBuilder` で1対1に対応させ、`FEATURE_SPEC_VERSION` で管理する。照合テスト（`FeatureBuilderParityTest`）が、Python が出力した40件の入力と期待値を Java で再計算して比べる
- モデルが無い・入力が欠けたコマは「1週間前の同じコマ」で代用し、どちらで出したかを `method` 列に残す（モデルが有るふりをしない）

### 3.3 評価

- 学習 2022-04-01〜2024-03-31 / 検証 2024-04-01〜2025-03-31 / テスト 2025-04-01〜2026-03-31（重なりなし）
- ハイパーパラメータ（alpha）は検証期間だけで選び、テスト期間は学習＋検証で学び直したモデルで1回だけ測る
- 指標：30分ごとの MAPE と、日ごとの最大需要の MAPE。期間とコマ数・日数を必ず併記する
- 比較対象：2日前・1週間前の同じコマ（ベースライン）、東京電力の前日予測（参考。前日夕方に公表されるため本モデルより新しい情報を使える）
- 結果：`docs/evaluation/report.md`（`python -m forecast_ml.cli report` が実データから自動生成）

## 4. データ取得の抽象化

```java
public interface TimeSeriesSource {
    String name();
    List<Observation> fetch(LocalDate from, LocalDate to);
}
```

- 実装：`TepcoMonthlyZipSource`（実績・東京電力の予測）、`TepcoNextDayForecastSource`（翌日予測）、`OpenMeteoTemperatureSource`（予報気温）
- `IngestionService` は `List<TimeSeriesSource>` を受け取って順に呼ぶだけで、具体的な取得先を知らない。取得先を増やすときはクラスを1つ追加して Bean にすればよい
- 1つの取得先が失敗しても他は続け、失敗した取得先と理由を結果とログに残す
- HTTP の部分は `HttpFetcher` に分けてあり、テストでは偽物に差し替えてネットワークなしで確かめる
- DB の `observation` テーブルは `series` 列（文字列）で種類を分ける汎用の形なので、電力以外のデータもテーブルを変えずに入る

## 5. データモデル

| テーブル | 主キー | 内容 |
|---|---|---|
| observation | (series, target_date, slot) | 実績・予測・予報気温など。`method` に予測方法 |
| holiday | day | 祝日 |
| job_run | id | ジョブの開始・終了・状態・詳細・リクエストID |
| audit_log | id | 操作ログ（だれが・いつ・何を・対象・結果・リクエストID・IP） |

マイグレーションは Flyway（`db/migration/V1__init.sql`）。

## 6. API

| メソッド | パス | 認可 | 内容 |
|---|---|---|---|
| GET | `/api/v1/forecasts/{date}` | 公開 | 48コマの実績・予測・東京電力の予測・ベースライン・予報気温（万kW） |
| GET | `/api/v1/accuracy?days=7` | 公開 | 直近の MAPE（本モデル・ベースライン・東京電力）と件数 |
| GET | `/api/v1/status` | 公開 | 最新データの日付・使用中のモデル・直近のジョブ |
| POST | `/api/v1/admin/jobs/daily` | ADMIN | 取り込み＋翌日の予測 |
| POST | `/api/v1/admin/jobs/ingest?from&to` | ADMIN | 期間を指定して取り込み |
| POST | `/api/v1/admin/jobs/forecast?date` | ADMIN | 指定日の予測を作り直す |
| GET | `/api/v1/admin/audit-logs` | ADMIN | 操作ログ |
| GET | `/actuator/health`, `/liveness`, `/readiness` | 公開 | ヘルスチェック |

仕様書は `/swagger-ui.html`（springdoc が自動生成）。エラーは RFC 9457 の Problem Details 形式。

## 7. セキュリティ

| 項目 | 対策 |
|---|---|
| 認証・権限 | `X-API-Key` ヘッダの API キー。サーバーには SHA-256 のハッシュだけを置き、`MessageDigest.isEqual` で比較。一致すれば ROLE_ADMIN。未設定なら管理用 API は誰も使えない |
| 認可の既定 | 公開してよいパスだけを列挙し、それ以外は `denyAll`（書き忘れを公開しない） |
| 秘密情報 | DB の接続情報と API キーのハッシュは環境変数（Render）と GitHub Secrets のみ。CI で gitleaks が混入を検知 |
| 依存ライブラリ | CI で Trivy（HIGH/CRITICAL で失敗）と pip-audit。Dependabot で毎週更新を提案 |
| HTTP ヘッダ | CSP・Referrer-Policy・X-Frame-Options 相当（`frame-ancestors 'none'`）など |
| エラー応答 | スタックトレースや内部の情報を返さない |
| ログ | API キーやクエリ文字列をログに出さない。リクエストIDは文字種と長さを制限 |
| 操作ログ | `@Audited` を付けたメソッドを AOP で記録。失敗した操作も残す。本体が巻き戻っても残るよう別トランザクション |
| コンテナ | 実行用イメージは JRE のみ、root ではないユーザーで動かす |

## 8. 信頼性と運用

### 8.1 SLO

| SLO | 目標 | 測り方 |
|---|---|---|
| ① 可用性 | 99.0% | 30分ごとの外形監視で、`/actuator/health/liveness` が起動時間込みで60秒以内に 200 を返した割合 |
| ② 予測の鮮度 | 95.0% | 30分ごとの監視で、期限（14時）を過ぎたら翌日分の48コマがそろっている割合 |

Render の無料枠は15分アクセスが無いとスリープし、起動に約1分かかる。常にアクセスして止めない使い方は Render が控えるよう求めているので行わない。そのため①は「起動時間込み」で定義し、起動にかかった時間も毎回記録する。監視が30分間隔なので、30分未満の停止は見逃す可能性がある（制約として明記）。

### 8.2 ログの設計

1つのリクエストに `X-Request-Id` を振り（呼び出し側が付けたものは引き継ぐ）、次の4つを同じ ID でつなげる。

- アクセスログ（method・path・status・処理時間・IP）
- アプリのログ（外部取得の結果と時間、予測のコマ数など）
- ジョブ記録（job_run）
- 操作ログ（audit_log）

本番は構造化ログ（ECS 形式の JSON）で出す。障害時は「GitHub Actions の実行ログにある request_id → Render のログ → job_run / audit_log」の順にたどる（手順は `docs/ops/runbook.md`）。

### 8.3 定期実行

アプリ内のスケジューラは使わず、GitHub Actions から管理用 API を呼ぶ（スリープ中は動かないため）。

- 11:40 JST：取り込み＋翌日の予測
- 19:10 JST：修正された実績と東京電力の翌日予測の取り込み
- GitHub の定期実行は数分〜数十分遅れることがある。実際の実行時刻は job_run に残る

## 9. 設計の判断の記録

| 日付 | 判断 | 理由 |
|---|---|---|
| 2026-11-29 | 九州エリアを使わない | 規約で機械的な取得と無断転載が禁止されているため |
| 2026-11-29 | 東京電力への問い合わせは行わず、申請不要の条件の範囲で使う | 転載申請ページの記載に沿い、守るルールを4つ決めて README に明記 |
| 2026-11-30 | Oracle Cloud をやめた | 登録画面の「続行」が2回とも押せず、登録できなかった |
| 2026-11-30 | Azure for Students も使わず、Render（既存アカウント）＋ Neon にした | 新しいクラウドの登録をなくすため。Render の無料 DB は30日で期限切れになるので DB は Neon に分けた |
| 2026-11-30 | 推論を Java で行い、モデルは線形回帰にした | Spring Boot を作品の中心にするため。Python との一致をテストで保証できる |
| 2026-11-30 | Terraform をやめ、Render Blueprint にした | Render を使うため。構成をコードで管理する考え方は残る |
| 2026-11-30 | 5分おきのアクセスでスリープを防ぐことはしない | Render が控えるよう求めているため。制約の中で SLO を定義し直した |
| 2026-11-30 | spring-webmvc の脆弱性2件（CVE-2026-47884・CVE-2026-47890）を期限付きで受容し、Spring Boot 4 へ移行する | Spring Boot 3.5 は2026年6月30日でOSSサポートが終わり、修正版は Spring Framework 7 にしかない。前者は XsltView、後者は SSE とビューの組み合わせでしか起きず、本アプリはどちらも使っていない。受容の期限を 2027-01-31 とし、それまでに Spring Boot 4.1 へ移行する |
