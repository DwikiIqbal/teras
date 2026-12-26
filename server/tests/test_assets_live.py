from datetime import datetime, timedelta, timezone

from sqlalchemy import select

from app.assets import live_assets
from app.ingest import ingest_raw
from app.models import Asset, RawNotification, Transaction, Wallet
from app.summary import compute_summary

AS_OF = datetime(2026, 12, 11, 5, 9, tzinfo=timezone.utc)
NOW = datetime(2026, 12, 12, 4, 0, tzinfo=timezone.utc)  # 11:00 WIB
_n = 0


def asset(session, name, group, bal):
    session.add(Asset(external_id=f"mm-{name}", name=name, group_name=group, balance_idr=bal, as_of=AS_OF))
    session.flush()


def wallet_id(session, name):
    return session.scalar(select(Wallet.id).where(Wallet.name == name))


def tx(session, wallet, direction, amount, at, kind=None, source="manual"):
    t = Transaction(wallet_id=wallet_id(session, wallet), direction=direction, amount_idr=amount, occurred_at=at,
                    kind=kind or ("spending" if direction == "out" else "income"), source=source)
    session.add(t)
    session.flush()
    return t


def ingest(session, pkg, title, text, at):
    global _n
    _n += 1
    r = RawNotification(package=pkg, notification_key=f"live{_n}", title=title, text=text, big_text=None, posted_at=at)
    session.add(r)
    session.flush()
    return ingest_raw(session, r)


def item(data, name):
    return next(i for i in data["items"] if i["name"] == name)


def test_movement_after_import_changes_balance(session):
    asset(session, "Bank BRI", "Bank", 486000)
    tx(session, "BRImo", "out", 50000, NOW - timedelta(hours=1))
    data = live_assets(session, NOW)
    assert item(data, "Bank BRI")["balance_idr"] == 436000
    assert item(data, "Bank BRI")["wallet"] == "BRImo"
    assert item(data, "Bank BRI")["change_today_idr"] == -50000


def test_movement_before_import_is_already_in_the_balance(session):
    asset(session, "Bank BRI", "Bank", 486000)
    tx(session, "BRImo", "out", 50000, AS_OF - timedelta(hours=1))
    assert item(live_assets(session, NOW), "Bank BRI")["balance_idr"] == 486000


def test_gopay_to_own_jago_moves_money_and_keeps_total(session):
    asset(session, "Gopay", "Lainnya", 255000)
    before = live_assets(session, NOW)["total_idr"]
    t = ingest(session, "com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI.",
               NOW - timedelta(hours=2))
    assert t.kind == "transfer" and t.transfer_pair_id is not None
    data = live_assets(session, NOW)
    assert item(data, "Gopay")["balance_idr"] == 239000
    jago = item(data, "Jago")
    assert jago["balance_idr"] == 16000 and jago["needs_opening"] is True
    assert data["total_idr"] == before
    assert data["change_today_idr"] == 0


def test_real_jago_credit_after_synthetic_leg_is_not_counted_twice(session):
    at = NOW - timedelta(hours=2)
    ingest(session, "com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI.", at)
    ingest(session, "com.jago.digitalBanking", "Uang masuk", "Rp16.000 masuk ke Kantong Utama dari GOPAY", at + timedelta(minutes=2))
    jago_in = session.scalars(select(Transaction).where(Transaction.wallet_id == wallet_id(session, "Jago"))).all()
    assert len(jago_in) == 1


def test_set_balance_writes_one_adjustment_outside_spending(client, auth, session):
    asset(session, "Bank BRI", "Bank", 486000)
    tx(session, "BRImo", "out", 50000, datetime.now(timezone.utc) - timedelta(minutes=5))
    session.commit()
    spent_before = compute_summary(session, "month", datetime.now(timezone.utc).date())["spent"]
    r = client.put("/v1/assets/Bank BRI/balance", json={"balance_idr": 500000}, headers=auth)
    assert r.status_code == 200, r.text
    assert r.json()["balance_idr"] == 500000
    adj = session.scalars(select(Transaction).where(Transaction.kind == "adjustment")).all()
    assert [(a.direction, a.amount_idr) for a in adj] == [("in", 64000)]
    assert compute_summary(session, "month", datetime.now(timezone.utc).date())["spent"] == spent_before
    assert client.get("/v1/assets", headers=auth).json()["change_today_idr"] == -50000


def test_set_balance_same_value_writes_nothing(client, auth, session):
    asset(session, "Bank BRI", "Bank", 486000)
    session.commit()
    client.put("/v1/assets/Bank BRI/balance", json={"balance_idr": 486000}, headers=auth)
    assert session.scalars(select(Transaction).where(Transaction.kind == "adjustment")).all() == []


def test_set_balance_unknown_asset_404(client, auth):
    assert client.put("/v1/assets/Nope/balance", json={"balance_idr": 1}, headers=auth).status_code == 404


def test_filled_wallet_keeps_its_balance_after_mm_reimport(client, auth, session):
    asset(session, "Gopay", "Lainnya", 255000)
    ingest(session, "com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI.",
           NOW - timedelta(hours=2))
    session.commit()
    r = client.put("/v1/assets/Jago/balance", json={"balance_idr": 500000}, headers=auth)
    assert r.status_code == 200, r.text
    assert r.json()["needs_opening"] is False
    later = datetime.now(timezone.utc) + timedelta(hours=1)
    for a in session.scalars(select(Asset).where(Asset.external_id.like("mm-%"))):
        a.as_of = later  # what a Money Manager re-import does
    session.commit()
    assert item(live_assets(session, later + timedelta(minutes=1)), "Jago")["balance_idr"] == 500000


def test_synthetic_leg_absorbs_only_one_real_credit(session):
    at = NOW - timedelta(hours=2)
    ingest(session, "com.gojek.gopay", "Transfer berhasil", "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI.", at)
    ingest(session, "com.jago.digitalBanking", "Uang masuk", "Rp16.000 masuk ke Kantong Utama dari GOPAY", at + timedelta(minutes=1))
    ingest(session, "com.jago.digitalBanking", "Uang masuk", "Rp16.000 masuk ke Kantong Utama dari BUDI", at + timedelta(minutes=3))
    jago_in = session.scalars(select(Transaction).where(Transaction.wallet_id == wallet_id(session, "Jago"))).all()
    assert len(jago_in) == 2


def test_pluang_and_unlinked_asset_can_edit_balance(client, auth, session):
    asset(session, "Pluang", "Investasi", 100000)
    asset(session, "Emas Fisik", "Investasi", 250000)
    session.commit()
    r1 = client.put("/v1/assets/Pluang/balance", json={"balance_idr": 175000}, headers=auth)
    assert r1.status_code == 200, r1.text
    assert r1.json()["wallet"] == "EmasDigi"
    assert r1.json()["balance_idr"] == 175000
    r2 = client.put("/v1/assets/Emas Fisik/balance", json={"balance_idr": 300000}, headers=auth)
    assert r2.status_code == 200, r2.text
    assert r2.json()["balance_idr"] == 300000
