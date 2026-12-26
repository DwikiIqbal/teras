from collections.abc import Iterator
from datetime import datetime, timedelta, timezone
from typing import Literal
from zoneinfo import ZoneInfo

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query, Response, status
from pydantic import AwareDatetime, BaseModel, Field, model_validator
from sqlalchemy import case, delete, select
from sqlalchemy.orm import Session

from app.auth import get_app_settings, require_token
from app.config import Settings
from app.crypto import encrypt_secret
from app.db import get_session
from app.models import Task, TaskSource
from app.tugas.ical import fetch_ical_events
from app.tugas.manual import label_for, parse_task_text
from app.tugas.moodle import MoodleClient, MoodleError, fetch_moodle_token
from app.tugas.sync import UNREACHABLE, sync_source

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])

# The only sites the server will ever contact for tasks (Plan 3 Global Constraints).
SITES = {
    "IFLab": "https://praktikum-iflab.gunadarma.ac.id",
    "V-Class": "https://v-class.gunadarma.ac.id",
}
MANUAL_SYNC_GAP = timedelta(minutes=5)
DONE_KEPT = timedelta(days=30)
LABELS = ("IFLab", "V-Class", "Bootcamp", "Lab", "Lainnya")


def get_now() -> datetime:
    return datetime.now(timezone.utc)


def get_http() -> Iterator[httpx.Client]:
    # Never follow redirects: a 307/308 would re-send the token in the POST body to another host.
    with httpx.Client(follow_redirects=False) as client:
        yield client


class TaskSourceOut(BaseModel):
    id: int
    kind: str
    name: str
    base_url: str | None
    last_sync_at: datetime | None
    last_error: str | None
    has_secret: bool


class TaskSourceIn(BaseModel):
    kind: Literal["moodle", "ical"]
    name: Literal["IFLab", "V-Class"]
    base_url: str
    secret: str = Field(min_length=1, max_length=2048)


class MoodleLoginIn(BaseModel):
    name: Literal["IFLab", "V-Class"]
    base_url: str
    username: str = Field(min_length=1, max_length=255)
    password: str = Field(min_length=1, max_length=255)


class TaskOut(BaseModel):
    id: int
    source_id: int
    title: str
    course_name: str | None
    type: str
    due_at: datetime | None
    status: str
    url: str | None
    label: str
    submission_status: str | None = None
    grade_text: str | None = None
    description: str | None = None


class TaskIn(BaseModel):
    text: str | None = Field(default=None, max_length=500)
    title: str | None = Field(default=None, max_length=500)
    due_at: AwareDatetime | None = None
    label: Literal["Bootcamp", "Lab", "Lainnya"] | None = None

    @model_validator(mode="after")
    def _one_form(self):
        if not (self.text and self.text.strip()) and not (self.title and self.title.strip()):
            raise ValueError("text or title is required")
        return self


class TaskPatch(BaseModel):
    done: bool


def _source_out(s: TaskSource) -> TaskSourceOut:
    return TaskSourceOut(id=s.id, kind=s.kind, name=s.name, base_url=s.base_url, last_sync_at=s.last_sync_at,
                         last_error=s.last_error, has_secret=bool(s.secret_encrypted))


def _task_out(t: Task) -> TaskOut:
    return TaskOut(
        id=t.id,
        source_id=t.source_id,
        title=t.title,
        course_name=t.course_name,
        type=t.type,
        due_at=t.due_at,
        status=t.status,
        url=t.url,
        label=t.label,
        submission_status=t.submission_status,
        grade_text=t.grade_text,
        description=t.description,
    )


