from datetime import datetime, timedelta, timezone
from urllib.parse import parse_qs

import httpx
import pytest
from cryptography.fernet import Fernet
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import Settings
from app.db import get_session
from app.main import create_app
from app.models import Task, TaskSource
from app.routers.tasks import get_http, get_now

NOW = datetime(2026, 12, 11, 3, 0, tzinfo=timezone.utc)  # Friday 10:00 WIB
IFLAB = "https://praktikum-iflab.gunadarma.ac.id"
SECRET = "very-secret-moodle-token"


class Clock:
    def __init__(self):
        self.now = NOW


@pytest.fixture
def clock():
    return Clock()


@pytest.fixture
def moodle():
    state = {"valid": True, "events": []}

    def handler(request: httpx.Request):
        f = {k: v[0] for k, v in parse_qs(request.content.decode()).items()}
        if request.url.path == "/login/token.php":
            if f.get("username") == "dwiki" and f.get("password") == "pass123":
                return httpx.Response(200, json={"token": SECRET})
            return httpx.Response(200, json={"errorcode": "invalidlogin"})
        if not state["valid"]:
            return httpx.Response(200, json={"exception": "x", "errorcode": "invalidtoken"})
        fn = f["wsfunction"]
        if fn == "core_webservice_get_site_info":
            return httpx.Response(200, json={"userid": 7, "fullname": "D", "sitename": "IFLab"})
        if fn == "core_calendar_get_action_events_by_timesort":
            return httpx.Response(200, json={"events": state["events"]})
        if fn == "mod_assign_get_submission_status":
            return httpx.Response(200, json={"lastattempt": {"submission": {"status": "new"}}})
        return httpx.Response(200, json={"attempts": []})

    state["handler"] = handler
    return state


@pytest.fixture
def api(engine, clock, moodle):
    settings = Settings(api_token="test-token", secret_key=Fernet.generate_key().decode())
    app = create_app(settings)

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    app.dependency_overrides[get_now] = lambda: clock.now
    app.dependency_overrides[get_http] = lambda: httpx.Client(transport=httpx.MockTransport(moodle["handler"]))
    with TestClient(app, headers={"Authorization": "Bearer test-token"}) as c:
        yield c


def source_body(secret=SECRET):
    return {"kind": "moodle", "name": "IFLab", "base_url": IFLAB, "secret": secret}


def test_requires_token(engine):
    app = create_app(Settings(api_token="test-token"))
    with TestClient(app) as c:
        assert c.get("/v1/tasks").status_code == 401
        assert c.get("/v1/task-sources").status_code == 401


def test_invalid_token_is_rejected_and_nothing_stored(api, moodle, session):
    moodle["valid"] = False
    r = api.post("/v1/task-sources", json=source_body())
    assert r.status_code == 400
    assert r.json()["detail"] == "Token tidak valid"
    assert session.scalar(select(TaskSource).where(TaskSource.name == "IFLab")) is None


def test_saving_source_stores_encrypted_syncs_and_never_returns_secret(api, moodle, session):
    moodle["events"] = [{"id": 1, "name": "Laporan is due", "modulename": "assign", "instance": 11,
                         "timesort": int((NOW + timedelta(days=1)).timestamp()),
                         "course": {"fullname": "Basis Data"}, "url": "https://x/1"}]
    r = api.post("/v1/task-sources", json=source_body())
    assert r.status_code == 200, r.text
    assert SECRET not in r.text
    body = r.json()
    assert body["has_secret"] is True and body["last_error"] is None and body["last_sync_at"]

    stored = session.scalar(select(TaskSource).where(TaskSource.name == "IFLab"))
    assert stored.secret_encrypted and SECRET not in stored.secret_encrypted

    listing = api.get("/v1/task-sources")
    assert SECRET not in listing.text
    assert {s["name"] for s in listing.json()} >= {"IFLab", "Manual"}
    assert all("secret" not in s and "secret_encrypted" not in s for s in listing.json())

    tasks = api.get("/v1/tasks", params={"state": "open"}).json()
    assert [t["title"] for t in tasks] == ["Laporan"]
    assert tasks[0]["label"] == "IFLab"

    # Saving again upserts by name (no duplicate source).
    assert api.post("/v1/task-sources", json=source_body("another-token")).status_code == 200
    assert session.scalars(select(TaskSource).where(TaskSource.name == "IFLab")).all().__len__() == 1


