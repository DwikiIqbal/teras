from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.models import Asset, Category, Goal, GoalContribution, Transaction, Wallet
from app.transfers import LEG_PREFIX, create_incoming_leg, pair_legs

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def _wallet_id(session, name: str) -> int:
    return session.scalar(select(Wallet.id).where(Wallet.name == name))


def _add_tx(session, *, wallet="DANA", direction="out", amount=25_000, counterparty="WARUNG BU SRI",
            kind="spending", category="Makan", at=T0, source="notification", external_id=None) -> Transaction:
    cid = session.scalar(select(Category.id).where(Category.name == category)) if category else None
    t = Transaction(wallet_id=_wallet_id(session, wallet), direction=direction, amount_idr=amount,
                    counterparty=counterparty, kind=kind, category_id=cid,
                    category_source="keyword" if cid else None, occurred_at=at, source=source,
                    external_id=external_id)
    session.add(t)
    session.commit()
    return t


def test_edit_amount_counterparty_wallet_occurred_at(client, auth, session):
    as_of = T0 - timedelta(days=1)
    session.add_all([
        Asset(external_id="manual:DANA", name="DANA", group_name="Dompet", balance_idr=100_000, order_seq=1,
              as_of=as_of),
        Asset(external_id="manual:BRImo", name="BRImo", group_name="Bank", balance_idr=500_000, order_seq=2,
              as_of=as_of),
    ])
    session.commit()
    t = _add_tx(session, wallet="DANA", amount=25_000, counterparty="WARUNG LAMA", at=T0)

    new_at = T0 + timedelta(hours=3)
    r = client.patch(f"/v1/transactions/{t.id}", json={
        "amount_idr": 40_000,
        "counterparty": "KEDAI KOPI BARU",
        "wallet": "BRImo",
        "occurred_at": new_at.isoformat(),
    }, headers=auth)
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["amount_idr"] == 40_000
    assert body["counterparty"] == "KEDAI KOPI BARU"
    assert body["wallet"] == "BRImo"
    assert datetime.fromisoformat(body["occurred_at"]).replace(tzinfo=timezone.utc) == new_at

    listed = client.get("/v1/transactions", headers=auth).json()
    assert len(listed) == 1
    assert listed[0]["amount_idr"] == 40_000
    assert listed[0]["counterparty"] == "KEDAI KOPI BARU"
    assert listed[0]["wallet"] == "BRImo"

    assets = {a["name"]: a["balance_idr"] for a in client.get("/v1/assets", headers=auth).json()["items"]}
    assert assets["DANA"] == 100_000
    assert assets["BRImo"] == 460_000


def test_edit_direction_syncs_spending_income(client, auth, session):
    t = _add_tx(session, direction="out", kind="spending", category="Makan")
    r = client.patch(f"/v1/transactions/{t.id}", json={"direction": "in"}, headers=auth)
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["direction"] == "in"
    assert body["kind"] == "income"
    assert body["category"] is None

    # Switching back to spending via direction also flips kind and clears income category
    r2 = client.patch(f"/v1/transactions/{t.id}", json={"category": "Gaji"}, headers=auth)
    assert r2.status_code == 200 and r2.json()["category"] == "Gaji"
    r3 = client.patch(f"/v1/transactions/{t.id}", json={"direction": "out"}, headers=auth)
    assert r3.status_code == 200
    assert r3.json()["direction"] == "out"
    assert r3.json()["kind"] == "spending"
    assert r3.json()["category"] is None


def test_edit_paired_transfer_syncs_partner(client, auth, session):
    out_leg = _add_tx(session, wallet="BRImo", direction="out", amount=50_000, counterparty="ShopeePay",
                      kind="transfer", category=None, at=T0)
    in_leg = _add_tx(session, wallet="ShopeePay", direction="in", amount=50_000, counterparty="BRImo",
                     kind="transfer", category=None, at=T0)
    pair_legs(out_leg, in_leg)
    session.commit()

    # 1) Editing occurred_at and amount_idr updates partner when both legs matched
    new_at = T0 + timedelta(hours=2)
    r = client.patch(f"/v1/transactions/{out_leg.id}", json={
        "occurred_at": new_at.isoformat(),
        "amount_idr": 75_000,
    }, headers=auth)
    assert r.status_code == 200, r.text
    assert r.json()["amount_idr"] == 75_000
    assert r.json()["to_amount_idr"] == 75_000
    session.expire_all()
    refreshed_in = session.get(Transaction, in_leg.id)
    assert refreshed_in.amount_idr == 75_000
    assert refreshed_in.occurred_at.replace(tzinfo=timezone.utc) == new_at

    # 2) Editing to_amount_idr updates only receiving leg
    r2 = client.patch(f"/v1/transactions/{out_leg.id}", json={"to_amount_idr": 74_000}, headers=auth)
    assert r2.status_code == 200, r2.text
    assert r2.json()["amount_idr"] == 75_000
    assert r2.json()["to_amount_idr"] == 74_000
    session.expire_all()
    assert session.get(Transaction, out_leg.id).amount_idr == 75_000
    assert session.get(Transaction, in_leg.id).amount_idr == 74_000

    # 3) Now that legs differ (fee transfer), editing amount_idr does NOT overwrite partner
    r3 = client.patch(f"/v1/transactions/{out_leg.id}", json={"amount_idr": 76_000}, headers=auth)
    assert r3.status_code == 200, r3.text
    assert r3.json()["amount_idr"] == 76_000
    assert r3.json()["to_amount_idr"] == 74_000

    # 4) Setting wallet == other_wallet returns 422
    r4 = client.patch(f"/v1/transactions/{out_leg.id}", json={"wallet": "ShopeePay"}, headers=auth)
    assert r4.status_code == 422
    r5 = client.patch(f"/v1/transactions/{out_leg.id}", json={"wallet": "DANA", "other_wallet": "DANA"}, headers=auth)
    assert r5.status_code == 422

    # 5) Editing direction on a paired transfer flips partner direction to keep legs opposite
    r6 = client.patch(f"/v1/transactions/{out_leg.id}", json={"direction": "in"}, headers=auth)
    assert r6.status_code == 200, r6.text
    assert r6.json()["direction"] == "in"
    session.expire_all()
    assert session.get(Transaction, out_leg.id).direction == "in"
    assert session.get(Transaction, in_leg.id).direction == "out"

    # 6) Unpaired transfer with other_wallet equal to current wallet returns 422
    solo_transfer = _add_tx(session, wallet="BRImo", direction="out", amount=20_000, counterparty="Top Up",
                            kind="transfer", category=None, at=T0 + timedelta(minutes=1))
    r7 = client.patch(f"/v1/transactions/{solo_transfer.id}", json={"other_wallet": "BRImo"}, headers=auth)
    assert r7.status_code == 422


