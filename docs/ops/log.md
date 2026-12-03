# 運用記録

起きたこと・行ったことを時系列で1行ずつ残す。数字は実測値だけを書く。

| 日時（JST） | 種類 | 内容 | 対応・結果 |
|---|---|---|---|
| 2026-11-29 | 構築 | Oracle Cloud の登録で「続行」が押せず登録できなかった（2回） | 原因の候補（hCaptcha の読み込み失敗など）を切り分けたが解決せず、構成を見直した |
| 2026-11-30 | 構築 | 構成を Render ＋ Neon ＋ GitHub Actions に変更 | `docs/design.md` の判断の記録を参照 |
| 2026-11-30 | CI | 初回の CI で Java の結合テスト（Testcontainers）が「Docker が見つからない」で失敗。単体テスト23件は成功。脆弱性チェックは Trivy の Action のバージョンが見つからず失敗 | Docker の API バージョンを指定、Trivy を公式イメージで実行するよう修正 |
| 2026-11-30 | CI | 結合テストは成功。Trivy が Maven Central から 429（アクセス過多）を受けて停止（脆弱性の検出ではない） | 先に Maven で依存を ~/.m2 にそろえ、Trivy はオフラインで読むよう変更 |
| 2026-11-30 | CI | Trivy が HIGH/CRITICAL の脆弱性を14件検出（jackson・Tomcat・PostgreSQL JDBC・spring-webmvc） | jackson 2.21.7・Tomcat 10.1.59・PostgreSQL JDBC 42.7.12 に上書き。spring-webmvc の2件は修正版が Spring Framework 7（Spring Boot 4）にしかないため、影響がないことを確認して期限付きで受容（`.trivyignore`、期限 2027-01-31） |
| 2026-11-30 | CI | 上記の対応後、CI（Java・Python・脆弱性・秘密情報）がすべて成功 | 公開の準備に進む |
| 2026-11-30〜12-02 | 監視 | 公開前から monitor（30分ごと）と daily-job（1日2回）が定期実行され、URL 未設定のため失敗通知が続いた。サービスへの影響はない | URL 未設定の間はジョブをスキップするよう変更。公開時刻（SLO_START）より前の結果は SLO の集計から外す |
| 2026-12-03 12:24 | 公開 | Render（singapore・無料）＋ Neon で公開。直近30日分を取り込み、翌日の予測を作成 | キーなしの管理用 API が 401 になることを確認 |
