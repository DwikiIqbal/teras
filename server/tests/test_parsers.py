import json
from pathlib import Path

import pytest

from app.parsers import parse_notification

FIXTURES = Path(__file__).parent / "fixtures" / "notifications"


def load_all_fixtures():
    cases = []
    for f in sorted(FIXTURES.glob("*.jsonl")):
        for i, line in enumerate(f.read_text(encoding="utf-8").splitlines()):
            if line.strip():
                case = json.loads(line)
                case["_id"] = f"{f.stem}-{i}"
                cases.append(case)
    return cases


def fixture_id(case):
    return case["_id"]


@pytest.mark.parametrize("case", load_all_fixtures(), ids=fixture_id)
def test_fixture(case):
    r = parse_notification(case["raw"]["package"], case["raw"]["title"], case["raw"]["text"], case["raw"]["big_text"])
    e = case["expect"]
    assert r.status == e["status"]
    if e["status"] == "parsed":
        assert (r.direction, r.amount_idr) == (e["direction"], e["amount_idr"])
        assert (r.counterparty or "").lower() == (e["counterparty"] or "").lower()


def test_unknown_text_needs_review():
    assert parse_notification("id.dana", "Info", "Sesuatu yang baru", None).status == "needs_review"


def test_failed_payment_ignored():
    assert parse_notification("id.dana", "Pembayaran Gagal", "Pembayaran Rp25.000 gagal", None).status == "ignored"


@pytest.mark.parametrize("title,text", [("Pembayaran Dibatalkan", "Pembayaran Rp30.000 ke TOKO A dibatalkan"),
                                        ("Refund", "Refund diproses untuk Rp30.000")])
def test_cancelled_and_refund_notices_ignored(title, text):
    assert parse_notification("id.dana", title, text, None).status == "ignored"


def test_package_without_parser_is_ignored():
    assert parse_notification("com.example.other", "Dividen", "Rp5.000 cair", None).status == "ignored"
