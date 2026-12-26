import hmac
import json
import os
from pathlib import Path
import shutil
from typing import Any

from fastapi import APIRouter, Depends, Header, HTTPException, Request, Response, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import Settings
from app.db import get_session
from app.models import Category, RawNotification, Wallet

mcp_router = APIRouter(prefix="/internal/mcp")

TOOLS = [
    {
        "name": "teras_get_recent_notifications",
        "description": "Read recent raw bank/e-wallet notifications captured by Teras (read-only).",
        "inputSchema": {
            "type": "object",
            "properties": {"limit": {"type": "integer", "minimum": 1, "maximum": 100, "default": 20}},
        },
    },
    {
        "name": "teras_get_wallets_and_categories",
        "description": "List wallets and spending categories configured in Teras (read-only).",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "teras_get_server_health",
        "description": "Read-only server health metrics (disk space, load/memory/uptime if available).",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "teras_get_laptop_sessions",
        "description": "Read-only live monitor of Antigravity sessions and recent command results on Dwiki's Windows laptop.",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "teras_laptop_intervene",
        "description": "Queue a prompt or stop request for an Antigravity session on Dwiki's Windows laptop (requires Approval in Teras).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "action": {"type": "string", "enum": ["send_prompt", "stop_session"]},
                "conversation_id": {"type": "string"},
                "prompt": {"type": "string"},
            },
            "required": ["action"],
        },
    },
]


def _require_internal_secret(
    request: Request,
    x_teras_internal_secret: str | None = Header(default=None),
) -> None:
    settings: Settings = request.app.state.settings
    expected = settings.agent_internal_secret or ""
    if not expected or not x_teras_internal_secret or not hmac.compare_digest(x_teras_internal_secret.encode(), expected.encode()):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="invalid internal secret")


def _server_health(workspace_root: str) -> dict[str, Any]:
    target = workspace_root if Path(workspace_root).exists() else "."
    disk = shutil.disk_usage(target)
    data: dict[str, Any] = {
        "disk_total_gb": round(disk.total / (1024**3), 2),
        "disk_free_gb": round(disk.free / (1024**3), 2),
    }
    if hasattr(os, "getloadavg"):
        try:
            data["load_avg"] = list(os.getloadavg())
        except OSError:
            pass
    meminfo = Path("/proc/meminfo")
    if meminfo.is_file():
        for line in meminfo.read_text(encoding="utf-8", errors="ignore").splitlines():
            if line.startswith(("MemTotal:", "MemAvailable:")):
                k, v = line.split(":", 1)
                data[k.lower()] = v.strip()
    uptime = Path("/proc/uptime")
    if uptime.is_file():
        try:
            data["uptime_seconds"] = int(float(uptime.read_text(encoding="utf-8").split()[0]))
        except (ValueError, IndexError, OSError):
            pass
    return data


@mcp_router.post("", dependencies=[Depends(_require_internal_secret)])
def handle_mcp(
    body: dict[str, Any],
    request: Request,
    session: Session = Depends(get_session),
) -> Any:
    req_id = body.get("id")
    method = str(body.get("method", ""))
    params = body.get("params") or {}

    # JSON-RPC notifications (no id, or notifications/*) receive 204 with no error body.
    if req_id is None and method.startswith("notifications/"):
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    if method == "initialize":
        return {
            "jsonrpc": "2.0",
            "id": req_id,
            "result": {
                "protocolVersion": "2024-11-05",
                "serverInfo": {"name": "teras-internal-mcp", "version": "0.1.0"},
                "capabilities": {"tools": {}},
            },
        }

    if method == "tools/list":
        return {"jsonrpc": "2.0", "id": req_id, "result": {"tools": TOOLS}}

    if method == "tools/call":
        name = params.get("name", "")
        args = params.get("arguments") or {}
        if name == "teras_get_recent_notifications":
            try:
                limit = max(1, min(int(args.get("limit", 20)), 100))
            except (TypeError, ValueError):
                return {"jsonrpc": "2.0", "id": req_id, "error": {"code": -32602, "message": "Invalid params: limit must be an integer"}}
            rows = session.scalars(
                select(RawNotification).order_by(RawNotification.posted_at.desc()).limit(limit)
            ).all()
            payload = [
                {
                    "id": r.id,
                    "package": r.package,
                    "title": r.title,
                    "text": r.text,
                    "posted_at": r.posted_at.isoformat(),
                    "status": r.status,
                }
                for r in rows
            ]
        elif name == "teras_get_wallets_and_categories":
            wallets = [{"id": w.id, "name": w.name, "kind": w.kind} for w in session.scalars(select(Wallet)).all()]
            cats = [{"id": c.id, "name": c.name, "icon": c.icon} for c in session.scalars(select(Category)).all()]
            payload = {"wallets": wallets, "categories": cats}
        elif name == "teras_get_server_health":
            payload = _server_health(request.app.state.settings.workspace_root)
        elif name == "teras_get_laptop_sessions":
            store = getattr(request.app.state, "laptop_store", None)
            snap = store.snapshot() if store else {"online": False, "sessions": [], "recent_commands": []}
            # Never leak VNC WS token to the agent LLM context.
            snap.pop("vnc_ws_token", None)
            payload = snap
        elif name == "teras_laptop_intervene":
            action = str(args.get("action") or "")
            if action not in ("send_prompt", "stop_session"):
                return {"jsonrpc": "2.0", "id": req_id, "error": {"code": -32602, "message": "action must be send_prompt or stop_session"}}
            prompt_text = str(args.get("prompt") or "").strip()
            if action == "send_prompt" and not prompt_text:
                return {"jsonrpc": "2.0", "id": req_id, "error": {"code": -32602, "message": "prompt required for send_prompt"}}
            store = getattr(request.app.state, "laptop_store", None)
            if not store:
                return {"jsonrpc": "2.0", "id": req_id, "error": {"code": -32000, "message": "laptop store unavailable"}}
            payload = store.enqueue_command(
                action=action,
                conversation_id=args.get("conversation_id"),
                prompt=prompt_text or None,
            )
        else:
            return {"jsonrpc": "2.0", "id": req_id, "error": {"code": -32601, "message": f"Unknown tool: {name}"}}

        return {
            "jsonrpc": "2.0",
            "id": req_id,
            "result": {"content": [{"type": "text", "text": json.dumps(payload, ensure_ascii=False)}]},
        }

    return {"jsonrpc": "2.0", "id": req_id, "error": {"code": -32601, "message": f"Unknown method: {method}"}}
