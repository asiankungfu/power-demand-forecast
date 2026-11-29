from datetime import date

import numpy as np
import pytest
from sklearn.linear_model import Ridge
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

from forecast_ml import config, synthetic
from forecast_ml.evaluate import daily_peak_mape, evaluate, mape, split
from forecast_ml.features import FEATURE_NAMES, build_dataset, slot_temperature
from forecast_ml.holidays import is_year_end, parse_holiday_csv
from forecast_ml.model import LinearModel, fit_ridge
from forecast_ml.weather import parse_response


@pytest.fixture(scope="module")
def dataset():
    slots, hourly, hol = synthetic.make(*synthetic.default_range())
    return build_dataset(slots, slot_temperature(hourly), hol)


def test_folded_coefficients_match_sklearn_pipeline(dataset):
    X = dataset[FEATURE_NAMES].to_numpy()[:5000]
    y = dataset["actual"].to_numpy()[:5000]
    pipe = make_pipeline(StandardScaler(), Ridge(alpha=10.0)).fit(X, y)
    ours = fit_ridge(X, y, 10.0)
    np.testing.assert_allclose(ours.predict(X), pipe.predict(X), rtol=1e-9)


def test_model_save_and_load(tmp_path, dataset):
    m = fit_ridge(dataset[FEATURE_NAMES].to_numpy()[:2000], dataset["actual"].to_numpy()[:2000], 1.0)
    p = tmp_path / "model.json"
    m.save(p)
    loaded = LinearModel.load(p)
    assert loaded.feature_names == FEATURE_NAMES
    np.testing.assert_allclose(loaded.coefficients, m.coefficients)


def test_mape():
    assert mape(np.array([100, 200]), np.array([110, 180])) == pytest.approx(10.0)


def test_daily_peak_mape():
    import pandas as pd
    df = pd.DataFrame({"date": [1, 1, 2, 2], "actual": [10, 20, 10, 40], "p": [10, 22, 5, 30]})
    assert daily_peak_mape(df, "p") == pytest.approx((2 / 20 + 10 / 40) / 2 * 100)


def test_periods_do_not_overlap(dataset):
    tr = split(dataset, config.TRAIN_START, config.TRAIN_END)
    va = split(dataset, config.VALID_START, config.VALID_END)
    te = split(dataset, config.TEST_START, config.TEST_END)
    assert tr["date"].max() < va["date"].min()
    assert va["date"].max() < te["date"].min()


def test_evaluate_runs_and_reports_counts(dataset):
    result = evaluate(dataset, with_lightgbm=False)
    methods = {(r.period, r.method.split("：")[0]) for r in result["rows"]}
    assert ("テスト", "ベースライン") in methods and ("テスト", "本モデル") in methods
    assert all(r.n_slots > 0 and r.n_days > 0 for r in result["rows"])
    assert result["alpha"] in [0.01, 0.1, 1.0, 10.0, 100.0, 1000.0]


def test_holiday_csv_parse():
    raw = "国民の祝日・休日月日,国民の祝日・休日名称\n2026/1/1,元日\n2026/1/12,成人の日\n".encode("cp932")
    assert parse_holiday_csv(raw) == {date(2026, 1, 1), date(2026, 1, 12)}


@pytest.mark.parametrize("d,expected", [
    (date(2026, 12, 28), False), (date(2026, 12, 29), True),
    (date(2027, 1, 3), True), (date(2027, 1, 4), False)])
def test_is_year_end(d, expected):
    assert is_year_end(d) is expected


def test_weather_parse_response():
    payload = {"hourly": {"time": ["2026-01-01T00:00", "2026-01-01T01:00"],
                          "temperature_2m_previous_day2": [5.0, None]}}
    df = parse_response(payload)
    assert len(df) == 1 and df["temp_c"].iloc[0] == 5.0


def test_weather_parse_missing_variable_raises():
    with pytest.raises(ValueError):
        parse_response({"hourly": {"time": []}})
