import io
import zipfile
from datetime import date

import pytest

from forecast_ml import tepco

SAMPLE = (
    "ファイル更新日(yyyymmdd),ファイル更新時間(HH:MI:SS),対象年月日(yyyymmdd)\n"
    "20261128,18:30:00,20261127\n"
    "日付(yyyymmdd),時間コマ(1～48),時間帯_自(HH:MI),時間帯_至(HH:MI),"
    "エリア総需要量[30分kWh],エリア総発電量[30分kWh],エリア風力・太陽光発電量[30分kWh]\n"
    "20261127,1,00:00,00:30,12345678,13000000,0\n"
    "20261127,2,00:30,01:00,12000000,12500000,0\n"
    "20261127,3,01:00,01:30,0,0,0\n"
)


def test_parse_csv_reads_demand_and_skips_future_zero():
    values = tepco.parse_csv(SAMPLE, tepco.KIND_ACTUAL)
    assert [(v.slot, v.value) for v in values] == [(1, 12345678.0), (2, 12000000.0)]
    assert all(v.target_date == date(2026, 11, 27) for v in values)


def test_parse_csv_without_header_raises():
    with pytest.raises(ValueError):
        tepco.parse_csv("a,b,c\n1,2,3\n", tepco.KIND_ACTUAL)


def test_slot_out_of_range_raises():
    bad = SAMPLE.replace("20261127,2,", "20261127,49,")
    with pytest.raises(ValueError):
        tepco.parse_csv(bad, tepco.KIND_ACTUAL)


def test_decode_shift_jis():
    assert tepco.decode(SAMPLE.encode("cp932")) == SAMPLE


@pytest.mark.parametrize("name,kind", [
    ("20261127_AREA_JISEKI.csv", tepco.KIND_ACTUAL),
    ("AREA_ONCE_YOSOKU.csv", tepco.KIND_FORECAST),
    ("x_bgkei.csv", tepco.KIND_BG_PLAN),
    ("readme.csv", None),
])
def test_classify(name, kind):
    assert tepco.classify(name) == kind


def test_parse_zip_uses_file_names():
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as zf:
        zf.writestr("20261127_JISEKI.csv", SAMPLE.encode("cp932"))
        zf.writestr("20261127_YOSOKU.csv", SAMPLE.encode("cp932"))
        zf.writestr("unknown.csv", SAMPLE.encode("cp932"))
    kinds = {v.kind for v in tepco.parse_zip(buf.getvalue())}
    assert kinds == {tepco.KIND_ACTUAL, tepco.KIND_FORECAST}


def test_months_between():
    assert tepco.months_between(date(2025, 11, 5), date(2026, 2, 1)) == [
        "202511", "202512", "202601", "202602"]
