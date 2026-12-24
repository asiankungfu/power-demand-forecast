#!/usr/bin/env bash
# 止まっている無料サーバーを起こす。起動に1分以上かかることがあるので、最大 LIMIT 秒（既定180秒）待つ。
# 起動中は 502 がすぐ返ってくるため、回数ではなく経過時間で打ち切る（回数で数えると約1分で諦めていた）。
set -euo pipefail
BASE_URL="${1:?BASE_URL が必要です}"
LIMIT="${LIMIT:-180}"
start=$(date +%s); tries=0
while :; do
  tries=$((tries + 1))
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 60 "$BASE_URL/actuator/health/liveness" || true)
  elapsed=$(( $(date +%s) - start ))
  echo "try=$tries status=$code elapsed=${elapsed}s"
  if [ "$code" = "200" ]; then exit 0; fi
  if [ "$elapsed" -ge "$LIMIT" ]; then break; fi
  sleep 15
done
echo "サーバーが${LIMIT}秒以内に起動しませんでした" >&2
exit 1
