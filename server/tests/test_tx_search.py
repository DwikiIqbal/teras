from datetime import datetime, timezone

from sqlalchemy import select

from app.models import Category, NoteRule, Transaction, Wallet

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def make(session, note=None, counterparty=None, kind="income"):
    wallet = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    t = Transaction(wallet_id=wallet, direction="in" if kind == "income" else "out", amount_idr=20000,
                    counterparty=counterparty, kind=kind, category_source="default", occurred_at=T0,
                    source="manual", note=note)
    session.add(t)
    session.commit()
    return t


def test_search_matches_note_and_counterparty(client, auth, session):
    a = make(session, note="jual dimsum")
    b = make(session, counterparty="Dimsum Bu Ani")
    make(session, note="Kopi", counterparty="Warung")
    r = client.get("/v1/transactions", params={"q": "DIMSUM"}, headers=auth)
    assert r.status_code == 200
    assert {t["id"] for t in r.json()} == {a.id, b.id}
    assert client.get("/v1/transactions", params={"q": "100%"}, headers=auth).json() == []
    assert client.get("/v1/transactions", params={"q": "x" * 81}, headers=auth).status_code == 422


def test_suggest_top3_by_frequency(client, auth, session):
    for note, n in (("jual dimsum", 5), ("jual es", 3), ("jual roti", 1), ("jajan", 1)):
        for _ in range(n):
            make(session, note=note)
    cat = session.scalar(select(Category).where(Category.kind == "income"))
    session.add(NoteRule(phrase="jual dimsum", kind="income", category_id=cat.id, created_by="user", hits=0))
    session.commit()
    r = client.get("/v1/notes/suggest", params={"prefix": "Ju", "kind": "income"}, headers=auth)
    assert r.status_code == 200, r.text
    assert r.json() == [{"note": "jual dimsum", "category": cat.name}, {"note": "jual es", "category": None},
                        {"note": "jual roti", "category": None}]
