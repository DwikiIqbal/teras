import asyncio
import json
from pathlib import Path
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

import httpx
from croniter import croniter
from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response, status
from fastapi.responses import StreamingResponse
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.agent.bridge import AgentBridge
from app.agent.cron import CronScheduler, compute_next_run
from app.auth import require_token
from app.db import get_session, make_engine
from app.models import AgentApproval, AgentCronJob, AgentMessage, AgentSession, utcnow
from app.agent.schemas import (
    AgentApprovalOut,
    AgentApprovalResolveIn,
    AgentCronCreate,
    AgentCronOut,
    AgentCronPatch,
    AgentFilePreviewOut,
    AgentMessageIn,
    AgentMessageOut,
    AgentModelOut,
    AgentSessionCreate,
    AgentSessionOut,
    AgentSessionPatch,
    AgentStatusOut,
    AgentSummaryItemsOut,
)

router = APIRouter(prefix="/v1/agent", dependencies=[Depends(require_token)])

_WRITE_NAMES = {"write_file", "edit_file", "replace_file_content", "multi_replace_file_content", "workspace_write_file"}
_ARTIFACT_EXTS = {".md", ".txt", ".json", ".csv", ".html"}
_MAX_PREVIEW_BYTES = 256 * 1024

DEFAULT_MODELS: list[dict[str, str]] = [
    {"id": "gemini-4-neon-high", "name": "Gemini Neon (High)", "family": "Neon"},
    {"id": "gemini-4-neon-xhigh", "name": "Gemini Neon (XHigh)", "family": "Neon"},
    {"id": "gemini-4-neon-medium", "name": "Gemini Neon (Medium)", "family": "Neon"},
    {"id": "gemini-4-neon-low", "name": "Gemini Neon (Low)", "family": "Neon"},
    {"id": "gemini-4-carbon-high", "name": "Gemini Carbon (High)", "family": "Carbon"},
    {"id": "gemini-4-carbon-medium", "name": "Gemini Carbon (Medium)", "family": "Carbon"},
    {"id": "gemini-4-carbon-low", "name": "Gemini Carbon (Low)", "family": "Carbon"},
    {"id": "gemini-4-hydrogen-high", "name": "Gemini Hydrogen (High)", "family": "Hydrogen"},
    {"id": "gemini-4-hydrogen-xhigh", "name": "Gemini Hydrogen (XHigh)", "family": "Hydrogen"},
    {"id": "gemini-4-hydrogen-medium", "name": "Gemini Hydrogen (Medium)", "family": "Hydrogen"},
    {"id": "gemini-4-hydrogen-low", "name": "Gemini Hydrogen (Low)", "family": "Hydrogen"},
    {"id": "gemini-helium-high", "name": "Gemini Helium (High)", "family": "Helium"},
    {"id": "gemini-helium-xhigh", "name": "Gemini Helium (XHigh)", "family": "Helium"},
    {"id": "gemini-helium-medium", "name": "Gemini Helium (Medium)", "family": "Helium"},
    {"id": "gemini-helium-low", "name": "Gemini Helium (Low)", "family": "Helium"},
    {"id": "gemini-pro-orchestrator-neon", "name": "Orchestrator (Neon)", "family": "Orchestrator"},
    {"id": "gemini-pro-orchestrator", "name": "Orchestrator (Carbon)", "family": "Orchestrator"},
    {"id": "claude-opus-5-5-high", "name": "Claude Opus 5.5 (High)", "family": "Claude"},
    {"id": "claude-opus-5-5-medium", "name": "Claude Opus 5.5 (Medium)", "family": "Claude"},
    {"id": "claude-sonnet-5-5-high", "name": "Claude Sonnet 5.5 (High)", "family": "Claude"},
    {"id": "claude-sonnet-5-5-medium", "name": "Claude Sonnet 5.5 (Medium)", "family": "Claude"},
]


def get_bridge(request: Request) -> AgentBridge:
    state = request.app.state
    if getattr(state, "engine", None) is None:
        state.engine = make_engine(state.settings.database_url)
    if getattr(state, "agent_bridge", None) is None:
        state.agent_bridge = AgentBridge(settings=state.settings, engine=state.engine)
    return state.agent_bridge


def _session_out(s: AgentSession) -> AgentSessionOut:
    return AgentSessionOut(
        id=s.id,
        agy_conversation_id=s.agy_conversation_id,
        kind=s.kind,
        cron_job_id=s.cron_job_id,
        title=s.title,
        status=s.status,
        model=s.model,
        mode=s.mode,
        pinned=s.pinned,
        archived=s.archived,
        created_at=s.created_at,
        updated_at=s.updated_at,
    )


