import asyncio
import json
import re
from collections.abc import Awaitable, Callable
from contextlib import contextmanager
from datetime import timedelta
from typing import Any

import httpx
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session

from app.agent.gate import needs_approval
from app.agent.ntfy import send_ntfy
from app.config import Settings
from app.models import AgentApproval, AgentMessage, AgentSession, utcnow

RunnerFn = Callable[[dict[str, Any], Callable[[dict[str, Any]], Awaitable[None]]], Awaitable[None]]

_AUTH_ERR_RE = re.compile(
    r"(agy\s+login|not\s+signed\s+in|unauthenticated|oauth.*expired|token.*expired|auth_required)",
    re.IGNORECASE,
)
_QUOTA_ERR_RE = re.compile(
    r"(quota.*(exceeded|limit|reached)|rate[\s_-]?limit|resource_exhausted|quota_exceeded|http\s*429)",
    re.IGNORECASE,
)


def _canonical_grant_key(tool_name: str, tool_args: dict[str, Any]) -> tuple[str, str]:
    return (tool_name.strip().lower(), json.dumps(tool_args or {}, sort_keys=True, ensure_ascii=False))


class AgentBridge:
    """Orchestrates agy turns, Hybrid approvals, SSE fan-out, and ntfy alerts."""

    def __init__(
        self,
        settings: Settings,
        engine: Engine,
        runner_fn: RunnerFn | None = None,
        approval_timeout_seconds: float = 900.0,
    ) -> None:
        self.settings = settings
        self.engine = engine
        self._runner_fn = runner_fn
        self.approval_timeout_seconds = approval_timeout_seconds
        self.auth_state: str = "ok"
        self.last_quota_message: str | None = None
        self._subscribers: dict[str, set[asyncio.Queue]] = {}
        self._pending_futures: dict[str, tuple[str, asyncio.Future[str]]] = {}
        self._one_time_grants: dict[str, set[tuple[str, str]]] = {}
        self._active_tasks: dict[str, asyncio.Task] = {}

    @contextmanager
    def session_scope(self):
        with Session(self.engine) as db:
            yield db

    def subscribe(self, session_id: str) -> asyncio.Queue:
        q: asyncio.Queue = asyncio.Queue(maxsize=512)
        self._subscribers.setdefault(session_id, set()).add(q)
        return q

    def unsubscribe(self, session_id: str, q: asyncio.Queue) -> None:
        subs = self._subscribers.get(session_id)
        if subs:
            subs.discard(q)
            if not subs:
                self._subscribers.pop(session_id, None)

    async def publish(self, session_id: str, event: dict[str, Any]) -> None:
        for q in list(self._subscribers.get(session_id, ())):
            try:
                q.put_nowait(event)
            except asyncio.QueueFull:
                pass

    def expire_stale_approvals(self) -> int:
        now = utcnow()
        expired = 0
        with self.session_scope() as db:
            rows = (
                db.query(AgentApproval)
                .filter(AgentApproval.status == "pending", AgentApproval.expires_at <= now)
                .all()
            )
            for row in rows:
                row.status = "expired"
                row.resolved_at = now
                expired += 1
            if expired:
                db.commit()
        return expired

    def consume_one_time_grant(self, session_id: str, tool_name: str, tool_args: dict[str, Any]) -> bool:
        grants = self._one_time_grants.get(session_id)
        if not grants:
            return False
        key = _canonical_grant_key(tool_name, tool_args)
        if key in grants:
            grants.discard(key)
            if not grants:
                self._one_time_grants.pop(session_id, None)
            return True
        return False

    def get_status(self) -> dict[str, Any]:
        self.expire_stale_approvals()
        with self.session_scope() as db:
            pending = db.query(AgentApproval).filter_by(status="pending").count()
        return {
            "daemon_configured": bool(self.settings.agent_runner_url or self._runner_fn),
            "auth_state": self.auth_state,
            "active_runs": len(self._active_tasks),
            "pending_approvals": pending,
            "quota_message": self.last_quota_message,
        }

    async def request_approval(
        self,
        session_id: str,
        tool_name: str,
        tool_args: dict[str, Any],
        summary: str,
        risk_level: str,
        ttl_seconds: float | None = None,
        wait: bool = True,
    ) -> str:
        timeout = ttl_seconds if ttl_seconds is not None else self.approval_timeout_seconds
        with self.session_scope() as db:
            appr = AgentApproval(
                session_id=session_id,
                tool_name=tool_name,
                tool_args_json=json.dumps(tool_args, ensure_ascii=False),
                summary=summary,
                risk_level=risk_level,
                status="pending",
                expires_at=utcnow() + timedelta(seconds=timeout),
            )
            db.add(appr)
            sess = db.get(AgentSession, session_id)
            if sess:
                sess.status = "waiting_approval"
                sess.updated_at = utcnow()
            db.commit()
            appr_id = appr.id

        event = {
            "type": "approval_required",
            "approval_id": appr_id,
            "session_id": session_id,
            "tool_name": tool_name,
            "tool_args": tool_args,
            "summary": summary,
            "risk_level": risk_level,
        }
        await self.publish(session_id, event)
        await send_ntfy(
            self.settings,
            title=f"Teras Approval: {tool_name}",
            message=summary or f"{tool_name} membutuhkan izin",
            session_id=session_id,
            priority="high",
        )
        if not wait:
            return "queued"

        loop = asyncio.get_running_loop()
        fut: asyncio.Future[str] = loop.create_future()
        self._pending_futures[appr_id] = (session_id, fut)
        try:
            decision = await asyncio.wait_for(fut, timeout=timeout)
            return decision
        except (TimeoutError, asyncio.CancelledError) as exc:
            new_state = "expired" if isinstance(exc, TimeoutError) else "rejected"
            with self.session_scope() as db:
                row = db.get(AgentApproval, appr_id)
                if row and row.status == "pending":
                    row.status = new_state
                    row.resolved_at = utcnow()
                sess = db.get(AgentSession, session_id)
                if sess and sess.status == "waiting_approval":
                    sess.status = "running" if new_state == "expired" else "idle"
                db.commit()
            if isinstance(exc, TimeoutError):
                await self.publish(session_id, {"type": "status", "status": "running", "message": "Approval expired"})
                return "expired"
            raise
        finally:
            self._pending_futures.pop(appr_id, None)

    async def resolve_approval(self, approval_id: str, action: str) -> AgentApproval | None:
        status_map = {
            "approve_once": "approved_once",
            "approve_session": "approved_session",
            "reject": "rejected",
        }
        new_status = status_map.get(action)
        if not new_status:
            raise ValueError(f"invalid approval action: {action}")

        now = utcnow()
        resume_session_id: str | None = None
        resume_prompt: str | None = None
        with self.session_scope() as db:
            row = db.get(AgentApproval, approval_id)
            if not row or row.status != "pending":
                return row
            if row.expires_at <= now:
                row.status = "expired"
                row.resolved_at = now
                db.commit()
                db.refresh(row)
                return row
            if new_status == "approved_session" and row.risk_level in ("external", "destructive", "unknown"):
                raise ValueError(f"approve_session not allowed for {row.risk_level} tool")

            row.status = new_status
            row.resolved_at = now
            sess = db.get(AgentSession, row.session_id)
            if sess:
                if new_status == "approved_session":
                    approved = set(json.loads(sess.approved_tools_json or "[]"))
                    approved.add(row.tool_name.strip().lower())
                    sess.approved_tools_json = json.dumps(sorted(approved))
                sess.status = "running" if new_status != "rejected" else "idle"
                sess.updated_at = now
                if approval_id not in self._pending_futures and new_status != "rejected":
                    args = json.loads(row.tool_args_json or "{}")
                    self._one_time_grants.setdefault(sess.id, set()).add(_canonical_grant_key(row.tool_name, args))
                    resume_session_id = sess.id
                    resume_prompt = f"User approved queued action ({row.tool_name}: {row.summary}). Proceed now."
            db.commit()
            db.refresh(row)

        slot = self._pending_futures.get(approval_id)
        if slot and not slot[1].done():
            slot[1].set_result(new_status)
        await self.publish(
            row.session_id,
            {
                "type": "status",
                "status": "running" if new_status != "rejected" else "idle",
                "approval_id": approval_id,
                "decision": new_status,
            },
        )
        if resume_session_id and resume_prompt:
            self.start_turn(resume_session_id, resume_prompt)
        return row

    async def _notify_runner_cancel(self, session_id: str) -> None:
        if not self.settings.agent_runner_url or not self.settings.agent_internal_secret:
            return
        try:
            async with httpx.AsyncClient(timeout=5.0) as client:
                await client.post(
                    f"{self.settings.agent_runner_url.rstrip('/')}/cancel/{session_id}",
                    headers={"X-Teras-Internal-Secret": self.settings.agent_internal_secret},
                )
        except httpx.HTTPError:
            pass

    def start_turn(self, session_id: str, prompt: str, cron_policy: str | None = None) -> asyncio.Task:
        existing = self._active_tasks.get(session_id)
        if existing and not existing.done():
            existing.cancel()
            asyncio.create_task(self._notify_runner_cancel(session_id))
        task = asyncio.create_task(self.run_turn_sync(session_id, prompt, cron_policy=cron_policy))
        self._active_tasks[session_id] = task
        task.add_done_callback(lambda t: self._active_tasks.pop(session_id, None) if self._active_tasks.get(session_id) is t else None)
        return task

    async def cancel_turn(self, session_id: str) -> bool:
        task = self._active_tasks.pop(session_id, None)
        cancelled = False
        if task and not task.done():
            task.cancel()
            cancelled = True
        for appr_id, (sid, fut) in list(self._pending_futures.items()):
            if sid == session_id and not fut.done():
                fut.set_result("rejected")
        await self._notify_runner_cancel(session_id)
        now = utcnow()
        with self.session_scope() as db:
            for row in db.query(AgentApproval).filter_by(session_id=session_id, status="pending").all():
                row.status = "rejected"
                row.resolved_at = now
            sess = db.get(AgentSession, session_id)
            if sess:
                sess.status = "idle"
                sess.updated_at = now
            db.commit()
        await self.publish(session_id, {"type": "status", "status": "idle", "message": "Cancelled"})
        return cancelled

    async def run_turn_sync(
        self,
        session_id: str,
        prompt: str,
        cron_policy: str | None = None,
        on_event_hook: Callable[[dict[str, Any]], None] | None = None,
    ) -> str:
        with self.session_scope() as db:
            sess = db.get(AgentSession, session_id)
            if not sess:
                return "error"
            sess.status = "running"
            sess.updated_at = utcnow()
            db.add(AgentMessage(session_id=session_id, role="user", content=prompt))
            db.commit()
            payload = {
                "session_id": session_id,
                "agy_conversation_id": sess.agy_conversation_id,
                "prompt": prompt,
                "model": sess.model,
                "mode": sess.mode,
                "approved_tools": json.loads(sess.approved_tools_json or "[]"),
                "cron_policy": cron_policy,
            }

        tokens: list[str] = []
        thoughts: list[str] = []
        tool_calls: list[dict[str, Any]] = []
        new_agy_id: str | None = None
        final_status = "idle"
        had_error = False

        async def emit(ev: dict[str, Any]) -> None:
            nonlocal new_agy_id, final_status, had_error
            etype = ev.get("type", "")
            if etype == "conversation_id" and ev.get("agy_conversation_id"):
                new_agy_id = str(ev["agy_conversation_id"])
            elif etype == "token":
                tokens.append(str(ev.get("text", "")))
                self.auth_state = "ok"
                self.last_quota_message = None
            elif etype == "thought":
                thoughts.append(str(ev.get("text", "")))
            elif etype in ("tool_call", "tool_result"):
                tool_calls.append(ev)
            elif etype == "error":
                had_error = True
                code = str(ev.get("code", ""))
                msg = str(ev.get("message", "Agent error"))
                combined = f"{code} {msg}"
                if _AUTH_ERR_RE.search(combined):
                    self.auth_state = "auth_required"
                    final_status = "error"
                    await send_ntfy(
                        self.settings,
                        title="Teras Agent: Re-login diperlukan",
                        message="Sesi login Antigravity kadaluarsa. Jalankan `docker compose exec -it agent agy login --no-browser` di server.",
                        session_id=session_id,
                        priority="high",
                    )
                elif _QUOTA_ERR_RE.search(combined):
                    self.last_quota_message = msg
                    final_status = "idle"
                    await send_ntfy(
                        self.settings,
                        title="Teras Agent: Quota tercapai",
                        message=f"Quota Antigravity tercapai: {msg}",
                        session_id=session_id,
                        priority="high",
                    )
                    ev = {"type": "status", "status": "idle", "message": f"Quota Antigravity tercapai: {msg}"}
                else:
                    final_status = "error"

            if on_event_hook:
                on_event_hook(ev)
            await self.publish(session_id, ev)

        try:
            await emit({"type": "status", "status": "running"})
            runner = self._runner_fn or self._http_runner
            await runner(payload, emit)
        except asyncio.CancelledError:
            final_status = "idle"
            raise
        except Exception as exc:
            had_error = True
            final_status = "error"
            await emit({"type": "error", "code": "bridge_error", "message": str(exc)})
        finally:
            content = "".join(tokens)
            with self.session_scope() as db:
                if content or thoughts or tool_calls:
                    db.add(
                        AgentMessage(
                            session_id=session_id,
                            role="assistant",
                            content=content,
                            thoughts_json=json.dumps(thoughts, ensure_ascii=False),
                            tool_calls_json=json.dumps(tool_calls, ensure_ascii=False),
                        )
                    )
                sess = db.get(AgentSession, session_id)
                if sess:
                    if new_agy_id:
                        sess.agy_conversation_id = new_agy_id
                    if had_error or sess.status != "waiting_approval":
                        sess.status = final_status
                    sess.updated_at = utcnow()
                db.commit()
            await emit({"type": "done", "status": final_status})
        return "error" if had_error else "ok"

    async def _http_runner(self, payload: dict[str, Any], on_event: Callable[[dict[str, Any]], Awaitable[None]]) -> None:
        if not self.settings.agent_runner_url or not self.settings.agent_internal_secret:
            await on_event({"type": "error", "code": "unconfigured", "message": "TERAS_AGENT_RUNNER_URL or TERAS_AGENT_INTERNAL_SECRET is not configured"})
            return
        url = f"{self.settings.agent_runner_url.rstrip('/')}/turn"
        headers = {"X-Teras-Internal-Secret": self.settings.agent_internal_secret}
        async with httpx.AsyncClient(timeout=None) as client:
            async with client.stream("POST", url, json=payload, headers=headers) as resp:
                resp.raise_for_status()
                async for line in resp.aiter_lines():
                    if not line.strip():
                        continue
                    ev = json.loads(line)
                    if ev.get("type") == "permission_check":
                        await self._handle_permission_check(client, payload, ev)
                        continue
                    await on_event(ev)

    async def _handle_permission_check(
        self, client: httpx.AsyncClient, payload: dict[str, Any], ev: dict[str, Any]
    ) -> None:
        session_id = payload["session_id"]
        tool_name = str(ev.get("tool_name", ""))
        tool_kind = ev.get("tool_kind")
        tool_args = ev.get("tool_args") or {}
        summary = str(ev.get("summary") or f"{tool_name} {json.dumps(tool_args)[:120]}")
        request_id = str(ev.get("request_id", ""))
        cron_policy = payload.get("cron_policy")

        if self.consume_one_time_grant(session_id, tool_name, tool_args):
            allow = True
        else:
            with self.session_scope() as db:
                sess = db.get(AgentSession, session_id)
                mode = sess.mode if sess else payload.get("mode", "hybrid")
                approved = set(json.loads(sess.approved_tools_json or "[]")) if sess else set()

            gated, risk = needs_approval(
                mode,
                approved,
                tool_name,
                tool_args,
                tool_kind=tool_kind,
                workspace_root=self.settings.workspace_root,
            )
            if not gated:
                allow = True
            elif cron_policy == "safe_only":
                allow = False
            elif cron_policy == "queue_approval":
                await self.request_approval(
                    session_id, tool_name, tool_args, summary, risk, ttl_seconds=86400.0, wait=False
                )
                allow = False
            else:
                decision = await self.request_approval(session_id, tool_name, tool_args, summary, risk, wait=True)
                allow = decision in ("approved_once", "approved_session")

        await client.post(
            f"{self.settings.agent_runner_url.rstrip('/')}/permission/{request_id}",
            json={"allow": allow},
            headers={"X-Teras-Internal-Secret": self.settings.agent_internal_secret},
        )
