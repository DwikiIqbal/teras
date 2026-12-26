"""Parse a one-line Indonesian quick-add like "laporan AKL jumat" or "tugas bootcamp RAG senin jam 13.00"."""
import re
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta
from zoneinfo import ZoneInfo

WEEKDAYS = {
    "senin": 0, "selasa": 1, "rabu": 2, "kamis": 3,
    "jumat": 4, "jum'at": 4, "sabtu": 5, "minggu": 6,
}
RELATIVE = {"hari ini": 0, "besok": 1, "lusa": 2}
DEFAULT_TIME = time(23, 59)

_DAY_WORDS = sorted([*RELATIVE, *WEEKDAYS], key=len, reverse=True)
_DAY_RE = re.compile(r"\b(" + "|".join(re.escape(w) for w in _DAY_WORDS) + r")\b", re.IGNORECASE)
_DATE_RE = re.compile(r"\b(\d{1,2})/(\d{1,2})(?:/(\d{4}))?\b")
_TIME_RE = re.compile(r"\b(?:jam\s+(\d{1,2})(?:[.:](\d{2}))?|(\d{1,2})[.:](\d{2}))\b", re.IGNORECASE)
_BOOTCAMP = re.compile(r"\bbootcamp\b", re.IGNORECASE)
_LAB = re.compile(r"\b(lab|praktikum|asisten|asistensi|akl)\b", re.IGNORECASE)


@dataclass(frozen=True)
class ManualTask:
    title: str
    due_at: datetime | None
    label: str


def label_for(text: str) -> str:
    if _BOOTCAMP.search(text):
        return "Bootcamp"
    if _LAB.search(text):
        return "Lab"
    return "Lainnya"


def parse_task_text(text: str, today: date, tz: str = "Asia/Jakarta") -> ManualTask:
    zone = ZoneInfo(tz)
    rest = text
    day: date | None = None
    at: time | None = None

    if m := _DATE_RE.search(rest):
        d, mo, y = int(m.group(1)), int(m.group(2)), m.group(3)
        try:
            candidate = date(int(y) if y else today.year, mo, d)
            if not y and candidate < today:
                candidate = date(today.year + 1, mo, d)
            day = candidate
            rest = rest[:m.start()] + rest[m.end():]
        except ValueError:
            pass
    if day is None and (m := _DAY_RE.search(rest)):
        word = m.group(1).lower()
        if word in RELATIVE:
            day = today + timedelta(days=RELATIVE[word])
        else:
            day = today + timedelta(days=(WEEKDAYS[word] - today.weekday()) % 7)
        rest = rest[:m.start()] + rest[m.end():]
    if m := _TIME_RE.search(rest):
        hh = int(m.group(1) or m.group(3))
        mm = int(m.group(2) or m.group(4) or 0)
        if hh < 24 and mm < 60:
            at = time(hh, mm)
            rest = rest[:m.start()] + rest[m.end():]

    if day is None and at is not None:
        day = today
    title = " ".join(rest.split()) or text.strip()
    due = datetime.combine(day, at or DEFAULT_TIME, tzinfo=zone) if day else None
    return ManualTask(title=title, due_at=due, label=label_for(text))
