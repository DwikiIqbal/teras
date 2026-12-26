"""Tests for Hermes dynamic folder MCP tools and multi-session chat API (Task 5)."""
import json
from pathlib import Path

import httpx
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import Settings
from app.db import get_session
from app.hermes import confirm, tools
from app.main import create_app
from app.models import AgentConfirmation, HermesMessage, HermesSession, ScanDoc, ScanFolder


def _make_app(settings: Settings, engine, handler=None):
    app = create_app(settings)
    app.state.engine = engine
    if handler is not None:
        app.state.hermes_http = httpx.Client(transport=httpx.MockTransport(handler))

    def _session():
        with Session(engine) as s:
            yield s

    app.dependency_overrides[get_session] = _session
    return app


def test_hermes_create_nested_folder_idempotent_and_save_doc(engine, session, tmp_path):
    settings = Settings(api_token="test-token", scan_dir=str(tmp_path))

    f1 = tools.create_folder(session, settings, name="Akuntansi A", parent_path="tugas")
    session.commit()
    assert f1["status"] == "ok"
    assert f1["path"] == "tugas/akuntansi-a"
    assert f1["name"] == "Akuntansi A"

    # Idempotent: calling again returns the existing folder without error
    f2 = tools.create_folder(session, settings, name="Akuntansi A", parent_path="tugas")
    session.commit()
    assert f2["status"] == "ok"
    assert f2["id"] == f1["id"]
    assert f2["path"] == "tugas/akuntansi-a"

    children = tools.list_folders(session, settings, parent_path="tugas")
    assert any(c["path"] == "tugas/akuntansi-a" for c in children)

    saved = tools.save_document_to_arsip(
        session,
        settings,
        title="Ringkasan Jurnal Penyesuaian",
        content="# Jurnal Penyesuaian\nDebit beban, kredit kas.",
        folder="tugas/akuntansi-a",
    )
    session.commit()
    assert saved["status"] == "ok"
    assert saved["folder"] == "tugas/akuntansi-a"
    assert (Path(settings.scan_dir) / f"{saved['scan_id']}.pdf").is_file()

    listed = tools.list_scans(session, settings, folder="tugas/akuntansi-a")
    assert len(listed) == 1
    assert listed[0]["id"] == saved["scan_id"]

    # Create another nested folder and move the scan there
    dest = tools.create_folder(session, settings, name="Semester 5", parent_path="tugas/akuntansi-a")
    session.commit()
    assert dest["path"] == "tugas/akuntansi-a/semester-5"

    moved = tools.move_scan(session, settings, scan_id=saved["scan_id"], folder_path="tugas/akuntansi-a/semester-5")
    session.commit()
    assert moved["status"] == "ok"
    assert moved["folder"] == "tugas/akuntansi-a/semester-5"

    assert tools.list_scans(session, settings, folder="tugas/akuntansi-a") == []
    dest_scans = tools.list_scans(session, settings, folder="tugas/akuntansi-a/semester-5")
    assert len(dest_scans) == 1 and dest_scans[0]["id"] == saved["scan_id"]


def test_hermes_delete_nonempty_folder_requires_confirmation_and_preserves_docs(engine, session, tmp_path):
    settings = Settings(api_token="test-token", scan_dir=str(tmp_path))

    f1 = tools.create_folder(session, settings, name="Akuntansi A", parent_path="tugas")
    f_sub = tools.create_folder(session, settings, name="UTS", parent_path="tugas/akuntansi-a")
    session.commit()
    assert f_sub["path"] == "tugas/akuntansi-a/uts"

    doc1 = tools.save_document_to_arsip(
        session, settings, title="Catatan 1", content="Isi catatan 1", folder="tugas/akuntansi-a"
    )
    doc2 = tools.save_document_to_arsip(
        session, settings, title="Soal UTS", content="Isi soal UTS", folder="tugas/akuntansi-a/uts"
    )
    session.commit()

    # System folder deletion is refused immediately
    refused = tools.delete_folder(session, settings, folder_path="tugas")
    assert refused["status"] == "refused"
    assert session.query(AgentConfirmation).count() == 0

    # Non-empty custom folder queues confirmation
    queued = tools.delete_folder(session, settings, folder_path="tugas/akuntansi-a")
    session.commit()
    assert queued["status"] == "pending_confirmation"
    conf_id = queued["confirmation_id"]

    # Folder and docs still intact before approval
    assert session.get(ScanFolder, f1["id"]) is not None
    assert session.get(ScanDoc, doc1["scan_id"]).folder == "tugas/akuntansi-a"

    # Approve moves all descendant docs to parent ("tugas") and deletes folder subtree
    decided = confirm.decide(session, conf_id, approve=True)
    assert decided.status == "approved"

    session.expire_all()
    assert session.get(ScanFolder, f1["id"]) is None
    assert session.get(ScanFolder, f_sub["id"]) is None
    d1 = session.get(ScanDoc, doc1["scan_id"])
    d2 = session.get(ScanDoc, doc2["scan_id"])
    assert d1 is not None and d1.folder == "tugas"
    assert d2 is not None and d2.folder == "tugas"


