"""Note phrases: the owner's repeated notes teach categories (checked right after the owner's merchant rule)."""
import re

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import NoteRule, Transaction

REAL_RULES = ("user", "gemini")  # "rejected" / "trying" rows are autocat markers, never applied
LEARN_AFTER = 2  # owner choices of the same category for the same phrase before a rule exists
PHRASE_MAX = 120  # NoteRule.phrase column length


def phrase_of(text: str | None) -> str | None:
    words = re.sub(r"[\d\W_]+", " ", (text or "").lower()).split()
    return " ".join(words[:4])[:PHRASE_MAX].rstrip() or None


def tx_phrase(tx: Transaction) -> str | None:
    return phrase_of(tx.note) or (phrase_of(tx.counterparty) if tx.source == "manual" else None)


def note_rule_for(session: Session, tx: Transaction) -> NoteRule | None:
    phrase = tx_phrase(tx)
    if phrase is None or tx.kind not in ("spending", "income"):
        return None
    return session.scalar(select(NoteRule).where(
        NoteRule.phrase == phrase, NoteRule.kind == tx.kind, NoteRule.created_by.in_(REAL_RULES)))


def learn_from_owner(session: Session, tx: Transaction) -> NoteRule | None:
    phrase = tx_phrase(tx)
    if phrase is None or tx.kind not in ("spending", "income") or tx.category_id is None:
        return None
    session.flush()
    same = [t for t in session.scalars(select(Transaction).where(
        Transaction.kind == tx.kind, Transaction.category_source == "user",
        Transaction.category_id == tx.category_id)) if tx_phrase(t) == phrase]
    if len(same) < LEARN_AFTER:
        return None
    rule = session.scalar(select(NoteRule).where(NoteRule.phrase == phrase, NoteRule.kind == tx.kind))
    if rule is None:
        rule = NoteRule(phrase=phrase, kind=tx.kind, category_id=tx.category_id, created_by="user", hits=0)
        session.add(rule)
    else:
        rule.category_id, rule.created_by = tx.category_id, "user"
    session.flush()
    return rule
