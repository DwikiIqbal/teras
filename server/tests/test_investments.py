from datetime import date, datetime, timezone

from sqlalchemy import select

from app.models import BibitSnapshot, ReptileEntry, Transaction, Wallet


def inv(session, amount, itype, direction="out", counterparty="X"):
    session.add(Transaction(wallet_id=session.scalar(select(Wallet.id).where(Wallet.name == "BRImo")),
                            direction=direction, amount_idr=amount, kind="investment", investment_type=itype,
                            counterparty=counterparty, occurred_at=datetime(2026, 12, 5, tzinfo=timezone.utc),
                            source="notification"))


def test_investments_sum_tagged_and_cash_and_latest_snapshots(client, auth, session):
    inv(session, 1_000_000, "reptile_capital", counterparty="REPTIL JAYA")
    inv(session, 300_000, "reptile_profit", direction="in")
    inv(session, 500_000, "bibit_in")
    inv(session, 200_000, "bibit_out", direction="in")
    session.add_all([
        ReptileEntry(date=date(2026, 12, 1), type="cash_capital", amount_idr=250_000),
        ReptileEntry(date=date(2026, 12, 2), type="cash_profit", amount_idr=50_000),
        ReptileEntry(date=date(2026, 11, 1), type="stock_value", amount_idr=4_000_000),
        ReptileEntry(date=date(2026, 12, 3), type="stock_value", amount_idr=4_500_000),
        BibitSnapshot(date=date(2026, 11, 30), balance_idr=3_000_000),
        BibitSnapshot(date=date(2026, 12, 10), balance_idr=3_200_000),
    ])
    session.commit()
    r = client.get("/v1/investments", headers=auth).json()
    assert r["bibit"] == {"balance_idr": 3_200_000, "as_of": "2026-12-10", "net_in": 300_000}
    assert r["reptile"] == {"capital_in": 1_250_000, "profit_received": 350_000, "stock_value": 4_500_000,
                            "stock_as_of": "2026-12-03"}
    assert len(r["movements"]) == 4
    assert set(r["movements"][0]) == {"id", "occurred_at", "investment_type", "amount_idr", "counterparty"}


def test_investments_empty(client, auth):
    r = client.get("/v1/investments", headers=auth).json()
    assert r["bibit"] == {"balance_idr": None, "as_of": None, "net_in": 0}
    assert r["reptile"]["stock_value"] is None and r["movements"] == []
