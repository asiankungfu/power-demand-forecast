"""特徴量の定義（Java の FeatureBuilder と1対1で対応させる）。

対象日 D・コマ k の需要を、前日 D-1 の 12:00 時点で手に入る情報だけで予測する。
- lag2 : D-2 の同じコマの実績（D-1 の 12:00 には確定済み）
- lag7 : D-7 の同じコマの実績（同じ曜日）
- hdd / cdd : 予報気温から作る暖房・冷房の度合い
- hdd_daytime / cdd_daytime : 日中（9〜18時）だけ効く分
- is_holiday / is_year_end : 祝日・年末年始
- dow_1〜dow_6 : 曜日（月曜を基準にした one-hot）
- slot_2〜slot_48 : 時間帯（コマ1を基準にした one-hot）

前日の同時刻の実績は、D-1 の午後の分が締め時刻にはまだ無いので使わない。
"""
from __future__ import annotations

from datetime import date, timedelta

import numpy as np
import pandas as pd

from . import config
from .holidays import is_year_end

BASE_FEATURES = ["lag2", "lag7", "hdd", "cdd", "hdd_daytime", "cdd_daytime",
                 "is_holiday", "is_year_end"]
DOW_FEATURES = [f"dow_{i}" for i in range(1, 7)]
SLOT_FEATURES = [f"slot_{k}" for k in range(2, config.SLOTS_PER_DAY + 1)]
FEATURE_NAMES = BASE_FEATURES + DOW_FEATURES + SLOT_FEATURES


def build_feature_row(target_date: date, slot: int, lag2: float, lag7: float,
                      temp_c: float, is_holiday: bool) -> list[float]:
    """1行分の特徴量。仕様の「正」はこの関数。Java 側のテストもこの結果と照合する。"""
    hdd = max(0.0, config.HDD_BASE_C - temp_c)
    cdd = max(0.0, temp_c - config.CDD_BASE_C)
    daytime = 1.0 if slot in config.DAYTIME_SLOTS else 0.0
    row = [
        float(lag2),
        float(lag7),
        hdd,
        cdd,
        hdd * daytime,
        cdd * daytime,
        1.0 if is_holiday else 0.0,
        1.0 if is_year_end(target_date) else 0.0,
    ]
    dow = target_date.weekday()  # 月曜=0
    row += [1.0 if dow == i else 0.0 for i in range(1, 7)]
    row += [1.0 if slot == k else 0.0 for k in range(2, config.SLOTS_PER_DAY + 1)]
    return row


def slot_temperature(hourly: pd.DataFrame) -> pd.DataFrame:
    """1時間ごとの気温を30分コマに割り当てる（コマ k は (k-1)//2 時の値）。"""
    h = hourly.copy()
    h["date"] = h["timestamp"].dt.date
    h["hour"] = h["timestamp"].dt.hour
    slots = pd.DataFrame({"slot": range(1, config.SLOTS_PER_DAY + 1)})
    slots["hour"] = (slots["slot"] - 1) // 2
    return h.merge(slots, on="hour")[["date", "slot", "temp_c"]]


def build_dataset(slots: pd.DataFrame, temps: pd.DataFrame, holidays: set[date]) -> pd.DataFrame:
    """学習・評価用の表を作る。

    slots: 列 date, slot, actual, tepco_forecast（どちらも欠けていてよい）
    temps: slot_temperature() の結果
    戻り値: 特徴量列 + target(=actual) + 参照用の lag2/lag7/tepco_forecast。
    入力が1つでも欠けた行は捨てる（推測で埋めない）。
    """
    base = slots[["date", "slot", "actual", "tepco_forecast"]].copy()
    actual = base[["date", "slot", "actual"]].dropna()

    def lagged(days: int, name: str) -> pd.DataFrame:
        a = actual.rename(columns={"actual": name}).copy()
        a["date"] = a["date"].map(lambda d: d + timedelta(days=days))
        return a

    df = (base.merge(lagged(2, "lag2"), on=["date", "slot"], how="left")
              .merge(lagged(7, "lag7"), on=["date", "slot"], how="left")
              .merge(temps, on=["date", "slot"], how="left"))
    df = df.dropna(subset=["actual", "lag2", "lag7", "temp_c"]).reset_index(drop=True)

    feats = np.array([
        build_feature_row(r.date, int(r.slot), r.lag2, r.lag7, r.temp_c, r.date in holidays)
        for r in df.itertuples(index=False)
    ]) if len(df) else np.empty((0, len(FEATURE_NAMES)))
    feat_df = pd.DataFrame(feats, columns=FEATURE_NAMES)
    out = pd.concat([df[["date", "slot", "actual", "tepco_forecast", "temp_c"]], feat_df], axis=1)
    return out.sort_values(["date", "slot"]).reset_index(drop=True)
