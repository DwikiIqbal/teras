from datetime import date

from sqlalchemy import select

from app.models import BibitSnapshot, Category, Goal, GoalContribution, ReptileEntry, Transaction, Wallet


def test_cash_text_creates_categorised_tunai_spending(client, auth, session):
    r = client.post("/v1/entries", json={"type": "cash", "text": "kopi 18rb"}, headers=auth)
    assert r.status_code == 200, r.text
    assert r.json()["type"] == "cash"
    tx = session.get(Transaction, r.json()["id"])
    assert session.get(Wallet, tx.wallet_id).name == "Tunai"
    assert (tx.amount_idr, tx.direction, tx.kind, tx.source) == (18000, "out", "spending", "manual")
    assert session.get(Category, tx.category_id).name == "Makan"


def test_cash_structured_income(client, auth, session):
    r = client.post("/v1/entries", json={"type": "cash", "amount_idr": 50000, "direction": "in", "note": "jual stiker"},
                    headers=auth)
    tx = session.get(Transaction, r.json()["id"])
    assert (tx.amount_idr, tx.kind, tx.note) == (50000, "income", "jual stiker")


def test_cash_text_without_amount_is_422(client, auth):
    r = client.post("/v1/entries", json={"type": "cash", "text": "makan siang"}, headers=auth)
    assert r.status_code == 422 and r.json()["detail"] == "Nominal tidak terbaca"


def test_bibit_snapshot_stored(client, auth, session):
    r = client.post("/v1/entries", json={"type": "bibit_snapshot", "amount_idr": 3200000, "date": "2026-12-10"},
                    headers=auth)
    snap = session.get(BibitSnapshot, r.json()["id"])
    assert (snap.balance_idr, snap.date) == (3200000, date(2026, 12, 10))


def test_reptile_entries(client, auth, session):
    for t, kind in [("reptile_stock", "stock_value"), ("reptile_cash_capital", "cash_capital"),
                    ("reptile_cash_profit", "cash_profit")]:
        r = client.post("/v1/entries", json={"type": t, "amount_idr": 100000}, headers=auth)
        assert session.get(ReptileEntry, r.json()["id"]).type == kind


def test_goal_contribution_adds_to_goal(client, auth, session):
    g = Goal(type="saving", name="Laptop", target_idr=5000000)
    session.add(g)
    session.commit()
    r = client.post("/v1/entries", json={"type": "goal_contribution", "goal_id": g.id, "amount_idr": 250000},
                    headers=auth)
    assert r.status_code == 200
    c = session.scalars(select(GoalContribution).where(GoalContribution.goal_id == g.id)).one()
    assert c.amount_idr == 250000


def test_goal_contribution_to_missing_goal_is_404(client, auth):
    r = client.post("/v1/entries", json={"type": "goal_contribution", "goal_id": 999, "amount_idr": 1}, headers=auth)
    assert r.status_code == 404
