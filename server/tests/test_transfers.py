from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.ingest import ingest_raw
from app.models import RawNotification, Transaction

T0 = datetime(2026, 12, 10, 0, 30, tzinfo=timezone.utc)  # 07:30 WIB
BRIMO_OUT = ("id.co.bri.brimo", "Transaksi Berhasil", "Transfer ke DANA - 0812 sebesar Rp100.000 berhasil")
DANA_IN = ("id.dana", "Dana Masuk", "Kamu menerima Rp100.000 dari BRI")
_n = 0


def ingest(session, spec, at):
    global _n
    _n += 1
    pkg, title, text = spec
    r = RawNotification(package=pkg, notification_key=f"k{_n}", title=title, text=text, big_text=None, posted_at=at)
    session.add(r)
    session.flush()
    return ingest_raw(session, r)


def test_opposite_legs_on_two_wallets_pair_as_transfer(session):
    out = ingest(session, BRIMO_OUT, T0)
    inc = ingest(session, DANA_IN, T0 + timedelta(minutes=1))
    assert out.kind == inc.kind == "transfer"
    assert out.transfer_pair_id == inc.id and inc.transfer_pair_id == out.id


def test_top_up_text_alone_is_transfer(session):
    tx = ingest(session, ("id.dana", "Pembayaran Berhasil", "Kamu telah membayar Rp50.000 ke Top Up ShopeePay"), T0)
    assert tx.kind == "transfer" and tx.transfer_pair_id is None


def test_refund_on_same_wallet_is_not_a_transfer(session):
    out = ingest(session, ("id.dana", "Pembayaran Berhasil", "Kamu telah membayar Rp25.000 ke TOKO A"), T0)
    inc = ingest(session, ("id.dana", "Dana Masuk", "Kamu menerima Rp25.000 dari TOKO A"), T0 + timedelta(minutes=2))
    assert (out.kind, inc.kind) == ("spending", "income")


def test_only_one_incoming_leg_pairs(session):
    ingest(session, BRIMO_OUT, T0)
    a = ingest(session, DANA_IN, T0 + timedelta(minutes=1))
    b = ingest(session, ("id.dana", "Dana Masuk", "Kamu menerima Rp100.000 dari BUDI"), T0 + timedelta(minutes=5))
    assert a.kind == "transfer" and b.kind == "income"


def test_legs_more_than_15_minutes_apart_do_not_pair(session):
    out = ingest(session, BRIMO_OUT, T0)
    inc = ingest(session, DANA_IN, T0 + timedelta(minutes=16))
    assert (out.kind, inc.kind) == ("spending", "income")
    assert session.scalars(select(Transaction).where(Transaction.kind == "transfer")).all() == []


def test_gopay_send_to_own_bank_account_is_transfer(session):
    tx = ingest(session, ("com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI."), T0)
    assert tx.kind == "transfer"


def test_gopay_send_to_someone_else_is_spending(session):
    tx = ingest(session, ("com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO BUDI SANTOSO."), T0)
    assert tx.kind == "spending"
