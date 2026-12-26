from datetime import datetime, timezone

from sqlalchemy import select

from app.ingest import ingest_raw, reparse_all
from app.models import Category, RawNotification, Transaction, Wallet

AT = datetime(2026, 12, 12, 2, 12, tzinfo=timezone.utc)
_n = 0


def raw(session, pkg, title, text, status=None):
    global _n
    _n += 1
    r = RawNotification(package=pkg, notification_key=f"c{_n}", title=title, text=text, big_text=None, posted_at=AT)
    session.add(r)
    session.flush()
    if status is None:
        ingest_raw(session, r)
    else:
        r.status = status
    session.commit()
    return r


def choice(r, **kw):
    body = {"package": r.package, "notification_key": r.notification_key, "posted_at": AT.isoformat(),
            "kind": "spending", "note": None, "category": None, "target_wallet": None, "amount_idr": None}
    body.update(kw)
    return body


def test_choice_on_parsed_row_sets_category_note_and_confirms(client, auth, session):
    r = raw(session, "id.dana", "Pembayaran Berhasil", "Kamu telah membayar Rp25.000 ke TOKO SINAR")
    resp = client.post("/v1/raw-notifications/choice", json=choice(r, category="Makan", note="nasi padang"),
                       headers=auth)
    assert resp.status_code == 200, resp.text
    session.expire_all()
    tx = session.get(Transaction, r.transaction_id)
    assert tx.confirmed and tx.note == "nasi padang" and session.get(Category, tx.category_id).name == "Makan"


def test_choice_with_amount_on_unreadable_row_creates_transaction(client, auth, session):
    r = raw(session, "id.co.bri.brimo", "BRImo", "Ada transaksi masuk, cek di aplikasi", status="needs_review")
    client.post("/v1/raw-notifications/choice", json=choice(r, kind="income", amount_idr=75000), headers=auth)
    session.expire_all()
    r = session.get(RawNotification, r.id)
    tx = session.get(Transaction, r.transaction_id)
    assert r.status == "parsed_by_user" and tx.amount_idr == 75000 and tx.direction == "in" and tx.kind == "income"
    assert client.get("/v1/review", headers=auth).json() == []


def test_same_choice_twice_makes_one_transaction(client, auth, session):
    r = raw(session, "id.co.bri.brimo", "BRImo", "Ada transaksi masuk, cek di aplikasi", status="needs_review")
    for _ in range(2):
        client.post("/v1/raw-notifications/choice", json=choice(r, kind="income", amount_idr=75000), headers=auth)
    assert len(session.scalars(select(Transaction)).all()) == 1


def test_transfer_choice_creates_missing_leg_on_target(client, auth, session):
    r = raw(session, "id.dana", "Pembayaran Berhasil", "Kamu telah membayar Rp50.000 ke TOKO SINAR")
    client.post("/v1/raw-notifications/choice", json=choice(r, kind="transfer", target_wallet="Jago"), headers=auth)
    session.expire_all()
    tx = session.get(Transaction, session.get(RawNotification, r.id).transaction_id)
    leg = session.get(Transaction, tx.transfer_pair_id)
    jago = session.scalar(select(Wallet.id).where(Wallet.name == "Jago"))
    assert tx.kind == leg.kind == "transfer" and leg.wallet_id == jago and leg.direction == "in"
    assert tx.category_id is None


def test_choice_before_parse_is_applied_on_reparse(client, auth, session, monkeypatch):
    r = raw(session, "id.dana", "Info", "Format baru Rp30.000 ke WARUNG", status="needs_review")
    client.post("/v1/raw-notifications/choice", json=choice(r, note="kopi"), headers=auth)
    from app.parsers.common import ParseResult
    monkeypatch.setattr("app.ingest.parse_notification",
                        lambda *a: ParseResult("parsed", "out", 30000, "WARUNG"))
    session.expire_all()  # the choice was written by the API through another session
    reparse_all(session)
    session.commit()
    session.expire_all()
    tx = session.get(Transaction, session.get(RawNotification, r.id).transaction_id)
    assert tx.confirmed and tx.note == "kopi"


def test_choice_for_unknown_notification_is_404(client, auth):
    body = {"package": "id.dana", "notification_key": "nope", "posted_at": AT.isoformat(), "kind": "spending"}
    assert client.post("/v1/raw-notifications/choice", json=body, headers=auth).status_code == 404


def test_income_choice_on_synthetic_leg_unpairs_and_drops_it(client, auth, session):
    g = raw(session, "com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI.")
    gtx = session.get(Transaction, g.transaction_id)
    assert gtx.kind == "transfer"
    r = client.post("/v1/raw-notifications/choice", json=choice(g, kind="spending", category="Makan"), headers=auth)
    assert r.status_code == 200, r.text
    session.expire_all()
    gtx = session.get(Transaction, g.transaction_id)
    assert gtx.kind == "spending" and gtx.transfer_pair_id is None
    assert session.scalars(select(Transaction).where(Transaction.external_id.like("leg:%"))).all() == []


def test_patch_paired_transfer_to_spending_drops_synthetic_leg(client, auth, session):
    g = raw(session, "com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI.")
    r = client.patch(f"/v1/transactions/{g.transaction_id}", json={"kind": "spending"}, headers=auth)
    assert r.status_code == 200, r.text
    session.expire_all()
    assert session.scalars(select(Transaction).where(Transaction.external_id.like("leg:%"))).all() == []
    assert session.get(Transaction, g.transaction_id).transfer_pair_id is None
