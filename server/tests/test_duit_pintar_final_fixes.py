"""Fix wave after the duit-pintar final review (findings 1-5, 9, 10, 12, 13)."""
from datetime import datetime, timedelta, timezone

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.categorize.autocat import MAX_GEMINI, propose_categories, undo_category
from app.categorize.notes import phrase_of
from app.categorize.service import categorize, requeue_for_note, retry_pending
from app.ingest import apply_choice, ingest_raw
from app.models import Category, Goal, MerchantRule, NoteRule, RawNotification, Transaction, Wallet
from app.triage import triage_pending

NOW = datetime(2026, 12, 20, 5, 0, tzinfo=timezone.utc)
BRI = "id.co.bri.brimo"


def cat(session, name):
    return session.scalar(select(Category).where(Category.name == name))


def tx_count(session):
    return session.scalar(select(func.count()).select_from(Transaction))


# --- 1: triage never acts on a row the owner settled during the Gemini call ---------------------------------

def _raw(session, key="k"):
    r = RawNotification(package=BRI, notification_key=key, title="BRImo", text="Transfer Rp 50.000 ke BUDI",
                        big_text=None, posted_at=NOW - timedelta(minutes=1), status="needs_review")
    session.add(r)
    session.commit()
    return r


class OwnerSettlesMeanwhile:
    """While 'Gemini' thinks, the owner taps the quick card in another request (another session)."""

    def __init__(self, engine, raw_id, verdict):
        self.engine, self.raw_id, self.verdict, self.calls = engine, raw_id, verdict, 0

    def classify_notification(self, app, title, text):
        self.calls += 1
        with Session(self.engine) as other:
            r = other.get(RawNotification, self.raw_id)
            r.user_kind, r.user_amount_idr = "spending", 50000
            apply_choice(other, r)
            other.commit()
        return self.verdict

    def suggest(self, *a, **kw):
        return None


def test_triage_skips_row_owner_settled_during_call(engine, session):
    r = _raw(session)
    llm = OwnerSettlesMeanwhile(engine, r.id, {"jenis": "transaksi", "arah": "out", "nominal": 50000, "lawan": "BUDI"})
    assert triage_pending(session, llm, NOW) == 0
    session.commit()
    session.expire_all()
    r = session.get(RawNotification, r.id)
    assert llm.calls == 1 and tx_count(session) == 1
    assert r.status == "parsed_by_user" and r.triage is None


def test_triage_info_does_not_overwrite_owner_result(engine, session):
    r = _raw(session)
    llm = OwnerSettlesMeanwhile(engine, r.id, {"jenis": "info", "arah": None, "nominal": None, "lawan": None})
    triage_pending(session, llm, NOW)
    session.commit()
    session.expire_all()
    r = session.get(RawNotification, r.id)
    assert r.status == "parsed_by_user" and r.triage is None and r.transaction_id is not None


# --- 12: triaged transactions are categorised in the same pass ---------------------------------------------

class TriageAndSuggest:
    def classify_notification(self, app, title, text):
        return {"jenis": "transaksi", "arah": "out", "nominal": 50000, "lawan": "BUDI"}

    def suggest(self, *a, **kw):
        return "Kebutuhan"


def test_triage_categorises_new_transaction(session):
    r = _raw(session)
    triage_pending(session, TriageAndSuggest(), NOW)
    session.commit()
    session.refresh(r)
    tx = session.get(Transaction, r.transaction_id)
    assert tx.category_source == "llm" and tx.category_id == cat(session, "Kebutuhan").id


# --- 2: retry_pending applies note rules (Direct Reply notes on notification txs) ---------------------------

class AnswerLlm:
    def __init__(self, answer):
        self.answer, self.calls = answer, 0

    def suggest(self, *a, **kw):
        self.calls += 1
        return self.answer


def test_retry_pending_applies_note_rule(session):
    session.add(NoteRule(phrase="patungan kado", kind="spending", category_id=cat(session, "Hiburan").id,
                         created_by="user", hits=0))
    r = RawNotification(package="id.dana", notification_key="n1", title="Pembayaran Berhasil",
                        text="Kamu telah membayar Rp25.000 ke ZXQ STORE", big_text=None, posted_at=NOW)
    session.add(r)
    session.flush()
    tx = ingest_raw(session, r)
    assert tx.category_source == "pending_llm"
    tx.note = "Patungan kado!"  # arrives later by Direct Reply
    requeue_for_note(tx)
    llm = AnswerLlm("Kebutuhan")
    assert retry_pending(session, llm) == 1
    assert tx.category_id == cat(session, "Hiburan").id and tx.category_source == "note" and llm.calls == 0


# --- autocat helpers ------------------------------------------------------------------------------------------

class NameLlm:
    def __init__(self, name):
        self.name, self.calls = name, 0

    def name_category(self, phrase, kind, existing):
        self.calls += 1
        return self.name


def make(session, note="jual dimsum", source="default", kind="income", counterparty=None):
    wallet = session.scalar(select(Wallet.id).where(Wallet.name == "DANA"))
    fb = cat(session, "Pemasukan lain" if kind == "income" else "Lainnya")
    t = Transaction(wallet_id=wallet, direction="in" if kind == "income" else "out", amount_idr=20000, kind=kind,
                    category_id=fb.id, category_source=source, occurred_at=NOW - timedelta(days=1),
                    source="manual", note=note, counterparty=counterparty)
    session.add(t)
    session.commit()
    return t


