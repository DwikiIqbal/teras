import datetime as dt
from typing import Literal
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, HTTPException, Query, Response, status
from pydantic import BaseModel, Field
from sqlalchemy import and_, func, or_, select
from sqlalchemy.orm import Session

from app.categorize.notes import REAL_RULES, learn_from_owner, phrase_of
from app.auth import get_app_settings, require_token
from app.categorize import normalize_counterparty
from app.categorize.service import requeue_for_note
from app.email.match import close_prompts
from app.config import Settings
from app.db import get_session
from app.transfers import link_transfer, unpair
from app.models import (Category, Goal, GoalContribution, InboxPrompt, MerchantRule, NoteRule, RawEmail,
                        RawNotification, Transaction, Wallet)
from app.summary import _utc_bounds

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])

Kind = Literal["spending", "income", "transfer", "investment"]
InvestmentType = Literal["reptile_capital", "reptile_profit", "bibit_in", "bibit_out",
                         "stockbit_in", "stockbit_out", "emas_in", "emas_out"]


class TransactionOut(BaseModel):
    id: int
    occurred_at: dt.datetime
    wallet: str
    direction: str
    amount_idr: int
    counterparty: str | None
    category: str | None
    kind: str
    investment_type: str | None
    goal_id: int | None
    source: str
    note: str | None
    to_wallet: str | None = None  # a transfer's receiving wallet (its incoming leg is not listed separately)
    to_amount_idr: int | None = None


class TxPatch(BaseModel):
    category: str | None = None
    remember: bool = True
    apply_past: bool = False
    kind: Kind | None = None
    investment_type: InvestmentType | None = None
    goal_id: int | None = None
    note: str | None = Field(default=None, max_length=500)
    other_wallet: str | None = Field(default=None, max_length=64)  # with kind "transfer": where it went / came from
    amount_idr: int | None = Field(default=None, gt=0)
    to_amount_idr: int | None = Field(default=None, gt=0)
    counterparty: str | None = Field(default=None, max_length=200)
    wallet: str | None = Field(default=None, max_length=64)
    direction: Literal["out", "in"] | None = None
    occurred_at: dt.datetime | None = None


def _out(session: Session, t: Transaction) -> TransactionOut:
    wallet = session.get(Wallet, t.wallet_id)
    category = session.get(Category, t.category_id) if t.category_id else None
    pair = session.get(Transaction, t.transfer_pair_id) if t.transfer_pair_id else None
    to_wallet = session.get(Wallet, pair.wallet_id) if pair is not None and t.direction == "out" else None
    return TransactionOut(id=t.id, occurred_at=t.occurred_at, wallet=wallet.name if wallet else "?",
                          direction=t.direction, amount_idr=t.amount_idr, counterparty=t.counterparty,
                          category=category.name if category else None, kind=t.kind,
                          investment_type=t.investment_type, goal_id=t.goal_id, source=t.source, note=t.note,
                          to_wallet=to_wallet.name if to_wallet else None,
                          to_amount_idr=pair.amount_idr if to_wallet else None)


def _like_escape(text: str) -> str:
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")