def test_edit_paired_transfer_to_spending_unpairs_safely(client, auth, session):
    # Case A: synthetic leg is deleted when unpairing
    out_syn = _add_tx(session, wallet="BRImo", direction="out", amount=30_000, counterparty="Top Up DANA",
                      kind="spending", category=None, at=T0)
    syn_leg = create_incoming_leg(session, out_syn, "DANA")
    session.commit()
    assert syn_leg is not None and syn_leg.external_id.startswith(LEG_PREFIX)
    syn_leg_id = syn_leg.id

    r = client.patch(f"/v1/transactions/{out_syn.id}", json={"kind": "spending"}, headers=auth)
    assert r.status_code == 200, r.text
    assert r.json()["kind"] == "spending"
    session.expire_all()
    assert session.get(Transaction, syn_leg_id) is None
    assert session.get(Transaction, out_syn.id).transfer_pair_id is None

    # Case B: real partner leg is preserved as plain income
    out_real = _add_tx(session, wallet="BRImo", direction="out", amount=45_000, counterparty="ShopeePay",
                       kind="transfer", category=None, at=T0 + timedelta(minutes=5))
    in_real = _add_tx(session, wallet="ShopeePay", direction="in", amount=45_000, counterparty="BRImo",
                      kind="transfer", category=None, at=T0 + timedelta(minutes=5))
    pair_legs(out_real, in_real)
    session.commit()
    in_real_id = in_real.id

    r2 = client.patch(f"/v1/transactions/{out_real.id}", json={"kind": "spending"}, headers=auth)
    assert r2.status_code == 200, r2.text
    assert r2.json()["kind"] == "spending"
    session.expire_all()
    partner = session.get(Transaction, in_real_id)
    assert partner is not None
    assert partner.kind == "income"
    assert partner.transfer_pair_id is None

    # Case C: paired transfer changed to investment also unpairs
    out_inv = _add_tx(session, wallet="BRImo", direction="out", amount=100_000, counterparty="Bibit",
                      kind="spending", category=None, at=T0 + timedelta(minutes=10))
    syn_inv = create_incoming_leg(session, out_inv, "Jago")
    session.commit()
    syn_inv_id = syn_inv.id
    r3 = client.patch(f"/v1/transactions/{out_inv.id}", json={"kind": "investment", "investment_type": "bibit_in"},
                      headers=auth)
    assert r3.status_code == 200, r3.text
    assert r3.json()["kind"] == "investment"
    session.expire_all()
    assert session.get(Transaction, syn_inv_id) is None
    assert session.get(Transaction, out_inv.id).transfer_pair_id is None


def test_edit_goal_linked_amount_updates_contribution(client, auth, session):
    g = Goal(type="saving", name="Dana Darurat", target_idr=10_000_000)
    session.add(g)
    session.commit()
    t = _add_tx(session, amount=200_000)

    r = client.patch(f"/v1/transactions/{t.id}", json={"goal_id": g.id}, headers=auth)
    assert r.status_code == 200
    c = session.scalars(select(GoalContribution).where(GoalContribution.transaction_id == t.id)).one()
    assert c.amount_idr == 200_000

    r2 = client.patch(f"/v1/transactions/{t.id}", json={"amount_idr": 350_000}, headers=auth)
    assert r2.status_code == 200, r2.text
    assert r2.json()["amount_idr"] == 350_000
    session.expire_all()
    c2 = session.scalars(select(GoalContribution).where(GoalContribution.transaction_id == t.id)).one()
    assert c2.amount_idr == 350_000


def test_edit_adjustment_rejected_400(client, auth, session):
    t = _add_tx(session, kind="adjustment", category=None, counterparty="Penyesuaian saldo", source="manual")
    r = client.patch(f"/v1/transactions/{t.id}", json={"amount_idr": 99_000, "note": "coba edit"}, headers=auth)
    assert r.status_code == 400
