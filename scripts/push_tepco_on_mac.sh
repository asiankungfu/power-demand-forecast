#!/usr/bin/env bash
# 東京電力の月別 ZIP を Mac（日本の回線）で取得し、公開中のアプリに送る（Mac 用）。
#
# なぜ必要か：東京電力は海外からの ZIP の取得を 403 で拒否する（2026-12 に確認。Render＝シンガポール、
# GitHub Actions＝アメリカのどちらからも 403。日本の回線からは 200）。そのため実績だけは日本から送る。
#
#   bash scripts/push_tepco_on_mac.sh run                 … 当月（月初は前月も）の ZIP を送り、翌日の予測を作る
#   bash scripts/push_tepco_on_mac.sh backfill FROM TO    … FROM〜TO の月の ZIP を送り、その期間の予測を作り直す
#   bash scripts/push_tepco_on_mac.sh install             … 毎日 07:30 と 10:30 に run を動かす（launchd）
#   bash scripts/push_tepco_on_mac.sh uninstall           … 定期実行をやめる
#
# 秘密情報：管理用 API キーはキーチェーン（deploy_on_mac.sh prepare で登録したもの）から読む。
# 利用条件：取得は1日数回まで、間隔を空け、User-Agent に連絡先を入れる（docs/terms/data-sources.md）。
# 取得した ZIP は一時フォルダに置き、送ったら消す（リポジトリには入れない）。
set -euo pipefail

SERVICE="power-demand-forecast-admin-key"
LABEL="com.asiankungfu.power-demand-forecast.tepco-push"
INSTALL_DIR="$HOME/Library/Application Support/power-demand-forecast"
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
LOG="$HOME/Library/Logs/power-demand-forecast-tepco-push.log"
ZIP_URL="https://www4.tepco.co.jp/forecast/html/images/AREA_{yyyymm}.zip"
UA="power-demand-forecast/1.0 (student portfolio; non-commercial; https://github.com/asiankungfu)"
# 月初は当月の ZIP にまだ数日分しか入っていないので、前月も送る（アプリの LOOKBACK_DAYS と同じ）
LOOKBACK_DAYS=10

die() { printf '[止まりました] %s\n' "$1" >&2; exit 1; }
log() { printf '%s %s\n' "$(TZ=Asia/Tokyo date '+%Y-%m-%d %H:%M:%S')" "$1"; }

base_url() {
  local url="${APP_BASE_URL:-}"
  if [ -z "$url" ]; then
    url="$(gh variable get APP_BASE_URL -R asiankungfu/power-demand-forecast 2>/dev/null || true)"
  fi
  [ -n "$url" ] || die "APP_BASE_URL がわかりません。gh auth login を済ませるか、APP_BASE_URL=https://... を付けて実行してください。"
  printf '%s' "${url%/}"
}

api_key() {
  local key
  key="$(security find-generic-password -a "$USER" -s "$SERVICE" -w 2>/dev/null || true)"
  [ -n "$key" ] || die "キーチェーンに管理用 API キーがありません（deploy_on_mac.sh prepare で登録したもの）。"
  printf '%s' "$key"
}

# 止まっている無料サーバーを起こす。ops/wake.sh と同じく、起動を最大3分待つ。
wake() {
  local start code
  start=$(date +%s)
  while :; do
    code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 60 "$1/actuator/health/liveness" || true)
    [ "$code" = "200" ] && return 0
    [ $(( $(date +%s) - start )) -ge 180 ] && die "サーバーが3分以内に起動しませんでした（status=${code}）"
    sleep 15
  done
}

# $1 = BASE_URL, $2 = yyyymm。ZIP を取って送る。
push_month() {
  local url tmp code
  url="${ZIP_URL/\{yyyymm\}/$2}"
  tmp="$(mktemp -t tepco)"
  code=$(curl -s -o "$tmp" -w '%{http_code}' --max-time 120 -A "$UA" "$url" || true)
  if [ "$code" = "404" ]; then
    log "AREA_$2.zip はまだ公開されていません（404）。飛ばします"; rm -f "$tmp"; return 0
  fi
  [ "$code" = "200" ] || { rm -f "$tmp"; die "東京電力から ZIP を取れませんでした（status=${code}）: $url"; }
  log "AREA_$2.zip を取得しました（$(wc -c < "$tmp" | tr -d ' ') バイト）"
  curl -fsS --max-time 170 -X POST -H @<(printf 'X-API-Key: %s' "$KEY") \
    -H "Content-Type: application/zip" -H "X-Request-Id: mac-$(date +%s)-$2" \
    --data-binary @"$tmp" "$1/api/v1/admin/jobs/import-tepco-zip" \
    || { rm -f "$tmp"; die "アプリへの送信に失敗しました（AREA_$2.zip）"; }
  echo
  rm -f "$tmp"
}

