"""Money in gets its own categories; Gemini only picks from the transaction's own kind."""
from datetime import datetime, timezone

from sqlalchemy import select

from app.categorize import categorize, retry_pending
from app.models import Category, Transaction, Wallet
from tests.test_notes_flow import gemini

T0 = datetime(2026, 12, 10, 5, 0, tzinfo=timezone.utc)


def tx(session, direction="in", counterparty="PT MAJU JAYA", amount=2_000_000):
    w = session.scalar(select(Wallet.id).where(Wallet.name == "BRImo"))
    t = Transaction(wallet_id=w, direction=direction, amount_idr=amount, counterparty=counterparty,
                    kind="income" if direction == "in" else "spending", occurred_at=T0, source="notification")
    session.add(t)
    session.flush()
    return t


def cat_name(session, t):
    return session.get(Category, t.category_id).name


def test_income_categories_seeded(session):
    kinds = dict(session.execute(select(Category.name, Category.kind)).all())
    assert {n for n, k in kinds.items() if k == "income"} == {"Gaji", "Kiriman", "Penjualan", "Pemasukan lain"}
    assert kinds["Makan"] == "spending" and kinds["Lainnya"] == "spending"


def test_income_falls_back_to_pemasukan_lain(session):
    t = tx(session)
    categorize(session, t, None, llm_enabled=False)
    assert cat_name(session, t) == "Pemasukan lain"


def test_llm_sees_only_income_names_for_income(session):
    prompts = []
    t = tx(session)
    categorize(session, t, None, llm_enabled=True)
    retry_pending(session, gemini("Gaji", prompts))
    assert "Gaji" in prompts[0] and "Makan" not in prompts[0]
    assert cat_name(session, t) == "Gaji"


def test_llm_answer_of_other_kind_falls_back(session):
    prompts = []
    t = tx(session)
    categorize(session, t, None, llm_enabled=True)
    retry_pending(session, gemini("Makan", prompts))
    assert cat_name(session, t) == "Pemasukan lain"


def test_keyword_spending_category_skipped_for_income(session):
    t = tx(session, counterparty="WARUNG MAKAN SEDERHANA")
    categorize(session, t, None, llm_enabled=False)
    assert cat_name(session, t) == "Pemasukan lain"


def test_patch_wrong_kind_category_422(client, auth, session):
    t = tx(session)
    session.commit()
    r = client.patch(f"/v1/transactions/{t.id}", json={"category": "Makan", "remember": False}, headers=auth)
    assert r.status_code == 422 and r.json()["detail"] == "Kategori tidak cocok dengan jenis transaksi"
    assert client.patch(f"/v1/transactions/{t.id}", json={"category": "Gaji", "remember": False},
                        headers=auth).status_code == 200


def test_categories_endpoint_filters_kind(client, auth):
    income = client.get("/v1/categories", params={"kind": "income"}, headers=auth).json()
    assert [c["name"] for c in income] == ["Gaji", "Kiriman", "Penjualan", "Pemasukan lain"]
    assert set(income[0]) == {"id", "created_by", "name", "colour_token", "icon", "kind"}
    spending = client.get("/v1/categories", params={"kind": "spending"}, headers=auth).json()
    assert spending[0]["name"] == "Makan" and len(spending) == 8
    assert client.get("/v1/categories").status_code == 401
