"""Gemini names categories for notes the owner keeps repeating, and retires the ones that go quiet."""
from collections import defaultdict
from datetime import datetime, timedelta

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.categorize.llm import LlmCategorizer
from app.categorize.notes import tx_phrase
from app.categorize.service import FALLBACK, INCOME_FALLBACK
from app.models import AgentEvent, Category, Goal, MerchantRule, NoteRule, Transaction, utcnow

MAX_GEMINI = 8
MAX_CALLS = 10  # name_category calls per autocat pass, so a first deploy does not burst one per phrase
MIN_SEEN = 3
MAX_TRIES = 5
WINDOW = timedelta(days=30)
STALE = timedelta(days=60)
_NOISE = {"hasil", "biaya", "uang"}
_FALLBACKS = {"spending": FALLBACK, "income": INCOME_FALLBACK}


def _core(name: str) -> str:
    return " ".join(w for w in name.lower().split() if w not in _NOISE)


def _match_existing(session: Session, name: str, kind: str) -> Category | None:
    want, wcore = name.lower(), _core(name)
    for c in session.scalars(select(Category).where(Category.kind == kind).order_by(Category.id)):
        if c.name in (FALLBACK, INCOME_FALLBACK):
            continue
        have, hcore = c.name.lower(), _core(c.name)
        if have == want or (wcore and hcore and (wcore in hcore or hcore in wcore)):
            return c
    return None


def _active_gemini(session: Session) -> int:
    return session.scalar(select(func.count()).select_from(Category).where(
        Category.created_by == "gemini", Category.hidden_at.is_(None))) or 0


def _count_try(session: Session, marker: NoteRule | None, phrase: str, kind: str, fb: int) -> None:
    if marker is None:
        marker = NoteRule(phrase=phrase, kind=kind, category_id=fb, created_by="trying", hits=0)
        session.add(marker)
    marker.hits = (marker.hits or 0) + 1
    session.flush()


def propose_categories(session: Session, llm: LlmCategorizer, now: datetime) -> list[Category]:
    created: list[Category] = []
    calls = 0
    for kind, fallback in _FALLBACKS.items():
        fb = session.scalar(select(Category.id).where(Category.name == fallback))
        if fb is None:
            continue
        txs = session.scalars(select(Transaction).where(
            Transaction.kind == kind, Transaction.category_id == fb, Transaction.occurred_at >= now - WINDOW,
            (Transaction.category_source != "user") | Transaction.category_source.is_(None))
            .order_by(Transaction.id)).all()
        groups: dict[str, list[Transaction]] = defaultdict(list)
        for t in txs:
            if (p := tx_phrase(t)) is not None:
                groups[p].append(t)
        for phrase, group in groups.items():
            if len(group) < MIN_SEEN:
                continue
            marker = session.scalar(select(NoteRule).where(NoteRule.phrase == phrase, NoteRule.kind == kind))
            if marker is not None and (marker.created_by != "trying" or (marker.hits or 0) >= MAX_TRIES):
                continue  # a real rule, an undone ("rejected") phrase, or Gemini already tried enough
            if calls >= MAX_CALLS:
                continue  # left for the next pass
            calls += 1
            existing = list(session.scalars(select(Category.name).where(
                Category.kind == kind, Category.hidden_at.is_(None)).order_by(Category.id)))
            name = llm.name_category(phrase, kind, existing)
            cat, new = (_match_existing(session, name, kind) if name else None), False
            if cat is None:
                # cap 8 applies only to creating; at cap Gemini may still map the phrase to an existing category
                if (not name or _active_gemini(session) >= MAX_GEMINI
                        or session.scalar(select(Category.id).where(Category.name == name)) is not None):
                    _count_try(session, marker, phrase, kind, fb)
                    continue
                cat = Category(name=name, colour_token="gray/stone", icon="lainnya", kind=kind, created_by="gemini")
                session.add(cat)
                session.flush()
                new = True
            else:
                cat.hidden_at = None
            for t in group:
                t.prev_category_id, t.category_id, t.category_source = t.category_id, cat.id, "note"
            if marker is not None:
                marker.category_id, marker.created_by, marker.hits = cat.id, "gemini", 0
            else:
                session.add(NoteRule(phrase=phrase, kind=kind, category_id=cat.id, created_by="gemini", hits=0))
            if new:
                session.add(AgentEvent(title=f"Kategori baru: {cat.name}",
                                       body=f"Dari catatan '{phrase}'. Ketuk Batalkan kalau salah.",
                                       undo_category_id=cat.id))
                created.append(cat)
            session.flush()
    return created


def undo_category(session: Session, category_id: int) -> int:
    cat = session.get(Category, category_id)
    if cat is None or cat.created_by != "gemini":
        return 0
    restored = 0
    fb = session.scalar(select(Category.id).where(Category.name == _FALLBACKS[cat.kind]))
    phrases = set(session.scalars(select(NoteRule.phrase).where(
        NoteRule.category_id == category_id, NoteRule.created_by == "gemini")))
    # Only rows autocat moved or its Gemini note rule placed; never the owner's own choices ("user").
    for t in session.scalars(select(Transaction).where(
            Transaction.category_id == category_id, Transaction.category_source == "note")):
        if t.prev_category_id is not None:
            t.category_id, t.prev_category_id, t.category_source = t.prev_category_id, None, "default"
        elif tx_phrase(t) in phrases:
            t.category_id, t.category_source = fb, "default"
        else:
            continue  # placed by another (owner's) note rule
        restored += 1
    for mr in session.scalars(select(MerchantRule).where(MerchantRule.category_id == category_id,
                                                         MerchantRule.created_by == "llm")):
        session.delete(mr)  # a remembered Gemini answer pointing at an undone category
    for r in session.scalars(select(NoteRule).where(NoteRule.category_id == category_id, NoteRule.created_by == "gemini")):
        r.category_id, r.created_by, r.hits = fb, "rejected", 0  # marker: never propose this phrase again
    for ev in session.scalars(select(AgentEvent).where(
            AgentEvent.undo_category_id == category_id, AgentEvent.done_at.is_(None))):
        ev.done_at = utcnow()
    session.flush()
    has_tx = session.scalar(select(Transaction.id).where(Transaction.category_id == category_id).limit(1)) is not None
    has_rule = any(session.scalar(select(m.id).where(m.category_id == category_id).limit(1)) is not None
                   for m in (NoteRule, MerchantRule, Goal))  # FKs: deleting would fail on Postgres
    if cat.created_by == "gemini" and not has_tx and not has_rule:
        for t in session.scalars(select(Transaction).where(Transaction.prev_category_id == category_id)):
            t.prev_category_id = None
        for ev in session.scalars(select(AgentEvent).where(AgentEvent.undo_category_id == category_id)):
            ev.undo_category_id = None
        session.flush()
        session.delete(cat)
    else:
        cat.hidden_at = utcnow()
    session.flush()
    return restored


def hide_stale(session: Session, now: datetime) -> int:
    cutoff, n = now - STALE, 0
    for cat in session.scalars(select(Category).where(Category.created_by == "gemini", Category.hidden_at.is_(None))):
        recent_tx = session.scalar(select(Transaction.id).where(
            Transaction.category_id == cat.id, Transaction.occurred_at >= cutoff).limit(1))
        recent_rule = session.scalar(select(NoteRule.id).where(
            NoteRule.category_id == cat.id, NoteRule.last_used_at >= cutoff).limit(1))
        if recent_tx is None and recent_rule is None:
            cat.hidden_at = now
            n += 1
    return n
