from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.categorize.autocat import MAX_GEMINI, hide_stale, propose_categories, undo_category
from app.models import AgentEvent, Category, NoteRule, Transaction, Wallet

NOW = datetime(2026, 12, 20, 5, 0, tzinfo=timezone.utc)


class FakeLlm:
    def __init__(self, name):
        self.name, self.calls = name, 0

    def name_category(self, phrase, kind, existing):
        self.calls += 1
        return self.name


def cat(session, name):
    return session.scalar(select(Category).where(Category.name == name))


def make(session, note="jual dimsum", source="default", days=1, kind="income"):
    wallet = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    fb = cat(session, "Pemasukan lain" if kind == "income" else "Lainnya")
    t = Transaction(wallet_id=wallet, direction="in" if kind == "income" else "out", amount_idr=20000, kind=kind,
                    category_id=fb.id, category_source=source, occurred_at=NOW - timedelta(days=days),
                    source="manual", note=note)
    session.add(t)
    session.commit()
    return t


def test_creates_category_after_three_in_30_days(session):
    make(session), make(session)
    assert propose_categories(session, FakeLlm("Jualan Dimsum"), NOW) == []
    assert cat(session, "Jualan Dimsum") is None
    make(session)
    out = propose_categories(session, FakeLlm("Jualan Dimsum"), NOW)
    session.commit()
    c = cat(session, "Jualan Dimsum")
    assert out == [c] and c.created_by == "gemini"
    assert {t.category_id for t in session.scalars(select(Transaction))} == {c.id}
    assert session.scalar(select(Transaction.category_source).limit(1)) == "note"
    ev = session.scalar(select(AgentEvent))
    assert ev.undo_category_id == c.id and ev.title == "Kategori baru: Jualan Dimsum"
    assert session.scalar(select(NoteRule)).created_by == "gemini"


def test_similar_name_reuses_existing(session):
    for _ in range(3):
        make(session)
    assert propose_categories(session, FakeLlm("Penjualan Dimsum"), NOW) == []
    assert {t.category_id for t in session.scalars(select(Transaction))} == {cat(session, "Penjualan").id}
    assert session.scalar(select(AgentEvent)) is None
    assert session.scalar(select(Category).where(Category.created_by == "gemini")) is None


def test_user_choice_never_moved(session):
    make(session), make(session), make(session, source="user")
    assert propose_categories(session, FakeLlm("Jualan Dimsum"), NOW) == []
    assert cat(session, "Jualan Dimsum") is None


def test_cap_eight(session):
    for i in range(MAX_GEMINI):
        session.add(Category(name=f"G{i}", colour_token="gray/stone", icon="lainnya", kind="income", created_by="gemini"))
    session.commit()
    for _ in range(3):
        make(session)
    assert propose_categories(session, FakeLlm("Jualan Dimsum"), NOW) == []
    assert cat(session, "Jualan Dimsum") is None
    assert {t.category_id for t in session.scalars(select(Transaction))} == {cat(session, "Pemasukan lain").id}


def _created(session):
    txs = [make(session) for _ in range(3)]
    propose_categories(session, FakeLlm("Jualan Dimsum"), NOW)
    session.commit()
    return txs, cat(session, "Jualan Dimsum")


def test_undo_restores(session):
    txs, c = _created(session)
    cid = c.id
    assert undo_category(session, cid) == 3
    session.commit()
    assert session.get(Category, cid) is None
    assert [r.created_by for r in session.scalars(select(NoteRule))] == ["rejected"]
    assert {t.category_id for t in session.scalars(select(Transaction))} == {cat(session, "Pemasukan lain").id}


def test_undo_skips_owner_changes(session, client, auth):
    txs, c = _created(session)
    cid = c.id
    r = client.patch(f"/v1/transactions/{txs[0].id}", json={"category": "Penjualan"}, headers=auth)
    assert r.status_code == 200, r.text
    session.expire_all()
    r = client.post(f"/v1/categories/{cid}/undo", headers=auth)
    assert r.status_code == 200 and r.json() == {"restored": 2}
    session.expire_all()
    assert session.get(Category, cid) is None
    cats = [t.category_id for t in session.scalars(select(Transaction).order_by(Transaction.id))]
    assert cats == [cat(session, "Penjualan").id] + [cat(session, "Pemasukan lain").id] * 2
    assert session.scalar(select(NoteRule).where(NoteRule.created_by == "gemini")) is None