def test_switching_ical_to_token_drops_old_open_ical_tasks(api, moodle, session):
    ics = ("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:9@iflab\r\nSUMMARY:Laporan is due\r\n"
           "DTSTAMP:20261211T000000Z\r\nDTSTART:20261212T160000Z\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n")
    old = moodle["handler"]
    moodle["handler"] = lambda r: httpx.Response(200, text=ics) if r.method == "GET" else old(r)
    body = {"kind": "ical", "name": "IFLab", "base_url": IFLAB, "secret": IFLAB + "/calendar/export_execute.php?a=1"}
    assert api.post("/v1/task-sources", json=body).status_code == 200
    assert [t["title"] for t in api.get("/v1/tasks").json()] == ["Laporan"]

    moodle["events"] = [{"id": 1, "name": "Laporan is due", "modulename": "assign", "instance": 11,
                         "timesort": int((NOW + timedelta(days=1)).timestamp()),
                         "course": {"fullname": "Basis Data"}, "url": "https://x/1"}]
    assert api.post("/v1/task-sources", json=source_body()).status_code == 200
    open_tasks = api.get("/v1/tasks").json()
    assert len(open_tasks) == 1
    assert session.scalar(select(Task).where(Task.external_id == "9@iflab")) is None


def test_http_clients_do_not_follow_redirects():
    from app.routers.tasks import get_http as dep
    gen = dep()
    client = next(gen)
    assert client.follow_redirects is False
    gen.close()


def test_worker_logging_silences_httpx_urls():
    import logging

    from app.cli import configure_logging
    configure_logging()
    assert logging.getLogger("httpx").getEffectiveLevel() >= logging.WARNING
    assert logging.getLogger("httpcore").getEffectiveLevel() >= logging.WARNING


def test_unknown_site_address_is_rejected(api):
    body = source_body() | {"base_url": "http://192.168.0.10:2283"}
    assert api.post("/v1/task-sources", json=body).status_code == 400


def test_ical_link_must_belong_to_the_site(api):
    body = {"kind": "ical", "name": "IFLab", "base_url": IFLAB, "secret": "https://evil.example/cal.ics"}
    assert api.post("/v1/task-sources", json=body).status_code == 400


def test_manual_sync_is_rate_limited(api, clock):
    src = api.post("/v1/task-sources", json=source_body()).json()
    first = api.post(f"/v1/task-sources/{src['id']}/sync")
    assert first.status_code == 200
    clock.now = NOW + timedelta(minutes=3)
    second = api.post(f"/v1/task-sources/{src['id']}/sync")
    assert second.status_code == 429
    assert second.json()["detail"] == "Tunggu sebentar sebelum menyegarkan lagi"
    clock.now = NOW + timedelta(minutes=6)
    assert api.post(f"/v1/task-sources/{src['id']}/sync").status_code == 200


