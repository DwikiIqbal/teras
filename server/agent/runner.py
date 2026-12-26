#!/usr/bin/env python3
"""Thin stdlib HTTP/NDJSON runner inside the isolated teras-agent container.

Spawns `agy` in ACP or stream-json mode (per AGY_PROTOCOL) and streams NDJSON
events back to teras-api. Zero third-party Python dependencies required.
"""
import hmac
import json
import os
import subprocess
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SECRET = os.environ.get("TERAS_AGENT_INTERNAL_SECRET", "")
PROTOCOL = os.environ.get("AGY_PROTOCOL", "acp")
PORT = int(os.environ.get("RUNNER_PORT", "8788"))
TERAS_MCP_URL = os.environ.get("TERAS_MCP_URL", "http://api:8787/internal/mcp")
PUSAT_MCP_URL = os.environ.get("PUSAT_MCP_URL", "")
PUSAT_MCP_TOKEN = os.environ.get("PP_HERMES_TOOL_TOKEN", "")

_active_procs: dict[str, subprocess.Popen] = {}
_perm_events: dict[str, tuple[str, threading.Event, dict]] = {}
_models_cache: tuple[float, list[dict]] = (0.0, [])
_lock = threading.Lock()

_LEGACY_MODEL_MAP = {
    "flash": "gemini-helium-high",
    "flash_lite": "gemini-helium-low",
    "pro": "gemini-4-neon-high",
}


def _infer_family(model_id: str, name: str) -> str:
    low = f"{model_id} {name}".lower()
    for fam in ("Neon", "Carbon", "Hydrogen", "Helium", "Orchestrator", "Claude"):
        if fam.lower() in low:
            return fam
    return "Other"


def parse_models_output(raw: str) -> list[dict]:
    models: list[dict] = []
    for line in raw.splitlines():
        if "\t" not in line:
            continue
        mid, name = line.split("\t", 1)
        mid, name = mid.strip(), name.strip()
        if not mid or mid.startswith("Fetching"):
            continue
        models.append({"id": mid, "name": name, "family": _infer_family(mid, name)})
    return models


def resolve_model_id(model: str | None) -> str:
    clean = (model or "").strip()
    if not clean:
        return "gemini-4-neon-high"
    return _LEGACY_MODEL_MAP.get(clean.lower(), clean)


def fetch_models() -> list[dict]:
    global _models_cache
    now = time.monotonic()
    if _models_cache[1] and (now - _models_cache[0]) < 300.0:
        return _models_cache[1]
    try:
        res = subprocess.run(["agy", "models"], capture_output=True, text=True, timeout=15, env=child_env())
        parsed = parse_models_output(res.stdout or "")
        if parsed:
            _models_cache = (now, parsed)
            return parsed
    except (OSError, subprocess.TimeoutExpired):
        pass
    return _models_cache[1]


def child_env() -> dict[str, str]:
    """Strip internal control secrets before spawning agy so shell tools cannot read them."""
    env = dict(os.environ)
    for k in ("TERAS_AGENT_INTERNAL_SECRET", "TERAS_API_TOKEN", "POSTGRES_PASSWORD", "TERAS_NTFY_TOKEN", "PP_HERMES_TOOL_TOKEN"):
        env.pop(k, None)
    return env


def select_permission_outcome(options: list[dict], allow: bool) -> dict:
    """Strictly pick allow_once on allow or reject_once/reject_always on deny; fail closed via cancelled."""
    if allow:
        for opt in options:
            if opt.get("kind") == "allow_once" and opt.get("optionId"):
                return {"outcome": "selected", "optionId": opt["optionId"]}
        return {"outcome": "cancelled"}
    for want in ("reject_once", "reject_always"):
        for opt in options:
            if opt.get("kind") == want and opt.get("optionId"):
                return {"outcome": "selected", "optionId": opt["optionId"]}
    return {"outcome": "cancelled"}


def is_prompt_final_response(msg: dict, prompt_id: int) -> bool:
    return msg.get("id") == prompt_id and "method" not in msg