def test_hermes_sessions_crud_and_isolation(hermes_settings, engine):
    captured_headers: list[str] = []

    def handler(request: httpx.Request) -> httpx.Response:
        captured_headers.append(request.headers.get("X-Hermes-Session-Id", ""))
        body = json.loads(request.content.decode("utf-8"))
        user_text = body["messages"][0]["content"]
        return httpx.Response(
            200,
            json={"choices": [{"message": {"role": "assistant", "content": f"Balas: {user_text}"}}]},
        )

    app = _make_app(hermes_settings, engine, handler)
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app, headers=headers) as c:
        # Create two sessions (default title "Obrolan baru")
        s1_resp = c.post("/v1/hermes/sessions", json={})
        assert s1_resp.status_code == 201, s1_resp.text
        s1 = s1_resp.json()
        assert s1["title"] == "Obrolan baru"

        s2_resp = c.post("/v1/hermes/sessions", json={"title": "Riset Skripsi"})
        assert s2_resp.status_code == 201, s2_resp.text
        s2 = s2_resp.json()
        assert s2["title"] == "Riset Skripsi"

        # Send chat on session 1 with a long message -> should auto-title <= 60 chars
        long_msg = "Tolong ringkas pengeluaran makan bulan ini dan bandingkan dengan target tabungan laptop"
        r1 = c.post("/v1/hermes/chat", json={"text": long_msg, "session_id": s1["id"]})
        assert r1.status_code == 201, r1.text

        # Send chat on session 2
        r2 = c.post("/v1/hermes/chat", json={"text": "Cari referensi NLP", "session_id": s2["id"]})
        assert r2.status_code == 201, r2.text

        # Distinct X-Hermes-Session-Id headers sent
        assert captured_headers == [f"teras-session-{s1['id']}", f"teras-session-{s2['id']}"]

        # Messages are isolated per session
        m1 = c.get("/v1/hermes/messages", params={"session_id": s1["id"]}).json()
        m2 = c.get("/v1/hermes/messages", params={"session_id": s2["id"]}).json()
        assert len(m1) == 2
        assert m1[0]["content"] == long_msg
        assert m1[1]["status"] == "done"
        assert len(m2) == 2
        assert m2[0]["content"] == "Cari referensi NLP"
        assert m2[1]["status"] == "done"

        # Auto-title applied to s1 ("Obrolan baru"), s2 kept its explicit title
        sessions = {s["id"]: s for s in c.get("/v1/hermes/sessions").json()}
        assert sessions[s1["id"]]["title"] != "Obrolan baru"
        assert len(sessions[s1["id"]]["title"]) <= 60
        assert sessions[s1["id"]]["title"].startswith("Tolong ringkas pengeluaran")
        assert sessions[s2["id"]]["title"] == "Riset Skripsi"

        # Rename session 1
        patched = c.patch(f"/v1/hermes/sessions/{s1['id']}", json={"title": "Evaluasi Keuangan"})
        assert patched.status_code == 200, patched.text
        assert patched.json()["title"] == "Evaluasi Keuangan"

        # Delete session 2
        deleted = c.delete(f"/v1/hermes/sessions/{s2['id']}")
        assert deleted.status_code == 204
        remaining_ids = {s["id"] for s in c.get("/v1/hermes/sessions").json()}
        assert s2["id"] not in remaining_ids
        assert s1["id"] in remaining_ids
        assert c.get("/v1/hermes/messages", params={"session_id": s2["id"]}).status_code == 404


def test_legacy_messages_visible_in_default_session(hermes_settings, engine, session):
    # Legacy messages inserted without session_id
    session.add_all(
        [
            HermesMessage(role="user", kind="text", content="Pesan lama 1", status="done"),
            HermesMessage(role="assistant", kind="text", content="Jawaban lama 1", status="done"),
        ]
    )
    session.commit()

    app = _make_app(hermes_settings, engine, lambda r: httpx.Response(200))
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app, headers=headers) as c:
        sessions = c.get("/v1/hermes/sessions").json()
        utama = next((s for s in sessions if s["title"] == "Obrolan Utama"), None)
        assert utama is not None
        assert utama["last_message_preview"] is not None
        assert "Jawaban lama 1" in utama["last_message_preview"]

        msgs = c.get("/v1/hermes/messages", params={"session_id": utama["id"]}).json()
        assert len(msgs) == 2
        assert [m["content"] for m in msgs] == ["Pesan lama 1", "Jawaban lama 1"]

        # New session does not see legacy messages
        new_s = c.post("/v1/hermes/sessions", json={"title": "Kosong"}).json()
        assert c.get("/v1/hermes/messages", params={"session_id": new_s["id"]}).json() == []


def test_delete_last_session_recreates_persisted_default_session(hermes_settings, engine, session):
    app = _make_app(hermes_settings, engine, lambda r: httpx.Response(200))
    headers = {"Authorization": "Bearer test-token"}
    with TestClient(app, headers=headers) as c:
        # Delete every existing session
        for s in c.get("/v1/hermes/sessions").json():
            assert c.delete(f"/v1/hermes/sessions/{s['id']}").status_code == 204

        # Listing sessions recreates and persists "Obrolan Utama"
        recreated = c.get("/v1/hermes/sessions").json()
        assert len(recreated) == 1
        assert recreated[0]["title"] == "Obrolan Utama"
        new_id = recreated[0]["id"]

        # Must actually be committed in DB (not rolled back on request close)
        session.expire_all()
        assert session.get(HermesSession, new_id) is not None

        # Follow-up requests in a fresh DB session must find it (200, not 404)
        msgs_resp = c.get("/v1/hermes/messages", params={"session_id": new_id})
        assert msgs_resp.status_code == 200, msgs_resp.text
        assert msgs_resp.json() == []

        rename_resp = c.patch(f"/v1/hermes/sessions/{new_id}", json={"title": "Utama Baru"})
        assert rename_resp.status_code == 200, rename_resp.text
        assert rename_resp.json()["title"] == "Utama Baru"

