"""Sync Moodle / iCal task sources into the task table (read-only toward Moodle)."""
import logging
import re
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

import httpx
from cryptography.fernet import InvalidToken
from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.config import Settings
from app.crypto import decrypt_secret
from app.models import Task, TaskSource
from app.tugas.ical import fetch_ical_events
from app.tugas.moodle import AssignmentDetail, MoodleClient, MoodleError, QuizDetail

log = logging.getLogger(__name__)

# Owner decision 2026-12-11: a source's first sync backfills from 1 November 2026 (WIB).
BACKFILL_FROM = datetime(2026, 11, 1, tzinfo=ZoneInfo("Asia/Jakarta")).astimezone(timezone.utc)
LOOKBACK = timedelta(days=7)
LOOKAHEAD = timedelta(days=60)
AUTO_INTERVAL = timedelta(minutes=60)

TOKEN_INVALID = "Token tidak valid, ambil ulang di Security keys"
# Moodle answers accessexception for an expired token (and deletes it, so later calls say invalidtoken).
TOKEN_ERRORS = ("invalidtoken", "accessexception")
UNREACHABLE = "Situs tidak bisa dihubungi"
ICAL_INVALID = "Link kalender tidak valid, salin ulang dari Export calendar"
SECRET_UNREADABLE = "Kunci tersimpan tidak bisa dibuka, simpan ulang"

_SUFFIX = re.compile(r"\s+(is due|closes|opens|should be completed|is due to be graded)$", re.IGNORECASE)
_TYPES = {"assign": "assignment", "quiz": "quiz"}


@dataclass(frozen=True)
class SyncReport:
    added: int
    updated: int
    error: str | None


@dataclass(frozen=True)
class _Item:
    external_id: str
    title: str
    course_name: str | None
    type: str
    due_at: datetime | None
    status: str
    url: str | None
    submission_status: str | None = None
    grade_text: str | None = None
    description: str | None = None
    course_id: int | None = None


def clean_title(name: str) -> str:
    return _SUFFIX.sub("", name.strip()) or name.strip()


def _open_status(due: datetime | None, now: datetime) -> str:
    return "overdue" if due is not None and due < now else "todo"


def _window_start(source: TaskSource, now: datetime) -> datetime:
    start = now - LOOKBACK
    if source.last_sync_at is None and BACKFILL_FROM < start:
        return BACKFILL_FROM
    return start


def _assign_detail(client: MoodleClient, assign_id: int) -> AssignmentDetail:
    try:
        return client.assignment_detail(assign_id)
    except MoodleError as e:
        if e.code in TOKEN_ERRORS:
            raise
        log.info("assignment status denied (%s); deadline only", e.code)
        return AssignmentDetail(status="unknown")


def _quiz_detail(client: MoodleClient, quiz_id: int, userid: int) -> QuizDetail:
    try:
        return client.quiz_detail(quiz_id, userid)
    except MoodleError as e:
        if e.code in TOKEN_ERRORS:
            raise
        log.info("quiz attempts denied (%s); deadline only", e.code)
        return QuizDetail(state="unknown")


def _resolve_assign_status(detail: AssignmentDetail, due: datetime | None, now: datetime) -> tuple[str, str | None, str | None]:
    if detail.grading_status == "graded" or detail.grade_text:
        return "submitted", "graded", detail.grade_text
    if detail.status == "submitted":
        return "submitted", "submitted", None
    if detail.status == "draft":
        return _open_status(due, now), "draft", None
    if detail.status == "new":
        return _open_status(due, now), "new", None
    return _open_status(due, now), None, None


def _resolve_quiz_status(detail: QuizDetail, due: datetime | None, now: datetime) -> tuple[str, str | None]:
    if detail.state == "finished":
        return "done", "submitted"
    if detail.state == "inprogress":
        return _open_status(due, now), "in_progress"
    if detail.state == "new":
        return _open_status(due, now), "new"
    return _open_status(due, now), None


def _in_sync_window(due: datetime | None, lo: datetime, hi: datetime) -> bool:
    return due is None or (lo <= due <= hi)


def _merge_item(prev: _Item | None, new: _Item) -> _Item:
    if prev is None:
        return new
    # Prefer non-null due_at, taking the later deadline when two events exist for the same activity
    due_at = prev.due_at
    if new.due_at is not None and (due_at is None or new.due_at > due_at):
        due_at = new.due_at
    return _Item(
        external_id=prev.external_id,
        title=new.title or prev.title,
        course_name=new.course_name or prev.course_name,
        type=new.type or prev.type,
        due_at=due_at,
        status=new.status if prev.status in ("todo", "overdue") else prev.status,
        url=new.url or prev.url,
        submission_status=new.submission_status or prev.submission_status,
        grade_text=new.grade_text or prev.grade_text,
        description=new.description or prev.description,
        course_id=new.course_id or prev.course_id,
    )


