from datetime import datetime, timezone

from sqlalchemy import select

from app.categorize.notes import phrase_of
from app.models import Category, NoteRule, Transaction, Wallet

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def make(session, note, kind="income"):
    wallet = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    t = Transaction(wallet_id=wallet, direction="in" if kind == "income" else "out", amount_idr=20000, counterparty=None,
                    kind=kind, category_source="default", occurred_at=T0, source="manual", note=note)
    session.add(t)
    session.commit()
    return t


def pick(client, auth, t, name):
    r = client.patch(f"/v1/transactions/{t.id}", json={"category": name}, headers=auth)
    assert r.status_code == 200, r.text


def rule(session, kind="income"):
    session.expire_all()
    return session.scalar(select(NoteRule).where(NoteRule.phrase == "jual dimsum", NoteRule.kind == kind))


def test_phrase_of_normalizes():
    assert phrase_of("Jual  Dimsum!") == phrase_of("jual dimsum 20") == "jual dimsum"
    assert phrase_of("jual dimsum isi ayam pedas") == "jual dimsum isi ayam"
    assert phrase_of("123") is None


def test_rule_after_two_owner_choices(client, auth, session):
    pick(client, auth, make(session, "jual dimsum"), "Penjualan")
    assert rule(session) is None
    pick(client, auth, make(session, "Jual dimsum 20"), "Penjualan")
    r = rule(session)
    assert r is not None and session.get(Category, r.category_id).name == "Penjualan" and r.created_by == "user"
    out = client.post("/v1/entries", json={"type": "cash", "amount_idr": 15000, "direction": "in",
                                            "note": "jual dimsum"}, headers=auth)
    assert out.status_code in (200, 201), out.text
    tx = session.scalars(select(Transaction).order_by(Transaction.id.desc())).first()
    assert session.get(Category, tx.category_id).name == "Penjualan" and tx.category_source == "note"
    assert rule(session).hits == 1 and rule(session).last_used_at is not None


def test_owner_change_updates_rule(client, auth, session):
    old = [make(session, "jual dimsum") for _ in range(2)]
    for t in old:
        pick(client, auth, t, "Penjualan")
    for _ in range(2):
        pick(client, auth, make(session, "jual dimsum"), "Kiriman")
    assert session.get(Category, rule(session).category_id).name == "Kiriman"
    for t in old:
        session.refresh(t)
        assert session.get(Category, t.category_id).name == "Penjualan"


def test_kinds_kept_apart(client, auth, session):
    for _ in range(2):
        pick(client, auth, make(session, "jual dimsum"), "Penjualan")
    out = client.post("/v1/entries", json={"type": "cash", "amount_idr": 15000, "direction": "out",
                                            "note": "jual dimsum"}, headers=auth)
    assert out.status_code in (200, 201), out.text
    tx = session.scalars(select(Transaction).order_by(Transaction.id.desc())).first()
    assert tx.kind == "spending" and tx.category_source != "note"


def test_patch_kind_and_category_learns_under_new_kind(client, auth, session):
    for _ in range(2):
        t = make(session, "jual dimsum", kind="spending")
        r = client.patch(f"/v1/transactions/{t.id}", json={"category": "Penjualan", "kind": "income"}, headers=auth)
        assert r.status_code == 200, r.text
    assert rule(session, "spending") is None
    assert session.get(Category, rule(session, "income").category_id).name == "Penjualan"


def test_entries_chosen_category_learns(client, auth, session):
    body = {"type": "cash", "amount_idr": 15000, "direction": "in", "note": "jual dimsum"}
    for _ in range(2):
        assert client.post("/v1/entries", json=body | {"category": "Penjualan"}, headers=auth).status_code in (200, 201)
    assert rule(session) is not None
    assert client.post("/v1/entries", json=body, headers=auth).status_code in (200, 201)
    tx = session.scalars(select(Transaction).order_by(Transaction.id.desc())).first()
    assert session.get(Category, tx.category_id).name == "Penjualan" and tx.category_source == "note"
