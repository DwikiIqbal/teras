from datetime import date, datetime

from app.models import AppSetting
from app.summary import compute_summary
from tests.test_summary import add

ON = date(2026, 12, 12)


def budget(session, amount):
    session.add(AppSetting(id=1, llm_enabled=True, budget_monthly_idr=amount))
    session.flush()


def test_pace_kebablasan(session):
    budget(session, 3_000_000)
    add(session, 1_830_000, datetime(2026, 12, 5, 12))
    b = compute_summary(session, "month", ON)["budget"]
    assert b == {"amount": 3_000_000, "used_pct": 61.0, "elapsed_pct": 38.7, "pace": "kebablasan"}


def test_pace_agak_ngebut_and_aman(session):
    budget(session, 3_000_000)
    add(session, 1_300_000, datetime(2026, 12, 5, 12))
    assert compute_summary(session, "month", ON)["budget"]["pace"] == "agak_ngebut"
    add(session, -300_000, datetime(2026, 12, 6, 12))  # brings it to 1.000.000
    assert compute_summary(session, "month", ON)["budget"]["pace"] == "aman"


def test_no_budget_keeps_elapsed_only(session):
    add(session, 100_000, datetime(2026, 12, 5, 12))
    b = compute_summary(session, "month", ON)["budget"]
    assert b == {"amount": None, "used_pct": None, "elapsed_pct": 38.7, "pace": None}


def test_days_cover_month_so_far(session):
    add(session, 40_000, datetime(2026, 12, 1, 9))
    add(session, 60_000, datetime(2026, 12, 12, 9))
    add(session, 70_000, datetime(2026, 11, 30, 9))
    s = compute_summary(session, "month", ON)
    assert len(s["days"]) == 12 and sum(d["spent"] for d in s["days"]) == 100_000
    assert s["days"][0] == {"date": "2026-12-01", "spent": 40_000}
    assert len(s["previous_days"]) == 30 and s["previous_days"][-1]["spent"] == 70_000


def test_week_budget(session):
    budget(session, 3_000_000)
    b = compute_summary(session, "week", ON)["budget"]  # Saturday
    assert b["amount"] == 677_419 and b["elapsed_pct"] == 85.7


def test_settings_round_trip(client, auth):
    r = client.put("/v1/settings", json={"llm_enabled": True, "budget_monthly_idr": 3_000_000}, headers=auth)
    assert r.status_code == 200, r.text
    assert client.get("/v1/settings", headers=auth).json() == {"llm_enabled": True, "budget_monthly_idr": 3_000_000}
    client.put("/v1/settings", json={"llm_enabled": False, "budget_monthly_idr": None}, headers=auth)
    assert client.get("/v1/settings", headers=auth).json()["budget_monthly_idr"] is None


def test_old_app_toggle_keeps_budget(client, auth):
    client.put("/v1/settings", json={"llm_enabled": True, "budget_monthly_idr": 3_000_000}, headers=auth)
    client.put("/v1/settings", json={"llm_enabled": False}, headers=auth)
    assert client.get("/v1/settings", headers=auth).json()["budget_monthly_idr"] == 3_000_000
