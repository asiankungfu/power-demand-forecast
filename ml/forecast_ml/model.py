"""学習とモデルの書き出し。

本番の推論は Java で行うため、モデルは「係数の掛け算と足し算」だけで再現できる
線形回帰（Ridge）にしている。標準化は係数に畳み込んで書き出すので、
Java 側は y = intercept + Σ coef_i * x_i を計算するだけでよい。
"""
from __future__ import annotations

import json
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
import pandas as pd
from sklearn.linear_model import Ridge
from sklearn.preprocessing import StandardScaler

from . import config
from .features import FEATURE_NAMES

ALPHAS = [0.01, 0.1, 1.0, 10.0, 100.0, 1000.0]


@dataclass
class LinearModel:
    """標準化を畳み込んだ線形モデル。Java の LinearModel と同じ形。"""

    feature_names: list[str]
    coefficients: list[float]
    intercept: float
    metadata: dict = field(default_factory=dict)

    def predict(self, X: np.ndarray) -> np.ndarray:
        return X @ np.asarray(self.coefficients) + self.intercept

    def to_json(self) -> dict:
        return {
            "featureSpecVersion": config.FEATURE_SPEC_VERSION,
            "featureNames": self.feature_names,
            "coefficients": self.coefficients,
            "intercept": self.intercept,
            "metadata": self.metadata,
        }

    def save(self, path: Path) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(self.to_json(), ensure_ascii=False, indent=2) + "\n",
                        encoding="utf-8")

    @classmethod
    def load(cls, path: Path) -> "LinearModel":
        d = json.loads(path.read_text(encoding="utf-8"))
        if d["featureSpecVersion"] != config.FEATURE_SPEC_VERSION:
            raise ValueError("特徴量の仕様バージョンが一致しません")
        return cls(d["featureNames"], d["coefficients"], d["intercept"], d.get("metadata", {}))


def fit_ridge(X: np.ndarray, y: np.ndarray, alpha: float) -> LinearModel:
    scaler = StandardScaler()
    Xs = scaler.fit_transform(X)
    reg = Ridge(alpha=alpha).fit(Xs, y)
    scale = np.where(scaler.scale_ == 0, 1.0, scaler.scale_)
    coef = reg.coef_ / scale
    intercept = float(reg.intercept_ - np.sum(reg.coef_ * scaler.mean_ / scale))
    return LinearModel(FEATURE_NAMES.copy(), coef.tolist(), intercept, {"alpha": alpha})


def select_alpha(train: pd.DataFrame, valid: pd.DataFrame, metric) -> tuple[float, dict[float, float]]:
    """検証期間の誤差が一番小さい alpha を選ぶ（テスト期間は見ない）。"""
    scores = {}
    for a in ALPHAS:
        m = fit_ridge(train[FEATURE_NAMES].to_numpy(), train["actual"].to_numpy(), a)
        scores[a] = metric(valid["actual"].to_numpy(), m.predict(valid[FEATURE_NAMES].to_numpy()))
    best = min(scores, key=scores.get)
    return best, scores


def stamp(model: LinearModel, *, trained_on: str, n_rows: int) -> LinearModel:
    model.metadata.update({
        "trainedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "trainedOn": trained_on,
        "trainingRows": n_rows,
        "algorithm": "Ridge (standardization folded into coefficients)",
    })
    return model
