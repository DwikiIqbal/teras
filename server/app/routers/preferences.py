"""Owner UI customization preferences endpoint (/v1/preferences)."""
from datetime import datetime
import json
from typing import Any

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy.orm import Session

from app.auth import require_token
from app.db import get_session
from app.models import UiPreference, utcnow

router = APIRouter(prefix="/v1/preferences", dependencies=[Depends(require_token)])


class PreferencesIn(BaseModel):
    payload: dict[str, Any]


class PreferencesOut(BaseModel):
    payload: dict[str, Any]
    updated_at: datetime | None


@router.get("", response_model=PreferencesOut)
def get_preferences(session: Session = Depends(get_session)) -> PreferencesOut:
    row = session.get(UiPreference, 1)
    if row is None:
        return PreferencesOut(payload={}, updated_at=None)
    try:
        parsed = json.loads(row.payload_json)
        data = parsed if isinstance(parsed, dict) else {}
    except (ValueError, TypeError):
        data = {}
    return PreferencesOut(payload=data, updated_at=row.updated_at)


@router.put("", response_model=PreferencesOut)
def put_preferences(body: PreferencesIn, session: Session = Depends(get_session)) -> PreferencesOut:
    row = session.get(UiPreference, 1)
    now = utcnow()
    encoded = json.dumps(body.payload)
    if row is None:
        row = UiPreference(id=1, payload_json=encoded, updated_at=now)
        session.add(row)
    else:
        row.payload_json = encoded
        row.updated_at = now
    session.commit()
    session.refresh(row)
    return PreferencesOut(payload=body.payload, updated_at=row.updated_at)
