"""monitor ワークフローの実行履歴から SLO の達成率を出す（GitHub API を使う）。

- availability ジョブの成功率 … SLO①（起動待ち込みで180秒以内に応答）
- freshness ジョブの成功率    … SLO②（予測が期限までにそろっている）
スキップ・キャンセルされた回は分母に入れず、その回数も別に出す（数字を良く見せないため）。
"""
from __future__ import annotations

import os
from collections import Counter
from datetime import datetime, timedelta, timezone

import requests

API = "https://api.github.com"
SLO_TARGETS = {"availability": 99.0, "freshness": 95.0}


def runs_since(session: requests.Session, repo: str, since: datetime) -> list[dict]:
    runs, page = [], 1
    while True:
        res = session.get(f"{API}/repos/{repo}/actions/workflows/monitor.yml/runs",
                          params={"per_page": 100, "page": page,
                                  "created": f">={since.date().isoformat()}"}, timeout=30)
        res.raise_for_status()
        batch = res.json()["workflow_runs"]
        runs += batch
        if len(batch) < 100:
            return runs
        page += 1


def main() -> None:
    repo = os.environ["REPO"]
    days = int(os.environ.get("DAYS", "30"))
    since = datetime.now(timezone.utc) - timedelta(days=days)
    # 公開前の監視結果（URL 未設定での失敗など）を SLO に含めないよう、公開時刻より前は数えない
    start = os.environ.get("SLO_START", "").strip()
    if start:
        since = max(since, datetime.fromisoformat(start.replace("Z", "+00:00")))
    s = requests.Session()
    s.headers.update({"Authorization": f"Bearer {os.environ['GITHUB_TOKEN']}",
                      "Accept": "application/vnd.github+json"})
    counts = {name: Counter() for name in SLO_TARGETS}
    for run in runs_since(s, repo, since):
        res = s.get(run["jobs_url"], timeout=30)
        res.raise_for_status()
        for job in res.json()["jobs"]:
            if job["name"] in counts:
                counts[job["name"]][job["conclusion"] or "in_progress"] += 1

    print(f"## SLO レポート（直近 {days} 日、{since:%Y-%m-%d} 以降）\n")
    print("| 指標 | 目標 | 実績 | 成功 | 失敗 | 対象外（スキップ等） |")
    print("|---|---:|---:|---:|---:|---:|")
    for name, c in counts.items():
        ok, ng = c["success"], c["failure"] + c["timed_out"]
        other = sum(c.values()) - ok - ng
        rate = f"{ok / (ok + ng) * 100:.2f}%" if ok + ng else "データなし"
        print(f"| {name} | {SLO_TARGETS[name]}% | {rate} | {ok} | {ng} | {other} |")
    print(f"\n監視は30分ごとの予定だが、GitHub の定期実行は間引かれることがある。"
          f"この期間に実際に測れた回数は上の「成功＋失敗」の数（{days}日 × 48回 = {days * 48}回が予定）。")


if __name__ == "__main__":
    main()
