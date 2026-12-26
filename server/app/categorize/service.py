"""Order (Global Constraints): user rule → note rule → keyword → remembered llm rule → Gemini → Lainnya."""
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.categorize.llm import LlmCategorizer
from app.categorize.rules import keyword_category, normalize_counterparty
from app.categorize.notes import REAL_RULES, note_rule_for
from app.models import NoteRule, Category, MerchantRule, Transaction, utcnow

FALLBACK = "Lainnya"
INCOME_FALLBACK = "Pemasukan lain"
MAX_LLM_TRIES = 5  # Gemini attempts per transaction before it stays Lainnya ("default")


def _category_id(session: Session, name: str) -> int | None:
    return session.scalar(select(Category.id).where(Category.name == name))


def _cat_kind(tx: Transaction) -> str:
    return "income" if tx.kind == "income" else "spending"


def _fallback(tx: Transaction) -> str:
    return INCOME_FALLBACK if tx.kind == "income" else FALLBACK


def _fits(session: Session, rule: MerchantRule | None, tx: Transaction) -> MerchantRule | None:
    """A remembered rule applies only when its category is of the transaction's kind (or it sets the kind)."""
    if rule is None or rule.kind or rule.category_id is None:
        return rule
    return rule if session.scalar(select(Category.kind).where(Category.id == rule.category_id)) == _cat_kind(tx) else None


def _rule(session: Session, norm: str, created_by: str) -> MerchantRule | None:
    return session.scalar(select(MerchantRule).where(MerchantRule.counterparty_norm == norm,
                                                     MerchantRule.created_by == created_by))


def _reactivate(session: Session, category_id: int | None) -> None:
    """Using a retired Gemini category through a rule brings it back, unless the owner undid it (Batalkan turns
    its Gemini note rules into "rejected" markers, so an undone category has no real note rule left)."""
    cat = session.get(Category, category_id) if category_id is not None else None
    if cat is None or cat.hidden_at is None or cat.created_by != "gemini":
        return
    if session.scalar(select(NoteRule.id).where(NoteRule.category_id == cat.id,
                                                NoteRule.created_by.in_(REAL_RULES)).limit(1)) is not None:
        cat.hidden_at = None


def _apply_rule(session: Session, tx: Transaction, rule: MerchantRule, source: str) -> None:
    rule.hits = (rule.hits or 0) + 1
    if rule.kind:
        tx.kind = rule.kind
        tx.investment_type = rule.investment_type
    if tx.kind in ("transfer", "investment"):
        tx.category_id, tx.category_source = None, None
    else:
        tx.category_id, tx.category_source = rule.category_id, source
        _reactivate(session, rule.category_id)


def _ask_llm(session: Session, tx: Transaction, norm: str, llm: LlmCategorizer | None) -> bool:
    if llm is None or not norm:
        return False
    names = list(session.scalars(select(Category.name).where(
        Category.kind == _cat_kind(tx), Category.hidden_at.is_(None)).order_by(Category.id)))
    answer = llm.suggest(norm, tx.amount_idr, names, tx.note, kind=_cat_kind(tx))
    if answer is None:
        return False
    cid = _category_id(session, answer)
    tx.category_id, tx.category_source = cid, "llm"
    _reactivate(session, cid)
    # A note is about this payment only, so its answer is never remembered for the merchant (spec §6).
    if not (tx.note or "").strip() and session.scalar(select(MerchantRule.id).where(MerchantRule.counterparty_norm == norm)) is None:
        session.add(MerchantRule(counterparty_norm=norm, category_id=cid, created_by="llm", hits=1))
    return True


RE_ASK = ("pending_llm", "default", "llm")


def _has_note(tx: Transaction) -> bool:
    return bool((tx.note or "").strip())


def requeue_for_note(tx: Transaction) -> None:
    """A new note: Gemini answers again with it, unless the owner or a keyword already decided (spec §6)."""
    if _has_note(tx) and tx.kind in ("spending", "income") and tx.category_source in RE_ASK:
        tx.category_source, tx.llm_tries = "pending_llm", 0


def _apply_note_rule(session: Session, tx: Transaction) -> bool:
    """Step 2 of the order, shared by categorize and retry_pending (Direct Reply notes arrive after creation)."""
    if (nr := note_rule_for(session, tx)) is None:
        return False
    nr.hits, nr.last_used_at = (nr.hits or 0) + 1, utcnow()
    if (cat := session.get(Category, nr.category_id)) is not None:
        cat.hidden_at = None
    tx.category_id, tx.category_source = nr.category_id, "note"
    return True


def categorize(session: Session, tx: Transaction, llm: LlmCategorizer | None, llm_enabled: bool = True) -> None:
    if tx.kind not in ("spending", "income"):
        return
    norm = normalize_counterparty(tx.counterparty)
    if norm and (rule := _fits(session, _rule(session, norm, "user"), tx)) is not None:
        _apply_rule(session, tx, rule, "user")
        return
    if _apply_note_rule(session, tx):
        return
    # Keyword names are all spending categories.
    if norm and tx.kind == "spending" and (name := keyword_category(norm)) is not None:
        tx.category_id, tx.category_source = _category_id(session, name), "keyword"
        return
    # A note is context for this payment only: Gemini must see it, so the remembered llm answer is skipped.
    if norm and not _has_note(tx) and (rule := _fits(session, _rule(session, norm, "llm"), tx)) is not None:
        _apply_rule(session, tx, rule, "llm")
        return
    if llm_enabled and _ask_llm(session, tx, norm, llm):
        return
    tx.category_id = _category_id(session, _fallback(tx))
    tx.category_source = "pending_llm" if llm_enabled else "default"


def retry_pending(session: Session, llm: LlmCategorizer | None, limit: int = 50) -> int:
    """Retry Gemini for transactions that fell back to Lainnya because it failed. Returns how many got a category."""
    if llm is None:
        return 0
    pending = session.scalars(
        select(Transaction).where(Transaction.category_source == "pending_llm",
                                  Transaction.kind.in_(("spending", "income")))
        .order_by(Transaction.llm_tries, Transaction.id).limit(limit)).all()
    done = 0
    for tx in pending:
        norm = normalize_counterparty(tx.counterparty)
        user_rule = _fits(session, _rule(session, norm, "user"), tx)
        if user_rule is not None:
            _apply_rule(session, tx, user_rule, "user")
            done += 1
        elif _apply_note_rule(session, tx):
            done += 1
        elif not _has_note(tx) and (rule := _fits(session, _rule(session, norm, "llm"), tx)) is not None:
            _apply_rule(session, tx, rule, "llm")
            done += 1
        elif _ask_llm(session, tx, norm, llm):
            done += 1
        else:
            tx.llm_tries = (tx.llm_tries or 0) + 1
            if tx.llm_tries >= MAX_LLM_TRIES:
                tx.category_source = "default"  # stays Lainnya; the owner can still pick a category
        session.flush()
    return done
