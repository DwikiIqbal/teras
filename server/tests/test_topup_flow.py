"""BRImo → ShopeePay top-up on 2026-12-12 (real texts): one transfer, nothing left in Perlu cek, no doubles."""
from sqlalchemy import select

from app.models import RawNotification, Transaction, Wallet
from app.parsers import parse_notification

SHOPEE_TEXT = ("Pengisian saldo sebesar Rp19.500 telah ditambahkan ke ShopeePay-mu. "
               "Saldo saat ini sebesar Rp35.584.")
BRIMO_TEXT = ("12/12/2026 18:26:52 - Transaksi Top Up ShopeePay 081234567890 sebesar Rp20.250,00 BERHASIL. "
              "Info lebih lanjut hubungi Call Center BRI 1500017")


def item(pkg, key, title, text, at):
    return {"notification_key": key, "package": pkg, "title": title, "text": text, "big_text": text,
            "posted_at": at}


SHOPEEPAY = item("com.shopeepay.id", "k44", "Isi Saldo Berhasil", SHOPEE_TEXT, "2026-12-12T18:27:00.325+07:00")
BRIMO = item("id.co.bri.brimo", "k45", "BRImo", BRIMO_TEXT, "2026-12-12T18:27:00.377+07:00")
SHOPEE = item("com.shopee.id", "k46", "Isi Saldo Berhasil", SHOPEE_TEXT, "2026-12-12T18:27:02.082+07:00")


def wallet(session, tx):
    return session.get(Wallet, tx.wallet_id).name


def all_txs(session):
    session.expire_all()
    return session.scalars(select(Transaction).order_by(Transaction.id)).all()


def test_parsers_read_the_real_top_up_texts():
    out = parse_notification("id.co.bri.brimo", "BRImo", BRIMO_TEXT, BRIMO_TEXT)
    assert (out.status, out.direction, out.amount_idr) == ("parsed", "out", 20250)
    assert "shopeepay" in out.counterparty.lower()
    inn = parse_notification("com.shopeepay.id", "Isi Saldo Berhasil", SHOPEE_TEXT, SHOPEE_TEXT)
    assert (inn.status, inn.direction, inn.amount_idr) == ("parsed", "in", 19500)


def test_top_up_with_fee_is_one_paired_transfer_and_review_is_empty(client, auth, session):
    r = client.post("/v1/raw-notifications", json={"items": [SHOPEEPAY, BRIMO, SHOPEE]}, headers=auth)
    assert r.status_code == 200, r.text
    txs = all_txs(session)
    assert [(wallet(session, t), t.direction, t.amount_idr, t.kind) for t in txs] == [
        ("ShopeePay", "in", 19500, "transfer"), ("BRImo", "out", 20250, "transfer")]
    assert txs[0].transfer_pair_id == txs[1].id and txs[1].transfer_pair_id == txs[0].id
    assert client.get("/v1/review", headers=auth).json() == []


def test_shopee_first_then_brimo_minutes_later_still_pairs(client, auth, session):
    client.post("/v1/raw-notifications", json={"items": [SHOPEEPAY]}, headers=auth)
    late = {**BRIMO, "posted_at": "2026-12-12T18:31:00+07:00"}
    client.post("/v1/raw-notifications", json={"items": [late]}, headers=auth)
    txs = all_txs(session)
    assert len(txs) == 2 and all(t.kind == "transfer" for t in txs) and txs[0].transfer_pair_id == txs[1].id


def test_transfer_list_shows_one_row_from_to(client, auth, session):
    client.post("/v1/raw-notifications", json={"items": [SHOPEEPAY, BRIMO, SHOPEE]}, headers=auth)
    rows = client.get("/v1/transactions", headers=auth).json()
    assert len(rows) == 1
    row = rows[0]
    assert (row["wallet"], row["to_wallet"], row["amount_idr"], row["to_amount_idr"]) == (
        "BRImo", "ShopeePay", 20250, 19500)


def test_unrelated_income_of_a_close_amount_is_not_a_transfer(client, auth, session):
    gift = item("com.shopeepay.id", "g1", "Dana Masuk", "Rp19.500 telah diterima dari BUDI. Klik untuk cek.",
                "2026-12-12T18:27:00+07:00")
    pay = item("id.co.bri.brimo", "p1", "BRImo", "Pembayaran QRIS sebesar Rp20.250 ke KOPI KENANGAN berhasil",
               "2026-12-12T18:27:30+07:00")
    client.post("/v1/raw-notifications", json={"items": [gift, pay]}, headers=auth)
    assert sorted(t.kind for t in all_txs(session)) == ["income", "spending"]


def test_choice_transfer_then_real_credit_with_fee_is_counted_once(client, auth, session):
    odd = item("id.co.bri.brimo", "o1", "BRImo", "Transaksi berhasil Rp20.250 ref 99", "2026-12-12T18:27:00+07:00")
    client.post("/v1/raw-notifications", json={"items": [odd]}, headers=auth)
    assert len(client.get("/v1/review", headers=auth).json()) == 1
    body = {"package": odd["package"], "notification_key": "o1", "posted_at": odd["posted_at"], "kind": "transfer",
            "note": None, "category": None, "target_wallet": "ShopeePay", "amount_idr": 20250}
    assert client.post("/v1/raw-notifications/choice", json=body, headers=auth).status_code == 200
    client.post("/v1/raw-notifications", json={"items": [SHOPEEPAY]}, headers=auth)
    txs = all_txs(session)
    assert [(wallet(session, t), t.direction, t.amount_idr, t.kind) for t in txs] == [
        ("BRImo", "out", 20250, "transfer"), ("ShopeePay", "in", 19500, "transfer")]
    assert client.get("/v1/review", headers=auth).json() == []


def test_resolving_one_copy_in_review_closes_its_twin_from_the_other_shopee_app(client, auth, session):
    a = item("com.shopeepay.id", "t1", "Info", "Saldo berubah Rp7.000 ref 5", "2026-12-12T18:00:00+07:00")
    b = item("com.shopee.id", "t2", "Info", "Saldo berubah Rp7.000 ref 5", "2026-12-12T18:00:02+07:00")
    client.post("/v1/raw-notifications", json={"items": [a, b]}, headers=auth)
    items = client.get("/v1/review", headers=auth).json()
    assert len(items) == 2
    r = client.post(f"/v1/review/{items[0]['id']}", json={"action": "transaction", "direction": "out",
                                                          "amount_idr": 7000}, headers=auth)
    assert r.status_code == 200
    assert client.get("/v1/review", headers=auth).json() == []
    assert len(all_txs(session)) == 1
    twin = session.scalars(select(RawNotification).where(RawNotification.id != items[0]["id"])).one()
    assert twin.status == "duplicate" and twin.transaction_id == r.json()["transaction_id"]


def test_review_resolved_twice_adds_nothing(client, auth, session):
    odd = item("id.co.bri.brimo", "o2", "BRImo", "Transaksi berhasil Rp5.000 ref 1", "2026-12-12T18:00:00+07:00")
    client.post("/v1/raw-notifications", json={"items": [odd]}, headers=auth)
    rid = client.get("/v1/review", headers=auth).json()[0]["id"]
    body = {"action": "transaction", "direction": "out", "amount_idr": 5000}
    first = client.post(f"/v1/review/{rid}", json=body, headers=auth).json()
    second = client.post(f"/v1/review/{rid}", json=body, headers=auth).json()
    assert first["transaction_id"] == second["transaction_id"] and len(all_txs(session)) == 1
