#!/usr/bin/env bash
# Render ＋ Neon への公開を手伝うスクリプト（Mac 用）。
#
#   bash scripts/deploy_on_mac.sh prepare          … キーを作り、GitHub に登録し、Render に入れる値を1つずつコピーする
#   bash scripts/deploy_on_mac.sh finish <URL>     … Render の URL を登録し、初回のデータ投入と動作確認をする
#
# 秘密情報の扱い：
# - 管理用 API キーは Mac のキーチェーンにだけ保存する（ファイルにもリポジトリにも書かない）
# - Neon の接続文字列は画面に表示せずに読み取り、値はクリップボード経由で Render に貼る
set -euo pipefail
cd "$(dirname "$0")/.."

SERVICE="power-demand-forecast-admin-key"
step() { printf '\n== %s ==\n' "$1"; }
die() { printf '\n[止まりました] %s\n' "$1" >&2; exit 1; }

need() { command -v "$1" >/dev/null 2>&1 || die "$1 が見つかりません。$2"; }

get_key() { security find-generic-password -a "$USER" -s "$SERVICE" -w 2>/dev/null || true; }

copy_and_wait() {
  # $1 = Render での変数名, $2 = 値
  printf '%s' "$2" | pbcopy
  printf '  %-32s をコピーしました。Render の Value に貼り付けたら Enter …' "$1"
  read -r _
}

prepare() {
  step "1/4 必要なツールの確認"
  need gh "brew install gh && gh auth login を実行してください。"
  need openssl ""
  need python3 ""
  gh auth status >/dev/null 2>&1 || die "gh auth login を実行してください。"
  echo "OK"

  step "2/4 管理用 API キー（キーチェーンに保存）"
  KEY="$(get_key)"
  if [ -z "$KEY" ]; then
    KEY="$(openssl rand -hex 32)"
    security add-generic-password -a "$USER" -s "$SERVICE" -w "$KEY"
    echo "新しく作りました（キーチェーン「${SERVICE}」）"
  else
    echo "キーチェーンにあるキーを使います"
  fi
  printf '%s' "$KEY" | gh secret set ADMIN_API_KEY >/dev/null
  echo "GitHub の Secrets に ADMIN_API_KEY を登録しました"
  HASH="$(printf '%s' "$KEY" | shasum -a 256 | cut -d' ' -f1)"

  step "3/4 Neon の接続文字列"
  echo "Neon の画面の Connect で表示される postgresql:// から始まる文字列をコピーしてから、ここに貼って Enter"
  echo "（貼っても画面には表示されません）"
  read -r -s NEON_URL; echo
  [ -n "$NEON_URL" ] || die "接続文字列が空でした。"
  PARSED="$(NEON_URL="$NEON_URL" python3 -I -c '
import os, sys
from urllib.parse import urlsplit, unquote
u = urlsplit(os.environ["NEON_URL"].strip().strip("\x27\""))
if u.scheme not in ("postgres", "postgresql") or not u.hostname or not u.username or not u.password:
    sys.exit("形式が違います")
db = u.path.lstrip("/") or "neondb"
port = f":{u.port}" if u.port else ""
print(f"jdbc:postgresql://{u.hostname}{port}/{db}?sslmode=require")
print(unquote(u.username))
print(unquote(u.password))
')" || die "接続文字列を読み取れませんでした。postgresql://ユーザー:パスワード@ホスト/DB名 の形か確認してください。"
  DB_URL="$(sed -n 1p <<<"$PARSED")"
  DB_USER="$(sed -n 2p <<<"$PARSED")"
  DB_PASS="$(sed -n 3p <<<"$PARSED")"
  echo "読み取りました（ホスト: $(sed -E 's#jdbc:postgresql://([^/:]+).*#\1#' <<<"$DB_URL")）"

  step "4/4 Render に入れる値"
  cat <<'EOS'
Render のダッシュボードで次の操作をしてください。
  1. New → Blueprint → リポジトリ asiankungfu/power-demand-forecast を選ぶ
  2. 環境変数の入力欄が4つ出るので、下の順に1つずつ貼る
EOS
  copy_and_wait DATABASE_URL "$DB_URL"
  copy_and_wait DATABASE_USERNAME "$DB_USER"
  copy_and_wait DATABASE_PASSWORD "$DB_PASS"
  copy_and_wait APP_SECURITY_ADMIN_KEY_SHA256 "$HASH"
  printf '' | pbcopy
  echo
  echo "クリップボードは空にしました。Render で Apply（Deploy）を押してください。"
  echo "初回のビルドは5〜10分かかります。画面に Live と出たら、表示された URL を使って次を実行します："
  echo
  echo "  bash scripts/deploy_on_mac.sh finish https://（Render に表示された URL）"
}

