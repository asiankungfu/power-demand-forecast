"""評価：時系列で分けた期間ごとに、ベースラインと比べた精度を出す。

ルール
- 学習期間 < 検証期間 < テスト期間（重なりなし）
- 学習に使った期間で精度を測らない
- ハイパーパラメータは検証期間だけで決め、テスト期間は最後に1回だけ測る
- 指標・期間・件数を必ず一緒に出す
"""
from __future__ import annotations

from dataclasses import dataclass
from datetime import date

import numpy as np
import pandas as pd

from . import config
from .features import FEATURE_NAMES
from .model import fit_ridge, select_alpha


def mape(y_true: np.ndarray, y_pred: np.ndarray) -> float:
    """平均絶対パーセント誤差（%）。需要は常に正なので 0 割りは起きない。"""
    y_true = np.asarray(y_true, dtype=float)
    y_pred = np.asarray(y_pred, dtype=float)
    return float(np.mean(np.abs(y_pred - y_true) / y_true) * 100)


def daily_peak_mape(df: pd.DataFrame, pred_col: str) -> float:
    """日ごとの最大需要（ピーク）の誤差。電力の需給運用ではピークが重要。"""
    g = df.groupby("date").agg(actual=("actual", "max"), pred=(pred_col, "max"))
    return mape(g["actual"], g["pred"])


def split(df: pd.DataFrame, start: date, end: date) -> pd.DataFrame:
    return df[(df["date"] >= start) & (df["date"] <= end)].copy()


@dataclass
class Row:
    method: str
    period: str
    mape: float
    peak_mape: float
    n_days: int
    n_slots: int
    note: str = ""


def _score(df: pd.DataFrame, col: str, method: str, period: str, note: str = "") -> Row:
    d = df.dropna(subset=[col])
    return Row(method, period, mape(d["actual"], d[col]), daily_peak_mape(d, col),
               d["date"].nunique(), len(d), note)


def evaluate(df: pd.DataFrame, *, with_lightgbm: bool = True) -> dict:
    train = split(df, config.TRAIN_START, config.TRAIN_END)
    valid = split(df, config.VALID_START, config.VALID_END)
    test = split(df, config.TEST_START, config.TEST_END)
    if min(len(train), len(valid), len(test)) == 0:
        raise ValueError("学習・検証・テストのいずれかの期間にデータがありません")

    alpha, alpha_scores = select_alpha(train, valid, mape)
    # テスト用：学習＋検証の期間で学び直してから、テスト期間を1回だけ予測する
    trval = pd.concat([train, valid])
    model = fit_ridge(trval[FEATURE_NAMES].to_numpy(), trval["actual"].to_numpy(), alpha)
    test = test.assign(ridge=model.predict(test[FEATURE_NAMES].to_numpy()))
    valid_model = fit_ridge(train[FEATURE_NAMES].to_numpy(), train["actual"].to_numpy(), alpha)
    valid = valid.assign(ridge=valid_model.predict(valid[FEATURE_NAMES].to_numpy()))

    rows: list[Row] = []
    for period, part in (("検証", valid), ("テスト", test)):
        rows.append(_score(part, "lag2", "ベースライン：2日前の同じコマ", period))
        rows.append(_score(part, "lag7", "ベースライン：1週間前の同じコマ", period))
        rows.append(_score(part, "ridge", f"本モデル：Ridge（alpha={alpha}）", period))
        rows.append(_score(part, "tepco_forecast", "参考：東京電力の前日予測", period,
                           "前日夕方公表のため本モデルより後の情報を使える"))

    if with_lightgbm:
        import lightgbm as lgb
        params = dict(n_estimators=500, learning_rate=0.05, num_leaves=63, verbose=-1, random_state=0)
        lg_valid = lgb.LGBMRegressor(**params).fit(train[FEATURE_NAMES], train["actual"])
        valid = valid.assign(lgbm=lg_valid.predict(valid[FEATURE_NAMES]))
        lg_test = lgb.LGBMRegressor(**params).fit(trval[FEATURE_NAMES], trval["actual"])
        test = test.assign(lgbm=lg_test.predict(test[FEATURE_NAMES]))
        rows.append(_score(valid, "lgbm", "比較：LightGBM", "検証", "本番では未使用"))
        rows.append(_score(test, "lgbm", "比較：LightGBM", "テスト", "本番では未使用"))

    return {"rows": rows, "alpha": alpha, "alpha_scores": alpha_scores,
            "n_train": len(train), "n_valid": len(valid), "n_test": len(test),
            "test_frame": test}


def to_markdown(result: dict, generated_at: str) -> str:
    """評価レポート（docs/evaluation/report.md）。数値はすべてこの関数の入力から作る。"""
    lines = [
        "# 評価レポート",
        "",
        f"自動生成：{generated_at}（`python -m forecast_ml.cli report` で再生成）",
        "",
        "## 条件",
        "",
        "- 予測対象：東京エリアの翌日の需要（30分ごと、48コマ）",
        "- 使える情報：前日12:00時点で手に入るものだけ（気温は48時間前に出た予報）",
        f"- 学習期間：{config.TRAIN_START}〜{config.TRAIN_END}（{result['n_train']:,}コマ）",
        f"- 検証期間：{config.VALID_START}〜{config.VALID_END}（{result['n_valid']:,}コマ）"
        " … ハイパーパラメータの選択に使用",
        f"- テスト期間：{config.TEST_START}〜{config.TEST_END}（{result['n_test']:,}コマ）"
        " … 学習＋検証で学び直したモデルで1回だけ評価",
        "- 指標：MAPE（30分ごとの誤差の平均、%）と、日ごとの最大需要の MAPE（%）",
        "- 入力が欠けている日・コマは推測で埋めずに除外",
        "",
        "## 結果",
        "",
        "| 期間 | 方法 | MAPE | ピークMAPE | 日数 | コマ数 | 備考 |",
        "|---|---|---:|---:|---:|---:|---|",
    ]
    for r in result["rows"]:
        lines.append(f"| {r.period} | {r.method} | {r.mape:.2f}% | {r.peak_mape:.2f}% | "
                     f"{r.n_days:,} | {r.n_slots:,} | {r.note} |")
    lines += ["", "## alpha の選択（検証期間の MAPE）", "", "| alpha | MAPE |", "|---:|---:|"]
    for a, s in result["alpha_scores"].items():
        lines.append(f"| {a} | {s:.3f}% |")
    lines += ["", "## 注意", "",
              "- 東京電力の前日予測は前日夕方に公表されるため、本モデル（前日12時締め）より新しい情報を使えます。"
              "対等な比較ではなく、プロの予測との距離を示す参考値です。",
              "- 運用開始後の実績との比較は `docs/ops/` の運用記録に別途記録します。", ""]
    return "\n".join(lines)
