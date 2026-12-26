import datetime as dt
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.categorize.notes import learn_from_owner
from app.auth import require_token
from app.categorize import categorize
from app.db import get_session
from app.ingest import KIND_BY_DIRECTION, close_twins, llm_enabled
from app.email.match import _gmail_wallet_id, _label_foreign, phone_row_for_amount
from app.models import WALLET_BY_PACKAGE, AppSetting, Category, RawEmail, RawNotification, Transaction, Wallet
from app.transfers import detect_transfer

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])


class ReviewItem(BaseModel):
    id: int
    source: Literal["notification", "email"] = "notification"
    package: str  # the sender address for email items
    title: str
    text: str
    big_text: str | None
    posted_at: dt.datetime


class ReviewAction(BaseModel):
    action: Literal["ignore", "transaction"]
    direction: Literal["out", "in"] | None = None
    amount_idr: int | None = Field(default=None, gt=0)
    counterparty: str | None = Field(default=None, max_length=255)
    category: str | None = None


class SettingsBody(BaseModel):
    llm_enabled: bool
    budget_monthly_idr: int | None = Field(default=None, ge=0)


@router.get("/review", response_model=list[ReviewItem])
def list_review(session: Session = Depends(get_session)):
    rows = session.scalars(select(RawNotification).where(RawNotification.status == "needs_review")
                           .order_by(RawNotification.posted_at.desc(), RawNotification.id.desc()))
    items = [ReviewItem(id=r.id, package=r.package, title=r.title, text=r.text, big_text=r.big_text,
                        posted_at=r.posted_at) for r in rows]
    emails = session.scalars(select(RawEmail).where(RawEmail.status == "needs_review"))
    items += [ReviewItem(id=e.id, source="email", package=e.sender, title=e.subject, text=e.text_body[:300],
                         big_text=None, posted_at=e.received_at) for e in emails]
    return sorted(items, key=lambda i: i.posted_at, reverse=True)


@router.get("/review/dismissed", response_model=list[ReviewItem])
def list_dismissed(session: Session = Depends(get_session)):
    """What Gemini removed from Perlu Dicek in the last 7 days, so the owner can take it back."""
    since = dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=7)
    rows = session.scalars(select(RawNotification).where(RawNotification.triage == "info",
                                                         RawNotification.triaged_at >= since)
                           .order_by(RawNotification.posted_at.desc(), RawNotification.id.desc()))
    return [ReviewItem(id=r.id, package=r.package, title=r.title, text=r.text, big_text=r.big_text,
                       posted_at=r.posted_at) for r in rows]


@router.post("/review/{raw_id}/restore")
def restore_review(raw_id: int, session: Session = Depends(get_session)):
    raw = session.get(RawNotification, raw_id, with_for_update=True)
    if raw is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Notifikasi tidak ditemukan")
    if raw.triage != "info":
        raise HTTPException(status.HTTP_409_CONFLICT, "Notifikasi ini tidak disingkirkan Gemini")
    raw.status, raw.triage = "needs_review", "ragu"
    session.commit()
    return {"id": raw.id, "status": raw.status}


