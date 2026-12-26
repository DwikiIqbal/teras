from dataclasses import dataclass
from datetime import date
from typing import Literal
from zoneinfo import ZoneInfo

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.models import Goal, GoalContribution, Transaction
from app.summary import _utc_bounds

WARNING_PCT = 80.0
OVER_PCT = 100.0


@dataclass(frozen=True)
class GoalStatus:
    progress_idr: int
    target_idr: int
    pct: float
    state: Literal["ok", "warning", "over", "done"]


def goal_status(session: Session, goal: Goal, on: date, tz: str = "Asia/Jakarta") -> GoalStatus:
    if goal.type == "saving":
        progress = session.scalar(select(func.coalesce(func.sum(GoalContribution.amount_idr), 0))
                                  .where(GoalContribution.goal_id == goal.id)) or 0
    else:
        lo, hi = _utc_bounds(on.replace(day=1), on, ZoneInfo(tz))
        progress = session.scalar(select(func.coalesce(func.sum(Transaction.amount_idr), 0)).where(
            Transaction.kind == "spending", Transaction.category_id == goal.category_id,
            Transaction.occurred_at >= lo, Transaction.occurred_at < hi)) or 0
    progress = int(progress)
    pct = round(progress * 100 / goal.target_idr, 1) if goal.target_idr else 0.0
    if goal.type == "saving":
        state = "done" if pct >= OVER_PCT else "ok"
    else:
        state = "over" if pct >= OVER_PCT else "warning" if pct >= WARNING_PCT else "ok"
    return GoalStatus(progress, goal.target_idr, pct, state)
