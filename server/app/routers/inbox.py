"""Gmail-only transactions and Hermes proactive events polled by the app (spec §6/§7/§8)."""
import datetime as dt
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Response, status
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.auth import require_token
from app.db import get_session
from app.models import AgentEvent, InboxPrompt, Transaction, utcnow
from app.money import format_rupiah

INBOX_DAYS = dt.timedelta(days=7)  # an older prompt is no longer worth a notification
router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])


class InboxItem(BaseModel):
    id: int
    kind: Literal["gmail", "hermes"] = "gmail"
    transaction_id: int | None = None
    summary_line: str
    body: str | None = None
    undo_category_id: int | None = None
    created_at: dt.datetime


def _as_utc(value: dt.datetime) -> dt.datetime:
    if value.tzinfo is None:
        return value.replace(tzinfo=dt.timezone.utc)
    return value.astimezone(dt.timezone.utc)


def summary_line(tx: Transaction) -> str:
    """'−Rp45.000 · Tokopedia' (U+2212 minus like the app), '+Rp…' for money in."""
    sign = "+" if tx.direction == "in" else "−"
    return " · ".join(x for x in (sign + format_rupiah(tx.amount_idr), tx.counterparty) if x)


@router.get("/inbox", response_model=list[InboxItem])
def list_inbox(session: Session = Depends(get_session)):
    cutoff = utcnow() - INBOX_DAYS
    prompts = session.execute(
        select(InboxPrompt, Transaction)
        .join(Transaction, Transaction.id == InboxPrompt.transaction_id)
        .where(InboxPrompt.done_at.is_(None), InboxPrompt.created_at >= cutoff)
    ).all()
    events = session.scalars(
        select(AgentEvent).where(AgentEvent.done_at.is_(None), AgentEvent.created_at >= cutoff)
    ).all()

    items: list[InboxItem] = [
        InboxItem(
            id=p.id,
            kind="gmail",
            transaction_id=t.id,
            summary_line=summary_line(t),
            body=None,
            created_at=p.created_at,
        )
        for p, t in prompts
    ]
    items.extend(
        InboxItem(
            id=ev.id,
            kind="hermes",
            transaction_id=None,
            summary_line=ev.title,
            body=ev.body,
            undo_category_id=ev.undo_category_id,
            created_at=ev.created_at,
        )
        for ev in events
    )
    items.sort(key=lambda item: (_as_utc(item.created_at), item.id), reverse=True)
    return items


@router.post("/inbox/{prompt_id}/done", status_code=status.HTTP_204_NO_CONTENT)
def done_inbox(prompt_id: int, session: Session = Depends(get_session)):
    p = session.get(InboxPrompt, prompt_id)
    if p is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Item tidak ditemukan")
    if p.done_at is None:
        p.done_at = utcnow()
        session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post("/inbox/hermes/{event_id}/done", status_code=status.HTTP_204_NO_CONTENT)
def done_hermes_event(event_id: int, session: Session = Depends(get_session)):
    ev = session.get(AgentEvent, event_id)
    if ev is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Item tidak ditemukan")
    if ev.done_at is None:
        ev.done_at = utcnow()
        session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
