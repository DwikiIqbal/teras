"""BRI → ShopeePay on 2026-12-12 21:09 (real texts): BRImo's own push never came, only BRI's email and ShopeePay's
"Pengisian saldo". It must still be one move between own wallets, never spending + income. The owner can also fix a
row by hand: "Pindah dompet" with the other wallet."""
from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.email.match import process_email
from app.ingest import ingest_raw
from app.models import RawEmail, RawNotification, Transaction, Wallet

T0 = datetime(2026, 12, 12, 14, 9, tzinfo=timezone.utc)
BRI_BODY = """Email Notif Revamp
Halo,
DWIKI IQBAL KHADAFI
Berikut ini adalah informasi transaksi yang telah Anda lakukan di Aplikasi BRImo:
12 Desember 2026, 21:08:52 WIB
Total Transaksi
Rp10.250
No. Ref
270374006999
Jenis Transaksi
ShopeePay
Nominal
Rp10.000"""
SHOPEE = ("Pengisian saldo sebesar Rp9.500 telah ditambahkan ke ShopeePay-mu. Saldo saat ini sebesar Rp45.084.")
BRIMO = ("12/12/2026 21:08:52 - Transaksi Top Up ShopeePay 081234567890 sebesar Rp10.250,00 BERHASIL. "
         "Info lebih lanjut hubungi Call Center BRI 1500017")
_n = 0


def notif(session, pkg, text, at):
    global _n
    _n += 1
    r = RawNotification(package=pkg, notification_key=f"te{_n}", title="Isi Saldo Berhasil", text=text,
                        big_text=text, posted_at=at)
    session.add(r)
    session.flush()
    ingest_raw(session, r)
    session.commit()
    return r


def bri_email(session, at=T0):
    global _n
    _n += 1
    e = RawEmail(imap_uid=_n, message_id=f"<te{_n}@bri>", sender="bankbri@bri.co.id",
                 subject="Top Up ShopeePay Berhasil", received_at=at, text_body=BRI_BODY, html_excerpt=None)
    session.add(e)
    session.flush()
    process_email(session, e)
    session.commit()
    return e


def rows(session):
    session.expire_all()
    return [(session.get(Wallet, t.wallet_id).name, t.direction, t.amount_idr, t.kind)
            for t in session.scalars(select(Transaction).order_by(Transaction.id))]


def paired(session):
    txs = session.scalars(select(Transaction).order_by(Transaction.id)).all()
    return len(txs) == 2 and txs[0].transfer_pair_id == txs[1].id and txs[1].transfer_pair_id == txs[0].id


def test_bri_top_up_email_then_shopeepay_is_one_transfer(session):
    bri_email(session)
    notif(session, "com.shopeepay.id", SHOPEE, T0 + timedelta(seconds=43))
    assert rows(session) == [("BRImo", "out", 10250, "transfer"), ("ShopeePay", "in", 9500, "transfer")]
    assert paired(session)


def test_shopeepay_first_then_bri_email_is_one_transfer(session):
    notif(session, "com.shopeepay.id", SHOPEE, T0)
    bri_email(session, T0 + timedelta(minutes=2))
    assert rows(session) == [("ShopeePay", "in", 9500, "transfer"), ("BRImo", "out", 10250, "transfer")]
    assert paired(session)


def test_shopeepay_top_up_alone_is_a_move_not_income(session):
    notif(session, "com.shopeepay.id", SHOPEE, T0)
    assert rows(session) == [("ShopeePay", "in", 9500, "transfer")]


def test_bri_email_then_brimo_push_is_still_one_debit(session):
    bri_email(session)
    notif(session, "id.co.bri.brimo", BRIMO, T0 + timedelta(minutes=1))
    assert rows(session) == [("BRImo", "out", 10250, "transfer")]


def _income(session, client, auth):
    """A plain income row, the way tonight's credit looked before the fix (no partner, kind income)."""
    shopeepay = session.scalar(select(Wallet.id).where(Wallet.name == "ShopeePay"))
    t = Transaction(wallet_id=shopeepay, direction="in", amount_idr=9500, counterparty="ShopeePay", kind="income",
                    occurred_at=T0, source="notification")
    session.add(t)
    session.commit()
    return t.id


def test_mark_as_move_from_brimo_pairs_with_the_gmail_only_debit(client, auth, session):
    gmail = session.scalar(select(Wallet.id).where(Wallet.name == "Gmail"))
    if gmail is None:
        w = Wallet(name="Gmail", kind="other")
        session.add(w)
        session.flush()
        gmail = w.id
    session.add(Transaction(wallet_id=gmail, direction="out", amount_idr=10250, counterparty="Bri", kind="spending",
                            occurred_at=T0 - timedelta(seconds=40), source="gmail"))
    session.commit()
    tid = _income(session, client, auth)
    r = client.patch(f"/v1/transactions/{tid}", json={"kind": "transfer", "other_wallet": "BRImo"}, headers=auth)
    assert r.status_code == 200, r.text
    assert sorted(rows(session)) == [("BRImo", "out", 10250, "transfer"), ("ShopeePay", "in", 9500, "transfer")]
    listed = client.get("/v1/transactions", headers=auth).json()
    assert [(x["wallet"], x["to_wallet"]) for x in listed] == [("BRImo", "ShopeePay")]


def test_mark_as_move_without_the_other_side_adds_it_and_the_late_push_folds_in(client, auth, session):
    tid = _income(session, client, auth)
    r = client.patch(f"/v1/transactions/{tid}", json={"kind": "transfer", "other_wallet": "BRImo"}, headers=auth)
    assert r.status_code == 200, r.text
    assert rows(session) == [("ShopeePay", "in", 9500, "transfer"), ("BRImo", "out", 9500, "transfer")]
    notif(session, "id.co.bri.brimo", BRIMO, T0 + timedelta(minutes=1))
    assert rows(session) == [("ShopeePay", "in", 9500, "transfer"), ("BRImo", "out", 10250, "transfer")]


def test_marking_back_as_income_removes_the_added_side(client, auth, session):
    tid = _income(session, client, auth)
    client.patch(f"/v1/transactions/{tid}", json={"kind": "transfer", "other_wallet": "BRImo"}, headers=auth)
    r = client.patch(f"/v1/transactions/{tid}", json={"kind": "income"}, headers=auth)
    assert r.status_code == 200, r.text
    assert rows(session) == [("ShopeePay", "in", 9500, "income")]


def test_other_wallet_must_differ_and_exist(client, auth, session):
    tid = _income(session, client, auth)
    for bad in ("ShopeePay", "Bank Antah"):
        r = client.patch(f"/v1/transactions/{tid}", json={"kind": "transfer", "other_wallet": bad}, headers=auth)
        assert r.status_code == 400
