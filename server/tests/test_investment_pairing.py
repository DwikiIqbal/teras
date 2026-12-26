"""Investment apps (Bibit, Stockbit, EmasDigi) pair with the bank leg; investment money stays out of totals.

Investment-app wording is synthetic until Plan 2b Task 7 replaces it with real samples.
"""
from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.ingest import ingest_raw
from app.models import RawNotification, Transaction, Wallet
from app.parsers import parse_notification

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)
BANK_OUT = ("id.co.bri.brimo", "Transfer ke PT BIBIT TUMBUH BERSAMA sebesar Rp100.000 berhasil")
BIBIT_BUY = ("com.bibit.bibitid", "Pembelian Reksa Dana Sucorinvest Money Market sebesar Rp100.000 berhasil")
_n = 0


def ingest(session, spec, at):
    global _n
    _n += 1
    pkg, text = spec
    r = RawNotification(package=pkg, notification_key=f"ip{_n}", title="Info", text=text, big_text=None, posted_at=at)
    session.add(r)
    session.flush()
    return ingest_raw(session, r)


def test_investment_app_parser_reads_buy_and_sell():
    buy = parse_notification("com.bibit.bibitid", "Info", BIBIT_BUY[1], None)
    assert (buy.status, buy.direction, buy.amount_idr, buy.counterparty) == (
        "parsed", "in", 100_000, "Reksa Dana Sucorinvest Money Market")
    sell = parse_notification("com.stockbit.android", "Info", "Penjualan saham BBCA senilai Rp50.000 berhasil", None)
    assert (sell.direction, sell.amount_idr) == ("out", 50_000)
    cash_out = parse_notification("com.bibit.bibitid", "Info", "Pencairan dana Rp75.000 sedang diproses", None)
    assert (cash_out.direction, cash_out.amount_idr) == ("out", 75_000)


def assert_paired(session, client, auth, bank, app):
    assert (bank.kind, bank.investment_type, app.kind) == ("investment", "bibit_in", "transfer")
    assert bank.transfer_pair_id == app.id and app.transfer_pair_id == bank.id
    session.commit()
    s = client.get("/v1/summary", params={"period": "month", "date": "2026-12-10"}, headers=auth).json()
    assert (s["spent"], s["income"]) == (0, 0)
    assert client.get("/v1/investments", headers=auth).json()["bibit"]["net_in"] == 100_000


def test_bank_out_pairs_with_investment_notification(session, client, auth):
    bank = ingest(session, BANK_OUT, T0)
    app = ingest(session, BIBIT_BUY, T0 + timedelta(minutes=3))
    assert_paired(session, client, auth, bank, app)


def test_investment_notification_first_then_bank_leg(session, client, auth):
    app = ingest(session, BIBIT_BUY, T0)
    bank = ingest(session, BANK_OUT, T0 + timedelta(minutes=3))
    assert_paired(session, client, auth, bank, app)


def test_unpaired_investment_notification_is_never_spending(session):
    app = ingest(session, BIBIT_BUY, T0)
    assert (app.kind, app.investment_type, app.category_id) == ("investment", "bibit_in", None)


def test_stockbit_and_emas_sums_on_investments(session, client, auth):
    bri = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    for itype, amount in (("stockbit_in", 200_000), ("emas_in", 50_000), ("emas_out", 10_000)):
        session.add(Transaction(wallet_id=bri, direction="out", amount_idr=amount, kind="investment",
                                investment_type=itype, occurred_at=T0, source="manual"))
    session.commit()
    inv = client.get("/v1/investments", headers=auth).json()
    assert inv["stockbit"] == {"net_in": 200_000} and inv["emas"] == {"net_in": 40_000}


def test_patch_accepts_new_investment_types(session, client, auth):
    tx = ingest(session, ("id.co.bri.brimo", "Transfer ke STOCKBIT SEKURITAS sebesar Rp300.000 berhasil"), T0)
    session.commit()
    r = client.patch(f"/v1/transactions/{tx.id}", json={"kind": "investment", "investment_type": "stockbit_in"},
                     headers=auth)
    assert r.status_code == 200
