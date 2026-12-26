import json
from datetime import datetime, timezone

import httpx
from sqlalchemy import select

from app.categorize import LlmCategorizer, categorize, normalize_counterparty, retry_pending
from app.models import Category, MerchantRule, Transaction, Wallet

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def gemini(answer=None, exc=None, calls=None):
    def handler(request: httpx.Request):
        if calls is not None:
            calls.append(json.loads(request.content))
        if exc:
            raise exc
        return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": answer}]}}]})
    return LlmCategorizer("k", httpx.Client(transport=httpx.MockTransport(handler)))


def cat_id(session, name):
    return session.scalar(select(Category.id).where(Category.name == name))


def cat_name(session, tx):
    return session.get(Category, tx.category_id).name if tx.category_id else None


def tx(session, counterparty, direction="out", amount=25000, kind=None):
    wallet = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    t = Transaction(wallet_id=wallet, direction=direction, amount_idr=amount, counterparty=counterparty,
                    kind=kind or ("spending" if direction == "out" else "income"), occurred_at=T0,
                    source="notification")
    session.add(t)
    session.flush()
    return t


def test_normalize_counterparty():
    assert normalize_counterparty("PT INDOMARCO PRISMATAMA * 123") == "indomarco prismatama"
    assert normalize_counterparty("  CV  Kopi   Kita  ") == "kopi kita"


def test_keyword_rule(session):
    t = tx(session, "WARUNG BU SRI")
    categorize(session, t, None)
    assert (cat_name(session, t), t.category_source) == ("Makan", "keyword")


def test_longest_keyword_wins(session):
    t = tx(session, "FOTOKOPI MAJU")
    categorize(session, t, None)
    assert cat_name(session, t) == "Kuliah"


def test_marketplace_is_kebutuhan_unless_electronics(session):
    a, b = tx(session, "TOKOPEDIA"), tx(session, "TOKOPEDIA ELEKTRONIK JAYA")
    categorize(session, a, None)
    categorize(session, b, None)
    assert (cat_name(session, a), cat_name(session, b)) == ("Kebutuhan", "Elektronik")


def test_user_rule_beats_keyword(session):
    session.add(MerchantRule(counterparty_norm="warung bu sri", category_id=cat_id(session, "Hiburan"), created_by="user"))
    t = tx(session, "WARUNG BU SRI")
    categorize(session, t, None)
    assert (cat_name(session, t), t.category_source) == ("Hiburan", "user")


def test_unknown_merchant_asks_gemini_and_remembers(session):
    calls = []
    t = tx(session, "PT ASING SEKALI * 99", amount=75000)
    categorize(session, t, gemini("Hiburan", calls=calls))
    assert (cat_name(session, t), t.category_source) == ("Hiburan", "llm")
    rule = session.scalar(select(MerchantRule).where(MerchantRule.counterparty_norm == "asing sekali"))
    assert rule.created_by == "llm"
    prompt = calls[0]["contents"][0]["parts"][0]["text"]
    assert "asing sekali" in prompt and "75000" in prompt and "PT ASING" not in prompt
    # second time: the remembered llm rule answers without another call
    t2 = tx(session, "ASING SEKALI")
    categorize(session, t2, gemini("Makan", calls=calls))
    assert cat_name(session, t2) == "Hiburan" and len(calls) == 1


def test_gemini_answer_outside_list_is_lainnya_pending(session):
    t = tx(session, "TOKO MISTERIUS")
    categorize(session, t, gemini("Makanan Enak"))
    assert (cat_name(session, t), t.category_source) == ("Lainnya", "pending_llm")


def test_gemini_empty_or_timeout_is_lainnya_pending(session):
    a, b = tx(session, "TOKO SATU"), tx(session, "TOKO DUA")
    categorize(session, a, gemini(""))
    categorize(session, b, gemini(exc=httpx.ReadTimeout("slow")))
    assert [(cat_name(session, t), t.category_source) for t in (a, b)] == [("Lainnya", "pending_llm")] * 2


def test_no_llm_configured_is_pending(session):
    t = tx(session, "TOKO TIGA")
    categorize(session, t, None)
    assert t.category_source == "pending_llm"


def test_retry_pending_updates_category(session):
    t = tx(session, "TOKO EMPAT")
    categorize(session, t, gemini(exc=httpx.ConnectError("down")))
    assert retry_pending(session, gemini("Kuliah")) == 1
    assert (cat_name(session, t), t.category_source) == ("Kuliah", "llm")


def test_transfer_is_not_categorised(session):
    t = tx(session, "Top Up ShopeePay", kind="transfer")
    categorize(session, t, gemini("Makan"))
    assert t.category_id is None and t.category_source is None


def test_investment_rule_turns_income_into_investment(session):
    session.add(MerchantRule(counterparty_norm="reptil jaya", kind="investment", investment_type="reptile_profit",
                             created_by="user"))
    t = tx(session, "REPTIL JAYA", direction="in")
    categorize(session, t, None)
    assert (t.kind, t.investment_type, t.category_id) == ("investment", "reptile_profit", None)
