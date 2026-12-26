#!/usr/bin/env python3
"""Teras Windows Laptop Companion Daemon.

1. Watches ~/.gemini/antigravity-cli/brain/*/transcript.jsonl for live Antigravity tasks.
2. Sends 5s heartbeats over Tailscale to debian (~/pusat-pribadi) and runs approved interventions.
3. Relays authenticated WebSocket (/vnc?token=...) on 127.0.0.1:8790 to loopback TightVNC 127.0.0.1:5900
   (exposed over TLS via `tailscale serve --bg --https=8790 http://127.0.0.1:8790`).
"""
import asyncio
import ctypes
from datetime import datetime, timezone
import hmac
import json
import os
import re
from pathlib import Path
import socket
import subprocess
import time
from typing import Any

from aiohttp import WSMsgType, web, ClientSession, ClientTimeout

SERVER_URL = os.environ.get("TERAS_SERVER_URL", "https://your-server.your-tailnet.ts.net").rstrip("/")
LAPTOP_SECRET = os.environ.get("PP_LAPTOP_AGENT_SECRET", "")
VNC_TOKEN = os.environ.get("PP_LAPTOP_VNC_TOKEN", "")
WS_HOST = os.environ.get("TERAS_VNC_WS_HOST", "127.0.0.1")
WS_PORT = int(os.environ.get("TERAS_VNC_WS_PORT", "8790"))
VNC_HOST = "127.0.0.1"
VNC_PORT = int(os.environ.get("TERAS_VNC_PORT", "5900"))
BRAIN_DIR = Path(os.environ.get("TERAS_BRAIN_DIR", str(Path.home() / ".gemini" / "antigravity-cli" / "brain")))
DEFAULT_CWD = os.environ.get("TERAS_LAPTOP_CWD", str(Path.home()))
USER_HOME = Path(os.environ.get("TERAS_FILES_ROOT", str(Path.home()))).resolve()
UPLOAD_SUBDIR = Path("Downloads") / "TerasTransfer"
MAX_FILE_BYTES = 100 * 1024 * 1024  # 100 MB per transfer

_spawned_turns: dict[str, asyncio.subprocess.Process] = {}


def parse_transcript_summary(conv_dir: Path, now_ts: float | None = None) -> dict[str, Any] | None:
    log_file = conv_dir / ".system_generated" / "logs" / "transcript.jsonl"
    if not log_file.is_file():
        return None
    stat = log_file.stat()
    now = now_ts if now_ts is not None else time.time()
    age_s = max(0.0, now - stat.st_mtime)

    title = ""
    last_role = ""
    last_snippet = ""
    try:
        with log_file.open("r", encoding="utf-8", errors="ignore") as f:
            # Read first 40 lines for title, then tail last 32KB for latest snippet.
            for idx, line in enumerate(f):
                if idx >= 40:
                    break
                if not title:
                    title = _extract_user_title(line)
            size = stat.st_size
            if size > 32768:
                f.seek(size - 32768)
                f.readline()  # align to next newline
            else:
                f.seek(0)
            tail_lines = f.readlines()[-30:]
        for line in reversed(tail_lines):
            role, text = _extract_entry_snippet(line)
            if text:
                last_role = role
                last_snippet = text[:240]
                break
    except OSError:
        return None

    return {
        "conversation_id": conv_dir.name,
        "title": title or conv_dir.name[:12],
        "status": "running" if age_s < 15.0 else "idle",
        "last_role": last_role,
        "last_snippet": last_snippet,
        "updated_at": datetime.fromtimestamp(stat.st_mtime, tz=timezone.utc).isoformat(),
    }


_META_RE = re.compile(r"<ADDITIONAL_METADATA>.*?</ADDITIONAL_METADATA>", re.DOTALL)
_TAG_RE = re.compile(r"</?(?:USER_REQUEST|USER_SETTINGS_CHANGE|SYSTEM_MESSAGE)>")


