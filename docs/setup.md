# 公開までの手順

ここに書いた操作は、アカウントや秘密情報を扱うので本人が行う。

## まとめて実行する（おすすめ）

次の1行で「実データの取得 → 評価 → README に結果を反映 → GitHub に Public で公開」まで進みます。
途中で止まったら、表示されたメッセージ（`finish.log` にも残ります）を Claude に貼ってください。

```bash
bash scripts/finish_on_mac.sh
```

必要なもの：Python 3.11 以上。GitHub に自動で公開するには `gh`（`brew install gh && gh auth login`）。
Maven と Docker があれば Java のテストも手元で実行し、無ければ GitHub の CI に任せます。

以下は1つずつ手で行う場合の手順です。

## 0. 手元で動かす（Mac）

必要なもの：Java 17、Maven、Docker Desktop、Python 3.11 以上

```bash
brew install openjdk@17 maven          # 入っていなければ
docker compose up -d db                # 手元の PostgreSQL
cd app && mvn verify                   # 単体テスト＋結合テスト（Docker を使う）
mvn spring-boot:run                    # http://localhost:8080
```

管理用 API を手元で試すときは、API キーを作って環境変数に入れる（次の 2. を参照）。

## 1. 実データで学習・評価する（Python）

```bash
cd ml
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
python -m forecast_ml.cli fetch     # 東京電力の月別ZIP（約56個）は3秒間隔で取得するので数分かかる
python -m forecast_ml.cli build
python -m forecast_ml.cli report    # docs/evaluation/report.md ができる
python -m forecast_ml.cli export    # app/src/main/resources/model/model.json ができる
cd ../app && mvn test               # Java 側で Python と同じ予測になるか照合
```

`report.md` の数字は、README・ES に書く前に必ずこのファイルで確認する。

## 2〜6 をまとめて行う（おすすめ）

```bash
bash scripts/deploy_on_mac.sh prepare                      # キー作成 → GitHub に登録 → Render に入れる値を1つずつコピー
bash scripts/deploy_on_mac.sh finish https://<RenderのURL>  # URL 登録 → 初回のデータ投入 → 401 の確認 → 監視を起動
```

管理用 API キーは Mac のキーチェーン（`power-demand-forecast-admin-key`）にだけ保存する。

東京電力の月別 ZIP（実績）は海外のサーバーからは取れないので、公開後に Mac から送る定期実行を設定する（毎日 07:30・10:30）。

```bash
bash scripts/push_tepco_on_mac.sh install                     # 定期実行を設定
bash scripts/push_tepco_on_mac.sh run                         # 今すぐ1回送る
bash scripts/push_tepco_on_mac.sh backfill 2026-12-08 2026-12-25  # 止まっていた期間を取り直す
```

以下は手で行う場合の手順。

## 2. 管理用 API キーを作る

```bash
KEY=$(openssl rand -hex 32)
echo "$KEY"                                  # これは GitHub Secrets に入れる（どこにも保存しない）
printf '%s' "$KEY" | shasum -a 256 | cut -d' ' -f1   # これは Render の環境変数に入れる
```

## 3. Neon（DB）

1. https://neon.com に GitHub アカウントでサインイン（クレジットカード不要）
2. プロジェクトを作成。リージョンは **AWS Asia Pacific (Singapore)**（Render と同じ地域）
3. 接続文字列 `postgresql://<user>:<password>@<host>/<db>?sslmode=require` を控え、次の3つに分ける
   - `DATABASE_URL` = `jdbc:postgresql://<host>/<db>?sslmode=require`
   - `DATABASE_USERNAME` = `<user>`
   - `DATABASE_PASSWORD` = `<password>`

## 4. GitHub

1. リポジトリを作成して push する
2. Settings → Secrets and variables → Actions
   - Secrets：`ADMIN_API_KEY` = 2. の平文のキー
   - Variables：`APP_BASE_URL` = Render の URL（5. で決まる。例 `https://power-demand-forecast.onrender.com`）

## 5. Render

1. Dashboard → New → **Blueprint** → このリポジトリを選ぶ（`render.yaml` が読まれる）
2. 環境変数を入力：`DATABASE_URL`・`DATABASE_USERNAME`・`DATABASE_PASSWORD`・`APP_SECURITY_ADMIN_KEY_SHA256`（2. のハッシュ）
3. デプロイ後、`/actuator/health/liveness` が `{"status":"UP"}` を返すことを確認
4. 他に動かしている無料サービスがあれば、無料時間（月750時間・ワークスペース単位）を分け合うので確認する

## 6. 最初のデータを入れる

本番の DB には、予測に必要な直近の分だけ入れる（過去の全期間は手元の学習で使う）。

```bash
FROM=$(date -v-30d +%F); TO=$(date -v+1d +%F)
curl -fsS -X POST -H "X-API-Key: $KEY" "$APP_BASE_URL/api/v1/admin/jobs/ingest?from=$FROM&to=$TO"
curl -fsS -X POST -H "X-API-Key: $KEY" "$APP_BASE_URL/api/v1/admin/jobs/daily"
```

その後は GitHub Actions の daily-job が毎日動く（朝4回・夜2回の予定）。monitor は30分ごとの予定、slo-report は毎週月曜に動く。GitHub の定期実行は間引かれることがある。

## 7. 公開前の確認

- [ ] 画面のフッターに出典と著作権表示が出ている
- [ ] `ml/data/` や ZIP・CSV がリポジトリに入っていない（`git status` で確認）
- [ ] CI（Java・Python・脆弱性・秘密情報）がすべて緑
- [ ] API キーを付けずに `POST /api/v1/admin/jobs/daily` を呼ぶと 401 になる
- [ ] スマホの幅（Chrome の開発者ツールの端末表示など）で画面が崩れない
