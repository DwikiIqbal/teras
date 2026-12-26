"""Plan 2b final-review fixes: notes reach Gemini, a bad email never stalls Gmail, no double counting, prompts close."""
from datetime import datetime, timedelta, timezone
from email.message import EmailMessage

from sqlalchemy import select

from app.categorize import retry_pending
from app.email.imap import pull_gmail
from app.email.match import process_email
from app.email.parse import parse_email
from app.ingest import ingest_raw
from app.models import ImapCursor, InboxPrompt, RawEmail, RawNotification, Transaction, Wallet
from tests.test_gmail_imap import LABEL, FakeBox, mail
from tests.test_notes_flow import gemini

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)
_n = 0


def phone(session, pkg, text, at=T0, note=None):
    global _n
    _n += 1
    r = RawNotification(package=pkg, notification_key=f"rf{_n}", title="Info", text=text, big_text=None,
                        posted_at=at, user_note=note)
    session.add(r)
    session.flush()
    return r, ingest_raw(session, r)


def email(session, sender, subject, body, at=T0 + timedelta(minutes=4)):
    global _n
    _n += 1
    e = RawEmail(imap_uid=_n, message_id=f"<rf{_n}@x>", sender=sender, subject=subject, received_at=at,
                 text_body=body, html_excerpt=None)
    session.add(e)
    session.flush()
    process_email(session, e)
    return e


def counted(session):
    return session.query(Transaction).filter(Transaction.kind.in_(("spending", "income"))).count()


# --- Important 1: a note always reaches Gemini ----------------------------------------------------------------------

def test_note_after_llm_rule_asks_gemini_again(client, auth, session):
    prompts = []
    _, tx = phone(session, "id.dana", "Kamu telah membayar Rp25.000 ke ZXQ STORE")
    retry_pending(session, gemini("Kuliah", prompts))  # first answer, no note → an llm merchant rule
    session.commit()
    assert tx.category_source == "llm" and len(prompts) == 1
    client.patch(f"/v1/transactions/{tx.id}", json={"note": "patungan kado"}, headers=auth)
    session.expire_all()
    assert session.get(Transaction, tx.id).category_source == "pending_llm"
    retry_pending(session, gemini("Hiburan", prompts))
    assert len(prompts) == 2 and "Catatan: patungan kado" in prompts[1]


def test_note_on_ingest_skips_llm_rule(session):
    prompts = []
    _, first = phone(session, "id.dana", "Kamu telah membayar Rp25.000 ke ZXQ STORE")
    retry_pending(session, gemini("Kuliah", prompts))
    _, second = phone(session, "id.dana", "Kamu telah membayar Rp30.000 ke ZXQ STORE", at=T0 + timedelta(hours=2),
                      note="buat kado")
    assert second.category_source == "pending_llm"
    retry_pending(session, gemini("Hiburan", prompts))
    assert len(prompts) == 2 and "Catatan: buat kado" in prompts[1]


def test_patch_note_keeps_user_category(client, auth, session):
    _, tx = phone(session, "id.dana", "Kamu telah membayar Rp25.000 ke ZXQ STORE")
    client.patch(f"/v1/transactions/{tx.id}", json={"category": "Makan", "remember": False}, headers=auth)
    client.patch(f"/v1/transactions/{tx.id}", json={"note": "kado"}, headers=auth)
    session.expire_all()
    assert session.get(Transaction, tx.id).category_source == "user"


# --- Important 2: one bad email never stalls the pipeline -----------------------------------------------------------

def bad_charset_mail() -> bytes:
    return (b"From: x@shop.id\r\nSubject: Struk\r\nMessage-ID: <bad@x>\r\n"
            b"Content-Type: text/plain; charset=x-unknown-zz\r\n\r\nTotal Rp 45.000\r\n")


def test_bad_email_is_skipped_and_cursor_moves_on(session):
    box = FakeBox(messages={1: mail("m1")})
    pull_gmail(session, box, LABEL)
    box.messages[2] = bad_charset_mail()
    box.messages[3] = mail("m3")
    pull_gmail(session, box, LABEL)
    assert session.get(ImapCursor, LABEL).last_uid == 3
    assert "<m3@example.com>" in set(session.scalars(select(RawEmail.message_id)))


def test_failing_hook_keeps_email_for_review(session):
    box = FakeBox(messages={1: mail("m1")})
    pull_gmail(session, box, LABEL)
    box.messages[2] = mail("m2")

    def boom(s, row):
        raise RuntimeError("bug")

    pull_gmail(session, box, LABEL, on_new=boom)
    assert session.get(ImapCursor, LABEL).last_uid == 2
    assert session.scalar(select(RawEmail.status).where(RawEmail.message_id == "<m2@example.com>")) == "needs_review"


