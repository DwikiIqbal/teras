from datetime import datetime, timezone

import httpx
from sqlalchemy import select

from app.models import Category, RawNotification, Transaction


def pending(session, package="id.dana"):
    r = RawNotification(package=package, notification_key="k", title="Info baru", text="Format aneh Rp12.000",
                        big_text=None, posted_at=datetime(2026, 12, 10, 5, tzinfo=timezone.utc), status="needs_review")
    session.add(r)
    session.commit()
    return r


def test_list_review_items(client, auth, session):
    r = pending(session)
    items = client.get("/v1/review", headers=auth).json()
    assert [i["id"] for i in items] == [r.id]
    assert set(items[0]) == {"id", "source", "package", "title", "text", "big_text", "posted_at"}
    assert items[0]["source"] == "notification"


def test_ignore(client, auth, session):
    r = pending(session)
    assert client.post(f"/v1/review/{r.id}", json={"action": "ignore"}, headers=auth).status_code == 200
    session.refresh(r)
    assert r.status == "ignored" and client.get("/v1/review", headers=auth).json() == []


def test_make_transaction(client, auth, session):
    r = pending(session)
    body = {"action": "transaction", "direction": "out", "amount_idr": 12000, "counterparty": "KANTIN",
            "category": "Makan"}
    resp = client.post(f"/v1/review/{r.id}", json=body, headers=auth)
    assert resp.status_code == 200, resp.text
    session.refresh(r)
    tx = session.get(Transaction, r.transaction_id)
    assert r.status == "parsed" and tx.source == "notification" and tx.amount_idr == 12000
    assert session.get(Category, tx.category_id).name == "Makan" and tx.occurred_at == r.posted_at


def test_make_transaction_without_category_is_categorised(client, auth, session):
    r = pending(session)
    body = {"action": "transaction", "direction": "out", "amount_idr": 12000, "counterparty": "WARUNG X"}
    client.post(f"/v1/review/{r.id}", json=body, headers=auth)
    session.refresh(r)
    tx = session.get(Transaction, r.transaction_id)
    assert session.get(Category, tx.category_id).name == "Makan" and tx.category_source == "keyword"


def test_settings_toggle_disables_gemini(client, auth, session, monkeypatch):
    assert client.get("/v1/settings", headers=auth).json() == {"llm_enabled": True, "budget_monthly_idr": None}
    assert client.put("/v1/settings", json={"llm_enabled": False}, headers=auth).json()["llm_enabled"] is False
    calls = []

    from app import ingest
    from app.categorize import LlmCategorizer

    def handler(request):
        calls.append(1)
        return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": "Hiburan"}]}}]})

    class Fake:
        def __enter__(self):
            return LlmCategorizer("k", httpx.Client(transport=httpx.MockTransport(handler)))

        def __exit__(self, *a):
            return False

    monkeypatch.setattr(ingest, "llm_categorizer", lambda: Fake())
    body = {"items": [{"package": "id.dana", "notification_key": "n", "title": "Pembayaran Berhasil",
                       "text": "Kamu telah membayar Rp9.000 ke TOKO ANEH SEKALI", "posted_at": "2026-12-10T05:00:00Z"}]}
    client.post("/v1/raw-notifications", json=body, headers=auth)
    tx = session.scalars(select(Transaction)).one()
    assert calls == [] and tx.category_source == "default"
    assert session.get(Category, tx.category_id).name == "Lainnya"


def test_direct_reply_note_reaches_the_transaction_made_from_review(client, auth, session):
    r = pending(session)
    r.user_note = "uang jajan"
    session.commit()
    body = {"action": "transaction", "direction": "in", "amount_idr": 100000, "counterparty": "ayah"}
    client.post(f"/v1/review/{r.id}", json=body, headers=auth)
    session.refresh(r)
    assert session.get(Transaction, r.transaction_id).note == "uang jajan"
