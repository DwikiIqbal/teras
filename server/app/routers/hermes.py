"""App-facing API for Hermes chat, attachments, Approve/Tolak confirmations, and reachability."""
import datetime as dt
import logging
import uuid
from pathlib import Path

from fastapi import APIRouter, BackgroundTasks, Depends, File, HTTPException, Query, Request, Response, UploadFile, status
from pydantic import BaseModel, Field
from sqlalchemy import delete, select, update
from sqlalchemy.orm import Session

from app.auth import get_app_settings, require_token
from app.config import Settings
from app.db import get_session
from app.docs import extract_text
from app.hermes.client import HermesClient, HermesUnavailable
from app.hermes.confirm import decide
from app.models import AgentConfirmation, HermesAttachment, HermesMessage, HermesSession, ScanDoc, utcnow

log = logging.getLogger("app.hermes")

router = APIRouter(prefix="/v1/hermes", dependencies=[Depends(require_token)])

UNAVAILABLE_MSG = "Hermes belum bisa dihubungi. Coba lagi sebentar lagi."
MAX_ATTACHMENT_BYTES = 20 * 1024 * 1024


DEFAULT_SESSION_TITLE = "Obrolan Utama"
NEW_SESSION_TITLE = "Obrolan baru"


class ChatIn(BaseModel):
    text: str = Field(min_length=1, max_length=2000)
    attachment_id: int | None = None
    scan_id: int | None = None
    session_id: int | None = None


class HermesSessionOut(BaseModel):
    id: int
    title: str
    created_at: dt.datetime
    updated_at: dt.datetime
    last_message_preview: str | None = None


class HermesSessionCreate(BaseModel):
    title: str | None = Field(default=None, max_length=120)


class HermesSessionPatch(BaseModel):
    title: str = Field(min_length=1, max_length=120)


class AttachmentOut(BaseModel):
    id: int
    filename: str
    content_type: str
    size_bytes: int
    text_preview: str
    created_at: dt.datetime


class AttachmentBriefOut(BaseModel):
    id: int
    filename: str
    content_type: str
    size_bytes: int


class ConfirmationOut(BaseModel):
    id: int
    summary: str
    status: str


class HermesMessageOut(BaseModel):
    id: int
    role: str
    kind: str
    content: str
    status: str
    created_at: dt.datetime
    session_id: int | None = None
    confirmation: ConfirmationOut | None = None
    attachment: AttachmentBriefOut | None = None


class DecisionOut(BaseModel):
    id: int
    status: str
    result: str | None = None


class StatusOut(BaseModel):
    reachable: bool


def _as_utc(value: dt.datetime) -> dt.datetime:
    if value.tzinfo is None:
        return value.replace(tzinfo=dt.timezone.utc)
    return value.astimezone(dt.timezone.utc)


def _upload_dir(settings: Settings) -> Path:
    d = Path(settings.scan_dir) / "hermes_uploads"
    d.mkdir(parents=True, exist_ok=True)
    return d


def _attachment_out(att: HermesAttachment) -> AttachmentOut:
    return AttachmentOut(
        id=att.id,
        filename=att.filename,
        content_type=att.content_type,
        size_bytes=att.size_bytes,
        text_preview=(att.extracted_text or "")[:300],
        created_at=att.created_at,
    )


def _auto_title(text: str) -> str:
    single_line = " ".join(text.split())
    if len(single_line) <= 60:
        return single_line
    return single_line[:59].rstrip() + "…"


def _ensure_default_session(session: Session) -> HermesSession:
    default_s = session.scalar(
        select(HermesSession).where(HermesSession.title == DEFAULT_SESSION_TITLE).order_by(HermesSession.id.asc()).limit(1)
    )
    if default_s is None:
        default_s = session.scalar(select(HermesSession).order_by(HermesSession.id.asc()).limit(1))
    if default_s is None:
        default_s = HermesSession(title=DEFAULT_SESSION_TITLE)
        session.add(default_s)
        session.commit()
        session.refresh(default_s)
    return default_s


def _attach_orphan_messages(session: Session) -> HermesSession:
    default_s = _ensure_default_session(session)
    has_orphan = session.scalar(select(HermesMessage.id).where(HermesMessage.session_id.is_(None)).limit(1))
    if has_orphan is not None:
        session.execute(
            update(HermesMessage)
            .where(HermesMessage.session_id.is_(None))
            .values(session_id=default_s.id)
        )
        session.commit()
    return default_s