def test_manual_tasks_open_list_order_patch_and_delete(api):
    a = api.post("/v1/tasks", json={"text": "baca jurnal 20/12"}).json()
    b = api.post("/v1/tasks", json={"text": "laporan AKL jumat"}).json()
    c = api.post("/v1/tasks", json={"text": "beli kabel"}).json()
    assert b["title"] == "laporan AKL" and b["label"] == "Lab" and b["type"] == "manual"
    assert b["due_at"].startswith("2026-12-11T16:59")  # 23:59 WIB

    open_ids = [t["id"] for t in api.get("/v1/tasks", params={"state": "open"}).json()]
    assert open_ids == [b["id"], a["id"], c["id"]]

    assert api.patch(f"/v1/tasks/{b['id']}", json={"done": True}).json()["status"] == "done"
    assert [t["id"] for t in api.get("/v1/tasks", params={"state": "done"}).json()] == [b["id"]]
    assert api.patch(f"/v1/tasks/{b['id']}", json={"done": False}).json()["status"] == "todo"

    assert api.delete(f"/v1/tasks/{c['id']}").status_code == 204
    assert c["id"] not in [t["id"] for t in api.get("/v1/tasks", params={"state": "open"}).json()]


def test_parse_preview_does_not_store(api, session):
    r = api.post("/v1/tasks/parse", json={"text": "tugas bootcamp RAG senin jam 13.00"})
    assert r.status_code == 200
    assert r.json() == {"title": "tugas bootcamp RAG", "due_at": "2026-12-14T06:00:00Z", "label": "Bootcamp"}
    assert api.get("/v1/tasks", params={"state": "open"}).json() == []


def test_structured_manual_task(api):
    r = api.post("/v1/tasks", json={"title": "Demo RAG", "due_at": "2026-12-14T13:00:00+07:00", "label": "Bootcamp"})
    assert r.status_code == 200
    assert r.json()["label"] == "Bootcamp" and r.json()["due_at"].startswith("2026-12-14T06:00")


def test_moodle_task_cannot_be_deleted_but_can_be_ticked(api, moodle, session):
    moodle["events"] = [{"id": 1, "name": "Kuis", "modulename": "quiz", "instance": 5,
                         "timesort": int((NOW + timedelta(days=1)).timestamp()),
                         "course": {"fullname": "X"}, "url": "https://x/q"}]
    api.post("/v1/task-sources", json=source_body())
    task = session.scalar(select(Task).where(Task.external_id == "quiz:5"))
    assert api.delete(f"/v1/tasks/{task.id}").status_code == 400
    assert api.patch(f"/v1/tasks/{task.id}", json={"done": True}).json()["status"] == "done"


def test_done_list_keeps_30_days(api, clock):
    t = api.post("/v1/tasks", json={"text": "beli kabel"}).json()
    api.patch(f"/v1/tasks/{t['id']}", json={"done": True})
    clock.now = NOW + timedelta(days=31)
    assert api.get("/v1/tasks", params={"state": "done"}).json() == []


def test_moodle_login_exchanges_token_switches_from_ical_and_rejects_bad_login(api, session):
    from app.config import Settings
    from app.crypto import decrypt_secret

    # Existing iCal source switches cleanly to moodle via moodle-login
    session.add(TaskSource(kind="ical", name="IFLab", base_url=IFLAB, secret_encrypted="old"))
    session.commit()

    bad = api.post("/v1/task-sources/moodle-login", json={
        "name": "IFLab", "base_url": IFLAB, "username": "dwiki", "password": "wrong",
    })
    assert bad.status_code == 400 and "salah" in bad.json()["detail"].lower()

    evil = api.post("/v1/task-sources/moodle-login", json={
        "name": "IFLab", "base_url": "https://evil.example", "username": "dwiki", "password": "pass123",
    })
    assert evil.status_code == 400

    ok = api.post("/v1/task-sources/moodle-login", json={
        "name": "IFLab", "base_url": IFLAB, "username": "dwiki", "password": "pass123",
    })
    assert ok.status_code == 200, ok.text
    data = ok.json()
    assert data["kind"] == "moodle" and data["has_secret"] is True and data["last_error"] is None
    assert SECRET not in ok.text and "pass123" not in ok.text
    src = session.scalar(select(TaskSource).where(TaskSource.name == "IFLab"))
    assert src.kind == "moodle" and src.moodle_userid == 7
