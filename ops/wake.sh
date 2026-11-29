#!/usr/bin/env bash
# 止まっている無料サーバーを起こす。起動に約1分かかるので、最大3分まで待つ。
set -euo pipefail
BASE_URL="${1:?BASE_URL が必要です}"
for i in 1 2 3 4 5 6; do
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 60 "$BASE_URL/actuator/health/liveness" || true)
  echo "try=$i status=$code"
  if [ "$code" = "200" ]; then exit 0; fi
  sleep 10
done
echo "サーバーが起動しませんでした" >&2
exit 1
