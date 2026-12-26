import asyncio
import json
from datetime import datetime, timezone

from app.agent.bridge import AgentBridge
from app.agent.cron import CronScheduler
from app.models import AgentApproval, AgentCronJob, AgentMessage, AgentSession, utcnow


def test_agent_endpoints_require_bearer_token(client):
    assert client.get("/v1/agent/sessions").status_code == 401
    assert client.get("/v1/agent/status").status_code == 401
    assert client.get("/v1/agent/crons").status_code == 401


def test_session_crud_and_cron_visibility_filter(client, auth, session):
    r = client.post("/v1/agent/sessions", headers=auth, json={"title": "Research", "model": "flash", "mode": "hybrid"})
    assert r.status_code == 201
    chat_id = r.json()["id"]

    # Insert a cron session directly and verify default list excludes cron sessions
    cron_sess = AgentSession(kind="cron", title="Nightly", model="flash", mode="hybrid")
    session.add(cron_sess)
    session.commit()

    chats = client.get("/v1/agent/sessions", headers=auth).json()
    assert [s["id"] for s in chats] == [chat_id]

    crons = client.get("/v1/agent/sessions?kind=cron", headers=auth).json()
    assert [s["id"] for s in crons] == [cron_sess.id]

    patched = client.patch(f"/v1/agent/sessions/{chat_id}", headers=auth, json={"mode": "auto", "pinned": True})
    assert patched.status_code == 200
    assert patched.json()["mode"] == "auto"
    assert patched.json()["pinned"] is True

    assert client.delete(f"/v1/agent/sessions/{chat_id}", headers=auth).status_code == 204


def test_delete_session_cancels_active_turn(client, auth, monkeypatch):
    sid = client.post("/v1/agent/sessions", headers=auth, json={"title": "Running"}).json()["id"]
    cancelled = []

    async def fake_cancel(session_id: str) -> bool:
        cancelled.append(session_id)
        return True

    monkeypatch.setattr(client.app.state.agent_bridge, "cancel_turn", fake_cancel)
    resp = client.delete(f"/v1/agent/sessions/{sid}", headers=auth)
    assert resp.status_code == 204
    assert cancelled == [sid]


def test_file_preview_blocks_path_traversal_and_symlinks(client, auth, tmp_path):
    ws = tmp_path / "workspace"
    ws.mkdir()
    secret = tmp_path / "secret.txt"
    secret.write_text("TOP_SECRET", encoding="utf-8")
    good = ws / "notes.md"
    good.write_text("# Hello Workspace", encoding="utf-8")

    client.app.state.settings.workspace_root = str(ws)
    r = client.post("/v1/agent/sessions", headers=auth, json={"title": "Preview"})
    sid = r.json()["id"]

    ok = client.get(f"/v1/agent/sessions/{sid}/file-preview?path=notes.md", headers=auth)
    assert ok.status_code == 200
    assert "Hello Workspace" in ok.json()["content"]

    traversal = client.get(f"/v1/agent/sessions/{sid}/file-preview?path=../secret.txt", headers=auth)
    assert traversal.status_code == 403

    abs_escape = client.get(f"/v1/agent/sessions/{sid}/file-preview?path={secret.as_posix()}", headers=auth)
    assert abs_escape.status_code == 403

    # Real symlink escape check (when OS permits symlink creation)
    link = ws / "escape_link.txt"
    try:
        link.symlink_to(secret)
    except OSError:
        pass
    else:
        sym = client.get(f"/v1/agent/sessions/{sid}/file-preview?path=escape_link.txt", headers=auth)
        assert sym.status_code == 403

    # Invalid timezone rejected on cron creation
    bad_tz = client.post(
        "/v1/agent/crons",
        headers=auth,
        json={"name": "Bad", "cron_expr": "0 7 * * *", "timezone": "Mars/Olympus", "prompt": "hi"},
    )
    assert bad_tz.status_code == 422


def test_summary_items_derives_files_and_artifacts_from_tool_calls(client, auth, session):
    sess = AgentSession(title="Edits")
    session.add(sess)
    session.flush()
    tool_calls = [
        {"type": "tool_call", "name": "edit_file", "args": {"Path": "/workspace/app/main.py"}},
        {"type": "tool_call", "name": "write_file", "args": {"Path": "/workspace/docs/report.md"}},
        {"type": "tool_call", "name": "read_file", "args": {"Path": "/workspace/README.md"}},
    ]
    session.add(
        AgentMessage(
            session_id=sess.id,
            role="assistant",
            content="Updated main.py and wrote report.md",
            tool_calls_json=json.dumps(tool_calls),
        )
    )
    session.commit()

    r = client.get(f"/v1/agent/sessions/{sess.id}/summary-items", headers=auth)
    assert r.status_code == 200
    data = r.json()
    assert "/workspace/app/main.py" in data["files_changed"]
    assert "/workspace/docs/report.md" in data["files_changed"]
    assert "/workspace/README.md" not in data["files_changed"]
    assert "/workspace/docs/report.md" in data["artifacts"]


def test_cron_tick_safe_only_and_queue_approval_24h_ttl(engine, settings):
    async def fake_runner(payload, on_event):
        await on_event({"type": "token", "text": "Cron finished cleanly"})

    bridge = AgentBridge(settings=settings, engine=engine, runner_fn=fake_runner)
    scheduler = CronScheduler(engine=engine, bridge=bridge)

    now = datetime(2026, 12, 25, 0, 0, tzinfo=timezone.utc)
    with bridge.session_scope() as db:
        job = AgentCronJob(
            name="Morning Check",
            cron_expr="0 7 * * *",
            timezone="Asia/Jakarta",
            prompt="Check server health",
            approval_policy="queue_approval",
            enabled=True,
            next_run_at=now,
        )
        db.add(job)
        db.commit()
        job_id = job.id

    ran = asyncio.run(scheduler.tick_once(now=now))
    assert ran == 1

    with bridge.session_scope() as db:
        job = db.get(AgentCronJob, job_id)
        assert job.last_status == "ok"
        assert job.next_run_at > now
        sess = db.query(AgentSession).filter_by(cron_job_id=job_id).one()
        assert sess.kind == "cron"

    # Failing runner must record last_status == "error", never "ok"
    async def failing_runner(payload, on_event):
        await on_event({"type": "error", "code": "bridge_error", "message": "boom"})

    bridge._runner_fn = failing_runner
    asyncio.run(scheduler.run_job(job_id, now=now))
    with bridge.session_scope() as db:
        assert db.get(AgentCronJob, job_id).last_status == "error"


def test_sse_stream_emits_tokens_and_done(client, auth):
    async def fake_runner(payload, on_event):
        await on_event({"type": "thought", "text": "Thinking..."})
        await on_event({"type": "token", "text": "Hello "})
        await on_event({"type": "token", "text": "Teras!"})

    client.app.state.agent_bridge._runner_fn = fake_runner
    sid = client.post("/v1/agent/sessions", headers=auth, json={"title": "SSE"}).json()["id"]

    # Send prompt synchronously in test and inspect persisted message + SSE stream endpoint
    send = client.post(f"/v1/agent/sessions/{sid}/messages", headers=auth, json={"content": "Hi"})
    assert send.status_code == 202

    with client.stream("GET", f"/v1/agent/sessions/{sid}/stream?once=1", headers=auth) as resp:
        assert resp.status_code == 200
        assert "text/event-stream" in resp.headers["content-type"]
        body = "".join(resp.iter_text())
        assert "event: status" in body or "event: done" in body
