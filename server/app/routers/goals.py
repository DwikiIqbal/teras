import datetime as dt
from typing import Literal
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.auth import get_app_settings, require_token
from app.config import Settings
from app.db import get_session
from app.goals import goal_status
from app.models import Category, Goal
from app.routers.tasks import get_now

router = APIRouter(prefix="/v1", dependencies=[Depends(require_token)])


class GoalStatusOut(BaseModel):
    progress_idr: int
    target_idr: int
    pct: float
    state: str


class GoalOut(BaseModel):
    id: int
    type: str
    name: str
    target_idr: int
    category: str | None
    deadline: dt.date | None
    archived: bool
    status: GoalStatusOut


class GoalIn(BaseModel):
    type: Literal["saving", "limit"]
    name: str = Field(min_length=1, max_length=128)
    target_idr: int = Field(gt=0)
    category: str | None = None
    deadline: dt.date | None = None


class GoalPatch(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=128)
    target_idr: int | None = Field(default=None, gt=0)
    category: str | None = None
    deadline: dt.date | None = None
    archived: bool | None = None


def _category_id(session: Session, name: str | None) -> int | None:
    if name is None:
        return None
    cid = session.scalar(select(Category.id).where(Category.name == name))
    if cid is None:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Kategori tidak dikenal")
    return cid


def _out(session: Session, g: Goal, today: dt.date, tz: str) -> GoalOut:
    s = goal_status(session, g, today, tz)
    cat = session.get(Category, g.category_id) if g.category_id else None
    return GoalOut(id=g.id, type=g.type, name=g.name, target_idr=g.target_idr, category=cat.name if cat else None,
                   deadline=g.deadline, archived=g.archived,
                   status=GoalStatusOut(progress_idr=s.progress_idr, target_idr=s.target_idr, pct=s.pct, state=s.state))


def _today(now: dt.datetime, settings: Settings) -> dt.date:
    return now.astimezone(ZoneInfo(settings.timezone)).date()


@router.get("/goals", response_model=list[GoalOut])
def list_goals(include_archived: bool = Query(False), session: Session = Depends(get_session),
               now: dt.datetime = Depends(get_now), settings: Settings = Depends(get_app_settings)):
    q = select(Goal).order_by(Goal.id)
    if not include_archived:
        q = q.where(Goal.archived.is_(False))
    return [_out(session, g, _today(now, settings), settings.timezone) for g in session.scalars(q)]


@router.post("/goals", response_model=GoalOut)
def create_goal(body: GoalIn, session: Session = Depends(get_session), now: dt.datetime = Depends(get_now),
                settings: Settings = Depends(get_app_settings)):
    if body.type == "limit" and body.category is None:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Batas belanja perlu kategori")
    g = Goal(type=body.type, name=body.name.strip(), target_idr=body.target_idr,
             category_id=_category_id(session, body.category) if body.type == "limit" else None,
             deadline=body.deadline if body.type == "saving" else None, archived=False)
    session.add(g)
    session.commit()
    return _out(session, g, _today(now, settings), settings.timezone)


@router.patch("/goals/{goal_id}", response_model=GoalOut)
def patch_goal(goal_id: int, body: GoalPatch, session: Session = Depends(get_session),
               now: dt.datetime = Depends(get_now), settings: Settings = Depends(get_app_settings)):
    g = session.get(Goal, goal_id)
    if g is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Goal tidak ditemukan")
    sent = body.model_fields_set
    if body.name is not None:
        g.name = body.name.strip()
    if body.target_idr is not None:
        g.target_idr = body.target_idr
    if "category" in sent and g.type == "limit" and body.category is not None:
        g.category_id = _category_id(session, body.category)
    if "deadline" in sent:
        g.deadline = body.deadline
    if body.archived is not None:
        g.archived = body.archived
    session.commit()
    return _out(session, g, _today(now, settings), settings.timezone)
