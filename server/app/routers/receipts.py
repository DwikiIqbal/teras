"""Receipt vision parsing and deduplicated receipt entry save endpoints (spec §5.1)."""
import datetime as dt
from typing import Literal
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, File, HTTPException, Request, UploadFile, status
from fastapi.concurrency import run_in_threadpool
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.auth import get_app_settings, require_token
from app.config import Settings
from app.db import get_session
from app.ingest import DEDUP_WINDOW, after_create
from app.models import Category, Transaction, Wallet
from app.receipts import ALLOWED_IMAGE_TYPES, MAX_RECEIPT_BYTES, ReceiptParseOut, parse_receipt_image
from app.routers.tasks import get_now
from app.transfers import detect_transfer, link_transfer

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])

DEDUP_SOURCES = ("notification", "gmail", "receipt")


class ReceiptSaveIn(BaseModel):
    wallet: str = Field(..., max_length=64)
    direction: Literal["out", "in"] = "out"
    kind: Literal["spending", "income", "transfer"] = "spending"
    target_wallet: str | None = Field(default=None, max_length=64)
    amount_idr: int = Field(..., gt=0)
    counterparty: str | None = Field(default=None, max_length=200)
    category: str | None = Field(default=None, max_length=64)
    occurred_at: dt.datetime | None = None
    note: str | None = Field(default=None, max_length=500)


class ReceiptSaveOut(BaseModel):
    id: int
    deduplicated: bool


def _normalize_utc(value: dt.datetime | None, now: dt.datetime, tz_name: str) -> dt.datetime:
    if value is None:
        return now
    if value.tzinfo is None:
        return value.replace(tzinfo=ZoneInfo(tz_name)).astimezone(dt.timezone.utc)
    return value.astimezone(dt.timezone.utc)


def _clean_text(value: str | None, limit: int) -> str | None:
    if value is None:
        return None
    stripped = value.strip()
    return stripped[:limit] if stripped else None


@router.post("/receipts/parse", response_model=ReceiptParseOut)
async def parse_receipt(
    request: Request,
    image: UploadFile = File(...),
    settings: Settings = Depends(get_app_settings),
):
    content_type = (image.content_type or "").split(";")[0].strip().lower()
    if content_type not in ALLOWED_IMAGE_TYPES:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "File harus berupa gambar (JPEG/PNG/WebP)")

    data = await image.read(MAX_RECEIPT_BYTES + 1)
    if len(data) > MAX_RECEIPT_BYTES:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, "Gambar terlalu besar (maks 5 MB)")
    if not data:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Gambar kosong")

    injected_http = getattr(request.app.state, "receipt_http", None) or getattr(request.app.state, "llm_http", None)
    return await run_in_threadpool(parse_receipt_image, data, content_type, settings, injected_http)


@router.post("/entries/receipt", response_model=ReceiptSaveOut)
def save_receipt_entry(
    body: ReceiptSaveIn,
    session: Session = Depends(get_session),
    now: dt.datetime = Depends(get_now),
    settings: Settings = Depends(get_app_settings),
):
    wallet = session.scalar(select(Wallet).where(Wallet.name == body.wallet))
    if wallet is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Dompet tidak dikenal")

    occurred_at = _normalize_utc(body.occurred_at, now, settings.timezone)
    counterparty = _clean_text(body.counterparty, 200)
    note = _clean_text(body.note, 500)

    dup = session.scalar(
        select(Transaction)
        .where(
            Transaction.wallet_id == wallet.id,
            Transaction.direction == body.direction,
            Transaction.amount_idr == body.amount_idr,
            Transaction.source.in_(DEDUP_SOURCES),
            Transaction.occurred_at >= occurred_at - DEDUP_WINDOW,
            Transaction.occurred_at <= occurred_at + DEDUP_WINDOW,
        )
        .order_by(Transaction.id)
        .limit(1)
    )
    if dup is not None:
        if not (dup.counterparty or "").strip() and counterparty:
            dup.counterparty = counterparty
        if not (dup.note or "").strip() and note:
            dup.note = note
        session.commit()
        return ReceiptSaveOut(id=dup.id, deduplicated=True)

    chosen_cat: Category | None = None
    if body.category and body.kind != "transfer":
        chosen_cat = session.scalar(select(Category).where(Category.name == body.category))
        if chosen_cat is None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Kategori tidak dikenal")
        if chosen_cat.kind != body.kind:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Kategori tidak cocok dengan jenis transaksi")

    tx = Transaction(
        wallet_id=wallet.id,
        direction=body.direction,
        amount_idr=body.amount_idr,
        counterparty=counterparty,
        kind=body.kind,
        occurred_at=occurred_at,
        source="receipt",
        note=note,
        confirmed=True,
    )
    session.add(tx)
    session.flush()

    if body.kind == "transfer":
        if body.target_wallet:
            try:
                link_transfer(session, tx, body.target_wallet)
            except ValueError:
                session.rollback()
                raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Dompet tujuan tidak valid") from None
        else:
            detect_transfer(session, tx)
            tx.kind = "transfer"
            tx.category_id = None
            tx.category_source = None
    else:
        after_create(session, tx, None)
        if chosen_cat is not None and tx.kind in ("spending", "income"):
            tx.category_id = chosen_cat.id
            tx.category_source = "user"

    session.commit()
    return ReceiptSaveOut(id=tx.id, deduplicated=False)
