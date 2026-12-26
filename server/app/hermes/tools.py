"""Scoped Teras tools callable by Hermes via MCP; high-impact writes only queue confirmations."""
import datetime as dt
import json
import time
import uuid
from pathlib import Path
from typing import Literal
from zoneinfo import ZoneInfo

import httpx
from fastapi import HTTPException
from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.categorize.rules import normalize_counterparty
from app.categorize.service import requeue_for_note
from app.config import Settings
from app.crypto import decrypt_secret
from app.docs import extract_pdf_text, extract_text, render_markdown_pdf
from app.email.match import close_prompts
from app.goals import goal_status
from app.hermes import web as web_helper
from app.models import (
    AgentConfirmation,
    AgentEvent,
    Category,
    Goal,
    HermesAttachment,
    HermesMessage,
    HermesSession,
    KeepNote,
    ScanDoc,
    ScanFolder,
    ServiceHeartbeat,
    Task,
    TaskSource,
    Transaction,
    Wallet,
    utcnow,
)
from app.money import format_rupiah
from app.quickentry import parse_quick_entry
from app.routers.entries import EntryIn, _cash
from app.routers.investments import get_investments as _router_investments
from app.routers.scans import (
    _write as _atomic_write,
    create_folder_row,
    delete_folder_row,
    resolve_folder,
)
from app.routers.tasks import _manual_source, list_tasks as _router_list_tasks
from app.summary import compute_summary
from app.tugas.manual import label_for, parse_task_text
from app.tugas.moodle import MoodleClient, MoodleError

