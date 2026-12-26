"""Summary shows money in next to money out, bucket date ranges, and full past periods."""
from datetime import date, datetime, timezone

from app.routers.tasks import get_now
from app.summary import compute_summary
from tests.test_summary import add


def test_income_totals_and_categories(session):
    add(session, 2_000_000, datetime(2026, 12, 2, 9), category="Gaji", kind="income")
    add(session, 500_000, datetime(2026, 12, 3, 9), category="Kiriman", kind="income")
    add(session, 300_000, datetime(2026, 12, 4, 12))
    add(session, 400_000, datetime(2026, 11, 2, 9), category="Gaji", kind="income")
    s = compute_summary(session, "month", date(2026, 12, 11))
    assert s["income"] == 2_500_000 and s["net"] == 2_200_000
    assert [c["name"] for c in s["income_categories"]] == ["Gaji", "Kiriman"]
    assert s["income_categories"][0]["share"] == 80.0
    assert s["income_arc"][0]["name"] == "Gaji"
    assert s["previous"]["income"] == 400_000 and s["income_change_pct"] == 525.0


def test_buckets_carry_income_and_ranges(session):
    add(session, 2_000_000, datetime(2026, 12, 2, 9), category="Gaji", kind="income")
    add(session, 100_000, datetime(2026, 11, 3, 9), category="Gaji", kind="income")
    s = compute_summary(session, "month", date(2026, 12, 11))
    w = s["weeks"][0]
    assert (w["start"], w["end"], w["income"], w["previous_income"]) == ("2026-12-01", "2026-12-07", 2_000_000, 100_000)
    assert s["weeks"][-1]["end"] == "2026-12-31"
    week = compute_summary(session, "week", date(2026, 12, 2))["weeks"]
    assert (week[0]["start"], week[0]["end"]) == ("2026-11-30", "2026-11-30")
    assert week[2]["income"] == 2_000_000


def test_past_month_is_full(client, auth, session):
    add(session, 70_000, datetime(2026, 10, 31, 12))
    client.app.dependency_overrides[get_now] = lambda: datetime(2026, 12, 12, 3, tzinfo=timezone.utc)
    s = client.get("/v1/summary", params={"period": "month", "date": "2026-10-05"}, headers=auth).json()
    assert s["range"] == {"start": "2026-10-01", "end": "2026-10-31"} and s["spent"] == 70_000
    cur = client.get("/v1/summary", params={"period": "month", "date": "2026-12-05"}, headers=auth).json()
    assert cur["range"]["end"] == "2026-12-12"
    wk = client.get("/v1/summary", params={"period": "week", "date": "2026-12-01"}, headers=auth).json()
    assert wk["range"] == {"start": "2026-11-30", "end": "2026-12-06"}


def test_transfer_rows_never_count(session):
    add(session, 50_000, datetime(2026, 12, 5, 12), kind="transfer", category=None)
    add(session, 50_000, datetime(2026, 12, 5, 12), kind="transfer", category=None, direction="in")
    s = compute_summary(session, "month", date(2026, 12, 11))
    assert (s["spent"], s["income"], s["net"]) == (0, 0, 0)
