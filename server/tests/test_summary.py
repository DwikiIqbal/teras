from datetime import date, datetime, timedelta, timezone
from zoneinfo import ZoneInfo

from sqlalchemy import select

from app.models import Category, RawNotification, Transaction, Wallet
from app.summary import compute_summary

WIB = ZoneInfo("Asia/Jakarta")


def add(session, amount, when_wib, category="Makan", kind="spending", direction=None):
    wallet = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    cid = session.scalar(select(Category.id).where(Category.name == category)) if category else None
    t = Transaction(wallet_id=wallet, direction=direction or ("in" if kind == "income" else "out"), amount_idr=amount,
                    kind=kind, category_id=cid, occurred_at=when_wib.replace(tzinfo=WIB).astimezone(timezone.utc),
                    source="manual")
    session.add(t)
    session.commit()
    return t


def test_totals_exclude_transfer_and_investment(session):
    add(session, 100_000, datetime(2026, 12, 5, 12))
    add(session, 999_000, datetime(2026, 12, 5, 12), kind="transfer", category=None)
    add(session, 777_000, datetime(2026, 12, 5, 12), kind="investment", category=None)
    add(session, 2_500_000, datetime(2026, 12, 1, 9), kind="income", category=None)
    s = compute_summary(session, "month", date(2026, 12, 11))
    assert (s["spent"], s["income"]) == (100_000, 2_500_000)


def test_late_evening_wib_on_30_nov_counts_in_november(session):
    add(session, 50_000, datetime(2026, 11, 30, 23, 30))  # 16:30 UTC
    nov = compute_summary(session, "month", date(2026, 11, 30))
    dec = compute_summary(session, "month", date(2026, 12, 1))
    assert nov["spent"] == 50_000 and dec["spent"] == 0


def test_31_march_compares_with_whole_february(session):
    add(session, 10_000, datetime(2027, 2, 28, 20))
    add(session, 99_000, datetime(2027, 3, 1, 1))
    s = compute_summary(session, "month", date(2027, 3, 31))
    assert s["previous"]["start"] == "2027-02-01" and s["previous"]["end"] == "2027-02-28"
    assert s["previous"]["spent"] == 10_000


def test_change_pct_and_ranges(session):
    add(session, 1_650_000, datetime(2026, 11, 10, 12))
    add(session, 1_850_000, datetime(2026, 12, 10, 12))
    add(session, 400_000, datetime(2026, 11, 20, 12))  # outside 1–11 Nov: not compared
    s = compute_summary(session, "month", date(2026, 12, 11))
    assert s["range"] == {"start": "2026-12-01", "end": "2026-12-11"}
    assert s["previous"] == {"start": "2026-11-01", "end": "2026-11-11", "spent": 1_650_000, "income": 0}
    assert s["change_pct"] == 12.1


def test_change_pct_null_without_previous(session):
    add(session, 10_000, datetime(2026, 12, 10, 12))
    assert compute_summary(session, "month", date(2026, 12, 11))["change_pct"] is None


def test_categories_and_arc(session):
    for cat, amt in [("Makan", 780_000), ("Kebutuhan", 420_000), ("Elektronik", 300_000), ("Transport", 200_000),
                     ("Hiburan", 150_000)]:
        add(session, amt, datetime(2026, 12, 3, 12), category=cat)
    s = compute_summary(session, "month", date(2026, 12, 11))
    assert s["categories"][0] == {"name": "Makan", "amount": 780_000, "share": 42.2, "colour_token": "orange/main"}
    assert [a["name"] for a in s["arc"]] == ["Makan", "Kebutuhan", "Elektronik", "Lainnya"]
    assert abs(sum(a["share"] for a in s["arc"]) - 100) <= 0.2