def _moodle_items(session: Session, source: TaskSource, now: datetime, http: httpx.Client, settings: Settings | None) -> list[_Item]:
    client = MoodleClient(source.base_url or "", decrypt_secret(source.secret_encrypted or "", settings), http)
    info = client.site_info()
    source.moodle_userid = info.userid
    lo = _window_start(source, now)
    hi = now + LOOKAHEAD

    by_id: dict[str, _Item] = {}
    assign_cache: dict[int, AssignmentDetail] = {}
    quiz_cache: dict[int, QuizDetail] = {}

    def get_assign(aid: int) -> AssignmentDetail:
        if aid not in assign_cache:
            assign_cache[aid] = _assign_detail(client, aid)
        return assign_cache[aid]

    def get_quiz(qid: int) -> QuizDetail:
        if qid not in quiz_cache:
            quiz_cache[qid] = _quiz_detail(client, qid, info.userid)
        return quiz_cache[qid]

    events = client.action_events(int(lo.timestamp()), int(hi.timestamp()))
    for e in events:
        due = datetime.fromtimestamp(e.timesort, tz=timezone.utc)
        sub_status: str | None = None
        grade_text: str | None = None
        if e.modulename == "assign":
            status, sub_status, grade_text = _resolve_assign_status(get_assign(e.instance), due, now)
        elif e.modulename == "quiz":
            status, sub_status = _resolve_quiz_status(get_quiz(e.instance), due, now)
        else:
            status = _open_status(due, now)
        ext = f"{e.modulename}:{e.instance}"
        item = _Item(
            external_id=ext,
            title=clean_title(e.name),
            course_name=e.course_name or None,
            type=_TYPES.get(e.modulename, "other"),
            due_at=due,
            status=status,
            url=e.url or None,
            submission_status=sub_status,
            grade_text=grade_text,
        )
        by_id[ext] = _merge_item(by_id.get(ext), item)

    # Also pull enrolled course assignments & quizzes for rich metadata, no-deadline work, and draft/graded status.
    try:
        courses = client.user_courses(info.userid)
    except MoodleError as e:
        if e.code in TOKEN_ERRORS:
            raise
        log.info("user_courses unavailable (%s); continuing with action events", e.code)
        courses = []

    course_ids = [c.id for c in courses]
    course_names = {c.id: c.fullname for c in courses if c.fullname}

    if course_ids:
        try:
            assignments = client.course_assignments(course_ids)
        except MoodleError as e:
            if e.code in TOKEN_ERRORS:
                raise
            log.info("course_assignments unavailable (%s)", e.code)
            assignments = []
        for a in assignments:
            due = datetime.fromtimestamp(a.duedate, tz=timezone.utc) if a.duedate > 0 else None
            if not _in_sync_window(due, lo, hi):
                continue
            status, sub_status, grade_text = _resolve_assign_status(get_assign(a.id), due, now)
            ext = f"assign:{a.id}"
            item = _Item(
                external_id=ext,
                title=clean_title(a.name),
                course_name=a.course_name or course_names.get(a.course_id) or None,
                type="assignment",
                due_at=due,
                status=status,
                url=a.url or None,
                submission_status=sub_status,
                grade_text=grade_text,
                description=a.intro or None,
                course_id=a.course_id or None,
            )
            by_id[ext] = _merge_item(by_id.get(ext), item)

        try:
            quizzes = client.course_quizzes(course_ids)
        except MoodleError as e:
            if e.code in TOKEN_ERRORS:
                raise
            log.info("course_quizzes unavailable (%s)", e.code)
            quizzes = []
        for q in quizzes:
            due = datetime.fromtimestamp(q.timeclose, tz=timezone.utc) if q.timeclose > 0 else None
            if not _in_sync_window(due, lo, hi):
                continue
            status, sub_status = _resolve_quiz_status(get_quiz(q.id), due, now)
            ext = f"quiz:{q.id}"
            item = _Item(
                external_id=ext,
                title=clean_title(q.name),
                course_name=q.course_name or course_names.get(q.course_id) or None,
                type="quiz",
                due_at=due,
                status=status,
                url=q.url or None,
                submission_status=sub_status,
                description=q.intro or None,
                course_id=q.course_id or None,
            )
            by_id[ext] = _merge_item(by_id.get(ext), item)

    items = list(by_id.values())

    # Moodle drops submitted work from action events: re-check open tasks that disappeared.
    seen = {i.external_id for i in items}
    open_tasks = session.scalars(
        select(Task).where(Task.source_id == source.id, Task.status.in_(("todo", "overdue")))
    )
    for t in open_tasks:
        if t.external_id in seen or not t.external_id:
            continue
        kind, _, inst = t.external_id.partition(":")
        if not inst.isdigit():
            continue
        if kind == "assign":
            status, sub_status, grade_text = _resolve_assign_status(get_assign(int(inst)), t.due_at, now)
            t.submission_status = sub_status or t.submission_status
            t.grade_text = grade_text or t.grade_text
            if status == "submitted":
                t.status = "submitted"
                t.completed_at = t.completed_at or now
        elif kind == "quiz":
            status, sub_status = _resolve_quiz_status(get_quiz(int(inst)), t.due_at, now)
            t.submission_status = sub_status or t.submission_status
            if status == "done":
                t.status = "done"
                t.completed_at = t.completed_at or now
    return items


