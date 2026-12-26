from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app import ingest
from app.models import RawNotification, Transaction, Wallet
from app.parsers import ParseResult

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def raw(session, package="id.dana", title="Pembayaran Berhasil", text="Kamu telah membayar Rp25.000 ke WARUNG BU SRI",
        key="k1", at=T0):
    r = RawNotification(package=package, notification_key=key, title=title, text=text, big_text=None, posted_at=at)
    session.add(r)
    session.flush()
    return r


def txs(session):
    return session.scalars(select(Transaction).order_by(Transaction.id)).all()


def test_parsed_payment_creates_spending_transaction(session):
    r = raw(session)
    tx = ingest.ingest_raw(session, r)
    session.commit()
    assert tx is not None and r.status == "parsed" and r.transaction_id == tx.id
    wallet = session.get(Wallet, tx.wallet_id)
    assert (wallet.name, tx.direction, tx.kind, tx.amount_idr, tx.counterparty, tx.source) == (
        "DANA", "out", "spending", 25000, "WARUNG BU SRI", "notification")
    assert tx.occurred_at == T0


def test_income_kind(session):
    r = raw(session, title="Dana Masuk", text="Kamu menerima Rp100.000 dari BUDI SANTOSO")
    assert ingest.ingest_raw(session, r).kind == "income"


def test_same_payment_twice_within_3_minutes_is_one_transaction(session):
    first = raw(session, key="k1")
    second = raw(session, key="k2", at=T0 + timedelta(seconds=90))
    ingest.ingest_raw(session, first)
    assert ingest.ingest_raw(session, second) is None
    session.commit()
    assert len(txs(session)) == 1
    assert second.status == "duplicate" and second.transaction_id == first.transaction_id


def test_same_receipt_from_shopee_and_shopeepay_apps_is_one_transaction(session):
    text = "Rp1.000 telah diterima dari RAMA PRATAMA. Klik untuk cek rinciannya."
    a = raw(session, package="com.shopee.id", title="Saldo ShopeePay Diterima", text=text, key="a")
    b = raw(session, package="com.shopeepay.id", title="Saldo ShopeePay Diterima", text=text, key="b")
    ingest.ingest_raw(session, a)
    ingest.ingest_raw(session, b)
    assert len(txs(session)) == 1 and b.status == "duplicate"


def test_same_amount_later_is_a_new_transaction(session):
    ingest.ingest_raw(session, raw(session, key="k1"))
    ingest.ingest_raw(session, raw(session, key="k2", at=T0 + timedelta(minutes=10)))
    assert len(txs(session)) == 2


def test_ignored_text_makes_no_transaction(session):
    r = raw(session, title="Kode OTP", text="Kode OTP DANA kamu 123456")
    assert ingest.ingest_raw(session, r) is None
    assert r.status == "ignored" and txs(session) == []


def test_unknown_text_needs_review(session):
    r = raw(session, title="Info", text="Sesuatu yang baru")
    assert ingest.ingest_raw(session, r) is None
    assert r.status == "needs_review"


def test_reparse_turns_needs_review_into_transaction(session, monkeypatch):
    r = raw(session, title="Info", text="Sesuatu yang baru")
    ingest.ingest_raw(session, r)
    session.commit()
    monkeypatch.setattr(ingest, "parse_notification",
                        lambda *a: ParseResult("parsed", "out", 7000, "TOKO BARU"))
    assert ingest.reparse_all(session) == 1
    assert r.status == "parsed" and txs(session)[0].amount_idr == 7000


def test_ingest_categorises_new_transaction(session):
    from app.models import Category
    tx = ingest.ingest_raw(session, raw(session))
    assert session.get(Category, tx.category_id).name == "Makan" and tx.category_source == "keyword"


def test_cli_retry_llm_command(monkeypatch):
    from app import cli
    called = {}
    monkeypatch.setattr(cli, "run_retry_llm", lambda: called.setdefault("yes", True) and 0)
    assert cli.main(["retry-llm"]) == 0
    assert called == {"yes": True}


def test_cli_reparse_command(session, monkeypatch, capsys):
    from app import cli
    called = {}
    monkeypatch.setattr(cli, "run_reparse", lambda: called.setdefault("yes", True) and 3)
    assert cli.main(["reparse"]) == 0
    assert called == {"yes": True}


def test_raw_endpoint_ingests_accepted_rows(client, auth, session):
    body = {"items": [{"package": "id.dana", "notification_key": "x", "title": "Pembayaran Berhasil",
                       "text": "Kamu telah membayar Rp25.000 ke WARUNG BU SRI", "big_text": None,
                       "posted_at": "2026-12-10T05:00:00Z"}]}
    assert client.post("/v1/raw-notifications", json=body, headers=auth).status_code == 200
    assert [t.amount_idr for t in txs(session)] == [25000]