def _get_active_session(session: Session) -> HermesSession:
    _attach_orphan_messages(session)
    active = session.scalar(
        select(HermesSession).order_by(HermesSession.updated_at.desc(), HermesSession.id.desc()).limit(1)
    )
    if active is not None:
        return active
    return _ensure_default_session(session)


def _session_out(session: Session, s: HermesSession) -> HermesSessionOut:
    last_content = session.scalar(
        select(HermesMessage.content)
        .where(HermesMessage.session_id == s.id)
        .order_by(HermesMessage.id.desc())
        .limit(1)
    )
    preview = (last_content or "").strip()[:120] or None
    return HermesSessionOut(
        id=s.id,
        title=s.title,
        created_at=s.created_at,
        updated_at=s.updated_at,
        last_message_preview=preview,
    )


def _expire_stale_pending(session: Session, timeout_s: float) -> None:
    cutoff = utcnow() - dt.timedelta(seconds=timeout_s + 30)
    stale = session.scalars(select(HermesMessage).where(HermesMessage.status == "pending")).all()
    changed = False
    for m in stale:
        if _as_utc(m.created_at) < cutoff:
            m.status = "error"
            m.content = UNAVAILABLE_MSG
            changed = True
    if changed:
        session.commit()


def _serialize_messages(session: Session, rows: list[HermesMessage]) -> list[HermesMessageOut]:
    conf_ids = [m.confirmation_id for m in rows if m.confirmation_id is not None]
    confs: dict[int, AgentConfirmation] = {}
    if conf_ids:
        for c in session.scalars(select(AgentConfirmation).where(AgentConfirmation.id.in_(conf_ids))).all():
            confs[c.id] = c

    att_ids = [m.attachment_id for m in rows if m.attachment_id is not None]
    atts: dict[int, HermesAttachment] = {}
    if att_ids:
        for a in session.scalars(select(HermesAttachment).where(HermesAttachment.id.in_(att_ids))).all():
            atts[a.id] = a

    out: list[HermesMessageOut] = []
    for m in rows:
        c = confs.get(m.confirmation_id) if m.confirmation_id is not None else None
        a = atts.get(m.attachment_id) if m.attachment_id is not None else None
        out.append(
            HermesMessageOut(
                id=m.id,
                role=m.role,
                kind=m.kind,
                content=m.content,
                status=m.status,
                created_at=m.created_at,
                session_id=m.session_id,
                confirmation=(ConfirmationOut(id=c.id, summary=c.summary, status=c.status) if c is not None else None),
                attachment=(
                    AttachmentBriefOut(
                        id=a.id,
                        filename=a.filename,
                        content_type=a.content_type,
                        size_bytes=a.size_bytes,
                    )
                    if a is not None
                    else None
                ),
            )
        )
    return out


def _client_from_request(request: Request, settings: Settings) -> HermesClient:
    http = getattr(request.app.state, "hermes_http", None)
    return HermesClient(
        base_url=settings.hermes_url,
        api_key=settings.hermes_api_key,
        model=settings.hermes_model,
        timeout=settings.hermes_timeout_s,
        http=http,
    )


def _complete_reply(
    engine,
    settings: Settings,
    message_id: int,
    text: str,
    http,
    session_key: str = "teras",
) -> None:
    client = HermesClient(
        base_url=settings.hermes_url,
        api_key=settings.hermes_api_key,
        model=settings.hermes_model,
        timeout=settings.hermes_timeout_s,
        http=http,
    )
    try:
        answer = client.reply(text, session_key=session_key)
        new_status, new_content = "done", answer
    except HermesUnavailable as exc:
        log.warning("hermes: unavailable (%s)", exc)
        new_status, new_content = "error", UNAVAILABLE_MSG
    except Exception:
        log.exception("hermes: unexpected failure")
        new_status, new_content = "error", UNAVAILABLE_MSG

    with Session(engine) as s:
        msg = s.get(HermesMessage, message_id)
        if msg is not None and msg.status == "pending":
            msg.status = new_status
            msg.content = new_content
            if msg.session_id is not None:
                chat_s = s.get(HermesSession, msg.session_id)
                if chat_s is not None:
                    chat_s.updated_at = utcnow()
            s.commit()


