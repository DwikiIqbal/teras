"""Inbox prompts for Gmail-only rows and email items in Perlu dicek."""
from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.models import AgentEvent, InboxPrompt, RawEmail, RawNotification, Transaction, Wallet

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def gmail_tx(session, amount=45_000, counterparty="Tokopedia", at=T0):
    w = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    tx = Transaction(wallet_id=w, direction="out", amount_idr=amount, counterparty=counterparty, kind="spending",
                     occurred_at=at, source="gmail")
    session.add(tx)
    session.flush()
    p = InboxPrompt(transaction_id=tx.id, created_at=at)
    session.add(p)
    session.commit()
    return tx, p


def usd_email(session):
    e = RawEmail(imap_uid=1, message_id="<u1@x>", sender="invoice@mail.anthropic.com", subject="Your receipt from Anthropic",
                 received_at=T0, text_body="Amount paid $20.00", original_currency="USD", original_amount_minor=2000,
                 status="needs_review")
    session.add(e)
    session.commit()
    return e


def test_inbox_lists_open_prompts_newest_first(client, auth, session):
    _, p1 = gmail_tx(session, 45_000, "Tokopedia", T0)
    _, p2 = gmail_tx(session, 12_500, None, T0 + timedelta(hours=1))
    items = client.get("/v1/inbox", headers=auth).json()
    assert [i["id"] for i in items] == [p2.id, p1.id]
    assert items[1]["summary_line"] == "−Rp45.000 · Tokopedia"
    assert items[0]["summary_line"] == "−Rp12.500"
    assert set(items[0]) == {"id", "kind", "transaction_id", "summary_line", "body", "created_at"}


def test_inbox_done_is_idempotent(client, auth, session):
    _, p = gmail_tx(session)
    assert client.post(f"/v1/inbox/{p.id}/done", headers=auth).status_code == 204
    assert client.post(f"/v1/inbox/{p.id}/done", headers=auth).status_code == 204
    assert client.get("/v1/inbox", headers=auth).json() == []
    assert client.post("/v1/inbox/999/done", headers=auth).status_code == 404


def test_review_lists_notification_and_email(client, auth, session):
    session.add(RawNotification(package="id.dana", notification_key="k", title="Info", text="Format aneh Rp1",
                                big_text=None, posted_at=T0, status="needs_review"))
    e = usd_email(session)
    items = client.get("/v1/review", headers=auth).json()
    assert {(i["source"], i["package"]) for i in items} == {("notification", "id.dana"),
                                                           ("email", "invoice@mail.anthropic.com")}
    mail = next(i for i in items if i["source"] == "email")
    assert (mail["id"], mail["title"], mail["text"]) == (e.id, "Your receipt from Anthropic", "Amount paid $20.00")
    s = client.get("/v1/summary", params={"date": "2026-12-10"}, headers=auth).json()
    assert s["needs_review"] == 2


def test_resolve_usd_email_creates_one_idr_transaction(client, auth, session):
    e = usd_email(session)
    body = {"action": "transaction", "direction": "out", "amount_idr": 330_000, "counterparty": "Anthropic"}
    first = client.post(f"/v1/review/email/{e.id}", json=body, headers=auth)
    second = client.post(f"/v1/review/email/{e.id}", json=body, headers=auth)
    assert first.status_code == second.status_code == 200
    assert first.json()["transaction_id"] == second.json()["transaction_id"]
    tx = session.get(Transaction, first.json()["transaction_id"])
    assert (tx.amount_idr, tx.source, tx.note, session.get(Wallet, tx.wallet_id).name) == (
        330_000, "gmail", "USD 20.00", "Gmail")
    session.refresh(e)
    assert e.status == "parsed" and session.query(Transaction).count() == 1


def test_ignore_email(client, auth, session):
    e = usd_email(session)
    assert client.post(f"/v1/review/email/{e.id}", json={"action": "ignore"}, headers=auth).status_code == 200
    session.refresh(e)
    assert e.status == "ignored"


def test_inbox_lists_hermes_events(client, auth, session):
    _, p = gmail_tx(session, 45_000, "Tokopedia", T0)
    ev = AgentEvent(title="Ringkasan pagi", body="Pengeluaran kemarin Rp50rb", created_at=T0 + timedelta(hours=2))
    session.add(ev)
    session.commit()

    items = client.get("/v1/inbox", headers=auth).json()
    assert len(items) == 2
    assert items[0]["id"] == ev.id
    assert items[0]["kind"] == "hermes"
    assert items[0]["transaction_id"] is None
    assert items[0]["summary_line"] == "Ringkasan pagi"
    assert items[0]["body"] == "Pengeluaran kemarin Rp50rb"
    assert items[1]["id"] == p.id
    assert items[1]["kind"] == "gmail"
    assert items[1]["body"] is None


def test_hermes_event_done(client, auth, session):
    ev = AgentEvent(title="Pengingat", body="Cek limit", created_at=T0)
    session.add(ev)
    session.commit()

    assert client.post(f"/v1/inbox/hermes/{ev.id}/done", headers=auth).status_code == 204
    assert client.post(f"/v1/inbox/hermes/{ev.id}/done", headers=auth).status_code == 204
    assert client.get("/v1/inbox", headers=auth).json() == []
    assert client.post("/v1/inbox/hermes/999/done", headers=auth).status_code == 404
    assert client.post(f"/v1/inbox/hermes/{ev.id}/done").status_code == 401


def test_inbox_routes_need_token(client):
    assert client.get("/v1/inbox").status_code == 401
    assert client.post("/v1/inbox/1/done").status_code == 401
    assert client.post("/v1/review/email/1", json={"action": "ignore"}).status_code == 401
