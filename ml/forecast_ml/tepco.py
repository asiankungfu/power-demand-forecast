"""東京電力パワーグリッド「でんき予報」エリア需要データの取得と解析。

利用条件は docs/terms/data-sources.md を参照。
- 非営利の学習目的に限る / 出典と著作権表示を付ける
- 取得した CSV・ZIP はリポジトリに含めない（data/ は .gitignore 済み）
- 取得は低頻度にし、リクエスト間隔を空ける
"""
from __future__ import annotations

import csv
import io
import logging
import time
import zipfile
from dataclasses import dataclass
from datetime import date, datetime
from pathlib import Path
from typing import Iterable, Iterator

import requests

from . import config

log = logging.getLogger(__name__)

KIND_ACTUAL = "actual"          # 実績（JISEKI）
KIND_FORECAST = "tepco_forecast"  # 東京電力の予測値（YOSOKU、前日夕方公表）
KIND_BG_PLAN = "bg_plan"        # BG計画値（今回は保存のみ）

_FILE_KEYWORDS = {
    "JISEKI": KIND_ACTUAL,
    "YOSOKU": KIND_FORECAST,
    "BGKEI": KIND_BG_PLAN,
}


@dataclass(frozen=True)
class SlotValue:
    """30分コマ1つ分の値。value の単位はデータ元どおり「30分kWh」。"""

    kind: str
    target_date: date
    slot: int          # 1〜48
    value: float


def classify(filename: str) -> str | None:
    """ファイル名から実績・予測・BG計画のどれかを判定する。判定できなければ None。"""
    upper = filename.upper()
    # "ONCE_YOSOKU" のように複数の語を含む場合もあるので、長い語から順に見る必要はないが、
    # JISEKI と YOSOKU が同時に含まれることはない前提。
    for keyword, kind in _FILE_KEYWORDS.items():
        if keyword in upper:
            return kind
    return None


def decode(raw: bytes) -> str:
    """東京電力の CSV は Shift_JIS 系。UTF-8 で読めればそれを優先する。"""
    for encoding in ("utf-8-sig", "cp932"):
        try:
            return raw.decode(encoding)
        except UnicodeDecodeError:
            continue
    raise ValueError("CSV の文字コードを判定できません")


def parse_csv(text: str, kind: str) -> list[SlotValue]:
    """エリア需要・発電情報の CSV を解析する。

    形式（公式ページの説明より）:
      1行目: ファイル更新日,ファイル更新時間,対象年月日
      2行目: その値
      3行目: 日付,時間コマ,時間帯_自,時間帯_至,エリア総需要量[30分kWh],...
      以降: 48行のデータ
    実績ファイルの将来時間帯は 0 で表示されるため、0 は「未確定」として捨てる。
    """
    rows = list(csv.reader(io.StringIO(text)))
    header_index = next(
        (i for i, row in enumerate(rows) if row and row[0].strip().startswith("日付")),
        None,
    )
    if header_index is None:
        raise ValueError("データの見出し行（日付,時間コマ,...）が見つかりません")

    header = [c.strip() for c in rows[header_index]]
    try:
        demand_col = next(i for i, c in enumerate(header) if c.startswith("エリア総需要量"))
    except StopIteration as exc:
        raise ValueError("エリア総需要量の列が見つかりません") from exc

    values: list[SlotValue] = []
    for row in rows[header_index + 1:]:
        if len(row) <= demand_col or not row[0].strip():
            continue
        target = datetime.strptime(row[0].strip(), "%Y%m%d").date()
        slot = int(row[1])
        if not 1 <= slot <= config.SLOTS_PER_DAY:
            raise ValueError(f"時間コマが範囲外です: {slot}")
        demand = float(row[demand_col].replace(",", ""))
        if demand <= 0:
            continue
        values.append(SlotValue(kind, target, slot, demand))
    return values


def parse_zip(raw: bytes) -> Iterator[SlotValue]:
    """月ごとの ZIP（1日3ファイル）を解析する。"""
    with zipfile.ZipFile(io.BytesIO(raw)) as zf:
        for name in sorted(zf.namelist()):
            if not name.lower().endswith(".csv"):
                continue
            kind = classify(Path(name).name)
            if kind is None:
                log.warning("種類を判定できないファイルを読み飛ばしました: %s", name)
                continue
            yield from parse_csv(decode(zf.read(name)), kind)


def months_between(start: date, end: date) -> list[str]:
    """start〜end を含む月を yyyymm の文字列で返す。"""
    months = []
    y, m = start.year, start.month
    while (y, m) <= (end.year, end.month):
        months.append(f"{y:04d}{m:02d}")
        y, m = (y + 1, 1) if m == 12 else (y, m + 1)
    return months


def download_months(months: Iterable[str], dest: Path, *, session: requests.Session | None = None,
                    overwrite: bool = False) -> list[Path]:
    """月別 ZIP を dest に保存する。すでにあるファイルは取得しない（提供元の負荷を減らす）。"""
    dest.mkdir(parents=True, exist_ok=True)
    s = session or requests.Session()
    s.headers["User-Agent"] = config.USER_AGENT
    saved = []
    for yyyymm in months:
        path = dest / f"AREA_{yyyymm}.zip"
        if path.exists() and not overwrite:
            saved.append(path)
            continue
        url = config.TEPCO_ZIP_URL.format(yyyymm=yyyymm)
        log.info("取得: %s", url)
        res = s.get(url, timeout=60)
        if res.status_code == 404:
            log.warning("まだ公開されていない月です: %s", yyyymm)
            continue
        res.raise_for_status()
        path.write_bytes(res.content)
        saved.append(path)
        time.sleep(config.REQUEST_INTERVAL_SEC)
    return saved