# $1 = FROM, $2 = TO（yyyy-mm-dd）。その期間にかかる月を古い順に出す。
months_between() {
  local m end
  m="$(date -j -f %F "$1" +%Y%m01)"; end="$(date -j -f %F "$2" +%Y%m)"
  while [ "$(date -j -f %Y%m%d "$m" +%Y%m)" -le "$end" ]; do
    date -j -f %Y%m%d "$m" +%Y%m
    m="$(date -j -v+1m -f %Y%m%d "$m" +%Y%m%d)"
  done
}

run() {
  local url today from
  url="$(base_url)"; KEY="$(api_key)"
  today="$(TZ=Asia/Tokyo date +%F)"
  from="$(TZ=Asia/Tokyo date -v-"$LOOKBACK_DAYS"d +%F)"
  log "== 取り込み開始 $url"
  wake "$url"
  for ym in $(months_between "$from" "$today"); do
    push_month "$url" "$ym"; sleep 5
  done
  log "翌日の予測を作ります"
  curl -fsS --max-time 170 -X POST -H @<(printf 'X-API-Key: %s' "$KEY") \
    "$url/api/v1/admin/jobs/daily" || die "翌日の予測に失敗しました"
  echo
  curl -fsS --max-time 60 "$url/api/v1/status"; echo
}

backfill() {
  local from="${1:?FROM（yyyy-mm-dd）が必要です}" to="${2:?TO（yyyy-mm-dd）が必要です}" url d
  url="$(base_url)"; KEY="$(api_key)"
  log "== 取り直し ${from}〜${to}"
  wake "$url"
  for ym in $(months_between "$from" "$to"); do
    push_month "$url" "$ym"; sleep 5
  done
  d="$from"
  while [ "$(date -j -f %F "$d" +%Y%m%d)" -le "$(date -j -f %F "$to" +%Y%m%d)" ]; do
    printf '%s ' "$d"
    curl -fsS --max-time 60 -X POST -H @<(printf 'X-API-Key: %s' "$KEY") \
      "$url/api/v1/admin/jobs/forecast?date=$d" || die "$d の予測に失敗しました"
    echo
    d="$(date -j -v+1d -f %F "$d" +%F)"
  done
  curl -fsS --max-time 60 "$url/api/v1/status"; echo
}

install() {
  local url
  url="$(base_url)"   # 定期実行では gh を使わずに済むよう、今の URL を書き込んでおく
  api_key >/dev/null
  mkdir -p "$INSTALL_DIR" "$HOME/Library/LaunchAgents" "$HOME/Library/Logs"
  # ~/Documents などは launchd から読めないことがあるので、スクリプトを専用の場所に写す
  cp "$0" "$INSTALL_DIR/push_tepco_on_mac.sh"
  cat > "$PLIST" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key>
  <array>
    <string>/bin/bash</string>
    <string>$INSTALL_DIR/push_tepco_on_mac.sh</string>
    <string>run</string>
  </array>
  <key>EnvironmentVariables</key>
  <dict>
    <key>APP_BASE_URL</key><string>$url</string>
    <key>PATH</key><string>/usr/bin:/bin:/usr/sbin:/sbin:/opt/homebrew/bin</string>
  </dict>
  <key>StartCalendarInterval</key>
  <array>
    <dict><key>Hour</key><integer>7</integer><key>Minute</key><integer>30</integer></dict>
    <dict><key>Hour</key><integer>10</integer><key>Minute</key><integer>30</integer></dict>
  </array>
  <key>StandardOutPath</key><string>$LOG</string>
  <key>StandardErrorPath</key><string>$LOG</string>
</dict>
</plist>
EOF
  launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
  launchctl bootstrap "gui/$(id -u)" "$PLIST"
  echo "毎日 07:30 と 10:30 に取り込むよう設定しました（Mac がスリープ中だった回は、起きたときに1回動きます）"
  echo "ログ: $LOG"
  echo "スクリプトを直したら、もう一度 install を実行してください（写しを更新します）"
}

uninstall() {
  launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
  rm -f "$PLIST" "$INSTALL_DIR/push_tepco_on_mac.sh"
  echo "定期実行をやめました"
}

case "${1:-}" in
  run) run ;;
  backfill) shift; backfill "$@" ;;
  install) install ;;
  uninstall) uninstall ;;
  *) sed -n '2,15p' "$0"; exit 2 ;;
esac
