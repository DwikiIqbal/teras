"""Receipt emails: parse, match phone rows (±15 min), USD waits for the bank leg, Gmail-only prompts. Synthetic mail."""
from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.email.match import process_email
from app.email.parse import parse_email
from app.ingest import ingest_raw
from app.models import InboxPrompt, RawEmail, RawNotification, Transaction, Wallet

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)
_n = 0


def phone(session, pkg, text, at=T0):
    global _n
    _n += 1
    r = RawNotification(package=pkg, notification_key=f"em{_n}", title="Info", text=text, big_text=None, posted_at=at)
    session.add(r)
    session.flush()
    return r, ingest_raw(session, r)


def email(session, sender, subject, body, at=T0 + timedelta(minutes=4)):
    global _n
    _n += 1
    e = RawEmail(imap_uid=_n, message_id=f"<e{_n}@x>", sender=sender, subject=subject, received_at=at,
                 text_body=body, html_excerpt=None)
    session.add(e)
    session.flush()
    process_email(session, e)
    return e


def wallet_name(session, tx):
    return session.get(Wallet, tx.wallet_id).name


# --- parse ---------------------------------------------------------------------------------------------------------

def test_parse_idr_receipt():
    p = parse_email("no-reply@dana.id", "Pembayaran berhasil", "Total pembayaran Rp 45.000\nTerima kasih")
    assert (p.status, p.direction, p.currency, p.amount_minor) == ("parsed", "out", "IDR", 4_500_000)


def test_parse_usd_receipt():
    p = parse_email("invoice@mail.anthropic.com", "Your receipt from Anthropic", "Amount paid $20.00")
    assert (p.status, p.direction, p.currency, p.amount_minor, p.counterparty, p.clear) == (
        "parsed", "out", "USD", 2000, "Anthropic", True)
    assert parse_email("billing@openai.com", "Receipt", "Total USD 20.00").amount_minor == 2000


def test_parse_promo_and_newsletter_ignored():
    assert parse_email("promo@shop.id", "Diskon 50%!", "Voucher Rp 20.000 untuk kamu. Unsubscribe").status == "ignored"
    assert parse_email("news@shop.id", "Kabar terbaru", "Tidak ada nominal di sini").status == "ignored"


def test_parse_amount_without_direction_needs_review():
    assert parse_email("x@bank.id", "Informasi", "Saldo Anda Rp 1.000.000").status == "needs_review"


# --- match ---------------------------------------------------------------------------------------------------------

def test_idr_email_enriches_phone_row(session):
    _, tx = phone(session, "id.dana", "Kamu telah membayar Rp45.000 ke TOKO A")
    e = email(session, "no-reply@dana.id", "Pembayaran berhasil", "Total pembayaran Rp 45.000")
    assert (e.status, e.transaction_id) == ("enriched", tx.id)
    assert session.query(Transaction).count() == 1


BRI_TRANSFER = "Nominal\nRp40.000\nBiaya Admin\nRp6.500\nTotal\nRp46.500"


def test_bri_email_enriches_row_the_owner_raised_by_the_admin_fee(session):
    _, tx = phone(session, "id.co.bri.brimo", "Transfer dari XX0500 dengan nomor rekening tujuan XX2540 sebesar "
                                             "Rp40.000,00 BERHASIL")
    tx.amount_idr, tx.counterparty = 46_500, "balikin duit zaid"
    e = email(session, "bankbri@bri.co.id", "Pemindahan Dana", BRI_TRANSFER)
    assert (e.status, e.transaction_id) == ("enriched", tx.id)


def test_bri_email_enriches_scanned_receipt_row(session):
    wid = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    tx = Transaction(wallet_id=wid, direction="out", amount_idr=144_900, counterparty="WIZZMIE ESB", kind="spending",
                     occurred_at=T0, source="receipt")
    session.add(tx)
    session.flush()
    e = email(session, "bankbri@bri.co.id", "Pembelian QRIS Berhasil", "Total Transaksi\nNominal\nRp144.900")
    assert (e.status, e.transaction_id) == ("enriched", tx.id)
    assert session.query(Transaction).count() == 1


def test_email_does_not_merge_unrelated_wallet(session):
    _, tx = phone(session, "id.co.bri.brimo", "Transfer ke SITI sebesar Rp45.000 berhasil")
    e = email(session, "no-reply@zxqshop.id", "Pembayaran berhasil", "Total pembayaran Rp 45.000")
    assert e.status == "parsed" and e.transaction_id != tx.id
    assert session.query(Transaction).count() == 2


def test_usd_email_pairs_with_bank_idr(session):
    _, tx = phone(session, "id.co.bri.brimo", "Pembayaran sebesar Rp330.000 ke ANTHROPIC berhasil",
                  at=T0 + timedelta(minutes=2))
    e = email(session, "invoice@mail.anthropic.com", "Your receipt from Anthropic", "Amount paid $20.00")
    assert (e.status, e.transaction_id, e.original_currency, e.original_amount_minor) == ("enriched", tx.id, "USD", 2000)
    assert "USD 20.00" in tx.note and tx.amount_idr == 330_000


def test_usd_without_bank_leg_needs_review(session):
    e = email(session, "invoice@mail.anthropic.com", "Your receipt from Anthropic", "Amount paid $20.00")
    assert (e.status, e.transaction_id) == ("needs_review", None)
    assert session.query(Transaction).count() == 0


def test_gmail_only_ambiguous_creates_prompt(session):
    e = email(session, "noreply@zxqshop.id", "Pembayaran berhasil", "Total pembayaran Rp 27.000")
    tx = session.get(Transaction, e.transaction_id)
    assert (tx.source, wallet_name(session, tx), tx.amount_idr, tx.kind) == ("gmail", "Gmail", 27_000, "spending")
    assert [p.transaction_id for p in session.scalars(select(InboxPrompt))] == [tx.id]


def test_gmail_only_clear_sender_no_prompt(session):
    e = email(session, "no-reply@spotify.com", "Tagihan Premium", "Total tagihan Rp 54.990")
    assert session.get(Transaction, e.transaction_id).amount_idr == 54_990
    assert session.scalar(select(InboxPrompt.id)) is None


def test_phone_row_after_gmail_only_enriches_it(session):
    e = email(session, "noreply@zxqshop.id", "Pembayaran berhasil", "Total pembayaran Rp 27.000", at=T0)
    raw, tx = phone(session, "id.dana", "Kamu telah membayar Rp27.000 ke ZXQSHOP", at=T0 + timedelta(minutes=5))
    gtx = session.get(Transaction, e.transaction_id)
    assert tx is None and (raw.status, raw.transaction_id) == ("duplicate", gtx.id)
    assert (wallet_name(session, gtx), gtx.source) == ("DANA", "gmail")
    assert session.query(Transaction).count() == 1


def test_same_email_processed_twice_adds_nothing(session):
    e = email(session, "noreply@zxqshop.id", "Pembayaran berhasil", "Total pembayaran Rp 27.000")
    process_email(session, e)
    assert session.query(Transaction).count() == 1 and session.query(InboxPrompt).count() == 1
