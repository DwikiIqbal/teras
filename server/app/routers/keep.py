"""Google Keep notes cache & sync endpoints (/v1/keep/*)."""
from datetime import datetime
import json

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response, status
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.auth import get_app_settings, require_token
from app.config import Settings
from app.db import get_session
from app.keep.sync import sync_keep
from app.models import KeepNote, ServiceHeartbeat, utcnow

router = APIRouter(prefix="/v1/keep", dependencies=[Depends(require_token)])


class ChecklistItem(BaseModel):
    text: str
    checked: bool = False


class KeepNoteOut(BaseModel):
    id: int
    keep_id: str | None
    title: str
    body: str
    list_items: list[ChecklistItem] | None
    color: str
    pinned: bool
    archived: bool
    labels: list[str]
    has_attachments: bool
    updated_at: datetime
    dirty: bool


class KeepNoteCreate(BaseModel):
    title: str = ""
    body: str = ""
    list_items: list[ChecklistItem] | None = None
    color: str = "DEFAULT"
    pinned: bool = False
    labels: list[str] = Field(default_factory=list)


class KeepNotePatch(BaseModel):
    title: str | None = None
    body: str | None = None
    list_items: list[ChecklistItem] | None = None
    color: str | None = None
    pinned: bool | None = None
    archived: bool | None = None
    labels: list[str] | None = None


class KeepStatusOut(BaseModel):
    configured: bool
    last_ok_at: datetime | None
    last_error_at: datetime | None
    last_error: str | None


class KeepSyncOut(BaseModel):
    ok: bool
    pulled: int
    pushed: int
    error: str | None


def _parse_list_items(raw: str | None) -> list[ChecklistItem] | None:
    if raw is None:
        return None
    try:
        data = json.loads(raw)
    except (ValueError, TypeError):
        return None
    if not isinstance(data, list):
        return None
    return [ChecklistItem(text=str(it.get("text", "")), checked=bool(it.get("checked", False))) for it in data if isinstance(it, dict)]


def _parse_labels(raw: str | None) -> list[str]:
    if not raw:
        return []
    try:
        data = json.loads(raw)
    except (ValueError, TypeError):
        return []
    return [str(x) for x in data] if isinstance(data, list) else []


def _to_out(row: KeepNote) -> KeepNoteOut:
    return KeepNoteOut(
        id=row.id,
        keep_id=row.keep_id,
        title=row.title,
        body=row.body,
        list_items=_parse_list_items(row.list_items_json),
        color=row.color,
        pinned=row.pinned,
        archived=row.archived,
        labels=_parse_labels(row.labels_json),
        has_attachments=row.has_attachments,
        updated_at=row.updated_at,
        dirty=row.dirty,
    )


@router.get("/notes", response_model=list[KeepNoteOut])
def list_notes(
    archived: bool = Query(False),
    label: str = Query(""),
    q: str = Query(""),
    session: Session = Depends(get_session),
) -> list[KeepNoteOut]:
    stmt = (
        select(KeepNote)
        .where(KeepNote.deleted.is_(False), KeepNote.archived.is_(archived))
        .order_by(KeepNote.pinned.desc(), KeepNote.updated_at.desc(), KeepNote.id.desc())
    )
    rows = list(session.scalars(stmt))
    label_needle = label.strip().lower()
    q_needle = q.strip().lower()

    results: list[KeepNoteOut] = []
    for row in rows:
        out = _to_out(row)
        if label_needle and label_needle not in [lbl.lower() for lbl in out.labels]:
            continue
        if q_needle:
            haystack = [out.title.lower(), out.body.lower()]
            if out.list_items:
                haystack.extend(it.text.lower() for it in out.list_items)
            if not any(q_needle in part for part in haystack):
                continue
        results.append(out)
    return results


@router.post("/notes", response_model=KeepNoteOut)
def create_note(body: KeepNoteCreate, session: Session = Depends(get_session)) -> KeepNoteOut:
    list_items_json = (
        json.dumps([it.model_dump() for it in body.list_items])
        if body.list_items is not None
        else None
    )
    row = KeepNote(
        keep_id=None,
        title=body.title,
        body=body.body,
        list_items_json=list_items_json,
        color=body.color,
        pinned=body.pinned,
        archived=False,
        labels_json=json.dumps(body.labels),
        has_attachments=False,
        updated_at=utcnow(),
        dirty=True,
        deleted=False,
    )
    session.add(row)
    session.commit()
    session.refresh(row)
    return _to_out(row)


@router.patch("/notes/{note_id}", response_model=KeepNoteOut)
def patch_note(note_id: int, body: KeepNotePatch, session: Session = Depends(get_session)) -> KeepNoteOut:
    row = session.get(KeepNote, note_id)
    if row is None or row.deleted:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Catatan tidak ditemukan")

    sent = body.model_fields_set
    if "title" in sent and body.title is not None:
        row.title = body.title
    if "body" in sent and body.body is not None:
        row.body = body.body
    if "list_items" in sent:
        row.list_items_json = (
            json.dumps([it.model_dump() for it in body.list_items])
            if body.list_items is not None
            else None
        )
    if "color" in sent and body.color is not None:
        row.color = body.color
    if "pinned" in sent and body.pinned is not None:
        row.pinned = body.pinned
    if "archived" in sent and body.archived is not None:
        row.archived = body.archived
    if "labels" in sent and body.labels is not None:
        row.labels_json = json.dumps(body.labels)

    row.dirty = True
    row.updated_at = utcnow()
    session.commit()
    session.refresh(row)
    return _to_out(row)


@router.delete("/notes/{note_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_note(note_id: int, session: Session = Depends(get_session)) -> Response:
    row = session.get(KeepNote, note_id)
    if row is None or row.deleted:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Catatan tidak ditemukan")
    row.deleted = True
    row.dirty = True
    row.updated_at = utcnow()
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/status", response_model=KeepStatusOut)
def keep_status(
    session: Session = Depends(get_session),
    settings: Settings = Depends(get_app_settings),
) -> KeepStatusOut:
    hb = session.get(ServiceHeartbeat, "keep")
    return KeepStatusOut(
        configured=bool(settings.keep_email and settings.keep_master_token),
        last_ok_at=hb.last_ok_at if hb else None,
        last_error_at=hb.last_error_at if hb else None,
        last_error=hb.last_error if hb else None,
    )


@router.post("/sync", response_model=KeepSyncOut)
def trigger_sync(
    request: Request,
    session: Session = Depends(get_session),
    settings: Settings = Depends(get_app_settings),
) -> KeepSyncOut:
    client_factory = getattr(request.app.state, "keep_client_factory", None)
    result = sync_keep(session, settings, client_factory=client_factory)
    return KeepSyncOut(ok=result.ok, pulled=result.pulled, pushed=result.pushed, error=result.error)