def _clean_prompt_text(text: str) -> str:
    cleaned = _META_RE.sub("", text)
    cleaned = _TAG_RE.sub("", cleaned)
    return cleaned.strip()


def _extract_user_title(line: str) -> str:
    try:
        obj = json.loads(line)
    except json.JSONDecodeError:
        return ""
    role = str(obj.get("role") or obj.get("type") or "").lower()
    if "user" not in role:
        return ""
    text = _clean_prompt_text(_flatten_text(obj))
    if not text:
        return ""
    first = text.splitlines()[0].strip()
    if not first or first.lower() in ("clear", "/clear"):
        return ""
    return first[:80]


def _extract_entry_snippet(line: str) -> tuple[str, str]:
    try:
        obj = json.loads(line)
    except json.JSONDecodeError:
        return "", ""
    role = str(obj.get("role") or obj.get("type") or "event")
    text = _clean_prompt_text(_flatten_text(obj))
    return role, text


def _flatten_text(obj: Any) -> str:
    if isinstance(obj, str):
        return obj
    if isinstance(obj, dict):
        for k in ("text", "content", "message", "summary", "toolSummary"):
            if isinstance(obj.get(k), str) and obj[k].strip():
                return obj[k]
        if isinstance(obj.get("parts"), list):
            parts = [_flatten_text(p) for p in obj["parts"]]
            joined = " ".join(p for p in parts if p)
            if joined:
                return joined
    if isinstance(obj, list):
        return " ".join(_flatten_text(x) for x in obj if x)
    return ""


def scan_brain_sessions(brain_dir: Path = BRAIN_DIR, limit: int = 15) -> list[dict[str, Any]]:
    if not brain_dir.is_dir():
        return []
    items: list[dict[str, Any]] = []
    for child in brain_dir.iterdir():
        if not child.is_dir():
            continue
        summary = parse_transcript_summary(child)
        if summary:
            items.append(summary)
    items.sort(key=lambda s: s["updated_at"], reverse=True)
    return items[:limit]


_NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)
_cached_ts_dns: tuple[float, str | None] = (0.0, None)


def detect_tailscale_dns() -> str | None:
    global _cached_ts_dns
    if env_dns := os.environ.get("TERAS_LAPTOP_TS_DNS"):
        return env_dns.strip().rstrip(".")
    now = time.monotonic()
    if _cached_ts_dns[1] and (now - _cached_ts_dns[0]) < 300.0:
        return _cached_ts_dns[1]
    for exe in ("tailscale", r"C:\Program Files\Tailscale\tailscale.exe"):
        try:
            r = subprocess.run(
                [exe, "status", "--json"],
                capture_output=True,
                text=True,
                timeout=4,
                creationflags=_NO_WINDOW,
            )
            if r.returncode == 0 and r.stdout:
                data = json.loads(r.stdout)
                dns = ((data.get("Self") or {}).get("DNSName") or "").strip().rstrip(".")
                if dns:
                    _cached_ts_dns = (now, dns)
                    return dns
        except (OSError, subprocess.TimeoutExpired, json.JSONDecodeError):
            continue
    return _cached_ts_dns[1]


def check_vnc_ready() -> bool:
    try:
        with socket.create_connection((VNC_HOST, VNC_PORT), timeout=0.5):
            return True
    except OSError:
        return False


def count_active_agy() -> int:
    try:
        r = subprocess.run(
            ["tasklist", "/FI", "IMAGENAME eq agy.exe", "/NH"],
            capture_output=True,
            text=True,
            timeout=3,
            creationflags=_NO_WINDOW,
        )
        return sum(1 for ln in (r.stdout or "").splitlines() if "agy.exe" in ln.lower())
    except (OSError, subprocess.TimeoutExpired):
        return 0


def verify_vnc_token(supplied: str | None, expected: str | None = None) -> bool:
    target = VNC_TOKEN if expected is None else expected
    return bool(target) and bool(supplied) and hmac.compare_digest(supplied.encode(), target.encode())