def _validate_secret(body: TaskSourceIn, http: httpx.Client) -> None:
    try:
        if body.kind == "moodle":
            MoodleClient(body.base_url, body.secret, http).site_info()
        else:
            fetch_ical_events(body.secret, http)
    except MoodleError as e:
        if e.code == "ical_unreachable":
            raise HTTPException(status.HTTP_502_BAD_GATEWAY, UNREACHABLE) from None
        detail = "Token tidak valid" if body.kind == "moodle" else "Link kalender tidak valid"
        raise HTTPException(status.HTTP_400_BAD_REQUEST, detail) from None
    except httpx.TransportError:
        raise HTTPException(status.HTTP_502_BAD_GATEWAY, UNREACHABLE) from None


@router.get("/task-sources", response_model=list[TaskSourceOut])
def list_sources(session: Session = Depends(get_session)):
    return [_source_out(s) for s in session.scalars(select(TaskSource).order_by(TaskSource.id))]


def _upsert_and_sync_source(
    session: Session,
    name: str,
    kind: Literal["moodle", "ical"],
    base: str,
    secret: str,
    now: datetime,
    http: httpx.Client,
    settings: Settings,
) -> TaskSourceOut:
    src = session.scalar(select(TaskSource).where(TaskSource.name == name))
    if src is None:
        src = TaskSource(name=name, kind=kind)
        session.add(src)
    elif src.kind != kind:
        # moodle <-> ical use different task ids; drop the old open rows so nothing shows twice
        # (done/submitted history stays), and backfill again.
        src.last_sync_at = None
        session.execute(delete(Task).where(Task.source_id == src.id, Task.status.in_(("todo", "overdue"))))
    src.kind, src.base_url = kind, base
    src.secret_encrypted = encrypt_secret(secret, settings)
    src.last_error = None
    session.commit()
    sync_source(session, src, now, http, settings)
    session.refresh(src)
    return _source_out(src)


@router.post("/task-sources", response_model=TaskSourceOut)
def save_source(body: TaskSourceIn, session: Session = Depends(get_session), http: httpx.Client = Depends(get_http),
                now: datetime = Depends(get_now), settings: Settings = Depends(get_app_settings)):
    base = body.base_url.rstrip("/")
    if SITES[body.name] != base:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Alamat situs tidak dikenal")
    if body.kind == "ical" and not body.secret.startswith(base + "/"):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Link kalender harus dari situs yang sama")
    body.base_url = base
    _validate_secret(body, http)
    return _upsert_and_sync_source(session, body.name, body.kind, base, body.secret, now, http, settings)


@router.post("/task-sources/moodle-login", response_model=TaskSourceOut)
def moodle_login_source(
    body: MoodleLoginIn,
    session: Session = Depends(get_session),
    http: httpx.Client = Depends(get_http),
    now: datetime = Depends(get_now),
    settings: Settings = Depends(get_app_settings),
):
    base = body.base_url.rstrip("/")
    if SITES[body.name] != base:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Alamat situs tidak dikenal")
    username = body.username.strip()
    if not username or not body.password:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Username dan password wajib diisi")

    try:
        token = fetch_moodle_token(base, username, body.password, http)
        MoodleClient(base, token, http).site_info()
    except MoodleError as e:
        if e.code == "invalidlogin":
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Username atau password salah") from None
        if e.code == "service_disabled":
            raise HTTPException(status.HTTP_400_BAD_REQUEST, "Layanan mobile Moodle tidak aktif di situs ini") from None
        raise HTTPException(status.HTTP_400_BAD_REQUEST, f"Gagal login Moodle ({e.code})") from None
    except httpx.TransportError:
        raise HTTPException(status.HTTP_502_BAD_GATEWAY, UNREACHABLE) from None

    return _upsert_and_sync_source(session, body.name, "moodle", base, token, now, http, settings)


@router.post("/task-sources/{source_id}/sync", response_model=TaskSourceOut)
def sync_now(source_id: int, session: Session = Depends(get_session), http: httpx.Client = Depends(get_http),
             now: datetime = Depends(get_now), settings: Settings = Depends(get_app_settings)):
    src = session.get(TaskSource, source_id)
    if src is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Sumber tidak ditemukan")
    if src.last_manual_sync_at is not None and now - src.last_manual_sync_at < MANUAL_SYNC_GAP:
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Tunggu sebentar sebelum menyegarkan lagi")
    src.last_manual_sync_at = now
    session.commit()
    sync_source(session, src, now, http, settings)
    session.refresh(src)
    return _source_out(src)


