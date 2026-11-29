"""コマンドライン：python -m forecast_ml.cli <command>

  fetch   … 東京電力・祝日・Open-Meteo のデータを data/raw に取得（取得済みはスキップ）
  build   … 取得したデータから学習用の表を作る
  report  … 時系列分割で評価し docs/evaluation/report.md と metrics.json を作る
  export  … 全期間で学習したモデルを app のリソースに書き出し、Java 照合用のテストデータも作る
"""
from __future__ import annotations

import argparse
import json
import logging
from datetime import date, datetime, timedelta, timezone

import numpy as np
import pandas as pd

from . import config, holidays, tepco, weather
from .evaluate import evaluate, mape, to_markdown
from .features import FEATURE_NAMES, build_dataset, build_feature_row, slot_temperature
from .model import fit_ridge, select_alpha, stamp

log = logging.getLogger("forecast_ml")

SLOTS_CSV = config.DATA_DIR / "slots.csv"
TEMPS_CSV = config.DATA_DIR / "temps.csv"
HOLIDAYS_CSV = config.RAW_DIR / "syukujitsu.csv"
DATASET_CSV = config.DATA_DIR / "dataset.csv"
PARITY_PATH = config.REPO_DIR / "app" / "src" / "test" / "resources" / "parity" / "vectors.json"


def cmd_fetch(args) -> None:
    end = date.today()
    months = tepco.months_between(config.TEPCO_FIRST_MONTH, end)
    tepco.download_months(months, config.RAW_DIR / "tepco", overwrite=False)
    # 当月分は日々更新されるので取り直す
    tepco.download_months(months[-1:], config.RAW_DIR / "tepco", overwrite=True)
    HOLIDAYS_CSV.write_bytes(holidays.download())
    temps = weather.fetch_previous_day2_temperature(config.TEPCO_FIRST_MONTH - timedelta(days=7), end)
    config.DATA_DIR.mkdir(parents=True, exist_ok=True)
    temps.to_csv(config.RAW_DIR / "weather_hourly.csv", index=False)
    log.info("取得完了")


def load_holidays() -> set[date]:
    return holidays.parse_holiday_csv(HOLIDAYS_CSV.read_bytes())


def cmd_build(args) -> None:
    values = []
    for path in sorted((config.RAW_DIR / "tepco").glob("AREA_*.zip")):
        values.extend(tepco.parse_zip(path.read_bytes()))
    if not values:
        raise SystemExit("東京電力のデータがありません。先に fetch を実行してください。")
    raw = pd.DataFrame([v.__dict__ for v in values])
    # 同じ日・コマ・種類が複数ファイルにあれば、後から読んだもの（新しいもの）を採用
    raw = raw.drop_duplicates(["kind", "target_date", "slot"], keep="last")
    slots = (raw.pivot_table(index=["target_date", "slot"], columns="kind", values="value")
                .reset_index().rename(columns={"target_date": "date"}))
    for col in (tepco.KIND_ACTUAL, tepco.KIND_FORECAST):
        if col not in slots:
            slots[col] = np.nan
    slots = slots.rename(columns={tepco.KIND_ACTUAL: "actual"})
    slots[["date", "slot", "actual", "tepco_forecast"]].to_csv(SLOTS_CSV, index=False)

    hourly = pd.read_csv(config.RAW_DIR / "weather_hourly.csv", parse_dates=["timestamp"])
    temps = slot_temperature(hourly)
    temps.to_csv(TEMPS_CSV, index=False)

    ds = build_dataset(slots, temps, load_holidays())
    ds.to_csv(DATASET_CSV, index=False)
    log.info("学習用の表: %s 行（%s〜%s）", f"{len(ds):,}", ds["date"].min(), ds["date"].max())


def load_dataset() -> pd.DataFrame:
    df = pd.read_csv(DATASET_CSV)
    df["date"] = pd.to_datetime(df["date"]).dt.date
    return df


def cmd_report(args) -> None:
    df = load_dataset()
    result = evaluate(df, with_lightgbm=not args.no_lightgbm)
    config.REPORT_DIR.mkdir(parents=True, exist_ok=True)
    now = datetime.now(timezone.utc).astimezone().isoformat(timespec="minutes")
    (config.REPORT_DIR / "report.md").write_text(to_markdown(result, now), encoding="utf-8")
    metrics = {
        "generatedAt": now,
        "alpha": result["alpha"],
        "rows": [r.__dict__ for r in result["rows"]],
        "periods": {
            "train": [str(config.TRAIN_START), str(config.TRAIN_END), result["n_train"]],
            "valid": [str(config.VALID_START), str(config.VALID_END), result["n_valid"]],
            "test": [str(config.TEST_START), str(config.TEST_END), result["n_test"]],
        },
    }
    (config.REPORT_DIR / "metrics.json").write_text(
        json.dumps(metrics, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    log.info("評価レポートを書き出しました: %s", config.REPORT_DIR / "report.md")


def parity_vectors(df: pd.DataFrame, model, n: int = 40) -> dict:
    """Java のテストで「同じ入力から同じ特徴量・予測値になる」ことを確かめるためのデータ。"""
    hol = load_holidays() if HOLIDAYS_CSV.exists() else set()
    sample = df.sample(n=min(n, len(df)), random_state=0).sort_values(["date", "slot"])
    cases = []
    for r in sample.itertuples(index=False):
        feats = build_feature_row(r.date, int(r.slot), r.lag2, r.lag7, r.temp_c, r.date in hol)
        cases.append({
            "date": r.date.isoformat(), "slot": int(r.slot), "lag2": r.lag2, "lag7": r.lag7,
            "tempC": r.temp_c, "holiday": r.date in hol,
            "expectedFeatures": feats,
            "expectedPrediction": float(model.predict(np.array([feats]))[0]),
        })
    return {"model": model.to_json(), "cases": cases}


def cmd_export(args) -> None:
    df = load_dataset()
    train = df[df["date"] <= config.TRAIN_END]
    valid = df[(df["date"] >= config.VALID_START) & (df["date"] <= config.VALID_END)]
    alpha, _ = select_alpha(train, valid, mape)
    model = fit_ridge(df[FEATURE_NAMES].to_numpy(), df["actual"].to_numpy(), alpha)
    stamp(model, trained_on=f"{df['date'].min()}..{df['date'].max()}", n_rows=len(df))
    model.save(config.APP_MODEL_PATH)
    PARITY_PATH.parent.mkdir(parents=True, exist_ok=True)
    PARITY_PATH.write_text(json.dumps(parity_vectors(df, model), ensure_ascii=False, indent=2) + "\n",
                           encoding="utf-8")
    log.info("モデルを書き出しました: %s（alpha=%s, %s 行）", config.APP_MODEL_PATH, alpha, f"{len(df):,}")


def main(argv: list[str] | None = None) -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    p = argparse.ArgumentParser(prog="forecast_ml")
    sub = p.add_subparsers(dest="command", required=True)
    sub.add_parser("fetch").set_defaults(func=cmd_fetch)
    sub.add_parser("build").set_defaults(func=cmd_build)
    rep = sub.add_parser("report")
    rep.add_argument("--no-lightgbm", action="store_true")
    rep.set_defaults(func=cmd_report)
    sub.add_parser("export").set_defaults(func=cmd_export)
    args = p.parse_args(argv)
    args.func(args)


if __name__ == "__main__":
    main()