def _require_vnc_auth(request: web.Request) -> web.Response | None:
    token = request.headers.get("X-Teras-Vnc-Token") or request.query.get("token")
    if not verify_vnc_token(token):
        return web.json_response({"error": "unauthorized"}, status=401)
    return None


_UNSAFE_NAME_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]')


def _resolve_user_path(rel_path: str) -> Path:
    root = USER_HOME.resolve()
    cleaned = (rel_path or "").strip().replace("\\", "/")
    if cleaned.startswith("/") or (len(cleaned) >= 2 and cleaned[1] == ":"):
        raise PermissionError("absolute path forbidden")
    candidate = (root / cleaned).resolve() if cleaned else root
    if not candidate.is_relative_to(root):
        raise PermissionError("path escapes user home")
    return candidate


def _sanitize_upload_filename(raw_name: str) -> str:
    leaf = Path((raw_name or "").replace("\\", "/")).name
    clean = _UNSAFE_NAME_RE.sub("_", leaf).strip(" .")
    if not clean or clean in (".", ".."):
        clean = f"upload_{int(time.time())}.bin"
    return clean[:180]


def _unique_target_path(directory: Path, filename: str) -> Path:
    target = directory / filename
    if not target.exists():
        return target
    stem = target.stem
    suffix = target.suffix
    for i in range(1, 1000):
        cand = directory / f"{stem} ({i}){suffix}"
        if not cand.exists():
            return cand
    return directory / f"{stem}_{int(time.time())}{suffix}"


def _get_windows_clipboard() -> str:
    if os.name != "nt":
        return ""
    user32 = ctypes.windll.user32
    kernel32 = ctypes.windll.kernel32
    user32.OpenClipboard.argtypes = [ctypes.c_void_p]
    user32.OpenClipboard.restype = ctypes.c_int
    user32.GetClipboardData.argtypes = [ctypes.c_uint]
    user32.GetClipboardData.restype = ctypes.c_void_p
    user32.CloseClipboard.argtypes = []
    kernel32.GlobalLock.argtypes = [ctypes.c_void_p]
    kernel32.GlobalLock.restype = ctypes.c_void_p
    kernel32.GlobalUnlock.argtypes = [ctypes.c_void_p]

    for _ in range(5):
        if user32.OpenClipboard(None):
            try:
                handle = user32.GetClipboardData(13)  # CF_UNICODETEXT
                if not handle:
                    return ""
                ptr = kernel32.GlobalLock(handle)
                if not ptr:
                    return ""
                try:
                    return ctypes.wstring_at(ptr)
                finally:
                    kernel32.GlobalUnlock(handle)
            finally:
                user32.CloseClipboard()
        time.sleep(0.05)
    return ""


def _set_windows_clipboard(text: str) -> None:
    if os.name != "nt":
        return
    user32 = ctypes.windll.user32
    kernel32 = ctypes.windll.kernel32
    user32.OpenClipboard.argtypes = [ctypes.c_void_p]
    user32.OpenClipboard.restype = ctypes.c_int
    user32.EmptyClipboard.argtypes = []
    user32.SetClipboardData.argtypes = [ctypes.c_uint, ctypes.c_void_p]
    user32.SetClipboardData.restype = ctypes.c_void_p
    user32.CloseClipboard.argtypes = []
    kernel32.GlobalAlloc.argtypes = [ctypes.c_uint, ctypes.c_size_t]
    kernel32.GlobalAlloc.restype = ctypes.c_void_p
    kernel32.GlobalLock.argtypes = [ctypes.c_void_p]
    kernel32.GlobalLock.restype = ctypes.c_void_p
    kernel32.GlobalUnlock.argtypes = [ctypes.c_void_p]
    kernel32.GlobalFree.argtypes = [ctypes.c_void_p]

    raw = (text + "\x00").encode("utf-16-le")
    for _ in range(5):
        if user32.OpenClipboard(None):
            try:
                user32.EmptyClipboard()
                hmem = kernel32.GlobalAlloc(0x0002, len(raw))  # GMEM_MOVEABLE
                if not hmem:
                    raise OSError("GlobalAlloc failed")
                ptr = kernel32.GlobalLock(hmem)
                if not ptr:
                    kernel32.GlobalFree(hmem)
                    raise OSError("GlobalLock failed")
                try:
                    ctypes.memmove(ptr, raw, len(raw))
                finally:
                    kernel32.GlobalUnlock(hmem)
                if not user32.SetClipboardData(13, hmem):
                    kernel32.GlobalFree(hmem)
                    raise OSError("SetClipboardData failed")
                return
            finally:
                user32.CloseClipboard()
        time.sleep(0.05)
    raise OSError("clipboard busy")