def _message_out(m: AgentMessage) -> AgentMessageOut:
    return AgentMessageOut(
        id=m.id,
        session_id=m.session_id,
        role=m.role,
        content=m.content,
        thoughts=json.loads(m.thoughts_json or "[]"),
        tool_calls=json.loads(m.tool_calls_json or "[]"),
        created_at=m.created_at,
    )


def _approval_out(a: AgentApproval) -> AgentApprovalOut:
    return AgentApprovalOut(
        id=a.id,
        session_id=a.session_id,
        tool_name=a.tool_name,
        tool_args=json.loads(a.tool_args_json or "{}"),
        summary=a.summary,
        risk_level=a.risk_level,
        status=a.status,
        expires_at=a.expires_at,
        created_at=a.created_at,
        resolved_at=a.resolved_at,
    )


def _cron_out(c: AgentCronJob) -> AgentCronOut:
    return AgentCronOut(
        id=c.id,
        name=c.name,
        cron_expr=c.cron_expr,
        timezone=c.timezone,
        prompt=c.prompt,
        model=c.model,
        enabled=c.enabled,
        approval_policy=c.approval_policy,
        last_run_at=c.last_run_at,
        last_status=c.last_status,
        next_run_at=c.next_run_at,
    )


@router.get("/status", response_model=AgentStatusOut)
def agent_status(bridge: AgentBridge = Depends(get_bridge)) -> AgentStatusOut:
    return AgentStatusOut(**bridge.get_status())


@router.get("/models", response_model=list[AgentModelOut])
async def list_models(request: Request) -> list[AgentModelOut]:
    cfg = request.app.state.settings
    if cfg.agent_runner_url and cfg.agent_internal_secret:
        try:
            async with httpx.AsyncClient(timeout=8.0) as client:
                r = await client.get(
                    f"{cfg.agent_runner_url.rstrip('/')}/models",
                    headers={"X-Teras-Internal-Secret": cfg.agent_internal_secret},
                )
                if r.status_code == 200:
                    items = r.json().get("models") or []
                    if items:
                        return [AgentModelOut(**m) for m in items]
        except httpx.HTTPError:
            pass
    return [AgentModelOut(**m) for m in DEFAULT_MODELS]


@router.get("/sessions", response_model=list[AgentSessionOut])
def list_sessions(
    kind: str = Query(default="chat"),
    include_archived: bool = False,
    session: Session = Depends(get_session),
) -> list[AgentSessionOut]:
    stmt = select(AgentSession).where(AgentSession.kind == kind)
    if not include_archived:
        stmt = stmt.where(AgentSession.archived.is_(False))
    rows = session.scalars(stmt.order_by(AgentSession.pinned.desc(), AgentSession.updated_at.desc())).all()
    return [_session_out(r) for r in rows]


@router.post("/sessions", response_model=AgentSessionOut, status_code=status.HTTP_201_CREATED)
def create_session(body: AgentSessionCreate, session: Session = Depends(get_session)) -> AgentSessionOut:
    if body.mode not in ("hybrid", "auto"):
        raise HTTPException(status_code=422, detail="mode must be hybrid or auto")
    row = AgentSession(title=body.title, model=body.model, mode=body.mode)
    session.add(row)
    session.commit()
    session.refresh(row)
    return _session_out(row)


@router.patch("/sessions/{session_id}", response_model=AgentSessionOut)
def patch_session(
    session_id: str, body: AgentSessionPatch, session: Session = Depends(get_session)
) -> AgentSessionOut:
    row = session.get(AgentSession, session_id)
    if not row:
        raise HTTPException(status_code=404, detail="session not found")
    if body.title is not None:
        row.title = body.title
    if body.model is not None:
        row.model = body.model
    if body.mode is not None:
        if body.mode not in ("hybrid", "auto"):
            raise HTTPException(status_code=422, detail="mode must be hybrid or auto")
        row.mode = body.mode
    if body.pinned is not None:
        row.pinned = body.pinned
    if body.archived is not None:
        row.archived = body.archived
    row.updated_at = utcnow()
    session.commit()
    session.refresh(row)
    return _session_out(row)


@router.delete("/sessions/{session_id}", status_code=status.HTTP_204_NO_CONTENT)
async def delete_session(
    session_id: str,
    session: Session = Depends(get_session),
    bridge: AgentBridge = Depends(get_bridge),
) -> Response:
    row = session.get(AgentSession, session_id)
    if not row:
        raise HTTPException(status_code=404, detail="session not found")
    await bridge.cancel_turn(session_id)
    session.delete(row)
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/sessions/{session_id}/messages", response_model=list[AgentMessageOut])
def list_messages(session_id: str, session: Session = Depends(get_session)) -> list[AgentMessageOut]:
    if not session.get(AgentSession, session_id):
        raise HTTPException(status_code=404, detail="session not found")
    rows = session.scalars(
        select(AgentMessage).where(AgentMessage.session_id == session_id).order_by(AgentMessage.created_at.asc())
    ).all()
    return [_message_out(r) for r in rows]


