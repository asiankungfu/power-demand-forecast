#!/usr/bin/env bash
# 監視の1回分。結果を GitHub Actions のサマリーに1行で残し、条件を満たさなければ失敗で終わる。
#   availability: liveness が起動待ち込みで LIMIT 秒（既定180秒）以内に 200 を返す。かかった秒数も記録する
#   freshness   : /actuator/health の forecastFreshness が UP
set -uo pipefail
KIND="${1:?availability か freshness}"
BASE_URL="${2:?BASE_URL が必要です}"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
NOW=$(TZ=Asia/Tokyo date '+%Y-%m-%d %H:%M:%S JST')

case "$KIND" in
  availability)
    # 無料のサーバーは止まっていると起動に60秒以上かかることがある（2026-12-03 に観測）。
    # 1回のリクエストは60秒で打ち切り、200 になるまで上限 LIMIT 秒まで繰り返す。
    LIMIT="${LIMIT:-180}"
    start=$(date +%s); code=000; tries=0
    while :; do
      tries=$((tries + 1))
      code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 60 "$BASE_URL/actuator/health/liveness" || true)
      elapsed=$(( $(date +%s) - start ))
      [ "$code" = "200" ] && break
      [ "$elapsed" -ge "$LIMIT" ] && break
      sleep 5
    done
    echo "| $NOW | availability | status=$code | ${elapsed}s（上限 ${LIMIT}s、${tries}回目） |" >> "$SUMMARY"
    [ "$code" = "200" ] && [ "$elapsed" -le "$LIMIT" ]
    ;;
  freshness)
    body=$(curl -s --max-time 60 "$BASE_URL/actuator/health")
    status=$(printf '%s' "$body" | python3 -c 'import json,sys; d=json.load(sys.stdin); c=d.get("components",{}).get("forecastFreshness",{}); print(c.get("status","UNKNOWN"), json.dumps(c.get("details",{}), ensure_ascii=False))' 2>/dev/null || echo "UNKNOWN parse-error")
    echo "| $NOW | freshness | $status |" >> "$SUMMARY"
    [ "${status%% *}" = "UP" ]
    ;;
  *)
    echo "unknown kind: $KIND" >&2; exit 2 ;;
esac
