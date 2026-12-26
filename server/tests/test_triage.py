from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace

import pytest
from sqlalchemy import func, select

from app import cli
from app.models import AppSetting, RawNotification, Transaction, Wallet
from app.triage import amounts_in, triage_pending

NOW = datetime(2026, 12, 20, 5, 0, tzinfo=timezone.utc)
BRI = "id.co.bri.brimo"


class FakeLlm:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def classify_notification(self, app, title, text):
        self.calls += 1
        return self.answer

    def suggest(self, *a, **kw):  # triaged txs are categorised in the same pass
        return None


def raw(session, package=BRI, title="Info", text="isi", key="k", **kw):
    r = RawNotification(package=package, notification_key=key, title=title, text=text, big_text=None,
                        posted_at=NOW - timedelta(minutes=1), status="needs_review", **kw)
    session.add(r)
    session.commit()
    return r


def test_amounts_in():
    assert amounts_in("Rp 25.000") == {25000}
    assert amounts_in("Rp25.000,00") == {25000}
    assert amounts_in("25,000") == {25000}
    assert amounts_in("25000") == {25000}
    assert amounts_in("25rb") == {25000}
    assert amounts_in("25 ribu") == {25000}
    assert amounts_in("1,5jt") == {1500000}
    assert amounts_in("1.5 juta") == {1500000}
    assert amounts_in("1.234.567") == {1234567}
    assert 123456 in amounts_in("Kode OTP 123456")


def test_info_leaves_queue(client, auth, session):
    r = raw(session, title="Promo 12.12", text="Diskon besar")
    llm = FakeLlm({"jenis": "info", "arah": None, "nominal": None, "lawan": None})
    assert triage_pending(session, llm, NOW) == 1
    session.commit()
    session.refresh(r)
    assert r.status == "ignored" and r.triage == "info" and r.triaged_at is not None
    assert client.get("/v1/review", headers=auth).json() == []
    assert [i["id"] for i in client.get("/v1/review/dismissed", headers=auth).json()] == [r.id]
    assert client.post(f"/v1/review/{r.id}/restore", headers=auth).status_code == 200
    session.refresh(r)
    assert r.status == "needs_review" and r.triage == "ragu"
    assert [i["id"] for i in client.get("/v1/review", headers=auth).json()] == [r.id]
    assert client.get("/v1/review/dismissed", headers=auth).json() == []
    assert client.post(f"/v1/review/{r.id}/restore", headers=auth).status_code == 409


def test_dismissed_older_than_7_days_hidden(client, auth, session):
    r = raw(session)
    r.status, r.triage = "ignored", "info"
    r.triaged_at = datetime.now(timezone.utc) - timedelta(days=8)
    session.commit()
    assert client.get("/v1/review/dismissed", headers=auth).json() == []


def test_transaction_recorded_when_amount_in_text(session):
    r = raw(session, title="BRImo", text="Transfer Rp 50.000 ke BUDI")
    llm = FakeLlm({"jenis": "transaksi", "arah": "out", "nominal": 50000, "lawan": "BUDI"})
    assert triage_pending(session, llm, NOW) == 1
    session.commit()
    session.refresh(r)
    tx = session.get(Transaction, r.transaction_id)
    assert r.status == "parsed" and r.triage == "transaction"
    assert tx.amount_idr == 50000 and tx.direction == "out" and tx.counterparty == "BUDI"


def test_amount_not_in_text_stays(session):
    r = raw(session, title="BRImo", text="Transfer Rp 50.000 ke BUDI")
    llm = FakeLlm({"jenis": "transaksi", "arah": "out", "nominal": 55000, "lawan": "BUDI"})
    triage_pending(session, llm, NOW)
    session.commit()
    session.refresh(r)
    assert r.status == "needs_review" and r.triage == "ragu" and r.transaction_id is None
    assert triage_pending(session, llm, NOW) == 0 and llm.calls == 1


def test_triage_reuses_dedup(session):
    wid = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    session.add(Transaction(wallet_id=wid, direction="out", amount_idr=50000, kind="spending", counterparty="BUDI",
                            occurred_at=NOW - timedelta(minutes=2), source="notification"))
    session.commit()
    r = raw(session, title="BRImo", text="Transfer Rp 50.000 ke BUDI")
    llm = FakeLlm({"jenis": "transaksi", "arah": "out", "nominal": 50000, "lawan": "BUDI"})
    triage_pending(session, llm, NOW)
    session.commit()
    session.refresh(r)
    assert r.status == "duplicate"
    assert session.scalar(select(func.count()).select_from(Transaction)) == 1


