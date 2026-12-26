"""Direct Reply notes reach the transaction and Gemini, never a merchant rule (spec §6)."""
import json
from datetime import datetime, timezone

import httpx
from sqlalchemy import select

from app.categorize import LlmCategorizer, retry_pending
from app.ingest import ingest_raw
from app.models import Category, MerchantRule, RawNotification, Transaction

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)
_n = 0


def raw(session, text, note=None):
    global _n
    _n += 1
    r = RawNotification(package="id.dana", notification_key=f"nf{_n}", title="Pembayaran Berhasil", text=text,
                        big_text=None, posted_at=T0, user_note=note)
    session.add(r)
    session.flush()
    return r


def gemini(answer, prompts):
    def handler(request: httpx.Request):
        prompts.append(json.loads(request.content)["contents"][0]["parts"][0]["text"])
        return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": answer}]}}]})
    return LlmCategorizer("k", httpx.Client(transport=httpx.MockTransport(handler)))


def test_note_on_ingest_is_copied_to_transaction(session):
    tx = ingest_raw(session, raw(session, "Kamu telah membayar Rp25.000 ke ZXQ STORE", note="patungan kado"))
    assert tx.note == "patungan kado"


def test_note_posted_later_reaches_transaction(client, auth, session):
    r = raw(session, "Kamu telah membayar Rp25.000 ke ZXQ STORE")
    tx = ingest_raw(session, r)
    session.commit()
    resp = client.post("/v1/raw-notifications/note", headers=auth, json={
        "package": "id.dana", "notification_key": r.notification_key, "posted_at": T0.isoformat(),
        "user_note": "patungan kado"})
    assert resp.status_code == 200
    session.refresh(tx)
    assert tx.note == "patungan kado"


def test_note_is_sent_to_gemini_but_creates_no_merchant_rule(session):
    tx = ingest_raw(session, raw(session, "Kamu telah membayar Rp25.000 ke ZXQ STORE", note="patungan kado"))
    assert tx.category_source == "pending_llm"
    prompts = []
    retry_pending(session, gemini("Hiburan", prompts), 10)
    assert "Catatan: patungan kado" in prompts[0]
    assert session.get(Category, tx.category_id).name == "Hiburan" and tx.category_source == "llm"
    assert session.scalar(select(MerchantRule.id)) is None


def test_note_never_overrides_user_category(client, auth, session):
    r = raw(session, "Kamu telah membayar Rp25.000 ke ZXQ STORE")
    tx = ingest_raw(session, r)
    kuliah = session.scalar(select(Category.id).where(Category.name == "Kuliah"))
    tx.category_id, tx.category_source = kuliah, "user"
    session.commit()
    client.post("/v1/raw-notifications/note", headers=auth, json={
        "package": "id.dana", "notification_key": r.notification_key, "posted_at": T0.isoformat(),
        "user_note": "buat makan"})
    session.refresh(tx)
    assert (tx.category_id, tx.category_source, tx.note) == (kuliah, "user", "buat makan")
    assert session.query(Transaction).count() == 1
