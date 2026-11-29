"""Open-Meteo の過去予報（Previous Runs API）の取得。

利用条件: 非商用・1日1万回未満・CC BY 4.0（出典表示が必要）。
「対象時刻の48時間前に出ていた予報（previous_day2）」を使うことで、
予測の締め時刻（前日12:00）より後に出た情報が混ざらないようにしている。
"""
from __future__ import annotations

import logging
import time
from datetime import date, timedelta

import pandas as pd
import requests

from . import config

log = logging.getLogger(__name__)


def _chunks(start: date, end: date, days: int = 180):
    cur = start
    while cur <= end:
        nxt = min(cur + timedelta(days=days - 1), end)
        yield cur, nxt
        cur = nxt + timedelta(days=1)


def parse_response(payload: dict, variable: str = config.WEATHER_VARIABLE) -> pd.DataFrame:
    """API の JSON から (timestamp, temp_c) の表を作る。

    モデルを1つだけ指定すると変数名に接尾辞は付かないが、念のため前方一致で探す。
    """
    hourly = payload.get("hourly") or {}
    key = next((k for k in hourly if k == variable or k.startswith(variable)), None)
    if key is None or "time" not in hourly:
        raise ValueError(f"応答に {variable} がありません: {list(hourly)}")
    df = pd.DataFrame({"timestamp": pd.to_datetime(hourly["time"]), "temp_c": hourly[key]})
    return df.dropna(subset=["temp_c"])


def fetch_previous_day2_temperature(start: date, end: date, *,
                                    session: requests.Session | None = None) -> pd.DataFrame:
    s = session or requests.Session()
    s.headers["User-Agent"] = config.USER_AGENT
    frames = []
    for a, b in _chunks(start, end):
        params = {
            "latitude": config.WEATHER_LAT,
            "longitude": config.WEATHER_LON,
            "hourly": config.WEATHER_VARIABLE,
            "models": config.OPEN_METEO_MODEL,
            "timezone": "Asia/Tokyo",
            "start_date": a.isoformat(),
            "end_date": b.isoformat(),
        }
        log.info("取得: Open-Meteo %s〜%s", a, b)
        res = s.get(config.OPEN_METEO_PREVIOUS_RUNS_URL, params=params, timeout=60)
        res.raise_for_status()
        frames.append(parse_response(res.json()))
        time.sleep(config.REQUEST_INTERVAL_SEC)
    if not frames:
        return pd.DataFrame(columns=["timestamp", "temp_c"])
    return pd.concat(frames, ignore_index=True).drop_duplicates("timestamp")