@router.get("/transactions", response_model=list[TransactionOut])
def list_transactions(from_: dt.date | None = Query(None, alias="from"), to: dt.date | None = Query(None),
                      category: str | None = None, kind: Kind | None = None,
                      q_: str | None = Query(None, alias="q", max_length=80),
                      limit: int = Query(50, ge=1, le=200), before_id: int | None = None,
                      session: Session = Depends(get_session), settings: Settings = Depends(get_app_settings)):
    tz = ZoneInfo(settings.timezone)
    # A move between own wallets is one row ("BRImo → ShopeePay"): the receiving leg rides on the sending one.
    q = select(Transaction).where(~and_(Transaction.direction == "in", Transaction.transfer_pair_id.is_not(None),
                                        Transaction.kind == "transfer"))
    if from_ is not None:
        q = q.where(Transaction.occurred_at >= _utc_bounds(from_, from_, tz)[0])
    if to is not None:
        q = q.where(Transaction.occurred_at < _utc_bounds(to, to, tz)[1])
    if category is not None:
        q = q.join(Category, Category.id == Transaction.category_id).where(Category.name == category)
    if kind is not None:
        q = q.where(Transaction.kind == kind)
    if before_id is not None and (cursor := session.get(Transaction, before_id)) is not None:
        q = q.where(or_(Transaction.occurred_at < cursor.occurred_at,
                        and_(Transaction.occurred_at == cursor.occurred_at, Transaction.id < cursor.id)))
    if q_:
        like = f"%{_like_escape(q_.lower())}%"  # a transfer's out leg keeps the destination wallet as counterparty
        q = q.where(or_(func.lower(Transaction.note).like(like, escape="\\"),
                        func.lower(Transaction.counterparty).like(like, escape="\\")))
    q = q.order_by(Transaction.occurred_at.desc(), Transaction.id.desc()).limit(limit)
    return [_out(session, t) for t in session.scalars(q)]


class NoteSuggestion(BaseModel):
    note: str
    category: str | None


@router.get("/notes/suggest", response_model=list[NoteSuggestion])
def suggest_notes(prefix: str = Query("", max_length=80), kind: Literal["spending", "income"] = "spending",
                  session: Session = Depends(get_session)):
    key = func.lower(Transaction.note)
    like = f"{_like_escape(prefix.strip().lower())}%"
    rows = session.execute(
        select(func.min(Transaction.note), func.count().label("n")).where(
            Transaction.kind == kind, Transaction.note.is_not(None), func.trim(Transaction.note) != "",
            key.like(like, escape="\\")).group_by(key).order_by(func.count().desc(), func.max(Transaction.id).desc())
        .limit(3)).all()
    out = []
    for note, _ in rows:
        phrase = phrase_of(note)
        rule = session.scalar(select(NoteRule).where(
            NoteRule.phrase == phrase, NoteRule.kind == kind, NoteRule.created_by.in_(REAL_RULES))) if phrase else None
        cat = session.get(Category, rule.category_id) if rule else None
        # A hidden category is not in the pickers, so it is never suggested either.
        out.append(NoteSuggestion(note=note, category=cat.name if cat and cat.hidden_at is None else None))
    return out


def _get(session: Session, tx_id: int) -> Transaction:
    t = session.get(Transaction, tx_id)
    if t is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Transaksi tidak ditemukan")
    return t


def _user_rule(session: Session, norm: str) -> MerchantRule:
    rule = session.scalar(select(MerchantRule).where(MerchantRule.counterparty_norm == norm))
    if rule is None:
        rule = MerchantRule(counterparty_norm=norm, created_by="user", hits=0)
        session.add(rule)
    rule.created_by = "user"  # an owner correction overrides a Gemini guess
    return rule


def _plain_kind(t: Transaction) -> str:
    return "spending" if t.direction == "out" else "income"


def _set_goal(session: Session, t: Transaction, goal_id: int | None, today: dt.date) -> None:
    for c in session.scalars(select(GoalContribution).where(GoalContribution.transaction_id == t.id)):
        session.delete(c)
    if goal_id is None:
        if t.goal_id is not None:
            t.goal_id, t.kind = None, _plain_kind(t)
        return
    if session.get(Goal, goal_id) is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Goal tidak ditemukan")
    t.goal_id, t.kind, t.investment_type, t.category_id, t.category_source = goal_id, "transfer", None, None, None
    session.add(GoalContribution(goal_id=goal_id, amount_idr=t.amount_idr, date=today, transaction_id=t.id))


def _utc(at: dt.datetime) -> dt.datetime:
    return at.astimezone(dt.timezone.utc) if at.tzinfo is not None else at.replace(tzinfo=dt.timezone.utc)


def _clear_incompatible_category(session: Session, t: Transaction) -> None:
    if t.category_id is not None:
        cat = session.get(Category, t.category_id)
        if cat is None or cat.kind != t.kind:
            t.category_id, t.category_source = None, None


