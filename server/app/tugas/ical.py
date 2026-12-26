"""iCal fallback: deadlines only (no submission status) from a Moodle calendar-export URL.

The URL carries the owner's auth token, so it never appears in an error.
"""
from dataclasses import dataclass
from datetime import datetime, timezone

import httpx
from icalendar import Calendar

from app.tugas.moodle import TIMEOUT, MoodleError


@dataclass(frozen=True)
class IcalEvent:
    uid: str
    title: str
    course_name: str | None
    due_at: datetime


def _categories(component) -> str | None:
    cats = component.get("CATEGORIES")
    if cats is None:
        return None
    if isinstance(cats, list):
        cats = cats[0]
    values = getattr(cats, "cats", None)
    if values:
        return str(values[0])
    return str(cats.to_ical().decode()) or None


def fetch_ical_events(url: str, http: httpx.Client) -> list[IcalEvent]:
    try:
        resp = http.get(url, timeout=TIMEOUT)
    except httpx.HTTPError:
        raise MoodleError("ical_unreachable") from None
    if resp.status_code in (401, 403):
        raise MoodleError("ical_forbidden")
    if resp.status_code != 200:
        raise MoodleError(f"http_{resp.status_code}")
    try:
        cal = Calendar.from_ical(resp.content)
    except ValueError:
        raise MoodleError("bad_response") from None
    out: list[IcalEvent] = []
    for ev in cal.walk("VEVENT"):
        when = ev.get("DTEND") or ev.get("DTSTART")
        if when is None:
            continue
        value = when.dt
        if not isinstance(value, datetime):  # all-day (VALUE=DATE): no time
            continue
        if value.tzinfo is None:
            value = value.replace(tzinfo=timezone.utc)
        out.append(IcalEvent(
            uid=str(ev.get("UID")),
            title=str(ev.get("SUMMARY", "")),
            course_name=_categories(ev),
            due_at=value.astimezone(timezone.utc),
        ))
    return out