def _ical_items(source: TaskSource, now: datetime, http: httpx.Client, settings: Settings | None) -> list[_Item]:
    url = decrypt_secret(source.secret_encrypted or "", settings)
    lo, hi = _window_start(source, now), now + LOOKAHEAD
    return [
        _Item(
            external_id=e.uid,
            title=clean_title(e.title),
            course_name=e.course_name,
            type="other",
            due_at=e.due_at,
            status=_open_status(e.due_at, now),
            url=None,
            submission_status="calendar_only",
        )
        for e in fetch_ical_events(url, http)
        if lo <= e.due_at <= hi and not _is_opening(e.title)
    ]


def _is_opening(title: str) -> bool:
    """Quiz/assignment "opens" events are not deadlines; the matching "closes"/"is due" event is."""
    t = title.strip().lower()
    return t.endswith(" opens") or t.endswith(" dibuka")


def _error_message(exc: Exception) -> str:
    if isinstance(exc, MoodleError):
        if exc.code in TOKEN_ERRORS:
            return TOKEN_INVALID
        if exc.code == "ical_forbidden":
            return ICAL_INVALID
        if exc.code == "ical_unreachable":
            return UNREACHABLE
        return f"Gagal sinkron ({exc.code})"
    if isinstance(exc, httpx.TransportError):
        return UNREACHABLE
    if isinstance(exc, InvalidToken):
        return SECRET_UNREADABLE
    if isinstance(exc, RuntimeError):
        return str(exc)
    return "Gagal sinkron"


def sync_source(session: Session, source: TaskSource, now: datetime, http: httpx.Client,
                settings: Settings | None = None) -> SyncReport:
    source_id = source.id
    try:
        if source.kind == "moodle":
            items = _moodle_items(session, source, now, http, settings)
        elif source.kind == "ical":
            items = _ical_items(source, now, http, settings)
        else:
            return SyncReport(0, 0, None)
        existing = {t.external_id: t for t in session.scalars(select(Task).where(Task.source_id == source_id))}
        added = updated = 0
        for it in items:
            t = existing.get(it.external_id)
            if t is None:
                session.add(Task(
                    source_id=source_id,
                    external_id=it.external_id,
                    title=it.title,
                    course_name=it.course_name,
                    type=it.type,
                    due_at=it.due_at,
                    status=it.status,
                    url=it.url,
                    label=source.name,
                    submission_status=it.submission_status,
                    grade_text=it.grade_text,
                    description=it.description,
                    course_id=it.course_id,
                    completed_at=now if it.status in ("done", "submitted") else None,
                ))
                added += 1
                continue
            status = it.status
            if t.status == "done" and status in ("todo", "overdue"):
                status = "done"  # local "Tandai selesai" override until Moodle reports submitted
            t.title, t.course_name, t.type, t.due_at, t.url, t.label = (
                it.title, it.course_name, it.type, it.due_at, it.url, source.name)
            t.submission_status = it.submission_status
            if it.grade_text is not None:
                t.grade_text = it.grade_text
            if it.description is not None:
                t.description = it.description
            if it.course_id is not None:
                t.course_id = it.course_id
            if status != t.status:
                t.status = status
                t.completed_at = now if status in ("done", "submitted") else None
            updated += 1
        source.last_sync_at = now
        source.last_attempt_at = now
        source.last_error = None
        session.commit()
        return SyncReport(added, updated, None)
    except Exception as exc:  # noqa: BLE001 - one source failing must not stop the others
        session.rollback()
        message = _error_message(exc)
        log.warning("task sync for source %s failed: %s", source_id, message)
        src = session.get(TaskSource, source_id)
        src.last_error = message
        src.last_attempt_at = now
        session.commit()
        return SyncReport(0, 0, message)


def mark_overdue(session: Session, now: datetime) -> None:
    session.execute(update(Task).where(Task.status == "todo", Task.due_at.is_not(None), Task.due_at < now)
                    .values(status="overdue"))
    session.commit()


def sync_all(session: Session, now: datetime, http: httpx.Client, settings: Settings | None = None,
             force: bool = False) -> dict[str, SyncReport]:
    reports: dict[str, SyncReport] = {}
    sources = session.scalars(select(TaskSource).where(TaskSource.kind.in_(("moodle", "ical")),
                                                       TaskSource.secret_encrypted.is_not(None))).all()
    for src in sources:
        if not force and src.last_attempt_at is not None and now - src.last_attempt_at < AUTO_INTERVAL:
            continue
        reports[src.name] = sync_source(session, src, now, http, settings)
    mark_overdue(session, now)
    return reports