def _terminate_proc(proc: subprocess.Popen) -> None:
    try:
        proc.terminate()
        proc.wait(timeout=5)
    except subprocess.TimeoutExpired:
        proc.kill()
        proc.wait(timeout=2)
    except OSError:
        pass


def _authorized(headers) -> bool:
    supplied = headers.get("X-Teras-Internal-Secret", "")
    return bool(SECRET) and bool(supplied) and hmac.compare_digest(supplied, SECRET)


def _emit(wfile, obj: dict, emit_lock: threading.Lock) -> None:
    with emit_lock:
        try:
            wfile.write((json.dumps(obj, ensure_ascii=False) + "\n").encode("utf-8"))
            wfile.flush()
        except OSError:
            pass


def _drain_stderr(proc: subprocess.Popen, wfile, emit_lock: threading.Lock) -> threading.Thread:
    def _worker():
        if not proc.stderr:
            return
        buf: list[str] = []
        for line in proc.stderr:
            s = line.strip()
            if s:
                buf.append(s)
        if buf:
            text = "\n".join(buf)[-1000:]
            _emit(wfile, {"type": "error", "code": "stderr", "message": text}, emit_lock)

    t = threading.Thread(target=_worker, daemon=True)
    t.start()
    return t


class RunnerHandler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        return

    def do_GET(self):
        if self.path == "/health":
            try:
                ok = subprocess.run(["agy", "login", "--status"], capture_output=True, timeout=10).returncode == 0
            except (OSError, subprocess.TimeoutExpired):
                ok = False
            body = json.dumps({"ok": True, "signed_in": ok, "protocol": PROTOCOL}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(body)
            return
        if self.path == "/models":
            if not _authorized(self.headers):
                self.send_response(401)
                self.end_headers()
                return
            body = json.dumps({"models": fetch_models()}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(body)
            return
        self.send_response(404)
        self.end_headers()

    def do_POST(self):
        if not _authorized(self.headers):
            self.send_response(401)
            self.end_headers()
            return

        length = int(self.headers.get("Content-Length", "0"))
        body = json.loads(self.rfile.read(length) or b"{}")

        if self.path.startswith("/cancel/"):
            sid = self.path.split("/cancel/", 1)[1]
            with _lock:
                proc = _active_procs.pop(sid, None)
                to_wake = [(ev, box) for psid, ev, box in _perm_events.values() if psid == sid]
            for ev, box in to_wake:
                box["allow"] = False
                ev.set()
            if proc:
                _terminate_proc(proc)
            self.send_response(200)
            self.end_headers()
            return

        if self.path.startswith("/permission/"):
            req_id = self.path.split("/permission/", 1)[1]
            with _lock:
                slot = _perm_events.get(req_id)
            if slot:
                _, ev, box = slot
                box["allow"] = bool(body.get("allow", False))
                ev.set()
            self.send_response(200)
            self.end_headers()
            return

        if self.path == "/turn":
            self.send_response(200)
            self.send_header("Content-Type", "application/x-ndjson")
            self.end_headers()
            self._run_turn(body)
            return

        self.send_response(404)
        self.end_headers()

    def _run_turn(self, payload: dict) -> None:
        sid = str(payload.get("session_id", uuid.uuid4()))
        prompt = str(payload.get("prompt", ""))
        model = resolve_model_id(payload.get("model"))
        agy_conv = payload.get("agy_conversation_id")
        emit_lock = threading.Lock()

        if PROTOCOL == "acp":
            self._run_acp(sid, prompt, model, agy_conv, emit_lock)
        else:
            self._run_stream_json(sid, prompt, model, agy_conv, emit_lock)

    def _run_stream_json(self, sid: str, prompt: str, model: str, agy_conv: str | None, emit_lock: threading.Lock) -> None:
        cmd = ["agy", "-p", prompt, "--output-format", "stream-json", "--model", model]
        if agy_conv:
            cmd.extend(["--resume", str(agy_conv)])
        proc = subprocess.Popen(
            cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, cwd="/workspace", env=child_env()
        )
        with _lock:
            _active_procs[sid] = proc
        stderr_thread = _drain_stderr(proc, self.wfile, emit_lock)
        try:
            assert proc.stdout is not None
            for line in proc.stdout:
                raw = line.strip()
                if not raw:
                    continue
                try:
                    item = json.loads(raw)
                except json.JSONDecodeError:
                    _emit(self.wfile, {"type": "token", "text": raw + "\n"}, emit_lock)
                    continue
                if cid := item.get("conversation_id") or item.get("session_id"):
                    _emit(self.wfile, {"type": "conversation_id", "agy_conversation_id": cid}, emit_lock)
                itype = str(item.get("type", ""))
                if itype in ("thought", "thinking", "reasoning"):
                    _emit(self.wfile, {"type": "thought", "text": item.get("text") or item.get("delta") or ""}, emit_lock)
                elif itype in ("tool_call", "tool_use"):
                    _emit(self.wfile, {"type": "tool_call", "name": item.get("name"), "args": item.get("args") or item.get("input") or {}}, emit_lock)
                elif itype == "tool_result":
                    _emit(self.wfile, {"type": "tool_result", "name": item.get("name"), "output": str(item.get("output") or "")[:2000]}, emit_lock)
                elif itype == "error":
                    _emit(self.wfile, {"type": "error", "code": item.get("code", "agy_error"), "message": item.get("message", raw)}, emit_lock)
                else:
                    text = item.get("text") or item.get("delta") or item.get("result") or ""
                    if text:
                        _emit(self.wfile, {"type": "token", "text": str(text)}, emit_lock)
            proc.wait(timeout=10)
            stderr_thread.join(timeout=2)
        finally:
            _terminate_proc(proc)
            with _lock:
                _active_procs.pop(sid, None)

    def _run_acp(self, sid: str, prompt: str, model: str, agy_conv: str | None, emit_lock: threading.Lock) -> None:
        proc = subprocess.Popen(
            ["agy", "acp", "--stdio"],
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, cwd="/workspace", env=child_env(),
        )
        with _lock:
            _active_procs[sid] = proc
        stderr_thread = _drain_stderr(proc, self.wfile, emit_lock)

        def send_rpc(obj: dict) -> None:
            assert proc.stdin is not None
            proc.stdin.write(json.dumps(obj) + "\n")
            proc.stdin.flush()

        def read_rpc_reply(expect_id: int) -> dict:
            assert proc.stdout is not None
            for raw_line in proc.stdout:
                raw = raw_line.strip()
                if not raw:
                    continue
                try:
                    msg = json.loads(raw)
                except json.JSONDecodeError:
                    continue
                if is_prompt_final_response(msg, expect_id):
                    return msg
            return {"error": {"message": "ACP stream closed before reply"}}

        try:
            send_rpc({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": 1, "clientCapabilities": {}}})
            init_reply = read_rpc_reply(1)
            if "error" in init_reply:
                _emit(self.wfile, {"type": "error", "code": "acp_init", "message": str(init_reply["error"])}, emit_lock)
                return

            mcp_servers = []
            if TERAS_MCP_URL and SECRET:
                mcp_servers.append(
                    {
                        "type": "http",
                        "name": "teras",
                        "url": TERAS_MCP_URL,
                        "headers": [{"name": "X-Teras-Internal-Secret", "value": SECRET}],
                    }
                )
            if PUSAT_MCP_URL and PUSAT_MCP_TOKEN:
                mcp_servers.append(
                    {
                        "type": "http",
                        "name": "pusat_pribadi",
                        "url": PUSAT_MCP_URL,
                        "headers": [{"name": "Authorization", "value": f"Bearer {PUSAT_MCP_TOKEN}"}],
                    }
                )
            if agy_conv:
                send_rpc({"jsonrpc": "2.0", "id": 2, "method": "session/load", "params": {"sessionId": agy_conv, "cwd": "/workspace", "mcpServers": mcp_servers}})
            else:
                send_rpc({"jsonrpc": "2.0", "id": 2, "method": "session/new", "params": {"cwd": "/workspace", "mcpServers": mcp_servers}})
            sess_reply = read_rpc_reply(2)
            if "error" in sess_reply:
                _emit(self.wfile, {"type": "error", "code": "acp_session", "message": str(sess_reply["error"])}, emit_lock)
                return
            acp_sid = (sess_reply.get("result") or {}).get("sessionId") or agy_conv
            if not acp_sid:
                _emit(self.wfile, {"type": "error", "code": "acp_session", "message": "Missing sessionId from ACP"}, emit_lock)
                return
            _emit(self.wfile, {"type": "conversation_id", "agy_conversation_id": acp_sid}, emit_lock)

            if model:
                send_rpc({"jsonrpc": "2.0", "id": 25, "method": "session/set_model", "params": {"sessionId": acp_sid, "modelId": model}})
                read_rpc_reply(25)

            send_rpc({"jsonrpc": "2.0", "id": 3, "method": "session/prompt", "params": {"sessionId": acp_sid, "prompt": [{"type": "text", "text": prompt}]}})
            assert proc.stdout is not None
            for line in proc.stdout:
                raw = line.strip()
                if not raw:
                    continue
                try:
                    msg = json.loads(raw)
                except json.JSONDecodeError:
                    continue
                if is_prompt_final_response(msg, prompt_id=3):
                    if "error" in msg:
                        _emit(self.wfile, {"type": "error", "code": "acp_error", "message": str(msg["error"])}, emit_lock)
                    break
                method = msg.get("method", "")
                params = msg.get("params") or {}
                if method == "session/request_permission":
                    req_id = str(uuid.uuid4())
                    ev = threading.Event()
                    box: dict = {"allow": False}
                    with _lock:
                        _perm_events[req_id] = (sid, ev, box)
                    tc = params.get("toolCall") or {}
                    _emit(
                        self.wfile,
                        {
                            "type": "permission_check",
                            "request_id": req_id,
                            "tool_name": tc.get("name") or tc.get("kind") or tc.get("title") or "tool",
                            "tool_kind": tc.get("kind"),
                            "tool_args": tc.get("rawInput") or {},
                            "summary": tc.get("title") or "Tool permission requested",
                        },
                        emit_lock,
                    )
                    ev.wait(timeout=910)
                    with _lock:
                        _perm_events.pop(req_id, None)
                    outcome = select_permission_outcome(params.get("options") or [], allow=bool(box["allow"]))
                    send_rpc({"jsonrpc": "2.0", "id": msg["id"], "result": {"outcome": outcome}})
                elif method == "session/update":
                    upd = params.get("update") or {}
                    utype = upd.get("sessionUpdate", "")
                    content = upd.get("content") or {}
                    text = content.get("text", "") if isinstance(content, dict) else ""
                    if utype == "agent_thought_chunk" and text:
                        _emit(self.wfile, {"type": "thought", "text": text}, emit_lock)
                    elif utype == "agent_message_chunk" and text:
                        _emit(self.wfile, {"type": "token", "text": text}, emit_lock)
                    elif utype == "tool_call":
                        _emit(self.wfile, {"type": "tool_call", "name": upd.get("title") or upd.get("kind"), "args": upd.get("rawInput") or {}}, emit_lock)
                    elif utype == "tool_call_update" and upd.get("status") in ("completed", "failed"):
                        _emit(self.wfile, {"type": "tool_result", "name": upd.get("title"), "output": str(upd.get("rawOutput") or "")[:2000]}, emit_lock)
            stderr_thread.join(timeout=2)
        finally:
            _terminate_proc(proc)
            with _lock:
                _active_procs.pop(sid, None)


if __name__ == "__main__":
    if not SECRET:
        raise SystemExit("TERAS_AGENT_INTERNAL_SECRET must be set")
    server = ThreadingHTTPServer(("0.0.0.0", PORT), RunnerHandler)
    print(f"teras-agent runner listening on :{PORT} (protocol={PROTOCOL})", flush=True)
    server.serve_forever()
