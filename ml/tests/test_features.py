from datetime import date, timedelta

import pandas as pd
import pytest

from forecast_ml import config, synthetic
from forecast_ml.features import (FEATURE_NAMES, build_dataset, build_feature_row,
                                  slot_temperature)


def test_feature_row_length_matches_names():
    row = build_feature_row(date(2026, 1, 5), 1, 1.0, 2.0, 10.0, False)
    assert len(row) == len(FEATURE_NAMES) == 8 + 6 + 47


def test_feature_row_values():
    # 2026-08-08 は土曜日（weekday=5 → dow_5）。コマ20は日中。気温30℃。
    row = dict(zip(FEATURE_NAMES, build_feature_row(date(2026, 8, 8), 20, 100.0, 200.0, 30.0, True)))
    assert row["lag2"] == 100.0 and row["lag7"] == 200.0
    assert row["hdd"] == 0.0
    assert row["cdd"] == pytest.approx(30.0 - config.CDD_BASE_C)
    assert row["cdd_daytime"] == row["cdd"]
    assert row["is_holiday"] == 1.0 and row["is_year_end"] == 0.0
    assert row["dow_5"] == 1.0 and sum(row[f"dow_{i}"] for i in range(1, 7)) == 1.0
    assert row["slot_20"] == 1.0 and sum(row[f"slot_{k}"] for k in range(2, 49)) == 1.0


def test_monday_slot1_is_all_zero_baseline():
    row = dict(zip(FEATURE_NAMES, build_feature_row(date(2026, 1, 5), 1, 0, 0, 20.0, False)))
    assert all(row[f"dow_{i}"] == 0 for i in range(1, 7))
    assert all(row[f"slot_{k}"] == 0 for k in range(2, 49))
    assert row["hdd"] == row["cdd"] == 0  # 18〜22℃は暖房も冷房もなし


def test_year_end_flag():
    row = dict(zip(FEATURE_NAMES, build_feature_row(date(2026, 12, 30), 5, 0, 0, 5.0, False)))
    assert row["is_year_end"] == 1.0
    assert row["hdd_daytime"] == 0.0  # コマ5は夜間


def test_slot_temperature_maps_two_slots_per_hour():
    hourly = pd.DataFrame({"timestamp": pd.to_datetime(["2026-01-01 00:00", "2026-01-01 01:00"]),
                           "temp_c": [1.0, 2.0]})
    t = slot_temperature(hourly).sort_values("slot")
    assert t["slot"].tolist() == [1, 2, 3, 4]
    assert t["temp_c"].tolist() == [1.0, 1.0, 2.0, 2.0]


def test_dataset_lags_point_to_the_right_days():
    slots, hourly, hol = synthetic.make(date(2026, 1, 1), date(2026, 1, 20))
    ds = build_dataset(slots, slot_temperature(hourly), hol)
    actual = slots.set_index(["date", "slot"])["actual"]
    for r in ds.sample(20, random_state=1).itertuples():
        assert r.lag2 == actual[(r.date - timedelta(days=2), r.slot)]
        assert r.lag7 == actual[(r.date - timedelta(days=7), r.slot)]
    # 最初の7日間は lag7 が無いので含まれない（推測で埋めない）
    assert ds["date"].min() == date(2026, 1, 8)


def test_dataset_drops_rows_with_missing_inputs():
    slots, hourly, hol = synthetic.make(date(2026, 1, 1), date(2026, 1, 20))
    slots.loc[(slots["date"] == date(2026, 1, 10)) & (slots["slot"] == 5), "actual"] = None
    ds = build_dataset(slots, slot_temperature(hourly), hol)
    assert not ((ds["date"] == date(2026, 1, 10)) & (ds["slot"] == 5)).any()
    assert not ((ds["date"] == date(2026, 1, 12)) & (ds["slot"] == 5)).any()  # lag2 が欠ける
