"""テスト専用の「架空の」需要データ。

本物のデータではないので、ここから出た精度の数字を README や ES に書いてはいけない。
用途はコードの動作確認（テスト）と、Java との照合用データの初期版づくりだけ。
"""
from __future__ import annotations

from datetime import date, datetime, timedelta

import numpy as np
import pandas as pd

from . import config


def make(start: date, end: date, seed: int = 0) -> tuple[pd.DataFrame, pd.DataFrame, set[date]]:
    rng = np.random.default_rng(seed)
    days = pd.date_range(start, end, freq="D")
    holidays = {d.date() for d in days if d.month == 5 and d.day in (3, 4, 5)}
    slot = np.arange(1, config.SLOTS_PER_DAY + 1)
    shape = 1.0 + 0.25 * np.sin((slot - 14) / 48 * 2 * np.pi)  # 日中に高い形

    hourly_rows, slot_rows = [], []
    for d in days:
        doy = d.dayofyear
        daily_temp = 16 - 10 * np.cos((doy - 20) / 365 * 2 * np.pi)
        temps_h = daily_temp + 4 * np.sin((np.arange(24) - 9) / 24 * 2 * np.pi) + rng.normal(0, 1.5, 24)
        for h, t in enumerate(temps_h):
            hourly_rows.append((datetime(d.year, d.month, d.day, h), float(t)))
        weekend = d.weekday() >= 5 or d.date() in holidays
        for k in slot:
            t = temps_h[(k - 1) // 2]
            demand = 1.2e7 * shape[k - 1] * (0.85 if weekend else 1.0)
            demand *= 1 + 0.02 * max(0.0, 18 - t) + 0.03 * max(0.0, t - 22)
            demand *= 1 + rng.normal(0, 0.01)
            forecast = demand * (1 + rng.normal(0, 0.02))
            slot_rows.append((d.date(), int(k), float(demand), float(forecast)))

    hourly = pd.DataFrame(hourly_rows, columns=["timestamp", "temp_c"])
    slots = pd.DataFrame(slot_rows, columns=["date", "slot", "actual", "tepco_forecast"])
    return slots, hourly, holidays


def default_range() -> tuple[date, date]:
    return config.TRAIN_START - timedelta(days=7), config.TEST_END