SHORT_MONTHS = ("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
ICAL_HINT = (
    "Sumber masih pakai mode kalender (iCal); ganti ke Security Key Moodle di "
    "Pengaturan -> Sumber tugas untuk akses materi kuliah."
)


def _iso(value: dt.datetime | None, tz: ZoneInfo) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        value = value.replace(tzinfo=dt.timezone.utc)
    return value.astimezone(tz).isoformat()


def _default_session_id(session: Session) -> int:
    sid = session.scalar(
        select(HermesSession.id).order_by(HermesSession.updated_at.desc(), HermesSession.id.desc()).limit(1)
    )
    if sid is not None:
        return sid
    s = HermesSession(title="Obrolan Utama")
    session.add(s)
    session.flush()
    return s.id


def _queue_confirmation(session: Session, action: str, params: dict, summary: str) -> dict:
    conf = AgentConfirmation(
        action=action,
        params_json=json.dumps(params, ensure_ascii=False),
        summary=summary[:300],
        status="pending",
    )
    session.add(conf)
    session.flush()
    msg = HermesMessage(
        role="assistant",
        kind="confirmation",
        content=conf.summary,
        status="done",
        confirmation_id=conf.id,
        session_id=_default_session_id(session),
    )
    session.add(msg)
    session.flush()
    return {"status": "pending_confirmation", "confirmation_id": conf.id, "summary": conf.summary}


# ---- Read tools ----


def get_summary(
    session: Session,
    settings: Settings,
    period: Literal["week", "month", "year"] = "month",
    date: str | None = None,
) -> dict:
    tz = ZoneInfo(settings.timezone)
    on = dt.date.fromisoformat(date) if date else utcnow().astimezone(tz).date()
    return compute_summary(session, period, on, settings.timezone)


def list_transactions(
    session: Session,
    settings: Settings,
    days: int = 7,
    limit: int = 50,
) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    cutoff = utcnow() - dt.timedelta(days=max(1, days))
    clamped = max(1, min(limit, 200))
    wallets = dict(session.execute(select(Wallet.id, Wallet.name)).all())
    categories = dict(session.execute(select(Category.id, Category.name)).all())
    rows = session.scalars(
        select(Transaction)
        .where(Transaction.occurred_at >= cutoff)
        .order_by(Transaction.occurred_at.desc(), Transaction.id.desc())
        .limit(clamped)
    ).all()
    return [
        {
            "id": t.id,
            "occurred_at": _iso(t.occurred_at, tz),
            "wallet": wallets.get(t.wallet_id, "?"),
            "direction": t.direction,
            "amount_idr": t.amount_idr,
            "counterparty": t.counterparty,
            "category": categories.get(t.category_id) if t.category_id else None,
            "kind": t.kind,
            "note": t.note,
        }
        for t in rows
    ]


def search_transactions(
    session: Session,
    settings: Settings,
    query: str | None = None,
    category: str | None = None,
    kind: str | None = None,
    days: int = 30,
    limit: int = 50,
) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    cutoff = utcnow() - dt.timedelta(days=max(1, min(days, 365)))
    clamped = max(1, min(limit, 200))
    wallets = dict(session.execute(select(Wallet.id, Wallet.name)).all())
    categories = dict(session.execute(select(Category.id, Category.name)).all())

    q = select(Transaction).where(Transaction.occurred_at >= cutoff)
    if kind:
        q = q.where(Transaction.kind == kind.strip())
    if category:
        cat_id = session.scalar(select(Category.id).where(Category.name.ilike(category.strip())))
        if cat_id is None:
            return []
        q = q.where(Transaction.category_id == cat_id)
    rows = session.scalars(q.order_by(Transaction.occurred_at.desc(), Transaction.id.desc()).limit(500)).all()

    needle = (query or "").strip().lower()
    out: list[dict] = []
    for t in rows:
        if needle:
            hay = f"{t.counterparty or ''} {t.note or ''}".lower()
            if needle not in hay:
                continue
        out.append(
            {
                "id": t.id,
                "occurred_at": _iso(t.occurred_at, tz),
                "wallet": wallets.get(t.wallet_id, "?"),
                "direction": t.direction,
                "amount_idr": t.amount_idr,
                "counterparty": t.counterparty,
                "category": categories.get(t.category_id) if t.category_id else None,
                "kind": t.kind,
                "note": t.note,
            }
        )
        if len(out) >= clamped:
            break
    return out


def list_goals(session: Session, settings: Settings) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    today = utcnow().astimezone(tz).date()
    categories = dict(session.execute(select(Category.id, Category.name)).all())
    goals = session.scalars(select(Goal).where(Goal.archived.is_(False)).order_by(Goal.id)).all()
    out = []
    for g in goals:
        s = goal_status(session, g, today, settings.timezone)
        out.append(
            {
                "id": g.id,
                "type": g.type,
                "name": g.name,
                "target_idr": g.target_idr,
                "category": categories.get(g.category_id) if g.category_id else None,
                "deadline": g.deadline.isoformat() if g.deadline else None,
                "progress_idr": s.progress_idr,
                "pct": s.pct,
                "state": s.state,
            }
        )
    return out


def get_investments(session: Session, settings: Settings) -> dict:
    return _router_investments(session)


def list_tasks(
    session: Session,
    settings: Settings,
    state: Literal["open", "done"] = "open",
) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    rows = _router_list_tasks(state=state, session=session, now=utcnow())
    return [
        {
            "id": t.id,
            "title": t.title,
            "course_name": t.course_name,
            "type": t.type,
            "due_at": _iso(t.due_at, tz),
            "status": t.status,
            "submission_status": t.submission_status,
            "grade_text": t.grade_text,
            "url": t.url,
            "label": t.label,
        }
        for t in rows
    ]


def get_task_detail(session: Session, settings: Settings, task_id: int) -> dict:
    tz = ZoneInfo(settings.timezone)
    t = session.get(Task, task_id)
    if t is None:
        return {"error": "Tugas tidak ditemukan"}
    return {
        "id": t.id,
        "title": t.title,
        "course_name": t.course_name,
        "course_id": t.course_id,
        "type": t.type,
        "due_at": _iso(t.due_at, tz),
        "status": t.status,
        "submission_status": t.submission_status,
        "grade_text": t.grade_text,
        "description": t.description,
        "url": t.url,
        "label": t.label,
    }


def service_health(session: Session, settings: Settings) -> dict:
    tz = ZoneInfo(settings.timezone)
    db_ok = session.scalar(select(1)) == 1
    beats = session.scalars(select(ServiceHeartbeat).order_by(ServiceHeartbeat.name)).all()
    backup_age_hours: float | None = None
    bdir = Path(settings.backups_dir)
    if bdir.is_dir():
        files = [p for p in bdir.iterdir() if p.is_file()]
        if files:
            newest = max(files, key=lambda p: p.stat().st_mtime)
            backup_age_hours = round(max(0.0, time.time() - newest.stat().st_mtime) / 3600.0, 2)
    return {
        "db_ok": db_ok,
        "heartbeats": [
            {
                "name": b.name,
                "last_ok_at": _iso(b.last_ok_at, tz),
                "last_error_at": _iso(b.last_error_at, tz),
                "last_error": b.last_error,
            }
            for b in beats
        ],
        "backup_age_hours": backup_age_hours,
        "hermes_reachable": True,
    }


# ---- Arsip & attachment tools ----


def list_folders(
    session: Session,
    settings: Settings,
    parent_path: str | None = None,
) -> list[dict]:
    q = select(ScanFolder).order_by(ScanFolder.is_system.desc(), ScanFolder.path.asc())
    if parent_path is not None and parent_path.strip():
        try:
            parent = resolve_folder(session, parent_path)
        except HTTPException:
            return []
        q = q.where(ScanFolder.parent_id == parent.id)
    folders = list(session.scalars(q))
    doc_counts = {
        path: n for path, n in session.execute(select(ScanDoc.folder, func.count()).group_by(ScanDoc.folder))
    }
    child_counts = {
        pid: n
        for pid, n in session.execute(
            select(ScanFolder.parent_id, func.count())
            .where(ScanFolder.parent_id.is_not(None))
            .group_by(ScanFolder.parent_id)
        )
    }
    return [
        {
            "id": f.id,
            "name": f.name,
            "slug": f.slug,
            "parent_id": f.parent_id,
            "path": f.path,
            "is_system": f.is_system,
            "doc_count": doc_counts.get(f.path, 0),
            "child_count": child_counts.get(f.id, 0),
        }
        for f in folders
    ]


def create_folder(
    session: Session,
    settings: Settings,
    name: str,
    parent_path: str | None = None,
) -> dict:
    try:
        folder = create_folder_row(
            session,
            name=name,
            parent_path=parent_path,
            idempotent=True,
        )
    except HTTPException as exc:
        return {"error": str(exc.detail)}
    return {
        "status": "ok",
        "id": folder.id,
        "name": folder.name,
        "slug": folder.slug,
        "parent_id": folder.parent_id,
        "path": folder.path,
        "is_system": folder.is_system,
    }


def move_scan(
    session: Session,
    settings: Settings,
    scan_id: int,
    folder_path: str,
) -> dict:
    doc = session.get(ScanDoc, scan_id)
    if doc is None:
        return {"error": "Dokumen Arsip tidak ditemukan"}
    try:
        target = resolve_folder(session, folder_path)
    except HTTPException as exc:
        return {"error": str(exc.detail)}
    doc.folder = target.path
    doc.folder_id = target.id
    session.flush()
    return {
        "status": "ok",
        "scan_id": doc.id,
        "title": doc.title,
        "folder": doc.folder,
        "folder_id": doc.folder_id,
    }


def list_scans(
    session: Session,
    settings: Settings,
    folder: str | None = None,
    query: str | None = None,
    limit: int = 30,
) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    clamped = max(1, min(limit, 100))
    q = select(ScanDoc).order_by(ScanDoc.created_at.desc(), ScanDoc.id.desc())
    if folder:
        try:
            folder_row = resolve_folder(session, folder)
        except HTTPException:
            return []
        q = q.where(ScanDoc.folder == folder_row.path)
    rows = session.scalars(q.limit(200)).all()
    needle = (query or "").strip().lower()
    out: list[dict] = []
    for d in rows:
        if needle and needle not in d.title.lower():
            continue
        out.append(
            {
                "id": d.id,
                "folder": d.folder,
                "title": d.title,
                "pages": d.pages,
                "size_bytes": d.size_bytes,
                "created_at": _iso(d.created_at, tz),
            }
        )
        if len(out) >= clamped:
            break
    return out


def read_scan(
    session: Session,
    settings: Settings,
    scan_id: int,
    page_start: int = 1,
    page_end: int = 10,
) -> dict:
    doc = session.get(ScanDoc, scan_id)
    if doc is None:
        return {"error": "Dokumen Arsip tidak ditemukan"}
    path = Path(settings.scan_dir) / f"{doc.id}.pdf"
    if not path.is_file():
        return {"error": "PDF dokumen Arsip tidak ditemukan di disk"}
    try:
        text, total = extract_pdf_text(path.read_bytes(), page_start=max(1, page_start), page_end=max(1, page_end))
    except ValueError as exc:
        return {"error": str(exc)}
    return {
        "scan_id": doc.id,
        "title": doc.title,
        "folder": doc.folder,
        "total_pages": total,
        "page_start": max(1, page_start),
        "page_end": min(total, max(1, page_end)),
        "text": text,
    }


def list_attachments(session: Session, settings: Settings, limit: int = 20) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    clamped = max(1, min(limit, 50))
    rows = session.scalars(select(HermesAttachment).order_by(HermesAttachment.id.desc()).limit(clamped)).all()
    return [
        {
            "id": a.id,
            "filename": a.filename,
            "content_type": a.content_type,
            "size_bytes": a.size_bytes,
            "chars": len(a.extracted_text or ""),
            "created_at": _iso(a.created_at, tz),
        }
        for a in rows
    ]


def read_attachment(
    session: Session,
    settings: Settings,
    attachment_id: int,
    offset: int = 0,
    limit: int = 8000,
) -> dict:
    att = session.get(HermesAttachment, attachment_id)
    if att is None:
        return {"error": "Lampiran tidak ditemukan"}
    full = att.extracted_text or ""
    start = max(0, offset)
    span = max(200, min(limit, 16_000))
    chunk = full[start : start + span]
    return {
        "attachment_id": att.id,
        "filename": att.filename,
        "content_type": att.content_type,
        "offset": start,
        "total_chars": len(full),
        "has_more": (start + span) < len(full),
        "text": chunk,
    }


def save_document_to_arsip(
    session: Session,
    settings: Settings,
    title: str,
    content: str,
    folder: str = "tugas",
) -> dict:
    try:
        folder_row = resolve_folder(session, folder)
    except HTTPException as exc:
        return {"error": str(exc.detail)}
    clean_title = (title or "").strip()[:200] or "Catatan Hermes"
    clean_content = (content or "").strip()
    if not clean_content:
        return {"error": "Isi dokumen kosong"}

    pdf_bytes, pages = render_markdown_pdf(clean_title, clean_content)
    doc = ScanDoc(
        client_id=f"hermes-{uuid.uuid4().hex}",
        folder=folder_row.path,
        folder_id=folder_row.id,
        title=clean_title,
        pages=max(1, pages),
        size_bytes=len(pdf_bytes),
    )
    session.add(doc)
    session.flush()
    sdir = Path(settings.scan_dir)
    sdir.mkdir(parents=True, exist_ok=True)
    _atomic_write(sdir / f"{doc.id}.pdf", pdf_bytes)
    session.flush()
    return {
        "status": "ok",
        "scan_id": doc.id,
        "title": doc.title,
        "folder": doc.folder,
        "pages": doc.pages,
        "size_bytes": doc.size_bytes,
    }


# ---- Moodle / V-Class / IFLab course & material tools ----


def _moodle_client_for(
    session: Session,
    settings: Settings,
    source_name: str,
    http: httpx.Client,
) -> tuple[MoodleClient | None, str | None]:
    src = session.scalar(select(TaskSource).where(TaskSource.name == source_name))
    if src is None or not src.secret_encrypted:
        return None, f"Sumber {source_name} belum diatur."
    if src.kind != "moodle":
        return None, f"{source_name}: {ICAL_HINT}"
    token = decrypt_secret(src.secret_encrypted, settings)
    return MoodleClient(src.base_url or "", token, http), None


def list_courses(
    session: Session,
    settings: Settings,
    source: Literal["IFLab", "V-Class"] | None = None,
    http: httpx.Client | None = None,
) -> dict:
    targets = [source] if source else ["IFLab", "V-Class"]
    client = http or httpx.Client(follow_redirects=False)
    owns = http is None
    courses: list[dict] = []
    warnings: list[str] = []
    try:
        for name in targets:
            mc, err = _moodle_client_for(session, settings, name, client)
            if err:
                warnings.append(err)
                continue
            assert mc is not None
            try:
                info = mc.site_info()
                for c in mc.user_courses(info.userid):
                    courses.append({
                        "source": name,
                        "course_id": c.id,
                        "name": c.fullname,
                        "shortname": c.shortname,
                    })
            except MoodleError as exc:
                warnings.append(f"{name}: gagal mengambil mata kuliah ({exc.code})")
    finally:
        if owns:
            client.close()
    return {"courses": courses, "warnings": warnings}


def list_course_materials(
    session: Session,
    settings: Settings,
    source: Literal["IFLab", "V-Class"],
    course_id: int,
    http: httpx.Client | None = None,
) -> dict:
    client = http or httpx.Client(follow_redirects=False)
    owns = http is None
    try:
        mc, err = _moodle_client_for(session, settings, source, client)
        if err:
            return {"error": err}
        assert mc is not None
        try:
            sections = mc.course_contents(course_id)
        except MoodleError as exc:
            return {"error": f"Gagal mengambil materi ({exc.code})"}
    finally:
        if owns:
            client.close()

    return {
        "source": source,
        "course_id": course_id,
        "sections": [
            {
                "name": sec.name,
                "summary": sec.summary,
                "modules": [
                    {
                        "id": m.id,
                        "name": m.name,
                        "type": m.modname,
                        "url": m.url,
                        "description": m.description,
                        "materials": [
                            {
                                "name": f.filename,
                                "url": f.fileurl,
                                "size_bytes": f.filesize,
                                "mimetype": f.mimetype,
                            }
                            for f in m.files
                        ],
                    }
                    for m in sec.modules
                ],
            }
            for sec in sections
        ],
    }


def read_course_material(
    session: Session,
    settings: Settings,
    source: Literal["IFLab", "V-Class"],
    material_url: str,
    offset: int = 0,
    limit: int = 8000,
    http: httpx.Client | None = None,
) -> dict:
    client = http or httpx.Client(follow_redirects=False)
    owns = http is None
    try:
        mc, err = _moodle_client_for(session, settings, source, client)
        if err:
            return {"error": err}
        assert mc is not None
        try:
            data, ctype = mc.download_pluginfile(material_url)
        except MoodleError as exc:
            return {"error": f"Gagal mengunduh materi ({exc.code})"}
    finally:
        if owns:
            client.close()

    fname = Path(material_url.split("?", 1)[0]).name or "materi"
    try:
        text = extract_text(fname, ctype, data, settings=settings)
    except ValueError as exc:
        return {"error": str(exc)}
    start = max(0, offset)
    span = max(200, min(limit, 16_000))
    return {
        "source": source,
        "name": fname,
        "content_type": ctype,
        "size_bytes": len(data),
        "offset": start,
        "total_chars": len(text),
        "has_more": (start + span) < len(text),
        "text": text[start : start + span],
    }


# ---- Safe web search & page reader ----


def search_web(
    session: Session,
    settings: Settings,
    query: str,
    max_results: int = 5,
    http: httpx.Client | None = None,
) -> dict:
    return web_helper.search_web(query=query, max_results=max_results, http=http)


def read_webpage(
    session: Session,
    settings: Settings,
    url: str,
    max_chars: int = 8000,
    http: httpx.Client | None = None,
) -> dict:
    return web_helper.read_webpage(url=url, max_chars=max_chars, http=http)


# ---- Light writes (run immediately) ----


def set_transaction_note(session: Session, settings: Settings, transaction_id: int, note: str) -> dict:
    tx = session.get(Transaction, transaction_id)
    if tx is None:
        return {"error": "Transaksi tidak ditemukan"}
    clean = note.strip()
    tx.note = clean or None
    requeue_for_note(tx)
    close_prompts(session, tx.id)
    session.flush()
    return {"status": "ok", "transaction_id": tx.id, "note": tx.note}


def add_cash_entry(session: Session, settings: Settings, text: str) -> dict:
    if not text or not text.strip() or parse_quick_entry(text) is None:
        return {"error": "Nominal tidak terbaca"}
    tx = _cash(session, EntryIn(type="cash", text=text), utcnow(), settings.timezone)
    session.flush()
    return {"status": "ok", "transaction_id": tx.id, "amount_idr": tx.amount_idr, "kind": tx.kind}


def create_goal(
    session: Session,
    settings: Settings,
    name: str,
    target_idr: int,
    goal_type: Literal["saving", "limit"] = "saving",
    category: str | None = None,
    deadline: str | None = None,
) -> dict:
    clean_name = (name or "").strip()[:128]
    if not clean_name:
        return {"error": "Nama target kosong"}
    if target_idr <= 0:
        return {"error": "Target harus lebih dari 0"}
    cat_id: int | None = None
    if category:
        cat = session.scalar(select(Category).where(Category.name.ilike(category.strip())))
        if cat is None:
            return {"error": "Kategori tidak dikenal"}
        cat_id = cat.id
    parsed_deadline: dt.date | None = None
    if deadline and deadline.strip():
        try:
            parsed_deadline = dt.date.fromisoformat(deadline.strip())
        except ValueError:
            return {"error": "Format tanggal deadline harus YYYY-MM-DD"}

    g = Goal(
        type=goal_type,
        name=clean_name,
        target_idr=target_idr,
        category_id=cat_id,
        deadline=parsed_deadline,
    )
    session.add(g)
    session.flush()
    return {
        "status": "ok",
        "goal_id": g.id,
        "name": g.name,
        "type": g.type,
        "target_idr": g.target_idr,
        "deadline": g.deadline.isoformat() if g.deadline else None,
    }


def add_task(session: Session, settings: Settings, title: str, due: str | None = None) -> dict:
    clean_title = title.strip()
    if not clean_title:
        return {"error": "Judul tugas kosong"}
    now_utc = utcnow()
    tz = ZoneInfo(settings.timezone)
    today = now_utc.astimezone(tz).date()
    due_utc: dt.datetime | None = None
    final_title = clean_title
    label = label_for(clean_title)

    if due and due.strip():
        raw_due = due.strip()
        parsed_dt = None
        try:
            parsed_dt = dt.datetime.fromisoformat(raw_due)
            if parsed_dt.tzinfo is None:
                parsed_dt = parsed_dt.replace(tzinfo=tz)
        except ValueError:
            parsed_dt = None

        if parsed_dt is not None:
            due_utc = parsed_dt.astimezone(dt.timezone.utc)
        else:
            p = parse_task_text(f"{clean_title} {raw_due}", today, settings.timezone)
            if p.due_at is not None:
                due_utc = p.due_at.astimezone(dt.timezone.utc)

    t = Task(
        source_id=_manual_source(session).id,
        external_id=None,
        title=final_title,
        type="manual",
        due_at=due_utc,
        status="overdue" if due_utc and due_utc < now_utc else "todo",
        label=label,
    )
    session.add(t)
    session.flush()
    return {"status": "ok", "task_id": t.id, "title": t.title, "due_at": _iso(t.due_at, tz)}


def complete_task(session: Session, settings: Settings, task_id: int) -> dict:
    t = session.get(Task, task_id)
    if t is None:
        return {"error": "Tugas tidak ditemukan"}
    if t.status not in ("done", "submitted"):
        t.status = "done"
        t.completed_at = utcnow()
    if t.submission_status not in ("submitted", "graded"):
        t.submission_status = "done"
    session.flush()
    return {"status": "ok", "task_id": t.id}


def send_to_phone(session: Session, settings: Settings, title: str, body: str) -> dict:
    clean_title = title.strip()[:120]
    clean_body = body.strip()
    ev = AgentEvent(title=clean_title, body=clean_body)
    msg = HermesMessage(
        role="assistant",
        kind="text",
        content=f"{clean_title}\n{clean_body}" if clean_body else clean_title,
        status="done",
        session_id=_default_session_id(session),
    )
    session.add_all([ev, msg])
    session.flush()
    return {"status": "ok", "event_id": ev.id, "message_id": msg.id}


# ---- High-impact writes (queue Approve/Tolak only) ----


def delete_transaction(session: Session, settings: Settings, transaction_id: int) -> dict:
    tx = session.get(Transaction, transaction_id)
    if tx is None:
        return {"status": "refused", "reason": "Transaksi tidak ditemukan"}
    if tx.kind == "adjustment":
        return {"status": "refused", "reason": "Penyesuaian saldo diatur dari Aset, tidak bisa dihapus"}
    tz = ZoneInfo(settings.timezone)
    local_dt = (tx.occurred_at if tx.occurred_at.tzinfo else tx.occurred_at.replace(tzinfo=dt.timezone.utc)).astimezone(tz)
    date_str = f"{local_dt.day} {SHORT_MONTHS[local_dt.month - 1]}"
    sign = "+" if tx.direction == "in" else "−"
    who = tx.counterparty or "Transaksi"
    summary = f"Hapus transaksi {sign}{format_rupiah(tx.amount_idr)} · {who} ({date_str})?"
    return _queue_confirmation(session, "delete_transaction", {"transaction_id": tx.id}, summary)


def delete_task(session: Session, settings: Settings, task_id: int) -> dict:
    t = session.get(Task, task_id)
    if t is None:
        return {"status": "refused", "reason": "Tugas tidak ditemukan"}
    if t.type != "manual":
        return {"status": "refused", "reason": "Hanya tugas manual yang bisa dihapus"}
    return _queue_confirmation(session, "delete_task", {"task_id": t.id}, f'Hapus tugas "{t.title}"?')


def delete_goal(session: Session, settings: Settings, goal_id: int) -> dict:
    g = session.get(Goal, goal_id)
    if g is None:
        return {"status": "refused", "reason": "Target tidak ditemukan"}
    return _queue_confirmation(session, "delete_goal", {"goal_id": g.id}, f'Hapus target "{g.name}"?')


def set_goal_target(session: Session, settings: Settings, goal_id: int, target_idr: int) -> dict:
    if target_idr <= 0:
        return {"status": "refused", "reason": "Target harus lebih dari 0"}
    g = session.get(Goal, goal_id)
    if g is None:
        return {"status": "refused", "reason": "Target tidak ditemukan"}
    summary = f'Ubah target "{g.name}" menjadi {format_rupiah(target_idr)}?'
    return _queue_confirmation(session, "set_goal_target", {"goal_id": g.id, "target_idr": target_idr}, summary)


def recategorize_merchant(session: Session, settings: Settings, counterparty: str, category: str) -> dict:
    cat = session.scalar(select(Category).where(Category.name == category))
    if cat is None:
        return {"status": "refused", "reason": "Kategori tidak dikenal"}
    norm = normalize_counterparty(counterparty)
    if not norm:
        return {"status": "refused", "reason": "Nama merchant tidak valid"}
    summary = f'Ubah kategori semua transaksi "{counterparty.strip()}" menjadi {cat.name}?'
    return _queue_confirmation(
        session,
        "recategorize_merchant",
        {"counterparty": counterparty.strip(), "category": cat.name},
        summary,
    )


def delete_folder(session: Session, settings: Settings, folder_path: str) -> dict:
    try:
        folder = resolve_folder(session, folder_path)
    except HTTPException as exc:
        return {"status": "refused", "reason": str(exc.detail)}
    if folder.is_system:
        return {"status": "refused", "reason": "Folder sistem tidak bisa dihapus"}

    subtree = list(
        session.scalars(
            select(ScanFolder).where(
                or_(ScanFolder.id == folder.id, ScanFolder.path.like(f"{folder.path}/%"))
            )
        )
    )
    subtree_ids = [f.id for f in subtree]
    subtree_paths = [f.path for f in subtree]
    subfolder_count = len(subtree) - 1
    doc_count = (
        session.scalar(
            select(func.count())
            .select_from(ScanDoc)
            .where(or_(ScanDoc.folder_id.in_(subtree_ids), ScanDoc.folder.in_(subtree_paths)))
        )
        or 0
    )

    if doc_count == 0 and subfolder_count == 0:
        try:
            delete_folder_row(session, folder)
        except HTTPException as exc:
            return {"status": "refused", "reason": str(exc.detail)}
        return {"status": "ok", "deleted_path": folder.path, "moved_docs": 0}

    parent = session.get(ScanFolder, folder.parent_id) if folder.parent_id is not None else None
    move_to = parent.path if parent is not None else "lainnya"
    summary = (
        f'Hapus folder "{folder.path}" ({doc_count} dokumen, {subfolder_count} subfolder)? '
        f'Dokumen akan dipindahkan ke "{move_to}".'
    )
    return _queue_confirmation(
        session,
        "delete_folder",
        {"folder_id": folder.id, "folder_path": folder.path, "move_docs_to": move_to},
        summary,
    )


# ---- Google Keep notes tools ----


def _parse_keep_items(raw: str | None) -> list[dict] | None:
    if raw is None:
        return None
    try:
        data = json.loads(raw)
    except (ValueError, TypeError):
        return None
    if not isinstance(data, list):
        return None
    return [
        {"text": str(it.get("text", "")), "checked": bool(it.get("checked", False))}
        for it in data
        if isinstance(it, dict)
    ]


def _parse_keep_labels(raw: str | None) -> list[str]:
    if not raw:
        return []
    try:
        data = json.loads(raw)
    except (ValueError, TypeError):
        return []
    return [str(x) for x in data] if isinstance(data, list) else []


def _keep_note_dict(note: KeepNote, tz: ZoneInfo) -> dict:
    return {
        "id": note.id,
        "title": note.title,
        "body": note.body,
        "list_items": _parse_keep_items(note.list_items_json),
        "color": note.color,
        "pinned": note.pinned,
        "archived": note.archived,
        "labels": _parse_keep_labels(note.labels_json),
        "updated_at": _iso(note.updated_at, tz),
    }


def list_notes(
    session: Session,
    settings: Settings,
    archived: bool = False,
    limit: int = 30,
) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    clamped = max(1, min(limit, 100))
    rows = session.scalars(
        select(KeepNote)
        .where(KeepNote.deleted.is_(False), KeepNote.archived.is_(archived))
        .order_by(KeepNote.pinned.desc(), KeepNote.updated_at.desc(), KeepNote.id.desc())
        .limit(clamped)
    ).all()
    return [_keep_note_dict(n, tz) for n in rows]


def search_notes(session: Session, settings: Settings, query: str) -> list[dict]:
    tz = ZoneInfo(settings.timezone)
    needle = (query or "").strip().lower()
    if not needle:
        return []
    rows = session.scalars(
        select(KeepNote)
        .where(KeepNote.deleted.is_(False))
        .order_by(KeepNote.pinned.desc(), KeepNote.updated_at.desc(), KeepNote.id.desc())
        .limit(500)
    ).all()
    out: list[dict] = []
    for n in rows:
        items = _parse_keep_items(n.list_items_json)
        labels = _parse_keep_labels(n.labels_json)
        haystack = [n.title.lower(), n.body.lower(), *(lbl.lower() for lbl in labels)]
        if items:
            haystack.extend(it["text"].lower() for it in items)
        if any(needle in part for part in haystack):
            out.append(_keep_note_dict(n, tz))
            if len(out) >= 50:
                break
    return out


def create_note(
    session: Session,
    settings: Settings,
    title: str,
    body: str = "",
    checklist: list[str] | None = None,
) -> dict:
    tz = ZoneInfo(settings.timezone)
    clean_title = (title or "").strip()[:500]
    clean_body = (body or "").strip()
    list_items_json: str | None = None
    items: list[dict] | None = None
    if checklist is not None:
        items = [{"text": str(item).strip(), "checked": False} for item in checklist if str(item).strip()]
        list_items_json = json.dumps(items, ensure_ascii=False)
    if not clean_title and not clean_body and not items:
        return {"error": "Catatan kosong"}

    row = KeepNote(
        keep_id=None,
        title=clean_title,
        body=clean_body,
        list_items_json=list_items_json,
        color="DEFAULT",
        pinned=False,
        archived=False,
        labels_json="[]",
        has_attachments=False,
        updated_at=utcnow(),
        dirty=True,
        deleted=False,
    )
    session.add(row)
    session.flush()
    return {"status": "ok", "note_id": row.id, **_keep_note_dict(row, tz)}


def append_note(session: Session, settings: Settings, note_id: int, text: str) -> dict:
    tz = ZoneInfo(settings.timezone)
    row = session.get(KeepNote, note_id)
    if row is None or row.deleted:
        return {"error": "Catatan tidak ditemukan"}
    clean = (text or "").strip()
    if not clean:
        return {"error": "Teks tambahan kosong"}

    if row.list_items_json is not None:
        items = _parse_keep_items(row.list_items_json) or []
        items.append({"text": clean, "checked": False})
        row.list_items_json = json.dumps(items, ensure_ascii=False)
    else:
        row.body = f"{row.body}\n{clean}" if row.body else clean
    row.dirty = True
    row.updated_at = utcnow()
    session.flush()
    return {"status": "ok", "note_id": row.id, **_keep_note_dict(row, tz)}


def toggle_checklist(session: Session, settings: Settings, note_id: int, item_index: int) -> dict:
    row = session.get(KeepNote, note_id)
    if row is None or row.deleted:
        return {"error": "Catatan tidak ditemukan"}
    items = _parse_keep_items(row.list_items_json)
    if items is None:
        return {"error": "Catatan ini bukan daftar ceklis"}
    if item_index < 0 or item_index >= len(items):
        return {"error": "Indeks item ceklis tidak valid"}
    items[item_index]["checked"] = not items[item_index]["checked"]
    row.list_items_json = json.dumps(items, ensure_ascii=False)
    row.dirty = True
    row.updated_at = utcnow()
    session.flush()
    return {
        "status": "ok",
        "note_id": row.id,
        "item_index": item_index,
        "checked": items[item_index]["checked"],
        "list_items": items,
    }


def delete_note(session: Session, settings: Settings, note_id: int) -> dict:
    row = session.get(KeepNote, note_id)
    if row is None or row.deleted:
        return {"status": "refused", "reason": "Catatan tidak ditemukan"}
    label = row.title.strip() or (row.body.strip()[:40] if row.body else f"#{row.id}")
    summary = f'Hapus catatan "{label}"?'
    return _queue_confirmation(session, "delete_note", {"note_id": row.id}, summary)
