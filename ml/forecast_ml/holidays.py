"""内閣府「国民の祝日」CSV の取得と解析（公共データ利用規約 第1.0版）。"""
from __future__ import annotations

import csv
import io
from datetime import date, datetime

import requests

from . import config


def parse_holiday_csv(raw: bytes) -> set[date]:
    """1列目が「1955/1/1」形式の日付。文字コードは Shift_JIS 系。"""
    text = None
    for enc in ("utf-8-sig", "cp932"):
        try:
            text = raw.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    if text is None:
        raise ValueError("祝日CSVの文字コードを判定できません")
    days: set[date] = set()
    for row in csv.reader(io.StringIO(text)):
        if not row:
            continue
        try:
            days.add(datetime.strptime(row[0].strip(), "%Y/%m/%d").date())
        except ValueError:
            continue  # 見出し行
    return days


def is_year_end(d: date) -> bool:
    """年末年始（12/29〜1/3）。祝日ではないが需要の形が大きく変わる。"""
    return (d.month == 12 and d.day >= 29) or (d.month == 1 and d.day <= 3)


def download(session: requests.Session | None = None) -> bytes:
    s = session or requests.Session()
    s.headers["User-Agent"] = config.USER_AGENT
    res = s.get(config.HOLIDAY_CSV_URL, timeout=30)
    res.raise_for_status()
    return res.content