def created(session):
    for _ in range(3):
        make(session)
    propose_categories(session, NameLlm("Jualan Dimsum"), NOW)
    session.commit()
    return cat(session, "Jualan Dimsum")


# --- 3: undo with MerchantRule / Goal references hides instead of deleting -----------------------------------

def test_undo_with_goal_reference_hides(session):
    c = created(session)
    session.add(Goal(type="limit", name="Batas dimsum", target_idr=100000, category_id=c.id))
    session.commit()
    undo_category(session, c.id)
    session.commit()
    assert session.get(Category, c.id).hidden_at is not None


def test_undo_with_user_merchant_rule_hides(session):
    c = created(session)
    session.add(MerchantRule(counterparty_norm="toko dimsum", category_id=c.id, created_by="user", hits=1))
    session.commit()
    undo_category(session, c.id)
    session.commit()
    assert session.get(Category, c.id).hidden_at is not None


def test_undo_drops_llm_merchant_rules_then_deletes(session):
    c = created(session)
    session.add(MerchantRule(counterparty_norm="toko dimsum", category_id=c.id, created_by="llm", hits=1))
    session.commit()
    cid = c.id
    undo_category(session, cid)
    session.commit()
    assert session.get(Category, cid) is None
    assert session.scalar(select(MerchantRule).where(MerchantRule.counterparty_norm == "toko dimsum")) is None


# --- 4: undo also returns txs the Gemini note rule placed after creation --------------------------------------

def test_undo_returns_later_note_rule_txs(session):
    c = created(session)
    later = make(session, note="Jual dimsum")
    categorize(session, later, None)
    assert later.category_id == c.id and later.category_source == "note" and later.prev_category_id is None
    owner = make(session, note="jual dimsum", source="user")
    owner.category_id = c.id
    session.commit()
    undo_category(session, c.id)
    session.commit()
    assert later.category_id == cat(session, "Pemasukan lain").id and later.category_source == "default"
    assert owner.category_id == c.id and owner.category_source == "user"


# --- 5: hidden Gemini categories: reactivated by merchant rules, never offered to Gemini ---------------------

def test_merchant_rule_reactivates_hidden_gemini_category(session):
    c = created(session)
    c.hidden_at = NOW  # retired by hide_stale; its Gemini note rule still stands
    session.add(MerchantRule(counterparty_norm="toko dimsum", category_id=c.id, created_by="user", hits=0))
    session.commit()
    t = make(session, note=None, counterparty="Toko Dimsum")
    categorize(session, t, None)
    assert t.category_id == c.id and c.hidden_at is None


def test_merchant_rule_does_not_reactivate_undone_category(session):
    c = created(session)
    session.add(MerchantRule(counterparty_norm="toko dimsum", category_id=c.id, created_by="user", hits=0))
    session.commit()
    undo_category(session, c.id)
    session.commit()
    t = make(session, note=None, counterparty="Toko Dimsum")
    categorize(session, t, None)
    assert c.hidden_at is not None


def test_ask_llm_never_offered_hidden_names(session):
    c = created(session)
    c.hidden_at = NOW
    session.commit()
    seen = []

    class Spy:
        def suggest(self, norm, amount, names, note=None, kind="spending"):
            seen.extend(names)
            return None

    t = make(session, note=None, counterparty="Warung Baru")
    categorize(session, t, Spy())
    assert "Jualan Dimsum" not in seen and "Penjualan" in seen


# --- 9: cap checked before Gemini; per-pass Gemini call cap ---------------------------------------------------

def test_no_new_category_when_at_cap(session):
    for i in range(MAX_GEMINI):
        session.add(Category(name=f"G{i}", colour_token="gray/stone", icon="lainnya", kind="income", created_by="gemini"))
    session.commit()
    for _ in range(3):
        make(session)
    llm = NameLlm("Jualan Dimsum")
    propose_categories(session, llm, NOW)
    assert llm.calls == 1  # Gemini may still map to an existing category; a new name is not created
    assert session.scalar(select(Category).where(Category.name == "Jualan Dimsum")) is None
    marker = session.scalar(select(NoteRule))
    assert marker.created_by == "trying" and marker.hits == 1


def test_gemini_calls_capped_per_pass(session):
    for i in range(15):
        for _ in range(3):
            make(session, note=f"barang {'abcdefghijklmnopqrstuvwxyz'[i]}")
    llm = NameLlm(None)
    propose_categories(session, llm, NOW)
    assert llm.calls == 10


# --- 10: phrases fit NoteRule.phrase ----------------------------------------------------------------------------

def test_phrase_truncated_to_column():
    p = phrase_of(" ".join(["a" * 60] * 4))
    assert len(p) <= 120 and not p.endswith(" ")


# --- 13: suggestions never carry a hidden category ---------------------------------------------------------------

def test_suggest_hides_hidden_category(client, auth, session):
    c = created(session)
    c.hidden_at = NOW
    session.commit()
    out = client.get("/v1/notes/suggest", params={"prefix": "jual", "kind": "income"}, headers=auth).json()
    assert out and out[0]["category"] is None