@router.post("/review/{raw_id}")
def resolve_review(raw_id: int, body: ReviewAction, session: Session = Depends(get_session)):
    # Row lock: four taps that arrive together must not each see "needs_review" and add a transaction.
    raw = session.get(RawNotification, raw_id, with_for_update=True)
    if raw is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Notifikasi tidak ditemukan")
    if raw.status != "needs_review":
        # Already handled (double tap, retry after a slow reply): answer with what happened, add nothing.
        return {"id": raw.id, "status": raw.status, "transaction_id": raw.transaction_id}
    if body.action == "ignore":
        raw.status = "ignored"
        session.commit()
        return {"id": raw.id, "status": raw.status, "transaction_id": None}
    if body.direction is None or body.amount_idr is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Nominal dan arah wajib diisi")
    wallet_name = WALLET_BY_PACKAGE.get(raw.package, "Tunai")
    wallet_id = session.scalar(select(Wallet.id).where(Wallet.name == wallet_name))
    tx = Transaction(wallet_id=wallet_id, direction=body.direction, amount_idr=body.amount_idr,
                     counterparty=(body.counterparty or "").strip() or None, kind=KIND_BY_DIRECTION[body.direction],
                     occurred_at=raw.posted_at, source="notification", note=raw.user_note)
    session.add(tx)
    session.flush()
    detect_transfer(session, tx)
    if body.category is not None and tx.kind in ("spending", "income"):
        cid = session.scalar(select(Category.id).where(Category.name == body.category))
        if cid is None:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Kategori tidak dikenal")
        tx.category_id, tx.category_source = cid, "user"
        learn_from_owner(session, tx)
    else:
        categorize(session, tx, None, llm_enabled(session))
    raw.status, raw.transaction_id = "parsed", tx.id
    close_twins(session, raw)
    session.commit()
    return {"id": raw.id, "status": raw.status, "transaction_id": tx.id}


@router.post("/review/email/{email_id}")
def resolve_email(email_id: int, body: ReviewAction, session: Session = Depends(get_session)):
    """An email the parser could not settle (e.g. USD without a bank leg): the owner types the IDR amount."""
    e = session.get(RawEmail, email_id, with_for_update=True)
    if e is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Email tidak ditemukan")
    if e.status != "needs_review":
        return {"id": e.id, "status": e.status, "transaction_id": e.transaction_id}
    if body.action == "ignore":
        e.status = "ignored"
        session.commit()
        return {"id": e.id, "status": e.status, "transaction_id": None}
    if body.direction is None or body.amount_idr is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Nominal dan arah wajib diisi")
    if e.original_currency and (bank := phone_row_for_amount(session, e, body.direction, body.amount_idr)):
        _label_foreign(e, bank)  # the bank leg is already counted; never a second row
        session.commit()
        return {"id": e.id, "status": e.status, "transaction_id": bank.id}
    note = (f"{e.original_currency} {e.original_amount_minor / 100:.2f}"
            if e.original_currency and e.original_amount_minor is not None else None)
    tx = Transaction(wallet_id=_gmail_wallet_id(session), direction=body.direction, amount_idr=body.amount_idr,
                     counterparty=(body.counterparty or "").strip() or None, kind=KIND_BY_DIRECTION[body.direction],
                     occurred_at=e.received_at, source="gmail", note=note)
    session.add(tx)
    session.flush()
    if body.category is not None:
        cid = session.scalar(select(Category.id).where(Category.name == body.category))
        if cid is None:
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Kategori tidak dikenal")
        tx.category_id, tx.category_source = cid, "user"
        learn_from_owner(session, tx)
    else:
        categorize(session, tx, None, llm_enabled(session))
    e.status, e.transaction_id = "parsed", tx.id
    session.commit()
    return {"id": e.id, "status": e.status, "transaction_id": tx.id}


@router.get("/settings", response_model=SettingsBody)
def get_app_owner_settings(session: Session = Depends(get_session)):
    row = session.get(AppSetting, 1)
    return SettingsBody(llm_enabled=llm_enabled(session), budget_monthly_idr=row.budget_monthly_idr if row else None)


@router.put("/settings", response_model=SettingsBody)
def put_app_owner_settings(body: SettingsBody, session: Session = Depends(get_session)):
    row = session.get(AppSetting, 1)
    if row is None:
        row = AppSetting(id=1)
        session.add(row)
    row.llm_enabled = body.llm_enabled
    if "budget_monthly_idr" in body.model_fields_set:  # an older app sends only llm_enabled
        row.budget_monthly_idr = body.budget_monthly_idr or None
    session.commit()
    return SettingsBody(llm_enabled=row.llm_enabled, budget_monthly_idr=row.budget_monthly_idr)
