import asyncio
import json
import sys
import time
from pathlib import Path

from aiohttp.test_utils import TestClient, TestServer

sys.path.insert(0, str(Path(__file__).resolve().parent))
import teras_laptop_agent as agent  # noqa: E402


def test_parse_transcript_summary_extracts_title_and_status(tmp_path):
    conv = tmp_path / "conv-123"
    logs = conv / ".system_generated" / "logs"
    logs.mkdir(parents=True)
    log_file = logs / "transcript.jsonl"
    log_file.write_text(
        json.dumps({"type": "USER_INPUT", "text": "<USER_REQUEST>\nBantu refactor router FastAPI\n</USER_REQUEST>\n<ADDITIONAL_METADATA>ts</ADDITIONAL_METADATA>"}) + "\n"
        + json.dumps({"role": "assistant", "text": "Sudah selesai edit routers/agent.py"}) + "\n",
        encoding="utf-8",
    )

    now = time.time()
    s_running = agent.parse_transcript_summary(conv, now_ts=now)
    assert s_running is not None
    assert s_running["conversation_id"] == "conv-123"
    assert s_running["title"] == "Bantu refactor router FastAPI"
    assert s_running["status"] == "running"
    assert "routers/agent.py" in s_running["last_snippet"]

    s_idle = agent.parse_transcript_summary(conv, now_ts=now + 60)
    assert s_idle["status"] == "idle"


def test_verify_vnc_token_fails_closed():
    assert agent.verify_vnc_token("", "") is False
    assert agent.verify_vnc_token("wrong", "secret-123") is False
    assert agent.verify_vnc_token("secret-123", "secret-123") is True


def test_http_endpoints_auth_files_clipboard_and_lock(tmp_path, monkeypatch):
    monkeypatch.setattr(agent, "VNC_TOKEN", "tok-abc")
    monkeypatch.setattr(agent, "USER_HOME", tmp_path.resolve())
    monkeypatch.setattr(agent, "MAX_FILE_BYTES", 32)
    monkeypatch.setattr(agent, "LAPTOP_SECRET", "")

    docs = tmp_path / "Documents"
    docs.mkdir()
    sample = docs / "hello.txt"
    sample.write_bytes(b"halo-teras")
    big = docs / "big.bin"
    big.write_bytes(b"x" * 64)

    clip_box = {"text": "awal 🚀"}
    monkeypatch.setattr(agent, "_get_windows_clipboard", lambda: clip_box["text"])
    monkeypatch.setattr(agent, "_set_windows_clipboard", lambda txt: clip_box.__setitem__("text", txt))
    locked = {"count": 0}
    monkeypatch.setattr(agent, "_lock_workstation", lambda: locked.__setitem__("count", locked["count"] + 1))

    async def scenario():
        app = agent.build_app()
        async with TestClient(TestServer(app)) as client:
            # Unauthorized rejected
            r = await client.get("/files")
            assert r.status == 401
            r = await client.get("/clipboard")
            assert r.status == 401
            r = await client.post("/actions/lock")
            assert r.status == 401

            hdr = {"X-Teras-Vnc-Token": "tok-abc"}

            # Clipboard roundtrip (UTF-8 + emoji)
            r = await client.get("/clipboard", headers=hdr)
            assert r.status == 200
            assert (await r.json())["text"] == "awal 🚀"
            r = await client.post("/clipboard", headers=hdr, json={"text": "dari HP ✨"})
            assert r.status == 200
            assert clip_box["text"] == "dari HP ✨"

            # Path traversal rejected (403)
            r = await client.get("/files", params={"path": "../.."}, headers=hdr)
            assert r.status == 403
            r = await client.get("/files/download", params={"path": "../secret.txt"}, headers=hdr)
            assert r.status == 403

            # List & download valid file
            r = await client.get("/files", params={"path": "Documents"}, headers=hdr)
            assert r.status == 200
            names = [e["name"] for e in (await r.json())["entries"]]
            assert "hello.txt" in names

            r = await client.get("/files/download", params={"path": "Documents/hello.txt"}, headers=hdr)
            assert r.status == 200
            assert await r.read() == b"halo-teras"

            # Oversize download rejected (413)
            r = await client.get("/files/download", params={"path": "Documents/big.bin"}, headers=hdr)
            assert r.status == 413

            # Upload sanitizes traversal filename & avoids overwrite
            r = await client.post("/files/upload", params={"filename": "../../evil.txt"}, headers=hdr, data=b"abc")
            assert r.status == 200
            body1 = await r.json()
            assert body1["saved_path"].endswith("evil.txt")
            assert (tmp_path / "Downloads" / "TerasTransfer" / "evil.txt").read_bytes() == b"abc"

            r = await client.post("/files/upload", params={"filename": "evil.txt"}, headers=hdr, data=b"def")
            assert r.status == 200
            body2 = await r.json()
            assert body2["saved_path"] != body1["saved_path"]

            # Oversize upload rejected (413)
            r = await client.post("/files/upload", params={"filename": "huge.bin"}, headers=hdr, data=b"z" * 40)
            assert r.status == 413

            # Lock workstation
            r = await client.post("/actions/lock", headers=hdr)
            assert r.status == 200
            assert locked["count"] == 1

    asyncio.run(scenario())
