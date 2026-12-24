# 運用手順（アラートが来たとき）

GitHub Actions の monitor・daily-job が失敗すると、GitHub からメールが届く。まず「どのジョブが失敗したか」で切り分ける。

## A. monitor / availability が失敗（サーバーが起動待ち込みで180秒以内に応答しない）

1. Actions の実行ログで `status=` と `time_total` を見る
   - `status=000`：接続できていない。起動に180秒以上かかったか、サーバーが落ちている（サマリーに何回目・何秒で止まったかが出る）
   - `status=5xx`：アプリは動いているがエラー
2. Render のダッシュボードで Events（デプロイ・再起動の履歴）と Logs を見る
   - 起動中に止まっている → 直前のデプロイを疑う。`Rollback` で1つ前に戻す
   - メモリ不足（OOM）で再起動している → `JAVA_TOOL_OPTIONS` の上限を見直す
   - 無料枠の時間（月750時間）を使い切って停止している → 翌月まで止まる。記録して原因（監視の頻度など）を見直す
3. 次の monitor が成功すれば一時的なもの。続けて失敗するなら B 以降も確認する

## B. monitor / freshness が失敗（予測が期限までにそろっていない）

1. `GET /api/v1/status` で `latestForecastDate` と `recentJobs` を見る
2. daily-job の実行ログで、管理用 API の応答（`ingest.failures`）を確認する
   - `tepco-monthly-zip: HTTP 404` → 東京電力側の更新が遅れている。19:10 の取り込みで回復するか待つ
   - `tepco-monthly-zip: HTTP 403` → 想定どおり（海外からは取れない）。実績は Mac から送っている。`/api/v1/status` の `latestActualDate` が前日より古ければ、Mac の送信が止まっている。ログ（`~/Library/Logs/power-demand-forecast-tepco-push.log`）を見て、`bash scripts/push_tepco_on_mac.sh run` を手で実行する。何日も止まっていたら `backfill 開始日 終了日` で取り直す
   - `open-meteo-temperature: ...` → 気温が取れず、ベースラインで代用されている（`fallbackSlots` が増える）
3. 手動で再実行する：Actions → daily-job → Run workflow（mode=daily）
4. 東京電力のメンテナンス（でんき予報のお知らせ欄）と重なっていないかも確認する

## C. daily-job が失敗

1. ログの `request_id=gha-...` を控える
2. Render のログをその ID で検索し、`ジョブ失敗 job=daily` の行と例外を見る
3. DB の記録も確認する（Neon の SQL Editor）
   ```sql
   SELECT * FROM job_run ORDER BY started_at DESC LIMIT 10;
   SELECT * FROM audit_log WHERE request_id = 'gha-...';
   ```
4. 401 → GitHub Secrets の `ADMIN_API_KEY` と Render の `APP_SECURITY_ADMIN_KEY_SHA256` の組み合わせがずれている

## 対応したら

- `docs/ops/log.md` に1行で記録する（日時・何が起きたか・対応）
- 利用者に影響があった、または原因の調査が必要だったものは `docs/ops/incidents/` に振り返りを書く（`TEMPLATE.md` を使う）
- 障害訓練（わざと止めた場合）は必ず「訓練」と明記し、本当の障害と分けて記録する
