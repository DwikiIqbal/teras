"""Catat form: typed spending/income with wallet, category and date; transfers between own wallets."""
from datetime import date, datetime, timezone

from sqlalchemy import select

from app.models import Category, Transaction, Wallet
from app.routers.tasks import get_now
from app.summary import compute_summary

NOW = datetime(2026, 12, 12, 3, 0, tzinfo=timezone.utc)


def post(client, auth, body):
    client.app.dependency_overrides[get_now] = lambda: NOW
    return client.post("/v1/entries", json=body, headers=auth)


def wallet(session, tx):
    return session.get(Wallet, tx.wallet_id).name


def test_form_spending_with_wallet_and_category(client, auth, session):
    r = post(client, auth, {"type": "cash", "direction": "out", "amount_idr": 25_000, "note": "nasi padang",
                            "wallet": "Jago", "category": "Makan", "date": "2026-12-11"})
    assert r.status_code == 200, r.text
    tx = session.get(Transaction, r.json()["id"])
    assert (wallet(session, tx), tx.kind, tx.category_source, tx.note) == ("Jago", "spending", "user", "nasi padang")
    assert session.get(Category, tx.category_id).name == "Makan"
    assert tx.occurred_at.date() == date(2026, 12, 11)


def test_form_income_defaults_to_pemasukan_lain_when_no_category(client, auth, session):
    r = post(client, auth, {"type": "cash", "direction": "in", "amount_idr": 300_000, "note": "honor asisten"})
    tx = session.get(Transaction, r.json()["id"])
    assert (wallet(session, tx), tx.kind) == ("Tunai", "income")
    assert session.get(Category, tx.category_id).name == "Pemasukan lain"


def test_income_with_spending_category_422(client, auth, session):
    r = post(client, auth, {"type": "cash", "direction": "in", "amount_idr": 300_000, "category": "Makan"})
    assert r.status_code == 422 and r.json()["detail"] == "Kategori tidak cocok dengan jenis transaksi"
    assert session.query(Transaction).count() == 0


def test_unknown_wallet_422(client, auth, session):
    r = post(client, auth, {"type": "cash", "direction": "out", "amount_idr": 1_000, "wallet": "Bank Antah"})
    assert r.status_code == 422 and r.json()["detail"] == "Dompet tidak dikenal"


def test_transfer_creates_linked_pair_outside_totals(client, auth, session):
    r = post(client, auth, {"type": "transfer", "from_wallet": "Tunai", "to_wallet": "Jago", "amount_idr": 200_000,
                            "note": "setor tunai"})
    assert r.status_code == 200, r.text
    out = session.get(Transaction, r.json()["id"])
    leg = session.get(Transaction, out.transfer_pair_id)
    assert (wallet(session, out), out.direction, out.kind, out.counterparty) == ("Tunai", "out", "transfer", "Jago")
    assert (wallet(session, leg), leg.direction, leg.kind, leg.transfer_pair_id) == ("Jago", "in", "transfer", out.id)
    assert out.category_id is None and leg.note == "setor tunai" and out.source == leg.source == "manual"
    s = compute_summary(session, "month", date(2026, 12, 12))
    assert (s["spent"], s["income"]) == (0, 0)


def test_transfer_same_wallet_422(client, auth, session):
    r = post(client, auth, {"type": "transfer", "from_wallet": "Jago", "to_wallet": "Jago", "amount_idr": 1_000})
    assert r.status_code == 422 and r.json()["detail"] == "Dompet asal dan tujuan harus berbeda"
    assert session.query(Transaction).count() == 0


def test_transfer_unknown_or_gmail_wallet_422(client, auth, session):
    for to in ("Bank Antah", "Gmail", None):
        r = post(client, auth, {"type": "transfer", "from_wallet": "Tunai", "to_wallet": to, "amount_idr": 1_000})
        assert r.status_code == 422, to
    assert post(client, auth, {"type": "transfer", "from_wallet": "Tunai", "to_wallet": "Jago"}).status_code == 422
    assert session.query(Transaction).count() == 0


def test_delete_transfer_leg_deletes_pair(client, auth, session):
    r = post(client, auth, {"type": "transfer", "from_wallet": "Tunai", "to_wallet": "Jago", "amount_idr": 5_000})
    leg = session.get(Transaction, r.json()["id"]).transfer_pair_id
    assert client.delete(f"/v1/transactions/{leg}", headers=auth).status_code == 204
    session.expire_all()
    assert session.query(Transaction).count() == 0


def test_wallets_endpoint_lists_without_gmail(client, auth, session):
    session.add(Wallet(name="Gmail", kind="other"))
    session.commit()
    names = [w["name"] for w in client.get("/v1/wallets", headers=auth).json()]
    assert "Gmail" not in names and {"Tunai", "Jago", "BRImo", "DANA"} <= set(names)
    assert "Bibit" not in names and names == sorted(names)
    assert client.get("/v1/wallets").status_code == 401


def test_quick_text_entry_unchanged(client, auth, session):
    r = post(client, auth, {"type": "cash", "text": "makan 15rb"})
    tx = session.get(Transaction, r.json()["id"])
    assert (tx.amount_idr, tx.kind, wallet(session, tx)) == (15_000, "spending", "Tunai")
