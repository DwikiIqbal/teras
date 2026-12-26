from datetime import datetime, timedelta, timezone
from urllib.parse import parse_qs

import httpx
import pytest
from cryptography.fernet import Fernet
from sqlalchemy import select

from app.config import Settings
from app.crypto import encrypt_secret
from app.models import Task, TaskSource
from app.tugas.sync import BACKFILL_FROM, sync_all, sync_source

NOW = datetime(2026, 12, 11, 3, 0, tzinfo=timezone.utc)  # 10:00 WIB
IFLAB = "https://praktikum-iflab.gunadarma.ac.id"
VCLASS = "https://v-class.gunadarma.ac.id"


@pytest.fixture
def cfg():
    return Settings(api_token="t", secret_key=Fernet.generate_key().decode())


def add_source(session, cfg, name, base, token="tok", kind="moodle"):
    src = TaskSource(kind=kind, name=name, base_url=base, secret_encrypted=encrypt_secret(token, cfg))
    session.add(src)
    session.commit()
    return src


def ev(id_, modulename, instance, due: datetime, name="Tugas", course="Basis Data"):
    return {"id": id_, "name": name, "modulename": modulename, "instance": instance,
            "timesort": int(due.timestamp()), "course": {"fullname": course},
            "url": f"https://x/mod/{modulename}/view.php?id={id_}"}


class FakeMoodle:
    """Routes by host; per-site behaviour is configurable."""

    def __init__(self):
        self.events: dict[str, list[dict]] = {}
        self.courses: dict[str, list[dict]] = {}
        self.assignments: dict[str, list[dict]] = {}
        self.quizzes: dict[str, list[dict]] = {}
        self.submission: dict[int, str] = {}
        self.grading: dict[int, tuple[str | None, str | None]] = {}
        self.quiz_states: dict[int, str] = {}
        self.finished_quizzes: set[int] = set()
        self.fail: dict[str, Exception | dict] = {}
        self.fn_fail: dict[str, dict] = {}
        self.calls: list[dict] = []

    def __call__(self, request: httpx.Request) -> httpx.Response:
        host = request.url.host
        f = {k: v[0] for k, v in parse_qs(request.content.decode()).items()}
        f["_host"] = host
        self.calls.append(f)
        failure = self.fail.get(host)
        if isinstance(failure, Exception):
            raise failure
        if isinstance(failure, dict):
            return httpx.Response(200, json=failure)
        fn = f["wsfunction"]
        if fn in self.fn_fail:
            return httpx.Response(200, json=self.fn_fail[fn])
        if fn == "core_webservice_get_site_info":
            return httpx.Response(200, json={"userid": 42, "fullname": "Dwiki", "sitename": host})
        if fn == "core_calendar_get_action_events_by_timesort":
            return httpx.Response(200, json={"events": self.events.get(host, [])})
        if fn == "core_enrol_get_users_courses":
            return httpx.Response(200, json=self.courses.get(host, []))
        if fn == "mod_assign_get_assignments":
            return httpx.Response(200, json={"courses": self.assignments.get(host, [])})
        if fn == "mod_quiz_get_quizzes_by_courses":
            return httpx.Response(200, json={"quizzes": self.quizzes.get(host, [])})
        if fn == "mod_assign_get_submission_status":
            aid = int(f["assignid"])
            st = self.submission.get(aid, "new")
            grading_status, grade_text = self.grading.get(aid, (None, None))
            payload = {"lastattempt": {"submission": {"status": st}}}
            if grading_status:
                payload["lastattempt"]["gradingstatus"] = grading_status
            if grade_text:
                payload["feedback"] = {"gradefordisplay": grade_text}
            return httpx.Response(200, json=payload)
        if fn == "mod_quiz_get_user_attempts":
            qid = int(f["quizid"])
            if qid in self.quiz_states:
                return httpx.Response(200, json={"attempts": [{"state": self.quiz_states[qid]}]})
            done = qid in self.finished_quizzes
            return httpx.Response(200, json={"attempts": [{"state": "finished"}] if done else []})
        raise AssertionError(f"unexpected wsfunction {fn}")


def http(fake) -> httpx.Client:
    return httpx.Client(transport=httpx.MockTransport(fake))


def tasks(session, src):
    return {t.external_id: t for t in session.scalars(select(Task).where(Task.source_id == src.id))}


