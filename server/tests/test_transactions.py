from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.models import Category, Goal, GoalContribution, MerchantRule, RawNotification, Transaction, Wallet

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def add(session, counterparty="WARUNG BU SRI", amount=25000, at=T0, source="notification", kind="spending",
        category="Makan", direction="out"):
    wallet = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    cid = session.scalar(select(Category.id).where(Category.name == category)) if category else None
    t = Transaction(wallet_id=wallet, direction=direction, amount_idr=amount, counterparty=counterparty, kind=kind,
                    category_id=cid, category_source="keyword", occurred_at=at, source=source)
    session.add(t)
    session.commit()
    return t


def cat(session, t):
    session.refresh(t)
    return session.get(Category, t.category_id).name if t.category_id else None


def test_list_newest_first_with_fields(client, auth, session):
    a = add(session, at=T0)
    b = add(session, counterparty="KOPI KITA", at=T0 + timedelta(hours=1))
    items = client.get("/v1/transactions", headers=auth).json()
    assert [i["id"] for i in items] == [b.id, a.id]
    assert items[0] | {} == items[0] and items[0]["wallet"] == "DANA" and items[0]["category"] == "Makan"
    assert set(items[0]) == {"id", "occurred_at", "wallet", "direction", "amount_idr", "counterparty", "category",
                             "kind", "investment_type", "goal_id", "source", "note", "to_wallet", "to_amount_idr"}


def test_pagination_before_id(client, auth, session):
    ts = [add(session, at=T0 + timedelta(minutes=i)) for i in range(5)]
    page1 = client.get("/v1/transactions", params={"limit": 2}, headers=auth).json()
    page2 = client.get("/v1/transactions", params={"limit": 2, "before_id": page1[-1]["id"]}, headers=auth).json()
    assert [i["id"] for i in page1 + page2] == [ts[4].id, ts[3].id, ts[2].id, ts[1].id]


def test_filters(client, auth, session):
    add(session, category="Makan", at=datetime(2026, 12, 1, 3, tzinfo=timezone.utc))
    t = add(session, category="Transport", at=datetime(2026, 12, 9, 3, tzinfo=timezone.utc))
    add(session, kind="transfer", category=None)
    r = client.get("/v1/transactions", params={"category": "Transport"}, headers=auth).json()
    assert [i["id"] for i in r] == [t.id]
    r = client.get("/v1/transactions", params={"from": "2026-12-05", "to": "2026-12-09", "kind": "spending"},
                   headers=auth).json()
    assert [i["id"] for i in r] == [t.id]


def test_category_correction_remembers_merchant(client, auth, session):
    t = add(session)
    r = client.patch(f"/v1/transactions/{t.id}", json={"category": "Hiburan"}, headers=auth)
    assert r.status_code == 200 and r.json()["category"] == "Hiburan"
    rule = session.scalar(select(MerchantRule).where(MerchantRule.counterparty_norm == "warung bu sri"))
    assert rule.created_by == "user" and session.get(Category, rule.category_id).name == "Hiburan"


def test_category_without_remember_makes_no_rule(client, auth, session):
    t = add(session)
    client.patch(f"/v1/transactions/{t.id}", json={"category": "Hiburan", "remember": False}, headers=auth)
    assert session.scalar(select(MerchantRule)) is None and cat(session, t) == "Hiburan"


def test_apply_past_recategorises_same_merchant(client, auth, session):
    old = add(session, counterparty="Warung Bu Sri", at=T0 - timedelta(days=3))
    other = add(session, counterparty="KOPI KITA", at=T0 - timedelta(days=3))
    t = add(session)
    client.patch(f"/v1/transactions/{t.id}", json={"category": "Kebutuhan", "apply_past": True}, headers=auth)
    assert (cat(session, old), cat(session, other)) == ("Kebutuhan", "Makan")


def test_investment_tag_is_remembered(client, auth, session):
    t = add(session, counterparty="REPTIL JAYA", direction="in", kind="income", category=None)
    r = client.patch(f"/v1/transactions/{t.id}", json={"kind": "investment", "investment_type": "reptile_profit",
                                                       "remember": True}, headers=auth)
    assert r.json()["kind"] == "investment" and r.json()["investment_type"] == "reptile_profit"
    rule = session.scalar(select(MerchantRule).where(MerchantRule.counterparty_norm == "reptil jaya"))
    assert (rule.kind, rule.investment_type) == ("investment", "reptile_profit")


def test_goal_link_makes_transfer_and_contribution_and_unlink_removes_it(client, auth, session):
    g = Goal(type="saving", name="Laptop", target_idr=5_000_000)
    session.add(g)
    session.commit()
    t = add(session, amount=300_000)
    r = client.patch(f"/v1/transactions/{t.id}", json={"goal_id": g.id}, headers=auth).json()
    assert r["kind"] == "transfer" and r["goal_id"] == g.id
    c = session.scalars(select(GoalContribution).where(GoalContribution.transaction_id == t.id)).one()
    assert c.amount_idr == 300_000
    r = client.patch(f"/v1/transactions/{t.id}", json={"goal_id": None}, headers=auth).json()
    assert r["kind"] == "spending" and r["goal_id"] is None
    assert session.scalars(select(GoalContribution)).all() == []


def test_note(client, auth, session):
    t = add(session)
    assert client.patch(f"/v1/transactions/{t.id}", json={"note": "traktir"}, headers=auth).json()["note"] == "traktir"


def test_delete_any_source_but_adjustment(client, auth, session):
    n = add(session)
    raw = RawNotification(package="id.dana", notification_key="k", posted_at=T0, status="parsed", transaction_id=n.id)
    session.add(raw)
    session.commit()
    n_id, m_id, raw_id = n.id, add(session, source="manual").id, raw.id
    a_id = add(session, kind="adjustment", category=None).id
    for tid in (n_id, m_id):
        assert client.delete(f"/v1/transactions/{tid}", headers=auth).status_code == 204
    assert client.delete(f"/v1/transactions/{a_id}", headers=auth).status_code == 409
    session.expire_all()
    assert session.get(Transaction, n_id) is None and session.get(Transaction, m_id) is None
    assert session.get(Transaction, a_id) is not None
    r = session.get(RawNotification, raw_id)
    assert (r.status, r.transaction_id) == ("ignored", None)


def test_unknown_category_is_400(client, auth, session):
    t = add(session)
    assert client.patch(f"/v1/transactions/{t.id}", json={"category": "Reptil"}, headers=auth).status_code == 400
