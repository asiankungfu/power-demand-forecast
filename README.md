# 電力需要予測Webサービス（東京エリア・翌日・30分ごと）

[![ci](https://github.com/asiankungfu/power-demand-forecast/actions/workflows/ci.yml/badge.svg)](https://github.com/asiankungfu/power-demand-forecast/actions/workflows/ci.yml)
[![monitor](https://github.com/asiankungfu/power-demand-forecast/actions/workflows/monitor.yml/badge.svg)](https://github.com/asiankungfu/power-demand-forecast/actions/workflows/monitor.yml)

公開データから東京エリアの翌日の電力需要を予測し、Web 画面と REST API で公開する個人開発です。
予測の精度だけでなく、**止まらずに動き続けること・止まったら気づいて原因を追えること**まで含めて作りました。

- 公開URL：（デプロイ後に記入）
- API 仕様書：`/swagger-ui.html`

## 特徴

- **締め時刻のルール**：前日12時に手に入る情報だけで予測する。評価でも本番でも同じルールなので、評価の数字が本番の実力と一致する
- **学習は Python、推論は Java**：線形回帰の係数を JSON で書き出し、Spring Boot が予測を計算する。Python と Java で同じ特徴量・同じ予測値になることをテストで保証している
- **取得先を差し替えられる設計**：`TimeSeriesSource` インターフェースを実装したクラスを足すだけで、取得先を増やせる
- **セキュリティ**：API キー（ハッシュで保存）による管理用 API の保護、操作ログ（AOP）、秘密情報は環境変数のみ、CI で脆弱性と秘密情報の混入をチェック
- **運用**：SLO を2つ（可用性・予測の鮮度）決めて GitHub Actions で測り（30分ごとの予定。実際に測れた回数も出す）、毎週集計。リクエストIDでアクセスログ・アプリのログ・ジョブ記録・操作ログをつなげて原因を追える
- **スマホ対応**：グラフ・表・ボタンを小さい画面に合わせて調整

## 精度

評価の結果は [`docs/evaluation/report.md`](docs/evaluation/report.md) にあります（実データから自動生成）。

- 学習 2022-04-01〜2024-03-31 / 検証 2024-04-01〜2025-03-31 / テスト 2025-04-01〜2026-03-31
- 指標：30分ごとの MAPE と、日ごとの最大需要の MAPE
- 比較：2日前・1週間前の同じコマ（ベースライン）、東京電力の前日予測（参考）

<!-- metrics:begin -->

テスト期間 2025-04-01〜2026-03-31（17,406コマ、学習に使っていない期間）の結果。自動生成：2026-11-30T17:24+09:00

| 方法 | MAPE | ピークMAPE | 日数 | コマ数 |
|---|---:|---:|---:|---:|
| ベースライン：2日前の同じコマ | 10.28% | 11.72% | 365 | 17,406 |
| ベースライン：1週間前の同じコマ | 8.96% | 10.34% | 365 | 17,406 |
| 本モデル：Ridge（alpha=100.0） | 5.58% | 5.37% | 365 | 17,406 |
| 参考：東京電力の前日予測 | 1.11% | 1.24% | 365 | 17,406 |
| 比較：LightGBM | 3.98% | 4.35% | 365 | 17,406 |

東京電力の予測は前日夕方に公表されるため、前日12時締めの本モデルより新しい情報を使えます（参考値）。

<!-- metrics:end -->

## 構成

```mermaid
flowchart LR
  T[東京電力PG<br>でんき予報] & O[Open-Meteo] & H[内閣府 祝日] --> A[Spring Boot<br>Render 無料枠]
  A <--> N[(Neon<br>PostgreSQL)]
  G[GitHub Actions<br>CI・定期実行・監視] --> A
  P[Python<br>学習・評価] -- model.json --> A
  U[利用者] --> A
```

詳しくは [設計書](docs/design.md) を参照。

| 分類 | 技術 |
|---|---|
| アプリ | Java 17, Spring Boot 3.5（Web, Security, JDBC, Actuator, AOP, Validation）, Flyway, Thymeleaf, Chart.js, springdoc-openapi |
| DB | PostgreSQL 16（Neon） |
| 学習・評価 | Python, pandas, scikit-learn, LightGBM |
| テスト | JUnit 5, Mockito, Spring Security Test, Testcontainers, pytest |
| CI/CD・運用 | GitHub Actions, Dependabot, Trivy, gitleaks, pip-audit, Docker, Render Blueprint |

## ディレクトリ

```
app/      Spring Boot アプリ（取得・推論・API・画面）
ml/       Python（取得・特徴量・学習・評価）
ops/      監視・SLO 集計のスクリプト
docs/     設計書・評価・データの出典と規約・運用記録
.github/  CI・定期実行・監視のワークフロー
render.yaml  Render の構成（Blueprint）
```

## 動かし方

[公開までの手順](docs/setup.md) を参照。手元では次の3行で動きます。

```bash
docker compose up -d db
cd app && mvn verify
mvn spring-boot:run   # http://localhost:8080
```

## 運用

- SLO：[設計書 8.1](docs/design.md#81-slo)（可用性 99.0%・予測の鮮度 95.0%）
- アラートが来たときの手順：[docs/ops/runbook.md](docs/ops/runbook.md)
- 運用記録：[docs/ops/log.md](docs/ops/log.md)、振り返り：[docs/ops/incidents/](docs/ops/incidents/)

## データの出典と利用条件

- 東京電力パワーグリッド株式会社「でんき予報」エリア需要・発電情報（© TEPCO Power Grid, Inc.）
- [Open-Meteo.com](https://open-meteo.com/) の過去予報（CC BY 4.0）
- 内閣府「国民の祝日」（公共データ利用規約 第1.0版）

非営利の学習目的に限り、出典と著作権表示を付けて利用しています。取得した元データはこのリポジトリに含めていません。
利用条件の確認結果と、権利者から指摘があった場合の公開停止の手順は [docs/terms/data-sources.md](docs/terms/data-sources.md) にあります。

## ライセンス

コードは MIT License。データは各提供元の利用条件に従います。
