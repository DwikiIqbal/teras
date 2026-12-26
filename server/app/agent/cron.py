import asyncio
import logging
from datetime import datetime, timezone
from zoneinfo import ZoneInfo

from croniter import croniter
from sqlalchemy import select
from sqlalchemy.engine import Engine
from sqlalchemy.orm import Session

from app.agent.bridge import AgentBridge
from app.agent.ntfy import send_ntfy
from app.models import AgentCronJob, AgentSession, utcnow

log = logging.getLogger("teras.cron")


def compute_next_run(cron_expr: str, tz_name: str = "Asia/Jakarta", base_utc: datetime | None = None) -> datetime:
    base = base_utc or utcnow()
    tz = ZoneInfo(tz_name)
    local_base = base.astimezone(tz)
    nxt_local = croniter(cron_expr, local_base).get_next(datetime)
    if nxt_local.tzinfo is None:
        nxt_local = nxt_local.replace(tzinfo=tz)
    return nxt_local.astimezone(timezone.utc)


class CronScheduler:
    """Lightweight DB-backed asyncio cron runner (30s tick)."""

    def __init__(self, engine: Engine, bridge: AgentBridge, interval_seconds: float = 30.0) -> None:
        self.engine = engine
        self.bridge = bridge
        self.interval_seconds = interval_seconds

    async def run_job(self, job_id: str, now: datetime | None = None) -> str | None:
        ts = now or utcnow()
        with Session(self.engine) as db:
            job = db.get(AgentCronJob, job_id)
            if not job:
                return None
            sess = AgentSession(
                kind="cron",
                cron_job_id=job.id,
                title=f"[Cron] {job.name}",
                model=job.model,
                mode="hybrid",
            )
            db.add(sess)
            job.last_run_at = ts
            job.next_run_at = compute_next_run(job.cron_expr, job.timezone, ts)
            db.commit()
            sid = sess.id
            prompt = job.prompt
            policy = job.approval_policy
            name = job.name

        try:
            task = self.bridge.start_turn(session_id=sid, prompt=prompt, cron_policy=policy)
            run_status = await task
        except Exception:
            run_status = "error"

        with Session(self.engine) as db:
            job = db.get(AgentCronJob, job_id)
            if job:
                job.last_status = run_status
                db.commit()
        await send_ntfy(
            self.bridge.settings,
            title=f"Teras Cron: {name}",
            message=f"Selesai ({run_status})",
            session_id=sid,
        )
        return sid

    async def tick_once(self, now: datetime | None = None) -> int:
        ts = now or utcnow()
        self.bridge.expire_stale_approvals()
        with Session(self.engine) as db:
            jobs = db.scalars(select(AgentCronJob).where(AgentCronJob.enabled.is_(True))).all()
            due_ids: list[str] = []
            for j in jobs:
                if j.next_run_at is None:
                    j.next_run_at = compute_next_run(j.cron_expr, j.timezone, ts)
                elif j.next_run_at <= ts:
                    due_ids.append(j.id)
            db.commit()

        if due_ids:
            await asyncio.gather(*(self.run_job(jid, now=ts) for jid in due_ids), return_exceptions=True)
        return len(due_ids)

    async def run_forever(self) -> None:
        while True:
            try:
                await self.tick_once()
            except asyncio.CancelledError:
                raise
            except Exception:
                log.exception("cron tick failed")
            await asyncio.sleep(self.interval_seconds)
