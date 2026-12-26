from datetime import date, datetime
from zoneinfo import ZoneInfo

import pytest

from app.tugas.manual import parse_task_text

WIB = ZoneInfo("Asia/Jakarta")
FRIDAY = date(2026, 12, 11)


def wib(y, m, d, hh, mm):
    return datetime(y, m, d, hh, mm, tzinfo=WIB)


def test_weekday_today_counts_as_today():
    t = parse_task_text("laporan AKL jumat", FRIDAY)
    assert t.title == "laporan AKL"
    assert t.due_at == wib(2026, 12, 11, 23, 59)
    assert t.label == "Lab"


def test_weekday_with_time_and_bootcamp_label():
    t = parse_task_text("tugas bootcamp RAG senin jam 13.00", FRIDAY)
    assert t.due_at == wib(2026, 12, 14, 13, 0)
    assert t.label == "Bootcamp"
    assert t.title == "tugas bootcamp RAG"


def test_day_month_date():
    t = parse_task_text("baca jurnal 20/12", FRIDAY)
    assert t.title == "baca jurnal"
    assert t.due_at == wib(2026, 12, 20, 23, 59)
    assert t.label == "Lainnya"


def test_no_date_means_no_due():
    t = parse_task_text("beli kabel", FRIDAY)
    assert (t.title, t.due_at, t.label) == ("beli kabel", None, "Lainnya")


@pytest.mark.parametrize("text,expected", [
    ("kumpul berkas hari ini", wib(2026, 12, 11, 23, 59)),
    ("asistensi besok jam 9", wib(2026, 12, 12, 9, 0)),
    ("praktikum lusa 08:30", wib(2026, 12, 13, 8, 30)),
    ("rapat jum'at", wib(2026, 12, 11, 23, 59)),
    ("kuis kamis", wib(2026, 12, 17, 23, 59)),
    ("proposal 5/1", wib(2027, 1, 5, 23, 59)),
    ("revisi 03/02/2027", wib(2027, 2, 3, 23, 59)),
])
def test_date_words(text, expected):
    assert parse_task_text(text, FRIDAY).due_at == expected


def test_lab_keywords():
    assert parse_task_text("jadwal asisten besok", FRIDAY).label == "Lab"
    assert parse_task_text("praktikum jarkom", FRIDAY).label == "Lab"
    assert parse_task_text("laporan keuangan", FRIDAY).label == "Lainnya"
