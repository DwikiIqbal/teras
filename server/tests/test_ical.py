from datetime import datetime, timezone
from pathlib import Path

import httpx
import pytest

from app.tugas.ical import fetch_ical_events
from app.tugas.moodle import MoodleError

ICS = (Path(__file__).parent / "fixtures" / "moodle_export.ics").read_bytes()
URL = "https://praktikum-iflab.gunadarma.ac.id/calendar/export_execute.php?userid=1&authtoken=secret"


def http(handler) -> httpx.Client:
    return httpx.Client(transport=httpx.MockTransport(handler))


def test_parses_timed_events_using_dtend_then_dtstart():
    events = fetch_ical_events(URL, http(lambda r: httpx.Response(200, content=ICS)))
    assert len(events) == 2
    a, b = events
    assert a.uid == "4821@praktikum-iflab.gunadarma.ac.id"
    assert a.title == "Laporan Akhir Modul 5 is due"
    assert a.course_name == "Praktikum Sistem Basis Data"
    assert a.due_at == datetime(2026, 12, 12, 16, 59, tzinfo=timezone.utc)
    assert b.due_at == datetime(2026, 12, 14, 1, 30, tzinfo=timezone.utc)
    assert b.course_name == "Praktikum Jaringan Komputer"


def test_forbidden_raises_and_hides_url():
    with pytest.raises(MoodleError) as exc:
        fetch_ical_events(URL, http(lambda r: httpx.Response(403)))
    assert exc.value.code == "ical_forbidden"
    assert "secret" not in str(exc.value)
