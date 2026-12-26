from datetime import datetime, timedelta, timezone

import pytest
from sqlalchemy import select

from app.assets import live_assets
from app.ingest import ingest_raw
from app.models import Asset, RawNotification, Transaction, Wallet
from app.parsers import parse_notification
from app.parsers.common import extract_balance_after
from app.transfers import LEG_PREFIX, detect_transfer

T0 = datetime(2026, 12, 14, 1, 0, tzinfo=timezone.utc)


@pytest.mark.parametrize(
    "package,title,text",
    [
        ("com.shopeepay.id", "Info ShopeePay", "Hadiah saldo menanti"),
        ("com.shopee.id", "Khusus Hari Ini", "Gratis ongkir ekstra"),
        ("com.shopeepay.id", "SPayLater", "SPayLater hemat 50%"),
    ],
)
def test_shopeepay_promo_ignored(package, title, text):
    res = parse_notification(package, title, text, None)
    assert res.status == "ignored"


def test_shopeepay_extracts_balance_after():
    body = "Pengisian saldo sebesar Rp19.500 telah ditambahkan ke ShopeePay-mu. Saldo saat ini Rp45.000."
    res = parse_notification("com.shopeepay.id", "Isi Saldo Berhasil", body, body)
    assert res.status == "parsed"
    assert res.direction == "in"
    assert res.amount_idr == 19500
    assert res.balance_after_idr == 45000

    assert extract_balance_after("Sisa saldo Anda: Rp120.000") == 120000
    assert extract_balance_after("Saldo akhir sebesar Rp75.500.") == 75500
    assert extract_balance_after("Transaksi berhasil tanpa info saldo") is None


def test_jakone_parser_debit_credit_and_fallback():
    qris = parse_notification(
        "com.dev.jakone.mbanking",
        "Transaksi Berhasil",
        "Pembayaran QRIS sebesar Rp25.000 ke WARUNG BU SRI berhasil. Sisa saldo Rp300.000",
        None,
    )
    assert qris.status == "parsed"
    assert qris.direction == "out"
    assert qris.amount_idr == 25000
    assert (qris.counterparty or "").upper() == "WARUNG BU SRI"
    assert qris.balance_after_idr == 300000

    transfer_out = parse_notification(
        "com.dev.jakone.mbanking",
        "Transfer Berhasil",
        "Transfer ke BANK JAGO DWIKI IQBAL KHADAFI sebesar Rp100.000 berhasil",
        None,
    )
    assert transfer_out.status == "parsed"
    assert transfer_out.direction == "out"
    assert transfer_out.amount_idr == 100000

    credit = parse_notification(
        "com.dev.jakone.mbanking",
        "Dana Masuk",
        "Anda menerima dana sebesar Rp500.000 dari PT KAMPUS JAYA.",
        None,
    )
    assert credit.status == "parsed"
    assert credit.direction == "in"
    assert credit.amount_idr == 500000

    unknown = parse_notification(
        "com.dev.jakone.mbanking",
        "Info JakOne",
        "Format baru yang belum dikenali sistem",
        None,
    )
    assert unknown.status == "needs_review"


def test_transfer_pairs_jakone_and_receipt_source(session):
    shopeepay_id = session.scalar(select(Wallet.id).where(Wallet.name == "ShopeePay"))
    brimo_id = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    jago_id = session.scalar(select(Wallet.id).where(Wallet.name == "Jago"))

    receipt_out = Transaction(
        wallet_id=shopeepay_id,
        direction="out",
        amount_idr=50000,
        counterparty="Transfer ke BRImo",
        kind="spending",
        occurred_at=T0,
        source="receipt",
    )
    brimo_in = Transaction(
        wallet_id=brimo_id,
        direction="in",
        amount_idr=50000,
        counterparty="ShopeePay",
        kind="income",
        occurred_at=T0 + timedelta(minutes=2),
        source="notification",
    )
    session.add_all([receipt_out, brimo_in])
    session.flush()

    assert detect_transfer(session, receipt_out) is True
    assert receipt_out.kind == "transfer"
    assert brimo_in.kind == "transfer"
    assert receipt_out.transfer_pair_id == brimo_in.id
    assert brimo_in.transfer_pair_id == receipt_out.id

    raw = RawNotification(
        package="com.dev.jakone.mbanking",
        notification_key="jakone-transfer-1",
        title="Transfer Berhasil",
        text="Transfer ke BANK JAGO DWIKI IQBAL KHADAFI sebesar Rp100.000 berhasil",
        big_text=None,
        posted_at=T0 + timedelta(minutes=30),
    )
    session.add(raw)
    session.flush()
    tx = ingest_raw(session, raw)
    assert tx is not None
    assert tx.kind == "transfer"
    assert tx.transfer_pair_id is not None

    leg = session.get(Transaction, tx.transfer_pair_id)
    assert leg is not None
    assert leg.wallet_id == jago_id
    assert leg.direction == "in"
    assert leg.amount_idr == 100000
    assert leg.kind == "transfer"
    assert (leg.external_id or "").startswith(LEG_PREFIX)


def test_balance_auto_calibration_latest_only(session):
    shopeepay_id = session.scalar(select(Wallet.id).where(Wallet.name == "ShopeePay"))
    session.add(
        Asset(
            external_id="manual:ShopeePay",
            name="ShopeePay",
            group_name="Manual",
            balance_idr=20500,
            order_seq=1,
            as_of=T0,
        )
    )
    session.flush()

    newer_time = T0 + timedelta(minutes=10)
    raw_new = RawNotification(
        package="com.shopeepay.id",
        notification_key="sp-cal-new",
        title="Isi Saldo Berhasil",
        text="Pengisian saldo sebesar Rp19.500 telah ditambahkan ke ShopeePay-mu. Saldo saat ini Rp45.000.",
        big_text=None,
        posted_at=newer_time,
    )
    session.add(raw_new)
    session.flush()
    tx_new = ingest_raw(session, raw_new)
    assert tx_new is not None

    adjustments = session.scalars(
        select(Transaction).where(Transaction.wallet_id == shopeepay_id, Transaction.kind == "adjustment")
    ).all()
    assert len(adjustments) == 1
    assert adjustments[0].direction == "in"
    assert adjustments[0].amount_idr == 5000

    live = next(i for i in live_assets(session, newer_time)["items"] if i["wallet"] == "ShopeePay")
    assert live["balance_idr"] == 45000

    older_time = T0 + timedelta(minutes=5)
    raw_old = RawNotification(
        package="com.shopeepay.id",
        notification_key="sp-cal-old",
        title="Isi Saldo Berhasil",
        text="Pengisian saldo sebesar Rp1.000 telah ditambahkan ke ShopeePay-mu. Saldo saat ini Rp21.500.",
        big_text=None,
        posted_at=older_time,
    )
    session.add(raw_old)
    session.flush()
    tx_old = ingest_raw(session, raw_old)
    assert tx_old is not None

    adjustments_after = session.scalars(
        select(Transaction).where(Transaction.wallet_id == shopeepay_id, Transaction.kind == "adjustment")
    ).all()
    assert len(adjustments_after) == 1