finish() {
  BASE_URL="${1:-}"
  BASE_URL="${BASE_URL%/}"
  [[ "$BASE_URL" =~ ^https://[a-z0-9-]+\.onrender\.com$ ]] || die "URL は https://〜.onrender.com の形で指定してください（今の値: ${BASE_URL:-なし}）"
  KEY="$(get_key)"
  [ -n "$KEY" ] || die "キーチェーンにキーがありません。先に prepare を実行してください。"
  hdr() { printf 'X-API-Key: %s' "$KEY"; }

  step "1/6 GitHub に URL を登録"
  gh variable set APP_BASE_URL --body "$BASE_URL" >/dev/null
  echo "Variables に APP_BASE_URL=$BASE_URL を登録しました"
  if [ -z "$(gh variable get SLO_START 2>/dev/null || true)" ]; then
    gh variable set SLO_START --body "$(date -u +%Y-%m-%dT%H:%M:%SZ)" >/dev/null
    echo "Variables に SLO_START（SLO の集計開始時刻）を登録しました"
  fi

  step "2/6 サーバーを起こす"
  bash ops/wake.sh "$BASE_URL" || die "サーバーが起動しませんでした。Render の Logs を Claude に貼ってください。"

  step "3/6 キーなしで管理用 API を呼ぶと拒否されるか"
  code=$(curl -s -o /dev/null -w "%{http_code}" --max-time 60 -X POST "$BASE_URL/api/v1/admin/jobs/daily" || true)
  echo "status=${code}（401 なら正しい）"
  [ "$code" = "401" ] || die "401 になりませんでした。"

  step "4/6 直近30日分のデータを取り込む（数分かかります）"
  FROM=$(date -v-30d +%F); TO=$(date -v+1d +%F)
  curl -fsS --max-time 900 -X POST -H @<(hdr) "$BASE_URL/api/v1/admin/jobs/ingest?from=$FROM&to=$TO" \
    || die "取り込みに失敗しました。Render の Logs を Claude に貼ってください。"
  echo

  step "5/6 翌日の予測を作る"
  curl -fsS --max-time 900 -X POST -H @<(hdr) "$BASE_URL/api/v1/admin/jobs/daily" \
    || die "予測に失敗しました。Render の Logs を Claude に貼ってください。"
  echo
  echo "--- /api/v1/status"
  curl -fsS "$BASE_URL/api/v1/status"; echo

  step "6/6 監視を1回動かし、運用記録に残す"
  gh workflow run monitor >/dev/null && echo "monitor を起動しました（結果は Actions で確認）"
  printf '| %s | 公開 | Render（singapore・無料）＋ Neon で公開。直近30日分を取り込み、翌日の予測を作成 | キーなしの管理用 API が 401 になることを確認 |\n' \
    "$(TZ=Asia/Tokyo date '+%Y-%m-%d %H:%M')" >> docs/ops/log.md
  git add docs/ops/log.md
  git commit -q -m "運用記録：Render ＋ Neon で公開" && git push -q
  echo
  echo "公開しました: $BASE_URL"
  echo "スマホでも開いて、画面が崩れないか確かめてください。"
}

case "${1:-}" in
  prepare) prepare ;;
  finish) shift; finish "$@" ;;
  *) echo "使い方: bash scripts/deploy_on_mac.sh prepare | finish <RenderのURL>"; exit 1 ;;
esac
