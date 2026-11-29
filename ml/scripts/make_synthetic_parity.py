"""Java の照合テスト用データ（架空データ版）を作る。

本物のデータで `python -m forecast_ml.cli export` を実行すると、このファイルは
実データ由来のものに上書きされる。ここで作るモデルの精度には意味がない。
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from forecast_ml import cli, synthetic  # noqa: E402
from forecast_ml.features import FEATURE_NAMES, build_dataset, slot_temperature  # noqa: E402
from forecast_ml.model import fit_ridge  # noqa: E402

slots, hourly, hol = synthetic.make(*synthetic.default_range())
ds = build_dataset(slots, slot_temperature(hourly), hol)
model = fit_ridge(ds[FEATURE_NAMES].to_numpy(), ds["actual"].to_numpy(), 1.0)
model.metadata["note"] = "SYNTHETIC: テスト専用の架空データで学習。精度に意味はない。"
cli.load_holidays = lambda: hol
payload = cli.parity_vectors(ds, model)
cli.PARITY_PATH.parent.mkdir(parents=True, exist_ok=True)
cli.PARITY_PATH.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print("wrote", cli.PARITY_PATH, len(payload["cases"]), "cases")