def test_undo_endpoint_guards(client, auth, session):
    assert client.post("/v1/categories/99999/undo", headers=auth).status_code == 404
    assert client.post(f"/v1/categories/{cat(session, 'Lainnya').id}/undo", headers=auth).status_code == 409


def test_hide_stale_and_reactivate(session, client, auth):
    txs, c = _created(session)
    for t in txs:
        t.occurred_at = NOW - timedelta(days=61)
    session.commit()
    assert hide_stale(session, NOW) == 1
    session.commit()
    names = [x["name"] for x in client.get("/v1/categories", headers=auth).json()]
    assert "Jualan Dimsum" not in names and "Lainnya" in names
    assert cat(session, "Lainnya").hidden_at is None
    r = client.post("/v1/entries", json={"type": "cash", "amount_idr": 15000, "direction": "in",
                                          "note": "jual dimsum"}, headers=auth)
    assert r.status_code in (200, 201), r.text
    session.expire_all()
    assert cat(session, "Jualan Dimsum").hidden_at is None
    out = client.get("/v1/categories", headers=auth).json()
    assert any(x["name"] == "Jualan Dimsum" and x["created_by"] == "gemini" and "id" in x for x in out)


def test_undo_then_propose_does_nothing(session):
    _created(session)
    cid = cat(session, "Jualan Dimsum").id
    undo_category(session, cid)
    session.commit()
    n_events = len(session.scalars(select(AgentEvent)).all())
    assert session.scalar(select(AgentEvent)).done_at is not None
    llm = FakeLlm("Jualan Dimsum")
    assert propose_categories(session, llm, NOW) == [] and llm.calls == 0
    assert cat(session, "Jualan Dimsum") is None
    assert len(session.scalars(select(AgentEvent)).all()) == n_events
    assert {t.category_id for t in session.scalars(select(Transaction))} == {cat(session, "Pemasukan lain").id}


def test_undo_refuses_non_gemini_and_user_rule_rows(session):
    assert undo_category(session, cat(session, "Penjualan").id) == 0
    txs, c = _created(session)
    extra = make(session, note="titip dimsum")
    extra.category_id, extra.category_source = c.id, "note"  # placed by another note rule, not the Gemini one
    session.commit()
    assert undo_category(session, c.id) == 3
    assert extra.category_id == c.id  # category kept because it still has a tx


def test_failed_name_stops_after_five_tries(session):
    for _ in range(3):
        make(session)
    llm = FakeLlm(None)
    for _ in range(8):
        propose_categories(session, llm, NOW)
    assert llm.calls == 5
    r = session.scalar(select(NoteRule))
    assert r.created_by == "trying" and r.hits == 5


def test_cap_reached_stops_after_five_tries_then_succeeds_after_room(session):
    for i in range(MAX_GEMINI):
        session.add(Category(name=f"G{i}", colour_token="gray/stone", icon="lainnya", kind="income", created_by="gemini"))
    session.commit()
    for _ in range(3):
        make(session)
    llm = FakeLlm("Jualan Dimsum")
    for _ in range(8):
        propose_categories(session, llm, NOW)
    assert llm.calls == 5  # at cap Gemini may only map to an existing category; no match counts a try
    assert session.scalar(select(NoteRule)).hits == 5


def test_cap_reached_still_maps_to_existing_category(session):
    for i in range(MAX_GEMINI):
        session.add(Category(name=f"G{i}", colour_token="gray/stone", icon="lainnya", kind="income", created_by="gemini"))
    session.commit()
    for _ in range(3):
        make(session)
    propose_categories(session, FakeLlm("Penjualan"), NOW)
    rule = session.scalar(select(NoteRule))
    assert rule.created_by == "gemini" and rule.category_id == cat(session, "Penjualan").id


def test_trying_row_becomes_gemini_rule_on_success(session):
    for _ in range(3):
        make(session)
    propose_categories(session, FakeLlm(None), NOW)
    assert session.scalar(select(NoteRule)).created_by == "trying"
    propose_categories(session, FakeLlm("Jualan Dimsum"), NOW)
    rules = session.scalars(select(NoteRule)).all()
    assert len(rules) == 1 and rules[0].created_by == "gemini" and rules[0].category_id == cat(session, "Jualan Dimsum").id
