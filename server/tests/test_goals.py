from datetime import date, datetime, timezone

from sqlalchemy import select

from app.goals import goal_status
from app.models import Category, Goal, GoalContribution, Transaction, Wallet

ON = date(2026, 12, 11)


def spend(session, amount, category="Makan", at=datetime(2026, 12, 5, 5, tzinfo=timezone.utc)):
    session.add(Transaction(wallet_id=session.scalar(select(Wallet.id).where(Wallet.name == "DANA")), direction="out",
                            amount_idr=amount, kind="spending", occurred_at=at, source="manual",
                            category_id=session.scalar(select(Category.id).where(Category.name == category))))
    session.commit()


def limit_goal(session, target=800_000):
    g = Goal(type="limit", name="Makan", target_idr=target,
             category_id=session.scalar(select(Category.id).where(Category.name == "Makan")))
    session.add(g)
    session.commit()
    return g


def test_limit_warning_at_80(session):
    g = limit_goal(session)
    spend(session, 640_000)
    s = goal_status(session, g, ON)
    assert (s.progress_idr, s.target_idr, s.pct, s.state) == (640_000, 800_000, 80.0, "warning")


def test_limit_over(session):
    g = limit_goal(session)
    spend(session, 820_000)
    spend(session, 50_000, category="Transport")
    spend(session, 70_000, at=datetime(2026, 11, 30, 5, tzinfo=timezone.utc))  # last month
    assert goal_status(session, g, ON).state == "over"
    assert goal_status(session, g, ON).progress_idr == 820_000


def test_saving_progress(session):
    g = Goal(type="saving", name="Laptop", target_idr=5_000_000)
    session.add(g)
    session.flush()
    session.add_all([GoalContribution(goal_id=g.id, amount_idr=2_000_000, date=ON),
                     GoalContribution(goal_id=g.id, amount_idr=1_000_000, date=ON)])
    session.commit()
    s = goal_status(session, g, ON)
    assert (s.pct, s.state) == (60.0, "ok")


def test_saving_done(session):
    g = Goal(type="saving", name="HP", target_idr=1_000)
    session.add(g)
    session.flush()
    session.add(GoalContribution(goal_id=g.id, amount_idr=1_000, date=ON))
    session.commit()
    assert goal_status(session, g, ON).state == "done"


def test_goals_api(client, auth):
    r = client.post("/v1/goals", json={"type": "limit", "name": "Jajan", "target_idr": 800_000, "category": "Makan"},
                    headers=auth)
    assert r.status_code == 200, r.text
    gid = r.json()["id"]
    assert r.json()["status"]["state"] == "ok"
    r = client.patch(f"/v1/goals/{gid}", json={"target_idr": 900_000, "archived": True}, headers=auth)
    assert r.json()["target_idr"] == 900_000 and r.json()["archived"] is True
    assert client.get("/v1/goals", headers=auth).json() == []
    assert len(client.get("/v1/goals", params={"include_archived": True}, headers=auth).json()) == 1


def test_limit_goal_needs_category(client, auth):
    r = client.post("/v1/goals", json={"type": "limit", "name": "X", "target_idr": 1}, headers=auth)
    assert r.status_code == 400
