import datetime as dt
from datetime import datetime, time, timezone
from typing import Literal
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.categorize.notes import learn_from_owner
from app.auth import get_app_settings, require_token
from app.categorize import categorize
from app.config import Settings
from app.db import get_session
from app.ingest import llm_enabled
from app.models import BibitSnapshot, Category, Goal, GoalContribution, ReptileEntry, Transaction, Wallet
from app.quickentry import parse_quick_entry
from app.routers.tasks import get_now

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])

NO_AMOUNT = "Nominal tidak terbaca"
REPTILE_TYPES = {"reptile_stock": "stock_value", "reptile_cash_capital": "cash_capital",
                 "reptile_cash_profit": "cash_profit"}


class EntryIn(BaseModel):
    type: Literal["cash", "bibit_snapshot", "reptile_stock", "reptile_cash_capital", "reptile_cash_profit",
                  "goal_contribution", "transfer"]
    text: str | None = Field(default=None, max_length=500)
    amount_idr: int | None = Field(default=None, gt=0)
    direction: Literal["out", "in"] | None = None
    date: dt.date | None = None
    goal_id: int | None = None
    note: str | None = Field(default=None, max_length=500)
    wallet: str | None = Field(default=None, max_length=64)  # default Tunai
    category: str | None = Field(default=None, max_length=64)
    from_wallet: str | None = Field(default=None, max_length=64)
    to_wallet: str | None = Field(default=None, max_length=64)


class EntryOut(BaseModel):
    id: int
    type: str


def _need_amount(body: EntryIn) -> int:
    if body.amount_idr is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, NO_AMOUNT)
    return body.amount_idr


WRONG_KIND = "Kategori tidak cocok dengan jenis transaksi"
PICKABLE = ("bank", "ewallet", "cash")


def _wallet_id(session: Session, name: str | None) -> int:
    """An own bank/e-wallet/cash wallet by name (never Gmail or an investment app)."""
    wid = session.scalar(select(Wallet.id).where(Wallet.name == (name or "Tunai"), Wallet.kind.in_(PICKABLE)))
    if wid is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Dompet tidak dikenal")
    return wid


def _occurred(body: EntryIn, now: datetime, tz: str) -> datetime:
    return now if body.date is None else datetime.combine(body.date, time(12), ZoneInfo(tz)).astimezone(timezone.utc)


def _transfer(session: Session, body: EntryIn, now: datetime, tz: str) -> Transaction:
    if not body.from_wallet or not body.to_wallet or body.from_wallet == body.to_wallet:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Dompet asal dan tujuan harus berbeda")
    src, dst = _wallet_id(session, body.from_wallet), _wallet_id(session, body.to_wallet)
    amount, at = _need_amount(body), _occurred(body, now, tz)
    out = Transaction(wallet_id=src, direction="out", amount_idr=amount, counterparty=body.to_wallet, kind="transfer",
                      occurred_at=at, source="manual", note=body.note)
    leg = Transaction(wallet_id=dst, direction="in", amount_idr=amount, counterparty=body.from_wallet, kind="transfer",
                      occurred_at=at, source="manual", note=body.note)
    session.add_all([out, leg])
    session.flush()
    out.transfer_pair_id, leg.transfer_pair_id = leg.id, out.id
    return out


def _cash(session: Session, body: EntryIn, now: datetime, tz: str) -> Transaction:
    hint = None
    if body.text and body.text.strip():
        q = parse_quick_entry(body.text)
        if q is None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, NO_AMOUNT)
        amount, direction, note, hint = q.amount_idr, q.direction, q.note or None, q.category_hint
    else:
        amount, direction, note = _need_amount(body), body.direction or "out", body.note
    occurred = _occurred(body, now, tz)
    kind = "spending" if direction == "out" else "income"
    chosen = None
    if body.category:
        chosen = session.scalar(select(Category).where(Category.name == body.category))
        if chosen is None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Kategori tidak dikenal")
        if chosen.kind != kind:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, WRONG_KIND)
    wallet_id = _wallet_id(session, body.wallet)
    tx = Transaction(wallet_id=wallet_id, direction=direction, amount_idr=amount, counterparty=note,
                     kind="spending" if direction == "out" else "income", occurred_at=occurred, source="manual",
                     note=note)
    session.add(tx)
    session.flush()
    hinted = session.scalar(select(Category).where(Category.name == hint, Category.kind == kind)) if hint else None
    if chosen is not None:
        tx.category_id, tx.category_source = chosen.id, "user"
        learn_from_owner(session, tx)
    elif hinted is not None:
        tx.category_id = hinted.id
        tx.category_source = "keyword"
    else:
        categorize(session, tx, None, llm_enabled(session))
    return tx


@router.post("/entries", response_model=EntryOut)
def post_entry(body: EntryIn, session: Session = Depends(get_session), now: datetime = Depends(get_now),
               settings: Settings = Depends(get_app_settings)):
    day = body.date or now.astimezone(ZoneInfo(settings.timezone)).date()
    if body.type == "cash":
        obj = _cash(session, body, now, settings.timezone)
    elif body.type == "transfer":
        obj = _transfer(session, body, now, settings.timezone)
    elif body.type == "bibit_snapshot":
        obj = BibitSnapshot(date=day, balance_idr=_need_amount(body))
    elif body.type in REPTILE_TYPES:
        obj = ReptileEntry(date=day, type=REPTILE_TYPES[body.type], amount_idr=_need_amount(body), note=body.note)
    else:
        if body.goal_id is None or session.get(Goal, body.goal_id) is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Goal tidak ditemukan")
        obj = GoalContribution(goal_id=body.goal_id, amount_idr=_need_amount(body), date=day, note=body.note)
    session.add(obj)
    session.commit()
    return EntryOut(id=obj.id, type=body.type)