@router.patch("/transactions/{tx_id}", response_model=TransactionOut)
def patch_transaction(tx_id: int, body: TxPatch, session: Session = Depends(get_session),
                      settings: Settings = Depends(get_app_settings)):
    t = _get(session, tx_id)
    if t.kind == "adjustment":
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Penyesuaian saldo tidak bisa diedit")
    sent = body.model_fields_set
    old_kind, old_amount, old_direction = t.kind, t.amount_idr, t.direction
    if "counterparty" in sent:
        t.counterparty = (body.counterparty.strip() or None) if body.counterparty is not None else None
    if body.occurred_at is not None:
        t.occurred_at = _utc(body.occurred_at)
    if body.amount_idr is not None:
        t.amount_idr = body.amount_idr
    if body.direction is not None:
        t.direction = body.direction
        if body.kind is None and t.kind in ("spending", "income"):
            t.kind = _plain_kind(t)
            _clear_incompatible_category(session, t)
    norm = normalize_counterparty(t.counterparty)
    if body.category is not None:
        cat = session.scalar(select(Category).where(Category.name == body.category))
        if cat is None:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Kategori tidak dikenal")
        cid = cat.id
        target = body.kind if body.kind in ("spending", "income") else (
            _plain_kind(t) if t.kind in ("transfer", "investment") else t.kind)
        if cat.kind != target:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Kategori tidak cocok dengan jenis transaksi")
        t.category_id, t.category_source = cid, "user"
        if t.kind in ("transfer", "investment"):
            t.kind, t.investment_type = _plain_kind(t), None
        if body.remember and norm:
            rule = _user_rule(session, norm)
            rule.category_id, rule.kind, rule.investment_type = cid, None, None
        if body.apply_past and norm:
            for other in session.scalars(select(Transaction).where(Transaction.id != t.id,
                                                                   Transaction.kind == target)):
                if normalize_counterparty(other.counterparty) == norm:
                    other.category_id, other.category_source = cid, "user"
    if body.kind is not None:
        t.kind = body.kind
        if body.kind == "spending":
            t.direction = "out"
        elif body.kind == "income":
            t.direction = "in"
        t.investment_type = body.investment_type if body.kind == "investment" else None
        if body.kind in ("transfer", "investment"):
            t.category_id, t.category_source = None, None
        else:
            _clear_incompatible_category(session, t)
        if body.kind == "investment" and body.remember and norm:
            rule = _user_rule(session, norm)
            rule.kind, rule.investment_type, rule.category_id = "investment", body.investment_type, None
    if body.category is not None and t.category_source == "user":
        learn_from_owner(session, t)  # after the kind is final, so the rule gets the right kind
    if t.transfer_pair_id is not None and (
        t.kind not in ("transfer", "investment") or (old_kind == "transfer" and t.kind != "transfer")
    ):
        unpair(session, t)
    if body.wallet is not None:
        wid = session.scalar(select(Wallet.id).where(Wallet.name == body.wallet))
        if wid is None:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Dompet tidak dikenal")
        if t.kind == "transfer":
            partner = session.get(Transaction, t.transfer_pair_id) if t.transfer_pair_id else None
            if body.other_wallet is not None and body.wallet == body.other_wallet:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Dompet asal dan tujuan harus berbeda")
            if body.other_wallet is None and partner is not None and wid == partner.wallet_id:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Dompet asal dan tujuan harus berbeda")
        t.wallet_id = wid
    if body.other_wallet is not None:
        if t.kind != "transfer":
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Dompet asal/tujuan hanya untuk pindah dompet")
        if old_kind == "transfer":
            other_wid = session.scalar(select(Wallet.id).where(Wallet.name == body.other_wallet))
            if other_wid is not None and other_wid == t.wallet_id:
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Dompet asal dan tujuan harus berbeda")
        try:
            partner = link_transfer(session, t, body.other_wallet)
        except ValueError:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Dompet tidak dikenal") from None
        close_prompts(session, partner.id)
    partner = session.get(Transaction, t.transfer_pair_id) if t.transfer_pair_id else None
    if partner is not None:
        if body.direction is not None and t.direction != old_direction:
            partner.direction = "in" if t.direction == "out" else "out"
        if body.occurred_at is not None:
            partner.occurred_at = t.occurred_at
        if body.to_amount_idr is not None:
            if t.direction == "out":
                partner.amount_idr = body.to_amount_idr
            else:
                t.amount_idr = body.to_amount_idr
        elif body.amount_idr is not None and partner.amount_idr == old_amount:
            partner.amount_idr = body.amount_idr
    elif body.to_amount_idr is not None:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Nominal tujuan hanya untuk transfer berpasangan")
    if "goal_id" in sent:
        today = _utc(t.occurred_at).astimezone(ZoneInfo(settings.timezone)).date()
        _set_goal(session, t, body.goal_id, today)
    elif t.goal_id is not None and (body.amount_idr is not None or body.occurred_at is not None):
        today = _utc(t.occurred_at).astimezone(ZoneInfo(settings.timezone)).date()
        for c in session.scalars(select(GoalContribution).where(GoalContribution.transaction_id == t.id)):
            c.amount_idr = t.amount_idr
            if body.occurred_at is not None:
                c.date = today
    if "note" in sent:
        t.note = body.note
        requeue_for_note(t)
        close_prompts(session, t.id)
    session.commit()
    return _out(session, t)


