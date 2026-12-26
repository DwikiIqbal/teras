import asyncio
from datetime import timedelta

import pytest

from app.agent.bridge import AgentBridge
from app.agent.gate import classify_tool, needs_approval
from app.agent.ntfy import send_ntfy
from app.config import Settings
from app.models import AgentApproval, AgentSession, utcnow


def test_hybrid_allows_read_gates_write_and_shell():
    assert classify_tool("read_file", {"Path": "/workspace/a.py"}) == "read"
    assert classify_tool("search_web", {"query": "fastapi"}) == "read"
    assert needs_approval("hybrid", set(), "read_file", {}) == (False, "read")
    assert needs_approval("hybrid", set(), "edit_file", {"Path": "/workspace/a.py"}) == (True, "write")
    assert needs_approval("hybrid", set(), "run_command", {"CommandLine": "ls"}) == (True, "shell")


def test_allow_for_session_never_bypasses_external_or_destructive():
    approved = {"youtube_publish", "telegram_send", "run_command", "edit_file", "execute"}
    assert needs_approval("auto", approved, "youtube_publish", {"visibility": "public"}) == (True, "external")
    assert needs_approval("auto", approved, "telegram_send", {"text": "hi"}) == (True, "external")
    # Destructive shell variants must stay hard-gated even in auto mode and ACP kind=execute
    for bad_cmd in ("rm -rf /", "rm -fr /workspace", "rm -r -f /tmp/x", "rm --recursive --force .", "find / -delete", "mkfs.ext4 /dev/sda"):
        assert needs_approval("auto", approved, "Execute: shell", {"CommandLine": bad_cmd}, tool_kind="execute") == (
            True,
            "destructive",
        ), bad_cmd
    # Read prefix with delete/write must NOT be classified as read
    assert classify_tool("get_and_delete", {}) == "destructive"
    # Unknown tool fails closed even in auto mode
    assert needs_approval("auto", set(), "mystery_custom_tool", {}) == (True, "unknown")
    # Auto mode must block writes outside /workspace
    assert needs_approval("auto", set(), "edit_file", {"Path": "/home/teras-agent/.gemini/settings.json"}) == (
        True,
        "write",
    )
    # Non-destructive workspace write approved for session is allowed in hybrid
    assert needs_approval("hybrid", approved, "edit_file", {"Path": "/workspace/a.py"}) == (False, "write")


def test_auto_mode_allows_workspace_write_and_safe_shell():
    assert needs_approval("auto", set(), "edit_file", {"Path": "/workspace/a.py"}) == (False, "write")
    assert needs_approval("auto", set(), "run_command", {"CommandLine": "pytest -q"}) == (False, "shell")


def test_read_outside_workspace_requires_approval_even_in_auto():
    assert needs_approval("auto", set(), "read_file", {"Path": "/workspace/README.md"}) == (False, "read")
    assert needs_approval("auto", set(), "read_file", {"Path": "/home/teras-agent/.gemini/settings.json"}) == (
        True,
        "read",
    )
    assert needs_approval("hybrid", set(), "list_dir", {"DirectoryPath": "/etc"}) == (True, "read")
    assert needs_approval("auto", set(), "read_file", {"path": "../secret.env"}) == (True, "read")


def test_approval_timeout_expires_and_unblocks(engine, settings):
    bridge = AgentBridge(settings=settings, engine=engine, approval_timeout_seconds=0.05)
    with bridge.session_scope() as db:
        sess = AgentSession(title="Timeout test", mode="hybrid")
        db.add(sess)
        db.commit()
        sid = sess.id

    decision = asyncio.run(
        bridge.request_approval(
            session_id=sid,
            tool_name="run_command",
            tool_args={"CommandLine": "echo hi"},
            summary="Run echo hi",
            risk_level="shell",
        )
    )
    assert decision == "expired"
    with bridge.session_scope() as db:
        appr = db.query(AgentApproval).filter_by(session_id=sid).one()
        assert appr.status == "expired"
        assert appr.resolved_at is not None