def _lock_workstation() -> None:
    if os.name == "nt":
        ctypes.windll.user32.LockWorkStation()


async def clipboard_get_handler(request: web.Request) -> web.StreamResponse:
    if err := _require_vnc_auth(request):
        return err
    text = await asyncio.to_thread(_get_windows_clipboard)
    return web.json_response({"text": text[:200_000]})


async def clipboard_post_handler(request: web.Request) -> web.StreamResponse:
    if err := _require_vnc_auth(request):
        return err
    try:
        data = await request.json()
    except Exception:
        return web.json_response({"error": "invalid json"}, status=400)
    text = str(data.get("text") or "")
    if len(text) > 200_000:
        return web.json_response({"error": "clipboard text too large"}, status=413)
    await asyncio.to_thread(_set_windows_clipboard, text)
    return web.json_response({"ok": True})


async def files_list_handler(request: web.Request) -> web.StreamResponse:
    if err := _require_vnc_auth(request):
        return err
    rel = request.query.get("path", "")
    try:
        target = _resolve_user_path(rel)
    except PermissionError:
        return web.json_response({"error": "forbidden"}, status=403)
    if not target.is_dir():
        return web.json_response({"error": "not a directory"}, status=404)

    root = USER_HOME.resolve()
    entries: list[dict[str, Any]] = []
    try:
        for child in target.iterdir():
            try:
                resolved_child = child.resolve()
                if not resolved_child.is_relative_to(root):
                    continue
                st = child.stat()
                entries.append(
                    {
                        "name": child.name,
                        "path": child.relative_to(root).as_posix(),
                        "is_dir": child.is_dir(),
                        "size": 0 if child.is_dir() else st.st_size,
                        "mtime": int(st.st_mtime),
                    }
                )
            except OSError:
                continue
    except OSError as exc:
        return web.json_response({"error": str(exc)}, status=403)

    entries.sort(key=lambda e: (not e["is_dir"], e["name"].lower()))
    cur_rel = "" if target == root else target.relative_to(root).as_posix()
    parent_rel: str | None = None
    if target != root:
        parent = target.parent
        parent_rel = "" if parent == root else parent.relative_to(root).as_posix()
    return web.json_response({"path": cur_rel, "parent": parent_rel, "entries": entries[:300]})


async def files_download_handler(request: web.Request) -> web.StreamResponse:
    if err := _require_vnc_auth(request):
        return err
    rel = request.query.get("path", "")
    try:
        target = _resolve_user_path(rel)
    except PermissionError:
        return web.json_response({"error": "forbidden"}, status=403)
    if not target.is_file():
        return web.json_response({"error": "file not found"}, status=404)
    size = target.stat().st_size
    if size > MAX_FILE_BYTES:
        return web.json_response({"error": "file exceeds 100 MB limit"}, status=413)
    resp = web.FileResponse(path=target)
    resp.headers["Content-Disposition"] = f'attachment; filename="{_sanitize_upload_filename(target.name)}"'
    return resp


