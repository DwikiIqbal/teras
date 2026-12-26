import hmac
from typing import Any

from fastapi import APIRouter, Depends, Header, HTTPException, Request, status
from pydantic import BaseModel, Field

from app.agent.laptop_store import LaptopStore
from app.agent.ntfy import send_ntfy
from app.auth import require_token
from app.config import Settings

router = APIRouter(prefix="/v1/laptop")


def _get_store(request: Request) -> LaptopStore:
    if getattr(request.app.state, "laptop_store", None) is None:
        request.app.state.laptop_store = LaptopStore()
    return request.app.state.laptop_store


def _require_laptop_secret(
    request: Request,
    x_teras_laptop_secret: str | None = Header(default=None),
) -> None:
    settings: Settings = request.app.state.settings
    expected = settings.laptop_agent_secret or ""
    if not expected or not x_teras_laptop_secret or not hmac.compare_digest(x_teras_laptop_secret.encode(), expected.encode()):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="invalid laptop secret")


class LaptopSessionIn(BaseModel):
    conversation_id: str
    title: str = ""
    status: str = "idle"
    last_role: str = ""
    last_snippet: str = ""
    updated_at: str = ""


class LaptopHeartbeatIn(BaseModel):
    hostname: str = "laptop"
    tailscale_dns_name: str | None = None
    vnc_ws_port: int = 8790
    vnc_ready: bool = False
    cpu_percent: float | None = None
    ram_used_gb: float | None = None
    active_agy_count: int = 0
    sessions: list[LaptopSessionIn] = Field(default_factory=list)


class LaptopInterveneIn(BaseModel):
    action: str  # send_prompt | stop_session
    conversation_id: str | None = None
    prompt: str | None = None


class LaptopCommandResultIn(BaseModel):
    action: str = ""
    conversation_id: str | None = None
    status: str = "ok"
    output: str = ""


@router.post("/heartbeat", dependencies=[Depends(_require_laptop_secret)])
def laptop_heartbeat(body: LaptopHeartbeatIn, store: LaptopStore = Depends(_get_store)) -> dict[str, Any]:
    commands = store.record_heartbeat(body.model_dump())
    return {"ok": True, "commands": commands}


@router.post("/commands/{command_id}/result", dependencies=[Depends(_require_laptop_secret)])
async def laptop_command_result(
    command_id: str,
    body: LaptopCommandResultIn,
    request: Request,
    store: LaptopStore = Depends(_get_store),
) -> dict[str, Any]:
    entry = store.record_command_result(
        command_id=command_id,
        status=body.status,
        output=body.output,
        action=body.action,
        conversation_id=body.conversation_id,
    )
    await send_ntfy(
        request.app.state.settings,
        title=f"Laptop {body.action or 'command'}: {body.status}",
        message=(body.output or body.status)[:300],
    )
    return {"ok": True, "result": entry}


@router.get("/status", dependencies=[Depends(require_token)])
def laptop_status(request: Request, store: LaptopStore = Depends(_get_store)) -> dict[str, Any]:
    return store.snapshot(vnc_ws_token=request.app.state.settings.laptop_vnc_token)


@router.post("/intervene", dependencies=[Depends(require_token)], status_code=status.HTTP_202_ACCEPTED)
def laptop_intervene(body: LaptopInterveneIn, store: LaptopStore = Depends(_get_store)) -> dict[str, Any]:
    if body.action not in ("send_prompt", "stop_session"):
        raise HTTPException(status_code=422, detail="action must be send_prompt or stop_session")
    if body.action == "send_prompt" and not (body.prompt or "").strip():
        raise HTTPException(status_code=422, detail="prompt required for send_prompt")
    return store.enqueue_command(
        action=body.action,
        conversation_id=body.conversation_id,
        prompt=(body.prompt or "").strip() or None,
    )
