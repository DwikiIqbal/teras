import datetime as dt
from typing import Literal
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.auth import get_app_settings, require_token
from app.config import Settings
from app.db import get_session
from app.routers.tasks import get_now
from app.summary import compute_summary, period_end, period_start

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])


@router.get("/summary")
def get_summary(period: Literal["week", "month", "year"] = Query("month"), date: dt.date | None = Query(None),
                session: Session = Depends(get_session), now: dt.datetime = Depends(get_now),
                settings: Settings = Depends(get_app_settings)):
    today = now.astimezone(ZoneInfo(settings.timezone)).date()
    on = date or today
    if period_start(period, on) < period_start(period, today):
        on = period_end(period, on)  # a past period is summed in full, not only up to today's day-of-month
    elif period_start(period, on) == period_start(period, today):
        on = today  # any day of the current period means "this period so far"
    return compute_summary(session, period, on, settings.timezone)