async def files_upload_handler(request: web.Request) -> web.StreamResponse:
    if err := _require_vnc_auth(request):
        return err
    raw_name = request.query.get("filename") or request.headers.get("X-Filename") or ""
    safe_name = _sanitize_upload_filename(raw_name)
    upload_dir = (USER_HOME.resolve() / UPLOAD_SUBDIR).resolve()
    upload_dir.mkdir(parents=True, exist_ok=True)
    target = _unique_target_path(upload_dir, safe_name)

    total = 0
    try:
        with target.open("wb") as out:
            async for chunk in request.content.iter_chunked(65536):
                total += len(chunk)
                if total > MAX_FILE_BYTES:
                    out.close()
                    target.unlink(missing_ok=True)
                    return web.json_response({"error": "upload exceeds 100 MB limit"}, status=413)
                out.write(chunk)
    except Exception as exc:
        target.unlink(missing_ok=True)
        return web.json_response({"error": str(exc)}, status=500)

    rel_saved = target.relative_to(USER_HOME.resolve()).as_posix()
    return web.json_response({"ok": True, "saved_path": rel_saved, "size": total})


async def lock_action_handler(request: web.Request) -> web.StreamResponse:
    if err := _require_vnc_auth(request):
        return err
    await asyncio.to_thread(_lock_workstation)
    return web.json_response({"ok": True})


async def vnc_ws_handler(request: web.Request) -> web.StreamResponse:
    token = request.query.get("token") or request.headers.get("X-Teras-Vnc-Token")
    if not verify_vnc_token(token):
        return web.Response(status=401, text="unauthorized")

    ws = web.WebSocketResponse(protocols=("binary",), max_msg_size=0)
    await ws.prepare(request)

    try:
        reader, writer = await asyncio.open_connection(VNC_HOST, VNC_PORT)
    except OSError as exc:
        await ws.close(code=1011, message=f"VNC unreachable: {exc}".encode())
        return ws

    async def tcp_to_ws():
        try:
            while not ws.closed:
                data = await reader.read(65536)
                if not data:
                    break
                await ws.send_bytes(data)
        except Exception:
            pass
        finally:
            await ws.close()

    async def ws_to_tcp():
        try:
            async for msg in ws:
                if msg.type == WSMsgType.BINARY:
                    writer.write(msg.data)
                    await writer.drain()
                elif msg.type in (WSMsgType.CLOSE, WSMsgType.ERROR):
                    break
        except Exception:
            pass
        finally:
            writer.close()

    await asyncio.gather(tcp_to_ws(), ws_to_tcp(), return_exceptions=True)
    return ws


async def execute_command(http: ClientSession, cmd: dict[str, Any]) -> None:
    cmd_id = str(cmd["id"])
    action = str(cmd.get("action") or "")
    conv_id = cmd.get("conversation_id")
    prompt = str(cmd.get("prompt") or "")
    status = "ok"
    output = ""

    try:
        if action == "send_prompt":
            args = ["agy", "-p", prompt, "--mode", "accept-edits", "--print-timeout", "300", "--output-format", "text"]
            if conv_id:
                args.extend(["--resume", str(conv_id)])
            proc = await asyncio.create_subprocess_exec(
                *args,
                stdout=asyncio.subprocess.PIPE,
                stderr=asyncio.subprocess.PIPE,
                cwd=DEFAULT_CWD,
                creationflags=_NO_WINDOW,
            )
            key = str(conv_id or cmd_id)
            _spawned_turns[key] = proc
            try:
                stdout_b, stderr_b = await asyncio.wait_for(proc.communicate(), timeout=315)
                out_text = (stdout_b or b"").decode("utf-8", errors="replace").strip()
                err_text = (stderr_b or b"").decode("utf-8", errors="replace").strip()
                output = out_text or err_text or f"exit={proc.returncode}"
                if proc.returncode != 0:
                    status = "error"
            finally:
                _spawned_turns.pop(key, None)
        elif action == "stop_session":
            proc = _spawned_turns.pop(str(conv_id or ""), None)
            if proc and proc.returncode is None:
                proc.terminate()
                output = f"Stopped managed turn for {conv_id}"
            else:
                status = "cannot_stop_interactive_turn"
                output = "Turn was not spawned by laptop companion; use Remote Layar in Teras to stop interactive terminal sessions."
        else:
            status = "error"
            output = f"Unsupported action: {action}"
    except Exception as exc:
        status = "error"
        output = str(exc)

    try:
        await http.post(
            f"{SERVER_URL}/v1/laptop/commands/{cmd_id}/result",
            headers={"X-Teras-Laptop-Secret": LAPTOP_SECRET},
            json={"action": action, "conversation_id": conv_id, "status": status, "output": output[:4000]},
        )
    except Exception:
        pass