class CategoryOut(BaseModel):
    id: int
    created_by: str
    name: str
    colour_token: str
    icon: str
    kind: str


@router.get("/categories", response_model=list[CategoryOut])
def list_categories(kind: Literal["spending", "income"] | None = None, session: Session = Depends(get_session)):
    q = select(Category).where(Category.hidden_at.is_(None)).order_by(Category.id)
    if kind is not None:
        q = q.where(Category.kind == kind)
    return [CategoryOut(id=c.id, created_by=c.created_by, name=c.name, colour_token=c.colour_token,
                        icon=c.icon, kind=c.kind) for c in session.scalars(q)]


@router.post("/categories/{category_id}/undo")
def undo_new_category(category_id: int, session: Session = Depends(get_session)):
    from app.categorize.autocat import undo_category

    cat = session.get(Category, category_id)
    if cat is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Kategori tidak ditemukan")
    if cat.created_by != "gemini":
        raise HTTPException(status.HTTP_409_CONFLICT, "Hanya kategori buatan Gemini yang bisa dibatalkan")
    restored = undo_category(session, category_id)
    session.commit()
    return {"restored": restored}


def remove_transaction(session: Session, t: Transaction) -> None:
    """Delete any row the owner rejects, a doubled notification/Gmail row too. Raw rows that pointed at it become
    ignored so nothing re-creates it; a typed transfer goes with its manual pair, any other pair is unpaired."""
    if t.kind == "adjustment":
        raise ValueError("Penyesuaian saldo diatur dari Aset, tidak bisa dihapus")
    pair = session.get(Transaction, t.transfer_pair_id) if t.transfer_pair_id else None
    legs = [t]
    if t.kind == "transfer" and t.source == "manual" and pair is not None and pair.source == "manual":
        legs.append(pair)  # a typed transfer is one action: both sides go together
    elif pair is not None:
        unpair(session, t)
    for leg in legs:
        for model in (GoalContribution, InboxPrompt):
            for row in session.scalars(select(model).where(model.transaction_id == leg.id)):
                session.delete(row)
        for model in (RawNotification, RawEmail):
            for row in session.scalars(select(model).where(model.transaction_id == leg.id)):
                row.status, row.transaction_id = "ignored", None
        session.delete(leg)


@router.delete("/transactions/{tx_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_transaction(tx_id: int, session: Session = Depends(get_session)):
    try:
        remove_transaction(session, _get(session, tx_id))
    except ValueError as e:
        raise HTTPException(status.HTTP_409_CONFLICT, str(e))
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
