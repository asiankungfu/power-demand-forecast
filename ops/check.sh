#!/usr/bin/env bash
# 監視の1回分。結果を GitHub Actions のサマリーに1行で残し、条件を満たさなければ失敗で終わる。
#   availability: liveness が 60 秒以内に 200 を返す（起動時間込み）
#   freshness   : /actuator/health の forecastFreshness が UP
set -uo pipefail
KIND="${1:?availability か freshness}"
BASE_URL="${2:?BASE_URL が必要です}"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/stdout}"
NOW=$(TZ=Asia/Tokyo date '+%Y-%m-%d %H:%M:%S JST')

case "$KIND" in
  availability)
    out=$(curl -s -o /dev/null -w '%{http_code} %{time_total}' --max-time 60 "$BASE_URL/actuator/health/liveness")
    rc=$?
    code=${out%% *}; secs=${out##* }
    echo "| $NOW | availability | status=$code | ${secs}s |" >> "$SUMMARY"
    [ $rc -eq 0 ] && [ "$code" = "200" ]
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