async def heartbeat_loop(app: web.Application) -> None:
    if not LAPTOP_SECRET:
        print("WARN: PP_LAPTOP_AGENT_SECRET is empty; heartbeats disabled.", flush=True)
        return
    timeout = ClientTimeout(total=10)
    async with ClientSession(timeout=timeout) as http:
        while True:
            try:
                payload = {
                    "hostname": socket.gethostname(),
                    "tailscale_dns_name": detect_tailscale_dns(),
                    "vnc_ws_port": WS_PORT,
                    "vnc_ready": check_vnc_ready(),
                    "active_agy_count": count_active_agy(),
                    "sessions": scan_brain_sessions(),
                }
                async with http.post(
                    f"{SERVER_URL}/v1/laptop/heartbeat",
                    headers={"X-Teras-Laptop-Secret": LAPTOP_SECRET},
                    json=payload,
                ) as resp:
                    if resp.status == 200:
                        data = await resp.json()
                        for cmd in data.get("commands") or []:
                            asyncio.create_task(execute_command(http, cmd))
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                print(f"heartbeat error: {exc}", flush=True)
            await asyncio.sleep(5.0)


async def _on_startup(app: web.Application) -> None:
    app["hb_task"] = asyncio.create_task(heartbeat_loop(app))


async def _on_cleanup(app: web.Application) -> None:
    task = app.get("hb_task")
    if task:
        task.cancel()


def build_app() -> web.Application:
    app = web.Application(client_max_size=MAX_FILE_BYTES + 1024 * 1024)
    app.router.add_get("/health", lambda _: web.json_response({"ok": True, "vnc_ready": check_vnc_ready()}))
    app.router.add_get("/vnc", vnc_ws_handler)
    app.router.add_get("/clipboard", clipboard_get_handler)
    app.router.add_post("/clipboard", clipboard_post_handler)
    app.router.add_get("/files", files_list_handler)
    app.router.add_get("/files/download", files_download_handler)
    app.router.add_post("/files/upload", files_upload_handler)
    app.router.add_post("/actions/lock", lock_action_handler)
    app.on_startup.append(_on_startup)
    app.on_cleanup.append(_on_cleanup)
    return app


def _load_dotenv() -> None:
    env_file = Path(__file__).resolve().parent / ".env"
    if not env_file.is_file():
        return
    for line in env_file.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        os.environ.setdefault(k.strip(), v.strip())


if __name__ == "__main__":
    _load_dotenv()
    # Reload env-derived globals after reading local .env
    SERVER_URL = os.environ.get("TERAS_SERVER_URL", SERVER_URL).rstrip("/")
    LAPTOP_SECRET = os.environ.get("PP_LAPTOP_AGENT_SECRET", LAPTOP_SECRET)
    VNC_TOKEN = os.environ.get("PP_LAPTOP_VNC_TOKEN", VNC_TOKEN)
    print(f"teras-laptop-agent listening on {WS_HOST}:{WS_PORT} -> VNC {VNC_HOST}:{VNC_PORT}", flush=True)
    web.run_app(build_app(), host=WS_HOST, port=WS_PORT, print=None)