def test_bridge_detects_quota_and_auth_errors_and_notifies_ntfy(engine, settings, monkeypatch):
    sent = []

    async def fake_ntfy(cfg, title, message, session_id=None, priority="default"):
        sent.append((title, message, session_id, priority))

    monkeypatch.setattr("app.agent.bridge.send_ntfy", fake_ntfy)

    async def fake_auth_fail_runner(payload, on_event):
        await on_event({"type": "error", "code": "auth_required", "message": "Please run agy login"})

    bridge = AgentBridge(settings=settings, engine=engine, runner_fn=fake_auth_fail_runner)
    with bridge.session_scope() as db:
        sess = AgentSession(title="Auth test")
        db.add(sess)
        db.commit()
        sid = sess.id

    asyncio.run(bridge.run_turn_sync(session_id=sid, prompt="hello"))
    assert bridge.auth_state == "auth_required"
    assert any(p == "high" and "login" in m.lower() for _, m, _, p in sent)

    async def fake_quota_runner(payload, on_event):
        await on_event({"type": "error", "code": "quota_exceeded", "message": "5-hour quota limit reached"})

    bridge2 = AgentBridge(settings=settings, engine=engine, runner_fn=fake_quota_runner)
    events = []
    asyncio.run(bridge2.run_turn_sync(session_id=sid, prompt="hello again", on_event_hook=events.append))
    assert any(e.get("type") == "status" and "quota" in e.get("message", "").lower() for e in events)
    assert any("quota" in t.lower() or "quota" in m.lower() for t, m, _, _ in sent)
    assert "docker compose exec -it agent agy login --no-browser" in sent[0][1]

    # Recovery after successful turn resets auth_state and quota message
    async def fake_ok_runner(payload, on_event):
        await on_event({"type": "token", "text": "back online"})

    bridge._runner_fn = fake_ok_runner
    asyncio.run(bridge.run_turn_sync(session_id=sid, prompt="ping"))
    assert bridge.auth_state == "ok"


def test_queued_approval_expires_after_ttl_and_grants_one_time_on_resume(engine, settings):
    bridge = AgentBridge(settings=settings, engine=engine)
    with bridge.session_scope() as db:
        sess = AgentSession(title="Cron Queued", kind="cron")
        db.add(sess)
        db.flush()
        expired = AgentApproval(
            session_id=sess.id,
            tool_name="youtube_publish",
            tool_args_json='{"id":"v1"}',
            summary="Publish v1",
            risk_level="external",
            status="pending",
            expires_at=utcnow() - timedelta(seconds=10),
        )
        valid = AgentApproval(
            session_id=sess.id,
            tool_name="youtube_publish",
            tool_args_json='{"id":"v2"}',
            summary="Publish v2",
            risk_level="external",
            status="pending",
            expires_at=utcnow() + timedelta(hours=24),
        )
        db.add_all([expired, valid])
        db.commit()
        exp_id, val_id, sid = expired.id, valid.id, sess.id

    # Resolving expired approval marks it expired and does not approve
    res_exp = asyncio.run(bridge.resolve_approval(exp_id, "approve_once"))
    assert res_exp is not None and res_exp.status == "expired"

    # Approving valid queued approval records a one-time grant consumed once
    bridge._runner_fn = lambda payload, on_event: asyncio.sleep(0)
    res_ok = asyncio.run(bridge.resolve_approval(val_id, "approve_once"))
    assert res_ok is not None and res_ok.status == "approved_once"
    assert bridge.consume_one_time_grant(sid, "youtube_publish", {"id": "v2"}) is True
    assert bridge.consume_one_time_grant(sid, "youtube_publish", {"id": "v2"}) is False


def test_ntfy_handles_non_ascii_title_without_crash(monkeypatch):
    posted = {}

    class FakeClient:
        async def __aenter__(self):
            return self
        async def __aexit__(self, *a):
            return None
        async def post(self, url, content=b"", headers=None):
            # Verify headers are ASCII-encodable like real HTTP/1.1
            for k, v in (headers or {}).items():
                k.encode("ascii")
                v.encode("ascii")
            posted["headers"] = headers

    monkeypatch.setattr("app.agent.ntfy.httpx.AsyncClient", lambda timeout=5.0: FakeClient())
    cfg = Settings(api_token="t", ntfy_url="http://ntfy", ntfy_topic="teras")
    asyncio.run(send_ntfy(cfg, title="Butuh Izin · 🚀", message="Jalankan perintah"))
    assert "headers" in posted