@router.post("/sessions/{session_id}/messages", status_code=status.HTTP_202_ACCEPTED)
async def send_message(
    session_id: str,
    body: AgentMessageIn,
    session: Session = Depends(get_session),
    bridge: AgentBridge = Depends(get_bridge),
) -> dict:
    row = session.get(AgentSession, session_id)
    if not row:
        raise HTTPException(status_code=404, detail="session not found")
    clean = body.content.strip()
    if not clean:
        raise HTTPException(status_code=422, detail="content cannot be blank")
    if row.title == "New Chat":
        row.title = clean.splitlines()[0][:60]
        session.commit()
    bridge.start_turn(session_id, clean)
    return {"accepted": True, "session_id": session_id}


@router.post("/sessions/{session_id}/cancel")
async def cancel_session(session_id: str, bridge: AgentBridge = Depends(get_bridge)) -> dict:
    cancelled = await bridge.cancel_turn(session_id)
    return {"cancelled": cancelled}


@router.get("/sessions/{session_id}/stream")
async def stream_session(
    session_id: str,
    request: Request,
    once: int = 0,
    bridge: AgentBridge = Depends(get_bridge),
) -> StreamingResponse:
    # Subscribe BEFORE reading DB status and close the DB session before streaming
    # so SSE connections never hold a PostgreSQL pool slot open.
    q = bridge.subscribe(session_id)
    with bridge.session_scope() as db:
        row = db.get(AgentSession, session_id)
        if not row:
            bridge.unsubscribe(session_id, q)
            raise HTTPException(status_code=404, detail="session not found")
        initial_status = row.status

    async def event_gen():
        try:
            yield f"event: status\ndata: {json.dumps({'status': initial_status})}\n\n"
            if once:
                return
            while True:
                if await request.is_disconnected():
                    break
                try:
                    ev = await asyncio.wait_for(q.get(), timeout=20.0)
                    etype = ev.get("type", "message")
                    yield f"event: {etype}\ndata: {json.dumps(ev, ensure_ascii=False)}\n\n"
                except TimeoutError:
                    yield ": keepalive\n\n"
        finally:
            bridge.unsubscribe(session_id, q)

    return StreamingResponse(event_gen(), media_type="text/event-stream")


@router.get("/sessions/{session_id}/summary-items", response_model=AgentSummaryItemsOut)
def summary_items(session_id: str, session: Session = Depends(get_session)) -> AgentSummaryItemsOut:
    if not session.get(AgentSession, session_id):
        raise HTTPException(status_code=404, detail="session not found")
    msgs = session.scalars(select(AgentMessage).where(AgentMessage.session_id == session_id)).all()
    files: list[str] = []
    artifacts: list[str] = []
    seen_files: set[str] = set()
    for m in msgs:
        for tc in json.loads(m.tool_calls_json or "[]"):
            if tc.get("type") != "tool_call":
                continue
            name = str(tc.get("name", "")).lower()
            args = tc.get("args") or {}
            path = args.get("Path") or args.get("path") or args.get("TargetFile")
            if name in _WRITE_NAMES and path and str(path) not in seen_files:
                p = str(path)
                seen_files.add(p)
                files.append(p)
                if Path(p).suffix.lower() in _ARTIFACT_EXTS:
                    artifacts.append(p)
    return AgentSummaryItemsOut(files_changed=files, artifacts=artifacts)


@router.get("/sessions/{session_id}/file-preview", response_model=AgentFilePreviewOut)
def file_preview(
    session_id: str,
    path: str,
    request: Request,
    session: Session = Depends(get_session),
) -> AgentFilePreviewOut:
    if not session.get(AgentSession, session_id):
        raise HTTPException(status_code=404, detail="session not found")
    if "\x00" in path:
        raise HTTPException(status_code=400, detail="invalid path")
    ws = Path(request.app.state.settings.workspace_root).resolve()
    raw = Path(path)
    candidate = raw.resolve() if raw.is_absolute() else (ws / raw).resolve()
    if not candidate.is_relative_to(ws):
        raise HTTPException(status_code=403, detail="path outside workspace")
    if not candidate.is_file():
        raise HTTPException(status_code=404, detail="file not found")
    with candidate.open("rb") as f:
        chunk = f.read(_MAX_PREVIEW_BYTES + 1)
    truncated = len(chunk) > _MAX_PREVIEW_BYTES
    text = chunk[:_MAX_PREVIEW_BYTES].decode("utf-8", errors="replace")
    return AgentFilePreviewOut(path=str(candidate.relative_to(ws)), content=text, truncated=truncated)


