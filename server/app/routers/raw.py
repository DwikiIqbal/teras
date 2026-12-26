from datetime import datetime, timedelta, timezone

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.sensitive import is_one_time_code
from app.auth import require_token
from app.db import get_session
from app.ingest import apply_choice, apply_note, ingest_rows
from app.models import RawNotification
from app.schemas import ChoiceIn, ChoiceOut, RawBatchIn, RawBatchOut, RawCountOut, RawIn, RawNoteIn, RawNoteOut

router = APIRouter(prefix="/v1/raw-notifications", dependencies=[Depends(require_token)])

# Android re-posts an updated notification with the same key and a fresh postTime. The same key with
# identical text inside this window is that re-post, not a new event (same window as spec §6.7 dedup).
REPOST_WINDOW = timedelta(minutes=3)


def _clean(s: str | None) -> str | None:
    # PostgreSQL text cannot store U+0000; replace it so one odd notification can't fail a whole batch.
    return None if s is None else s.replace("\x00", "�")


class _Item:
    __slots__ = ("package", "key", "title", "text", "big_text", "posted", "user_note")

    def __init__(self, raw: RawIn):
        self.package = _clean(raw.package)
        self.key = _clean(raw.notification_key)
        self.title = _clean(raw.title)
        self.text = _clean(raw.text)
        self.big_text = _clean(raw.big_text)
        self.posted: datetime = raw.posted_at.astimezone(timezone.utc)
        cleaned_note = _clean(raw.user_note)
        stripped_note = cleaned_note.strip() if cleaned_note is not None else ""
        self.user_note = stripped_note or None

    def same_content(self, other: "_Item") -> bool:
        return (self.package, self.key, self.title, self.text, self.big_text) == (
            other.package, other.key, other.title, other.text, other.big_text)

    def is_duplicate_of(self, other: "_Item") -> bool:
        if (self.package, self.key, self.posted) == (other.package, other.key, other.posted):
            return True
        return self.same_content(other) and abs(self.posted - other.posted) <= REPOST_WINDOW


def _find_exact(session: Session, pkg: str | None, key: str | None, posted: datetime) -> RawNotification | None:
    return session.scalar(
        select(RawNotification)
        .where(
            RawNotification.package == pkg,
            RawNotification.notification_key == key,
            RawNotification.posted_at == posted,
        )
        .limit(1)
    )


def _find_existing(session: Session, it: _Item) -> RawNotification | None:
    if (row := _find_exact(session, it.package, it.key, it.posted)) is not None:
        return row
    big = RawNotification.big_text.is_(None) if it.big_text is None else RawNotification.big_text == it.big_text
    repost = (
        select(RawNotification)
        .where(
            RawNotification.package == it.package,
            RawNotification.notification_key == it.key,
            RawNotification.title == it.title,
            RawNotification.text == it.text,
            big,
            RawNotification.posted_at >= it.posted - REPOST_WINDOW,
            RawNotification.posted_at <= it.posted + REPOST_WINDOW,
        )
        .order_by(RawNotification.posted_at.desc(), RawNotification.id.desc())
    )
    return session.scalar(repost.limit(1))


def _store(session: Session, batch: RawBatchIn) -> RawBatchOut:
    accepted = duplicates = 0
    kept: list[tuple[_Item, RawNotification]] = []
    for raw in batch.items:
        it = _Item(raw)
        if is_one_time_code(it.title, it.text, it.big_text):
            continue  # OTP: neither stored nor counted (the phone drops these too)
        existing = next((row for k, row in kept if it.is_duplicate_of(k)), None)
        if existing is None:
            existing = _find_existing(session, it)
        if existing is not None:
            if it.user_note is not None and existing.user_note is None:
                existing.user_note = it.user_note
            duplicates += 1
            continue
        row = RawNotification(
            package=it.package,
            notification_key=it.key,
            title=it.title,
            text=it.text,
            big_text=it.big_text,
            posted_at=it.posted,
            user_note=it.user_note,
        )
        kept.append((it, row))
        session.add(row)
        accepted += 1
    session.commit()
    ingest_rows(session, [row for _, row in kept])
    return RawBatchOut(accepted=accepted, duplicates=duplicates)


@router.post("", response_model=RawBatchOut)
def post_raw(batch: RawBatchIn, session: Session = Depends(get_session)) -> RawBatchOut:
    try:
        return _store(session, batch)
    except IntegrityError:
        # A concurrent request inserted some of the same rows; recount against the DB.
        session.rollback()
        return _store(session, batch)


def _locate(session: Session, package: str, notification_key: str, posted_at: datetime) -> RawNotification:
    pkg = _clean(package)
    key = _clean(notification_key)
    posted = posted_at.astimezone(timezone.utc)
    row = _find_exact(session, pkg, key, posted)
    if row is None:
        row = session.scalar(
            select(RawNotification)
            .where(
                RawNotification.package == pkg,
                RawNotification.notification_key == key,
                RawNotification.posted_at >= posted - REPOST_WINDOW,
                RawNotification.posted_at <= posted + REPOST_WINDOW,
            )
            .order_by(RawNotification.posted_at.desc(), RawNotification.id.desc())
            .limit(1)
        )
    if row is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="raw notification not found")
    return row


@router.post("/choice", response_model=ChoiceOut)
def post_choice(body: ChoiceIn, session: Session = Depends(get_session)) -> ChoiceOut:
    row = _locate(session, body.package, body.notification_key, body.posted_at)
    row.user_kind, row.user_category = body.kind, body.category
    row.user_target_wallet, row.user_amount_idr = body.target_wallet, body.amount_idr
    if body.note and body.note.strip():
        row.user_note = _clean(body.note.strip())
    tx = apply_choice(session, row)
    out = ChoiceOut(raw_id=row.id, transaction_id=tx.id if tx else None)
    session.commit()
    return out


@router.post("/note", response_model=RawNoteOut)
def post_note(body: RawNoteIn, session: Session = Depends(get_session)) -> RawNoteOut:
    row = _locate(session, body.package, body.notification_key, body.posted_at)
    row.user_note = _clean(body.user_note.strip())
    apply_note(session, row)
    raw_id = row.id
    session.commit()
    return RawNoteOut(updated=True, raw_id=raw_id)


@router.get("/count", response_model=RawCountOut)
def count_raw(session: Session = Depends(get_session)) -> RawCountOut:
    rows = session.execute(
        select(RawNotification.package, func.count()).group_by(RawNotification.package)
    ).all()
    by_package = {pkg: n for pkg, n in rows}
    return RawCountOut(total=sum(by_package.values()), by_package=by_package)
