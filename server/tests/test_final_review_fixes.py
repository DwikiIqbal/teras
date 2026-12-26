"""Findings from the Plan 2 final review, each reproduced before the fix."""
import contextlib
import json
from datetime import datetime, timedelta, timezone

import httpx
from sqlalchemy import select

from app import cli
from app.categorize import LlmCategorizer, retry_pending
from app.categorize.service import MAX_LLM_TRIES
from app.ingest import ingest_raw, ingest_rows
from app.models import RawNotification, Transaction, Wallet
from app.parsers import parse_notification

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)
_n = 0


def raw(session, package, text, at=T0, title="Info", status="received"):
    global _n
    _n += 1
    r = RawNotification(package=package, notification_key=f"fx{_n}", title=title, text=text, big_text=None,
                        posted_at=at, status=status)
    session.add(r)
    session.flush()
    return r


def wallet(session, name):
    return session.scalar(select(Wallet.id).where(Wallet.name == name))


# 1. Resolving one review item twice must not create two transactions.
def test_review_resolve_twice_creates_one_transaction(client, auth, session):
    r = raw(session, "id.dana", "Format aneh Rp30.000", status="needs_review")
    session.commit()
    body = {"action": "transaction", "direction": "out", "amount_idr": 30_000, "counterparty": "WARUNG"}
    first = client.post(f"/v1/review/{r.id}", json=body, headers=auth)
    second = client.post(f"/v1/review/{r.id}", json=body, headers=auth)
    assert first.status_code == second.status_code == 200
    assert second.json()["transaction_id"] == first.json()["transaction_id"]
    assert session.query(Transaction).count() == 1


# 2. A real payment whose text mentions a promo is still a payment.
def test_payment_with_promo_footer_is_parsed():
    r = parse_notification("id.dana", "Pembayaran Berhasil",
                           "Kamu telah membayar Rp25.000 ke WARUNG BU SRI. Cek promo lainnya", None)
    assert (r.status, r.amount_idr) == ("parsed", 25_000)


def test_login_notice_without_amount_still_ignored():
    assert parse_notification("id.dana", "Keamanan", "Login baru terdeteksi di perangkat lain", None).status == "ignored"


# 3. A typed cash entry is never paired with an unrelated e-wallet credit.
def test_manual_cash_entry_not_paired_with_notification_credit(session):
    cash = Transaction(wallet_id=wallet(session, "Tunai"), direction="out", amount_idr=25_000, counterparty="makan",
                       kind="spending", occurred_at=T0, source="manual")
    session.add(cash)
    session.flush()
    inc = ingest_raw(session, raw(session, "id.dana", "Kamu menerima Rp25.000 dari BUDI", T0 + timedelta(minutes=5)))
    assert (cash.kind, inc.kind) == ("spending", "income")
    assert cash.transfer_pair_id is None and inc.transfer_pair_id is None


# 4. The in-leg pairs with an out-leg that its own text already marked as a transfer.
def test_in_leg_pairs_with_top_up_already_marked_transfer(session):
    out = ingest_raw(session, raw(session, "id.dana", "Kamu telah membayar Rp50.000 ke Top Up ShopeePay"))
    inc = ingest_raw(session, raw(session, "com.shopee.id", "Rp50.000 telah diterima dari DANA.",
                                  T0 + timedelta(minutes=1)))
    assert (out.kind, inc.kind) == ("transfer", "transfer")
    assert out.transfer_pair_id == inc.id


def gemini(answer_for, calls=None):
    def handler(request: httpx.Request):
        prompt = json.loads(request.content)["contents"][0]["parts"][0]["text"]
        if calls is not None:
            calls.append(prompt)
        return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": answer_for(prompt)}]}}]})
    return LlmCategorizer("k", httpx.Client(transport=httpx.MockTransport(handler)))


# 5a. Uploading notifications never waits on Gemini.
def test_ingest_never_calls_gemini(session, monkeypatch):
    calls = []

    @contextlib.contextmanager
    def fake():
        yield gemini(lambda p: "Kuliah", calls)
    monkeypatch.setattr("app.ingest.llm_categorizer", fake)
    r = raw(session, "id.dana", "Kamu telah membayar Rp25.000 ke ZXQ STORE")
    ingest_rows(session, [r])
    tx = session.get(Transaction, r.transaction_id)
    assert calls == [] and tx.category_source == "pending_llm"


def pending(session, name, i):
    t = Transaction(wallet_id=wallet(session, "DANA"), direction="out", amount_idr=1000 + i, counterparty=name,
                    kind="spending", occurred_at=T0, source="notification", category_source="pending_llm")
    session.add(t)
    session.flush()
    return t


# 5b. Merchants Gemini can't place stop blocking newer ones, and give up after MAX_LLM_TRIES.
def test_stuck_pending_rows_do_not_block_newer_and_give_up(session):
    stuck = [pending(session, f"ZZ STUCK {i}", i) for i in range(10)]
    fresh = [pending(session, f"FRESH SHOP {i}", 100 + i) for i in range(2)]
    llm = gemini(lambda p: "Kuliah" if "fresh" in p else "Bukan kategori")
    retry_pending(session, llm, 10)
    retry_pending(session, llm, 10)
    assert [t.category_source for t in fresh] == ["llm", "llm"]
    for _ in range(MAX_LLM_TRIES):
        retry_pending(session, llm, 10)
    assert {t.category_source for t in stuck} == {"default"}


def test_sync_loop_iteration_also_retries_gemini(monkeypatch):
    called = []
    monkeypatch.setattr(cli, "run_once", lambda force=False: called.append("tasks"))
    monkeypatch.setattr(cli, "run_retry_llm", lambda: called.append("llm") or 0)
    cli.loop_once()
    assert called == ["tasks", "llm"]


# 6. A row that turns into a transfer leaves the Gemini queue and never gets a category later.
def test_transfer_leg_leaves_llm_queue(session):
    out = ingest_raw(session, raw(session, "id.co.bri.brimo", "Transfer ke SITI sebesar Rp70.000 berhasil"))
    assert out.category_source == "pending_llm"
    ingest_raw(session, raw(session, "id.dana", "Kamu menerima Rp70.000 dari BRI", T0 + timedelta(minutes=1)))
    assert (out.kind, out.category_source) == ("transfer", None)
    retry_pending(session, gemini(lambda p: "Makan"), 10)
    assert out.category_id is None