def test_week_buckets_and_today(session):
    add(session, 380_000, datetime(2026, 12, 2, 12))
    add(session, 310_000, datetime(2026, 11, 3, 12))
    add(session, 325_000, datetime(2026, 12, 11, 8))
    add(session, 87_000, datetime(2026, 12, 8, 8))  # Tuesday this week
    s = compute_summary(session, "month", date(2026, 12, 11))
    assert {k: s["weeks"][0][k] for k in ("label", "current", "previous")} == {"label": "Mg 1", "current": 380_000, "previous": 310_000}
    assert [w["label"] for w in s["weeks"]] == ["Mg 1", "Mg 2", "Mg 3", "Mg 4", "Mg 5"]
    assert s["spent_today"] == 325_000
    assert s["spent_this_week"] == 412_000  # Mon 7 – Fri 11 Dec


def test_february_has_no_week_5(session):
    s = compute_summary(session, "month", date(2027, 2, 10))
    assert [w["label"] for w in s["weeks"]] == ["Mg 1", "Mg 2", "Mg 3", "Mg 4"]


def test_week_period_on_wednesday(session):
    add(session, 30_000, datetime(2026, 12, 8, 12))   # Tue this week
    add(session, 20_000, datetime(2026, 12, 1, 12))   # Tue last week
    add(session, 90_000, datetime(2026, 12, 3, 12))   # Thu last week: outside Mon–Wed
    s = compute_summary(session, "week", date(2026, 12, 9))
    assert s["range"] == {"start": "2026-12-07", "end": "2026-12-09"}
    assert s["previous"] == {"start": "2026-11-30", "end": "2026-12-02", "spent": 20_000, "income": 0}
    assert s["spent"] == 30_000


def test_needs_review_count(session):
    session.add(RawNotification(package="id.dana", notification_key="x", title="?", text="?",
                                posted_at=datetime(2026, 12, 1, tzinfo=timezone.utc), status="needs_review"))
    session.commit()
    assert compute_summary(session, "month", date(2026, 12, 11))["needs_review"] == 1


def test_endpoint(client, auth, session):
    add(session, 25_000, datetime(2026, 12, 10, 12))
    r = client.get("/v1/summary", params={"period": "month", "date": "2026-12-11"}, headers=auth)
    assert r.status_code == 200 and r.json()["spent"] == 25_000


def test_year_summary_has_12_monthly_buckets_and_prev_year_comparison(client, auth, session):
    add(session, 100_000, datetime(2025, 1, 15, 12))
    add(session, 400_000, datetime(2025, 12, 20, 12))  # outside Jan–12 Dec comparison
    add(session, 150_000, datetime(2026, 2, 10, 12))
    add(session, 50_000, datetime(2026, 12, 5, 12))
    add(session, 1_000_000, datetime(2026, 2, 1, 9), kind="income", category=None)

    s = compute_summary(session, "year", date(2026, 12, 12))
    assert s["period"] == "year"
    assert s["range"] == {"start": "2026-01-01", "end": "2026-12-12"}
    assert s["previous"] == {"start": "2025-01-01", "end": "2025-12-12", "spent": 100_000, "income": 0}
    assert s["spent"] == 200_000
    assert s["income"] == 1_000_000
    assert s["change_pct"] == 100.0
    assert [w["label"] for w in s["weeks"]] == ["Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des"]
    assert s["weeks"][1]["current"] == 150_000 and s["weeks"][1]["income"] == 1_000_000
    assert s["weeks"][11]["current"] == 50_000

    r = client.get("/v1/summary", params={"period": "year", "date": "2026-12-12"}, headers=auth)
    assert r.status_code == 200 and r.json()["spent"] == 200_000


def test_past_year_endpoint_sums_full_year(client, auth, session):
    add(session, 100_000, datetime(2025, 1, 15, 12))
    add(session, 400_000, datetime(2025, 12, 20, 12))
    r = client.get("/v1/summary", params={"period": "year", "date": "2025-06-01"}, headers=auth)
    assert r.status_code == 200
    body = r.json()
    assert body["range"] == {"start": "2025-01-01", "end": "2025-12-31"}
    assert body["spent"] == 500_000