@router.get("/tasks", response_model=list[TaskOut])
def list_tasks(state: Literal["open", "done"] = Query("open"), session: Session = Depends(get_session),
               now: datetime = Depends(get_now)):
    if state == "open":
        q = (select(Task).where(Task.status.in_(("todo", "overdue")))
             .order_by(case((Task.due_at.is_(None), 1), else_=0), Task.due_at, Task.id))
    else:
        q = (select(Task).where(Task.status.in_(("submitted", "done")),
                                Task.completed_at.is_not(None), Task.completed_at >= now - DONE_KEPT)
             .order_by(Task.completed_at.desc(), Task.id.desc()))
    return [_task_out(t) for t in session.scalars(q)]


def _manual_source(session: Session) -> TaskSource:
    src = session.scalar(select(TaskSource).where(TaskSource.kind == "manual"))
    if src is None:
        src = TaskSource(kind="manual", name="Manual")
        session.add(src)
        session.flush()
    return src


class TaskTextIn(BaseModel):
    text: str = Field(min_length=1, max_length=500)


class TaskPreviewOut(BaseModel):
    title: str
    due_at: datetime | None
    label: str


@router.post("/tasks/parse", response_model=TaskPreviewOut)
def preview_task(body: TaskTextIn, now: datetime = Depends(get_now), settings: Settings = Depends(get_app_settings)):
    """Parse a quick-add line without saving, for the app's confirm sheet."""
    today = now.astimezone(ZoneInfo(settings.timezone)).date()
    p = parse_task_text(body.text, today, settings.timezone)
    return TaskPreviewOut(title=p.title, due_at=p.due_at.astimezone(timezone.utc) if p.due_at else None, label=p.label)


@router.post("/tasks", response_model=TaskOut)
def create_task(body: TaskIn, session: Session = Depends(get_session), now: datetime = Depends(get_now),
                settings: Settings = Depends(get_app_settings)):
    if body.text and body.text.strip():
        today = now.astimezone(ZoneInfo(settings.timezone)).date()
        parsed = parse_task_text(body.text, today, settings.timezone)
        title, due, label = parsed.title, parsed.due_at, parsed.label
    else:
        title, due = body.title.strip(), body.due_at
        label = body.label or label_for(title)
    due_utc = due.astimezone(timezone.utc) if due else None
    t = Task(source_id=_manual_source(session).id, external_id=None, title=title, type="manual",
             due_at=due_utc, status="overdue" if due_utc and due_utc < now else "todo", label=label)
    session.add(t)
    session.commit()
    return _task_out(t)


@router.patch("/tasks/{task_id}", response_model=TaskOut)
def patch_task(task_id: int, body: TaskPatch, session: Session = Depends(get_session),
               now: datetime = Depends(get_now)):
    t = session.get(Task, task_id)
    if t is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Tugas tidak ditemukan")
    if body.done:
        if t.status not in ("done", "submitted"):
            t.status, t.completed_at = "done", now
        if t.submission_status not in ("submitted", "graded"):
            t.submission_status = "done"
    else:
        t.status = "overdue" if t.due_at and t.due_at < now else "todo"
        t.completed_at = None
        if t.submission_status == "done":
            t.submission_status = "new"
    session.commit()
    return _task_out(t)


@router.delete("/tasks/{task_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_task(task_id: int, session: Session = Depends(get_session)):
    t = session.get(Task, task_id)
    if t is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Tugas tidak ditemukan")
    if t.type != "manual":
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Hanya tugas manual yang bisa dihapus")
    session.delete(t)
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