def test_unknown_wallet_is_ragu(session):
    r = raw(session, package="com.unknown.app", text="Rp 50.000")
    llm = FakeLlm({"jenis": "transaksi", "arah": "out", "nominal": 50000, "lawan": None})
    triage_pending(session, llm, NOW)
    session.commit()
    session.refresh(r)
    assert r.triage == "ragu" and r.status == "needs_review"


def test_skips_user_kind_and_linked(session):
    raw(session, key="a", user_kind="spending")
    raw(session, key="b", transaction_id=1)
    llm = FakeLlm({"jenis": "info", "arah": None, "nominal": None, "lawan": None})
    assert triage_pending(session, llm, NOW) == 0 and llm.calls == 0


def test_llm_failure_retries_then_stops(session):
    r = raw(session)
    llm = FakeLlm(None)
    for _ in range(7):
        assert triage_pending(session, llm, NOW) == 0
        session.commit()
    session.refresh(r)
    assert r.triage_tries == 5 and r.status == "needs_review" and r.triage is None and llm.calls == 5


def test_disabled_toggle(engine, session, monkeypatch):
    raw(session)
    session.add(AppSetting(id=1, llm_enabled=False))
    session.commit()
    llm = FakeLlm({"jenis": "info", "arah": None, "nominal": None, "lawan": None})

    @contextmanager
    def fake_llm():
        yield llm

    monkeypatch.setattr(cli, "make_engine", lambda url, **kw: engine)
    monkeypatch.setattr(cli, "get_settings", lambda: SimpleNamespace(database_url="x"))
    monkeypatch.setattr(cli, "llm_categorizer", fake_llm)
    monkeypatch.setattr(engine, "dispose", lambda: None)
    assert cli.run_triage() == 0 and llm.calls == 0
    session.execute(AppSetting.__table__.update().values(llm_enabled=True))
    session.commit()
    assert cli.run_triage() == 1 and llm.calls == 1


def _tx(answer):
    return FakeLlm({"jenis": "transaksi", "arah": "out", "nominal": 50000, "lawan": answer})


def test_twin_raws_make_one_transaction(session):
    a = raw(session, package="com.shopee.id", key="a", title="Bayar", text="Pembayaran Rp 50.000 ke BUDI")
    b = raw(session, package="com.shopeepay.id", key="b", title="Bayar", text="Pembayaran Rp 50.000 ke BUDI")
    answers = iter(["BUDI", "Budi Santoso"])

    class Seq:
        calls = 0

        def classify_notification(self, app, title, text):
            return _tx(next(answers)).answer

        def suggest(self, *a, **kw):
            return None

    triage_pending(session, Seq(), NOW)
    session.commit()
    session.refresh(a), session.refresh(b)
    assert session.scalar(select(func.count()).select_from(Transaction)) == 1
    assert {a.status, b.status} == {"parsed", "duplicate"}


def test_direction_guard(session):
    r = raw(session, title="BRImo", text="Transfer masuk Rp 50.000 dari BUDI")
    triage_pending(session, _tx("BUDI"), NOW)
    session.commit()
    session.refresh(r)
    assert r.triage == "ragu" and r.status == "needs_review" and r.transaction_id is None


def test_balance_amount_not_accepted(session):
    text = "Transfer Rp 50.000 berhasil. Saldo Rp 1.250.000"
    r = raw(session, key="a", title="BRImo", text=text)
    wrong = FakeLlm({"jenis": "transaksi", "arah": "out", "nominal": 1250000, "lawan": "X"})
    triage_pending(session, wrong, NOW)
    session.commit()
    session.refresh(r)
    assert r.triage == "ragu" and r.transaction_id is None
    r2 = raw(session, key="b", title="BRImo", text=text)
    triage_pending(session, _tx("X"), NOW)
    session.commit()
    session.refresh(r2)
    assert r2.triage == "transaction" and r2.transaction_id is not None
    assert amounts_in("Selesai 12/12/2026 jam 10:30 sisa saldo Rp 5.000") == set()


def test_classify_nominal_coercion():
    from app.categorize.llm import LlmCategorizer

    def run(nominal):
        class R:
            status_code = 200

            def json(self):
                import json
                body = json.dumps({"jenis": "transaksi", "arah": "out", "nominal": nominal, "lawan": None})
                return {"candidates": [{"content": {"parts": [{"text": body}]}}]}

        class C:
            def post(self, *a, **k):
                return R()

        return LlmCategorizer("k", C()).classify_notification("a", "t", "x")

    assert run(50000.0)["nominal"] == 50000 and run("50000")["nominal"] == 50000
    assert run(50000)["nominal"] == 50000
    for bad in (True, 1.5, -5, "abc", 0, "-5"):
        assert run(bad) is None
