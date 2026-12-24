# データの出典と利用条件

確認日：2026-11-29（利用規約は変わることがあるので、公開前と半年ごとに確認し直す）

## 守るルール（4つ）

1. 非営利に限る（広告なし・有料化なし）
2. 画面と README に出典と著作権表示を載せる
3. 取得した元データ（CSV・ZIP）はリポジトリに入れない（`ml/data/` は `.gitignore` 済み）。公開するのは取得用のコードだけ
4. 取得は1日数回まで。リクエストの間隔を空け、User-Agent に連絡先を入れる

権利者から指摘があった場合は「公開停止の手順」（下記）に従い、直ちに表示を止める。

## 使うデータ

### 東京電力パワーグリッド「でんき予報」エリア需要・発電情報

- 内容：東京エリアの需要の実績・東京電力の予測・BG計画値（30分ごと、2022年4月以降の月別ZIP、当日・翌日のCSV）
- ページ：https://www.tepco.co.jp/forecast/html/area-download-j.html
- ファイル：`https://www4.tepco.co.jp/forecast/html/images/AREA_YYYYMM.zip`、`AREA_ONCE_YOSOKU.csv`
- 規約：https://www.tepco.co.jp/legal/index-j.html（サイトのご利用にあたって）、https://www.tepco.co.jp/info/rep-j.html（転載申請）
- 利用の根拠：転載申請ページには、非営利かつ個人的な利用であれば著作権表示を付けることを条件に申請は要らないと書かれている。一方でサイト規約には、個人の私的利用を超える使用には事前の書面承諾が要るとも書かれているため、非営利・個人の学習目的の範囲に限り、著作権表示を付けて利用する。機械的な取得を禁止・制限する記載は見当たらなかった。
- 取得元：月別 ZIP は海外の回線から取ると 403 で拒否される（2026-12-24 に確認。Render・GitHub Actions のどちらも 403、日本の回線からは 200。当日・翌日の CSV は海外からも取れる）。そのため月別 ZIP は日本の回線にある Mac で1日2回取得し、アプリに送る（`scripts/push_tepco_on_mac.sh`）。拒否を避けるための回り道（海外からのプロキシ経由など）はしない
- 表示：「出典：東京電力パワーグリッド株式会社『でんき予報』（© TEPCO Power Grid, Inc.）」

### Open-Meteo（Previous Runs API）

- 内容：過去に出た予報気温（`temperature_2m_previous_day2`、気象庁モデル `jma_seamless`）
- 規約：https://open-meteo.com/en/terms
- 利用の根拠：無料 API は非商用に限り、1日1万回・1時間5千回・1分600回未満で、CC BY 4.0 に従う。本サービスの利用は1日数回。
- 表示：「Weather data by Open-Meteo.com（CC BY 4.0）」とリンク

### 内閣府「国民の祝日」CSV

- 内容：1955年〜2027年の祝日
- ファイル：https://www8.cao.go.jp/chosei/shukujitsu/syukujitsu.csv
- 規約：https://www.cao.go.jp/notice/rule.html（公共データ利用規約 第1.0版）
- 表示：「出典：内閣府『国民の祝日』」

## 使わないと決めたデータ

| データ | 理由 |
|---|---|
| 九州電力送配電 エリア需給実績 | 規約で、事前の許可がない機械的な取得（スクレイピング等）と、個人的利用以外の無断の複製・転載が禁止されているため |
| 気象庁「過去の気象データ・ダウンロード」の自動取得 | 公共データ利用規約で利用はできるが、API ではなく機械的アクセスについての記載も無い。予報が完全に当たった場合の分析で使うときは、手作業でダウンロードする |
| 電力広域的運営推進機関（OCCTO） | 著作権の対象と明記されており、二次利用の条件を確認しきれなかったため |

## 公開停止の手順

1. Render のダッシュボードでサービスを Suspend する（数分で公開ページと API が止まる）
2. 必要なら DB から該当系列を削除：`DELETE FROM observation WHERE series IN ('tepco_actual','tepco_forecast');`
3. README と `docs/ops/log.md` に、停止した日時と理由を記録する
4. 権利者に対応内容を返信する