def test_long_headers_are_cut_to_column_size(session):
    m = EmailMessage()
    m["From"] = "a" * 400 + "@shop.id"
    m["Subject"] = "Struk"
    m["Message-ID"] = "<" + "x" * 600 + "@x>"
    m.set_content("Total Rp 45.000")
    box = FakeBox(messages={1: mail("m1")})
    pull_gmail(session, box, LABEL)
    box.messages[2] = m.as_bytes()
    pull_gmail(session, box, LABEL)
    e = session.scalar(select(RawEmail).where(RawEmail.imap_uid == 2))
    assert len(e.message_id) <= 512 and len(e.sender) <= 320


# --- Important 3: one payment, one row ------------------------------------------------------------------------------

def test_two_receipts_for_one_payment_are_one_row(session):
    email(session, "no-reply@dana.id", "Pembayaran berhasil", "Total pembayaran Rp 45.000 ke Tokopedia")
    email(session, "no-reply@tokopedia.com", "Pesanan dibayar", "Total pembayaran Rp 45.000",
          at=T0 + timedelta(minutes=6))
    assert counted(session) == 1
    phone(session, "id.dana", "Kamu telah membayar Rp45.000 ke Tokopedia", at=T0 + timedelta(minutes=5))
    assert counted(session) == 1


def test_shopee_order_paid_by_bank_enriches_bank_row(session):
    phone(session, "id.co.bri.brimo", "Pembayaran sebesar Rp120.000 ke SHOPEE berhasil")
    e = email(session, "info@shopee.co.id", "Pesanan dibayar", "Total pembayaran Rp 120.000")
    assert e.status == "enriched" and counted(session) == 1


def test_danamon_sender_is_not_dana():
    from app.email.match import _sender_wallet
    assert _sender_wallet("alerts@danamon.co.id") is None
    assert _sender_wallet("ardana@gmail.com") is None
    assert _sender_wallet("no-reply@dana.id") == "DANA"


def test_usd_email_waiting_attaches_to_late_bank_leg(session):
    e = email(session, "invoice@mail.anthropic.com", "Your receipt from Anthropic", "Amount paid $20.00",
              at=T0 - timedelta(minutes=3))
    assert e.status == "needs_review"
    _, tx = phone(session, "id.co.bri.brimo", "Pembayaran sebesar Rp330.000 ke ANTHROPIC berhasil")
    session.refresh(e)
    assert (e.status, e.transaction_id) == ("enriched", tx.id) and "USD 20.00" in tx.note


def test_resolving_usd_email_reuses_bank_row(client, auth, session):
    e = email(session, "invoice@mail.anthropic.com", "Your receipt", "Amount paid $20.00")
    w = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    tx = Transaction(wallet_id=w, direction="out", amount_idr=330_000, counterparty="PT XYZ", kind="spending",
                     occurred_at=T0, source="notification")
    session.add(tx)
    session.commit()
    r = client.post(f"/v1/review/email/{e.id}", headers=auth,
                    json={"action": "transaction", "direction": "out", "amount_idr": 330_000})
    assert r.json()["transaction_id"] == tx.id and counted(session) == 1


# --- Important 4: inbox prompts close ---------------------------------------------------------------------------------

def gmail_only(session):
    email(session, "receipts@zxqshop.id", "Struk", "Total pembayaran Rp 27.000")
    return session.scalar(select(InboxPrompt))


def test_late_phone_row_closes_prompt_and_keeps_its_note(session):
    p = gmail_only(session)
    assert p is not None and p.done_at is None
    _, _ = phone(session, "id.dana", "Kamu telah membayar Rp27.000 ke ZXQSHOP", note="beli kado")
    session.flush()
    session.refresh(p)
    tx = session.get(Transaction, p.transaction_id)
    assert p.done_at is not None and tx.note == "beli kado"


def test_patch_note_closes_prompt(client, auth, session):
    p = gmail_only(session)
    session.commit()
    client.patch(f"/v1/transactions/{p.transaction_id}", json={"note": "kado"}, headers=auth)
    assert client.get("/v1/inbox", headers=auth).json() == []


def test_inbox_lists_only_last_7_days(client, auth, session):
    p = gmail_only(session)
    p.created_at = datetime.now(timezone.utc) - timedelta(days=8)
    session.commit()
    assert client.get("/v1/inbox", headers=auth).json() == []


# --- Important 5: refunds are money in --------------------------------------------------------------------------------

def test_refund_mail_is_money_in():
    p = parse_email("no-reply@tokopedia.com", "Refund pesanan", "Pengembalian dana berhasil. Total refund Rp 45.000")
    assert (p.status, p.direction) == ("parsed", "in")
