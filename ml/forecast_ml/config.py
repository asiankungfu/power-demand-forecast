"""プロジェクト全体で共有する定数。

ここに書いた値は Java 側（app/）と必ず一致させる。
特に FEATURE_SPEC_VERSION と特徴量の定義を変えたら、Java の FeatureBuilder も直すこと。
"""
from __future__ import annotations

from datetime import date
from pathlib import Path

# ---- パス ---------------------------------------------------------------
ML_DIR = Path(__file__).resolve().parent.parent
REPO_DIR = ML_DIR.parent
DATA_DIR = ML_DIR / "data"            # 取得した元データ（Git に入れない）
RAW_DIR = DATA_DIR / "raw"
REPORT_DIR = REPO_DIR / "docs" / "evaluation"
APP_MODEL_PATH = REPO_DIR / "app" / "src" / "main" / "resources" / "model" / "model.json"

# ---- データ取得 -----------------------------------------------------------
TEPCO_ZIP_URL = "https://www4.tepco.co.jp/forecast/html/images/AREA_{yyyymm}.zip"
TEPCO_FIRST_MONTH = date(2022, 4, 1)   # 過去データの公開開始月
HOLIDAY_CSV_URL = "https://www8.cao.go.jp/chosei/shukujitsu/syukujitsu.csv"
OPEN_METEO_PREVIOUS_RUNS_URL = "https://previous-runs-api.open-meteo.com/v1/forecast"
OPEN_METEO_MODEL = "jma_seamless"     # 気象庁モデル（GSM/MSM）を組み合わせたもの
# 気温を代表させる地点（東京・千代田区付近）
WEATHER_LAT = 35.6895
WEATHER_LON = 139.6917
# 予測の締め時刻（前日 12:00 JST）より前に出ていた予報だけを使うため 2日前の予報を採用する。
# previous_day2 は「対象時刻の48時間前に出た予報」なので、翌日のどの時刻でも前日12時より前に発表済み。
WEATHER_VARIABLE = "temperature_2m_previous_day2"

USER_AGENT = "power-demand-forecast/1.0 (student portfolio; non-commercial; github.com/asiankungfu)"
REQUEST_INTERVAL_SEC = 3.0             # 提供元の負荷を避けるための待ち時間

# ---- 評価期間（時系列で分割。重なりなし） --------------------------------------
TRAIN_START = date(2022, 4, 1)
TRAIN_END = date(2024, 3, 31)
VALID_START = date(2024, 4, 1)
VALID_END = date(2025, 3, 31)
TEST_START = date(2025, 4, 1)
TEST_END = date(2026, 3, 31)

# ---- 特徴量 ---------------------------------------------------------------
FEATURE_SPEC_VERSION = 1
SLOTS_PER_DAY = 48
HDD_BASE_C = 18.0   # これより寒いと暖房需要が増えると仮定
CDD_BASE_C = 22.0   # これより暑いと冷房需要が増えると仮定
DAYTIME_SLOTS = range(19, 37)  # 9:00〜18:00（コマ19〜36）