def test_first_sync_adds_tasks_with_labels_types_and_backfill_window(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    due = NOW + timedelta(days=1)
    fake.events["praktikum-iflab.gunadarma.ac.id"] = [
        ev(1, "assign", 1001, due, name="Laporan Modul 5 is due"),
        ev(2, "quiz", 2002, due, name="Kuis 6 closes"),
        ev(3, "forum", 3003, due, name="Diskusi"),
    ]
    fake.finished_quizzes.add(2002)

    report = sync_source(session, src, NOW, http(fake), cfg)

    assert (report.added, report.updated, report.error) == (3, 0, None)
    t = tasks(session, src)
    assert t["assign:1001"].type == "assignment" and t["assign:1001"].status == "todo"
    assert t["assign:1001"].title == "Laporan Modul 5"
    assert t["assign:1001"].label == "IFLab" and t["assign:1001"].course_name == "Basis Data"
    assert t["assign:1001"].due_at == due.replace(microsecond=0)
    assert t["quiz:2002"].type == "quiz" and t["quiz:2002"].status == "done"
    assert t["quiz:2002"].title == "Kuis 6"
    assert t["forum:3003"].type == "other"
    assert src.moodle_userid == 42 and src.last_sync_at == NOW and src.last_error is None
    window = next(c for c in fake.calls if c["wsfunction"] == "core_calendar_get_action_events_by_timesort")
    assert int(window["timesortfrom"]) == int(BACKFILL_FROM.timestamp())
    assert int(window["timesortto"]) == int((NOW + timedelta(days=60)).timestamp())


def test_later_sync_uses_seven_day_window_and_updates_due_in_place(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    host = "praktikum-iflab.gunadarma.ac.id"
    fake.events[host] = [ev(1, "assign", 1001, NOW + timedelta(days=1))]
    sync_source(session, src, NOW, http(fake), cfg)

    later = NOW + timedelta(hours=2)
    fake.events[host] = [ev(1, "assign", 1001, NOW + timedelta(days=3))]
    fake.calls.clear()
    report = sync_source(session, src, later, http(fake), cfg)

    assert (report.added, report.updated) == (0, 1)
    t = tasks(session, src)
    assert len(t) == 1
    assert t["assign:1001"].due_at == (NOW + timedelta(days=3)).replace(microsecond=0)
    window = next(c for c in fake.calls if c["wsfunction"] == "core_calendar_get_action_events_by_timesort")
    assert int(window["timesortfrom"]) == int((later - timedelta(days=7)).timestamp())


def test_submitted_assignment_and_past_due_statuses(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    fake.events["praktikum-iflab.gunadarma.ac.id"] = [
        ev(1, "assign", 1001, NOW + timedelta(days=1)),
        ev(2, "assign", 1002, NOW - timedelta(days=1)),
    ]
    fake.submission[1001] = "submitted"
    sync_source(session, src, NOW, http(fake), cfg)
    t = tasks(session, src)
    assert t["assign:1001"].status == "submitted"
    assert t["assign:1002"].status == "overdue"


def test_invalid_token_sets_error_while_other_site_still_syncs(session, cfg):
    iflab = add_source(session, cfg, "IFLab", IFLAB)
    vclass = add_source(session, cfg, "V-Class", VCLASS)
    fake = FakeMoodle()
    fake.fail["praktikum-iflab.gunadarma.ac.id"] = {"exception": "moodle_exception", "errorcode": "invalidtoken"}
    fake.events["v-class.gunadarma.ac.id"] = [ev(9, "assign", 9009, NOW + timedelta(days=2))]

    sync_all(session, NOW, http(fake), cfg, force=True)

    session.refresh(iflab)
    session.refresh(vclass)
    assert iflab.last_error == "Token tidak valid, ambil ulang di Security keys"
    assert iflab.last_sync_at is None
    assert vclass.last_error is None and vclass.last_sync_at == NOW
    assert "assign:9009" in tasks(session, vclass)


def test_timeout_keeps_previous_tasks(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    host = "praktikum-iflab.gunadarma.ac.id"
    fake.events[host] = [ev(1, "assign", 1001, NOW + timedelta(days=1))]
    sync_source(session, src, NOW, http(fake), cfg)

    fake.fail[host] = httpx.ConnectTimeout("timed out")
    report = sync_source(session, src, NOW + timedelta(hours=1), http(fake), cfg)

    assert report.error == "Situs tidak bisa dihubungi"
    session.refresh(src)
    assert src.last_error == "Situs tidak bisa dihubungi"
    assert src.last_sync_at == NOW
    assert set(tasks(session, src)) == {"assign:1001"}


def test_recently_attempted_source_is_skipped_unless_forced(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    sync_source(session, src, NOW, http(fake), cfg)
    fake.calls.clear()

    sync_all(session, NOW + timedelta(minutes=20), http(fake), cfg)
    assert fake.calls == []

    sync_all(session, NOW + timedelta(minutes=20), http(fake), cfg, force=True)
    assert fake.calls != []


def test_failed_source_is_retried_after_an_hour_not_every_loop(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    fake.fail["praktikum-iflab.gunadarma.ac.id"] = httpx.ConnectTimeout("timed out")
    sync_all(session, NOW, http(fake), cfg)
    fake.calls.clear()
    sync_all(session, NOW + timedelta(minutes=10), http(fake), cfg)
    assert fake.calls == []
    sync_all(session, NOW + timedelta(minutes=61), http(fake), cfg)
    assert fake.calls != []


def test_local_done_override_survives_sync_until_moodle_reports_submitted(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    host = "praktikum-iflab.gunadarma.ac.id"
    fake.events[host] = [ev(1, "assign", 1001, NOW + timedelta(days=1))]
    sync_source(session, src, NOW, http(fake), cfg)
    t = tasks(session, src)["assign:1001"]
    t.status = "done"
    session.commit()

    sync_source(session, src, NOW + timedelta(hours=1), http(fake), cfg)
    assert tasks(session, src)["assign:1001"].status == "done"

    fake.submission[1001] = "submitted"
    sync_source(session, src, NOW + timedelta(hours=2), http(fake), cfg)
    assert tasks(session, src)["assign:1001"].status == "submitted"


def test_task_missing_from_fetch_is_kept_and_marked_submitted_when_moodle_says_so(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    host = "praktikum-iflab.gunadarma.ac.id"
    fake.events[host] = [ev(1, "assign", 1001, NOW + timedelta(days=1))]
    sync_source(session, src, NOW, http(fake), cfg)

    fake.events[host] = []
    sync_source(session, src, NOW + timedelta(hours=1), http(fake), cfg)
    assert tasks(session, src)["assign:1001"].status == "todo"

    fake.submission[1001] = "submitted"
    sync_source(session, src, NOW + timedelta(hours=2), http(fake), cfg)
    assert tasks(session, src)["assign:1001"].status == "submitted"


def test_two_events_for_one_activity_make_one_task(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    due = NOW + timedelta(days=2)
    fake.events["praktikum-iflab.gunadarma.ac.id"] = [
        ev(1, "assign", 1001, NOW + timedelta(days=1), name="Laporan should be completed"),
        ev(2, "assign", 1001, due, name="Laporan is due"),
    ]
    report = sync_source(session, src, NOW, http(fake), cfg)
    assert report.error is None and report.added == 1
    t = tasks(session, src)
    assert list(t) == ["assign:1001"]
    assert t["assign:1001"].due_at == due.replace(microsecond=0)


def test_expired_token_accessexception_reads_as_invalid_token(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    fake.fail["praktikum-iflab.gunadarma.ac.id"] = {"exception": "x", "errorcode": "accessexception"}
    assert sync_source(session, src, NOW, http(fake), cfg).error == "Token tidak valid, ambil ulang di Security keys"


def test_ical_skips_opens_events_keeps_deadline(session, cfg):
    url = "https://praktikum-iflab.gunadarma.ac.id/calendar/export_execute.php?authtoken=x"
    src = add_source(session, cfg, "IFLab", IFLAB, token=url, kind="ical")

    def ev(uid, summary, start):
        return (f"BEGIN:VEVENT\r\nUID:{uid}\r\nSUMMARY:{summary}\r\nDTSTAMP:20261211T000000Z\r\n"
                f"DTSTART:{start}\r\nEND:VEVENT\r\n")

    ics = ("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n"
           + ev("1@iflab", "Pre Test (LP) opens", "20261212T043000Z")
           + ev("2@iflab", "Pre Test (LP) closes", "20261212T063000Z")
           + ev("3@iflab", "Kuis dibuka", "20261212T043000Z")
           + ev("4@iflab", "LA 7 is due", "20261213T003000Z")
           + "END:VCALENDAR\r\n")
    fake_http = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(200, text=ics)))
    sync_source(session, src, NOW, fake_http, cfg)
    assert sorted(tasks(session, src)) == ["2@iflab", "4@iflab"]
    assert tasks(session, src)["2@iflab"].title == "Pre Test (LP)"


def test_ical_source_upserts_by_uid(session, cfg):
    url = "https://praktikum-iflab.gunadarma.ac.id/calendar/export_execute.php?authtoken=x"
    src = add_source(session, cfg, "IFLab", IFLAB, token=url, kind="ical")
    ics = (
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:1@iflab\r\nSUMMARY:Laporan is due\r\n"
        "DTSTAMP:20261211T000000Z\r\nDTSTART:20261212T160000Z\r\nCATEGORIES:Basis Data\r\nEND:VEVENT\r\n"
        "END:VCALENDAR\r\n"
    )
    fake_http = httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(200, text=ics)))
    report = sync_source(session, src, NOW, fake_http, cfg)
    assert report.added == 1
    t = tasks(session, src)["1@iflab"]
    assert t.status == "todo" and t.label == "IFLab" and t.title == "Laporan"
    assert t.submission_status == "calendar_only"
    assert sync_source(session, src, NOW + timedelta(hours=1), fake_http, cfg).updated == 1
    assert len(tasks(session, src)) == 1


def test_moodle_course_assignments_draft_graded_and_quizzes(session, cfg):
    src = add_source(session, cfg, "V-Class", VCLASS)
    fake = FakeMoodle()
    host = "v-class.gunadarma.ac.id"
    due = int((NOW + timedelta(days=2)).timestamp())
    fake.courses[host] = [{"id": 11, "fullname": "Kecerdasan Buatan", "shortname": "AI"}]
    fake.assignments[host] = [
        {
            "id": 11,
            "fullname": "Kecerdasan Buatan",
            "assignments": [
                {"id": 501, "cmid": 91, "name": "Draft Makalah", "duedate": due, "intro": "<p>Buat laporan PDF</p>"},
                {"id": 502, "cmid": 92, "name": "Tugas Akhir", "duedate": due, "intro": "<b>Upload zip</b>"},
                {"id": 503, "cmid": 93, "name": "Tugas Tanpa Tenggat", "duedate": 0, "intro": ""},
            ],
        }
    ]
    fake.quizzes[host] = [
        {"id": 601, "cmid": 94, "coursemodule": 94, "course": 11, "coursefullname": "Kecerdasan Buatan",
         "name": "Kuis Pertemuan 7", "timeclose": due, "intro": "Pilihan ganda"},
    ]
    fake.submission[501] = "draft"
    fake.submission[502] = "submitted"
    fake.grading[502] = ("graded", "95.00 / 100.00")
    fake.quiz_states[601] = "inprogress"

    report = sync_source(session, src, NOW, http(fake), cfg)
    assert report.error is None and report.added == 4
    t = tasks(session, src)
    assert t["assign:501"].submission_status == "draft" and t["assign:501"].status == "todo"
    assert t["assign:501"].description == "Buat laporan PDF" and t["assign:501"].course_id == 11
    assert t["assign:502"].submission_status == "graded" and t["assign:502"].grade_text == "95.00 / 100.00"
    assert t["assign:502"].status == "submitted"
    assert t["assign:503"].due_at is None and t["assign:503"].submission_status == "new"
    assert t["quiz:601"].submission_status == "in_progress" and t["quiz:601"].status == "todo"


def test_moodle_courses_permission_denied_falls_back_to_events(session, cfg):
    src = add_source(session, cfg, "IFLab", IFLAB)
    fake = FakeMoodle()
    fake.events["praktikum-iflab.gunadarma.ac.id"] = [ev(1, "assign", 1001, NOW + timedelta(days=1))]
    fake.fn_fail["core_enrol_get_users_courses"] = {"exception": "webservice_access_exception", "errorcode": "webservice_not_enabled"}

    report = sync_source(session, src, NOW, http(fake), cfg)
    assert report.error is None and report.added == 1
    assert tasks(session, src)["assign:1001"].status == "todo"