@router.get("/approvals", response_model=list[AgentApprovalOut])
def list_approvals(
    status_filter: str = Query(default="pending", alias="status"),
    session: Session = Depends(get_session),
    bridge: AgentBridge = Depends(get_bridge),
) -> list[AgentApprovalOut]:
    bridge.expire_stale_approvals()
    rows = session.scalars(
        select(AgentApproval)
        .where(AgentApproval.status == status_filter)
        .order_by(AgentApproval.created_at.desc())
    ).all()
    return [_approval_out(r) for r in rows]


@router.post("/approvals/{approval_id}/resolve", response_model=AgentApprovalOut)
async def resolve_approval(
    approval_id: str,
    body: AgentApprovalResolveIn,
    bridge: AgentBridge = Depends(get_bridge),
) -> AgentApprovalOut:
    try:
        row = await bridge.resolve_approval(approval_id, body.action)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    if not row:
        raise HTTPException(status_code=404, detail="approval not found")
    return _approval_out(row)


@router.get("/crons", response_model=list[AgentCronOut])
def list_crons(session: Session = Depends(get_session)) -> list[AgentCronOut]:
    rows = session.scalars(select(AgentCronJob).order_by(AgentCronJob.name.asc())).all()
    return [_cron_out(r) for r in rows]


@router.post("/crons", response_model=AgentCronOut, status_code=status.HTTP_201_CREATED)
def create_cron(body: AgentCronCreate, session: Session = Depends(get_session)) -> AgentCronOut:
    if not croniter.is_valid(body.cron_expr):
        raise HTTPException(status_code=422, detail="invalid cron_expr")
    try:
        ZoneInfo(body.timezone)
    except ZoneInfoNotFoundError as exc:
        raise HTTPException(status_code=422, detail="invalid timezone") from exc
    if body.approval_policy not in ("safe_only", "queue_approval"):
        raise HTTPException(status_code=422, detail="invalid approval_policy")
    row = AgentCronJob(
        name=body.name,
        cron_expr=body.cron_expr,
        timezone=body.timezone,
        prompt=body.prompt,
        model=body.model,
        enabled=body.enabled,
        approval_policy=body.approval_policy,
        next_run_at=compute_next_run(body.cron_expr, body.timezone),
    )
    session.add(row)
    session.commit()
    session.refresh(row)
    return _cron_out(row)


@router.patch("/crons/{cron_id}", response_model=AgentCronOut)
def patch_cron(cron_id: str, body: AgentCronPatch, session: Session = Depends(get_session)) -> AgentCronOut:
    row = session.get(AgentCronJob, cron_id)
    if not row:
        raise HTTPException(status_code=404, detail="cron not found")
    if body.name is not None:
        row.name = body.name
    if body.cron_expr is not None:
        if not croniter.is_valid(body.cron_expr):
            raise HTTPException(status_code=422, detail="invalid cron_expr")
        row.cron_expr = body.cron_expr
    if body.timezone is not None:
        try:
            ZoneInfo(body.timezone)
        except ZoneInfoNotFoundError as exc:
            raise HTTPException(status_code=422, detail="invalid timezone") from exc
        row.timezone = body.timezone
    if body.prompt is not None:
        row.prompt = body.prompt
    if body.model is not None:
        row.model = body.model
    if body.enabled is not None:
        row.enabled = body.enabled
    if body.approval_policy is not None:
        if body.approval_policy not in ("safe_only", "queue_approval"):
            raise HTTPException(status_code=422, detail="invalid approval_policy")
        row.approval_policy = body.approval_policy
    row.next_run_at = compute_next_run(row.cron_expr, row.timezone)
    session.commit()
    session.refresh(row)
    return _cron_out(row)


@router.delete("/crons/{cron_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_cron(cron_id: str, session: Session = Depends(get_session)) -> Response:
    row = session.get(AgentCronJob, cron_id)
    if not row:
        raise HTTPException(status_code=404, detail="cron not found")
    session.delete(row)
    session.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post("/crons/{cron_id}/run-now", status_code=status.HTTP_202_ACCEPTED)
async def run_cron_now(
    cron_id: str,
    session: Session = Depends(get_session),
    bridge: AgentBridge = Depends(get_bridge),
) -> dict:
    if not session.get(AgentCronJob, cron_id):
        raise HTTPException(status_code=404, detail="cron not found")
    scheduler = CronScheduler(engine=bridge.engine, bridge=bridge)
    asyncio.create_task(scheduler.run_job(cron_id))
    return {"accepted": True, "cron_id": cron_id}