@router.get("/sessions", response_model=list[HermesSessionOut])
def list_sessions(session: Session = Depends(get_session)):
    _attach_orphan_messages(session)
    rows = session.scalars(
        select(HermesSession).order_by(HermesSession.updated_at.desc(), HermesSession.id.desc())
    ).all()
    return [_session_out(session, s) for s in rows]


@router.post("/sessions", response_model=HermesSessionOut, status_code=status.HTTP_201_CREATED)
def create_session(
    body: HermesSessionCreate | None = None,
    session: Session = Depends(get_session),
):
    raw_title = body.title if body is not None else None
    title = (raw_title or "").strip()[:120] or NEW_SESSION_TITLE
    now = utcnow()
    s = HermesSession(title=title, created_at=now, updated_at=now)
    session.add(s)
    session.commit()
    session.refresh(s)
    return HermesSessionOut(
        id=s.id,
        title=s.title,
        created_at=s.created_at,
        updated_at=s.updated_at,
        last_message_preview=None,
    )


@router.patch("/sessions/{session_id}", response_model=HermesSessionOut)
def rename_session(
    session_id: int,
    body: HermesSessionPatch,
    session: Session = Depends(get_session),
):
    s = session.get(HermesSession, session_id)
    if s is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Sesi tidak ditemukan")
    clean = body.title.strip()[:120]
    if not clean:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Judul sesi kosong")
    s.title = clean
    s.updated_at = utcnow()
    session.commit()
    session.refresh(s)
    return _session_out(session, s)


@router.delete("/sessions/{session_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_session(session_id: int, session: Session = Depends(get_session)):
    s = session.get(HermesSession, session_id)
    if s is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Sesi tidak ditemukan")
    session.execute(delete(HermesMessage).where(HermesMessage.session_id == session_id))
    session.delete(s)
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post("/attachments", response_model=AttachmentOut, status_code=status.HTTP_201_CREATED)
async def upload_attachment(
    request: Request,
    file: UploadFile = File(...),
    session: Session = Depends(get_session),
    settings: Settings = Depends(get_app_settings),
):
    data = await file.read(MAX_ATTACHMENT_BYTES + 1)
    if len(data) > MAX_ATTACHMENT_BYTES:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "File terlalu besar (maks 20 MB)")
    if not data:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "File kosong")

    filename = Path(file.filename or "dokumen").name[:255] or "dokumen"
    content_type = (file.content_type or "application/octet-stream")[:128]
    llm_http = getattr(request.app.state, "llm_http", None)
    try:
        extracted = extract_text(filename, content_type, data, settings=settings, http=llm_http)
    except ValueError as exc:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, str(exc)) from None

    storage_name = f"{uuid.uuid4().hex}.bin"
    (_upload_dir(settings) / storage_name).write_bytes(data)

    att = HermesAttachment(
        filename=filename,
        content_type=content_type,
        size_bytes=len(data),
        storage_name=storage_name,
        extracted_text=extracted,
    )
    session.add(att)
    session.commit()
    session.refresh(att)
    return _attachment_out(att)


@router.get("/attachments", response_model=list[AttachmentOut])
def list_attachments(session: Session = Depends(get_session)):
    rows = session.scalars(select(HermesAttachment).order_by(HermesAttachment.id.desc()).limit(30)).all()
    return [_attachment_out(a) for a in rows]


@router.post("/chat", response_model=list[HermesMessageOut], status_code=status.HTTP_201_CREATED)
def post_chat(
    body: ChatIn,
    background_tasks: BackgroundTasks,
    request: Request,
    session: Session = Depends(get_session),
    settings: Settings = Depends(get_app_settings),
):
    text = body.text.strip()
    if not text:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Pesan kosong")

    att: HermesAttachment | None = None
    if body.attachment_id is not None:
        att = session.get(HermesAttachment, body.attachment_id)
        if att is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Lampiran tidak ditemukan")

    scan: ScanDoc | None = None
    if body.scan_id is not None:
        scan = session.get(ScanDoc, body.scan_id)
        if scan is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Dokumen Arsip tidak ditemukan")

    if body.session_id is not None:
        chat_session = session.get(HermesSession, body.session_id)
        if chat_session is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Sesi tidak ditemukan")
    else:
        chat_session = _get_active_session(session)

    _expire_stale_pending(session, settings.hermes_timeout_s)
    still_pending = session.scalar(
        select(HermesMessage.id)
        .where(HermesMessage.session_id == chat_session.id, HermesMessage.status == "pending")
        .limit(1)
    )
    if still_pending is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "Hermes masih menjawab")

    if chat_session.title == NEW_SESSION_TITLE:
        chat_session.title = _auto_title(text)
    chat_session.updated_at = utcnow()

    display_text = text
    if scan is not None and scan.title not in text:
        display_text = f"📎 {scan.title}\n{text}"

    context_parts: list[str] = []
    if att is not None:
        snippet = (att.extracted_text or "")[:1500]
        context_parts.append(
            f'[Lampiran #{att.id}: "{att.filename}" — gunakan tool read_attachment(attachment_id={att.id}) '
            f"untuk membaca teks lengkapnya. Cuplikan:\n{snippet}]"
        )
    if scan is not None:
        context_parts.append(
            f'[Dokumen Arsip #{scan.id}: "{scan.title}" (folder: {scan.folder}, {scan.pages} halaman) '
            f"— gunakan tool read_scan(scan_id={scan.id}) untuk membaca isinya.]"
        )
    prompt_for_hermes = ("\n\n".join(context_parts) + "\n\n" + text) if context_parts else text

    user_msg = HermesMessage(
        role="user",
        kind="text",
        content=display_text,
        status="done",
        attachment_id=att.id if att is not None else None,
        session_id=chat_session.id,
    )
    session.add(user_msg)
    session.flush()

    asst_msg = HermesMessage(
        role="assistant",
        kind="text",
        content="",
        status="pending",
        session_id=chat_session.id,
    )
    session.add(asst_msg)
    session.commit()
    session.refresh(user_msg)
    session.refresh(asst_msg)

    http = getattr(request.app.state, "hermes_http", None)
    session_key = f"teras-session-{chat_session.id}"
    background_tasks.add_task(
        _complete_reply,
        request.app.state.engine,
        settings,
        asst_msg.id,
        prompt_for_hermes,
        http,
        session_key,
    )
    return _serialize_messages(session, [user_msg, asst_msg])


@router.get("/messages", response_model=list[HermesMessageOut])
def list_messages(
    session_id: int | None = Query(default=None),
    after_id: int = Query(default=0, ge=0),
    limit: int = Query(default=50, ge=1, le=200),
    session: Session = Depends(get_session),
    settings: Settings = Depends(get_app_settings),
):
    _expire_stale_pending(session, settings.hermes_timeout_s)
    _attach_orphan_messages(session)
    if session_id is not None:
        if session.get(HermesSession, session_id) is None:
            raise HTTPException(status.HTTP_404_NOT_FOUND, "Sesi tidak ditemukan")
        target_sid = session_id
    else:
        target_sid = _get_active_session(session).id

    if after_id > 0:
        rows = session.scalars(
            select(HermesMessage)
            .where(HermesMessage.session_id == target_sid, HermesMessage.id > after_id)
            .order_by(HermesMessage.id.asc())
            .limit(limit)
        ).all()
    else:
        rows = list(
            reversed(
                session.scalars(
                    select(HermesMessage)
                    .where(HermesMessage.session_id == target_sid)
                    .order_by(HermesMessage.id.desc())
                    .limit(limit)
                ).all()
            )
        )
    return _serialize_messages(session, rows)


@router.post("/confirmations/{confirmation_id}/approve", response_model=DecisionOut)
def approve_confirmation(confirmation_id: int, session: Session = Depends(get_session)):
    try:
        conf = decide(session, confirmation_id, approve=True)
    except LookupError:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Konfirmasi tidak ditemukan")
    return DecisionOut(id=conf.id, status=conf.status, result=conf.result)


@router.post("/confirmations/{confirmation_id}/reject", response_model=DecisionOut)
def reject_confirmation(confirmation_id: int, session: Session = Depends(get_session)):
    try:
        conf = decide(session, confirmation_id, approve=False)
    except LookupError:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Konfirmasi tidak ditemukan")
    return DecisionOut(id=conf.id, status=conf.status, result=conf.result)


@router.get("/status", response_model=StatusOut)
def hermes_status(request: Request, settings: Settings = Depends(get_app_settings)):
    client = _client_from_request(request, settings)
    return StatusOut(reachable=client.is_reachable())
