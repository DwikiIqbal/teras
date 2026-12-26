import json
from urllib.parse import parse_qs

import httpx
import pytest

from app.tugas.moodle import MoodleClient, MoodleError, fetch_moodle_token

BASE = "https://praktikum-iflab.gunadarma.ac.id"
TOKEN = "s3cr3t-token-abc"


def form(request: httpx.Request) -> dict[str, str]:
    return {k: v[0] for k, v in parse_qs(request.content.decode()).items()}


def client_with(handler) -> MoodleClient:
    return MoodleClient(BASE, TOKEN, httpx.Client(transport=httpx.MockTransport(handler)))


def test_site_info_parses_and_posts_to_rest_endpoint():
    seen = {}

    def handler(request):
        seen["url"] = str(request.url)
        seen["form"] = form(request)
        return httpx.Response(200, json={"userid": 42, "fullname": "3IA16 DWIKI", "sitename": "IFLab", "functions": []})

    info = client_with(handler).site_info()
    assert (info.userid, info.fullname, info.sitename) == (42, "3IA16 DWIKI", "IFLab")
    assert seen["url"] == f"{BASE}/webservice/rest/server.php"
    assert seen["form"]["wsfunction"] == "core_webservice_get_site_info"
    assert seen["form"]["wstoken"] == TOKEN
    assert seen["form"]["moodlewsrestformat"] == "json"


def _event(i: int) -> dict:
    return {
        "id": i, "name": f"Tugas {i} is due", "modulename": "assign", "instance": 1000 + i,
        "timesort": 1765500000 + i, "course": {"id": 3, "fullname": "Sistem Basis Data"},
        "url": f"{BASE}/mod/assign/view.php?id={i}",
    }


def test_action_events_follow_pagination_until_short_page():
    all_events = [_event(i) for i in range(1, 121)]
    calls = []

    def handler(request):
        f = form(request)
        calls.append(f)
        assert f["wsfunction"] == "core_calendar_get_action_events_by_timesort"
        assert f["limitnum"] == "50"
        after = int(f.get("aftereventid", 0))
        start = next((n for n, e in enumerate(all_events) if e["id"] > after), len(all_events))
        page = all_events[start:start + 50]
        return httpx.Response(200, json={"events": page, "firstid": page[0]["id"] if page else 0,
                                         "lastid": page[-1]["id"] if page else 0})

    events = client_with(handler).action_events(1765000000, 1770000000)
    assert [e.id for e in events] == list(range(1, 121))
    assert len(calls) == 3
    assert calls[0]["timesortfrom"] == "1765000000" and calls[0]["timesortto"] == "1770000000"
    assert events[0].course_name == "Sistem Basis Data"
    assert events[0].modulename == "assign" and events[0].instance == 1001


def test_invalid_token_raises_moodle_error_without_token():
    def handler(request):
        return httpx.Response(200, json={"exception": "moodle_exception", "errorcode": "invalidtoken",
                                         "message": f"Invalid token - token not found {TOKEN}"})

    with pytest.raises(MoodleError) as exc:
        client_with(handler).site_info()
    assert exc.value.code == "invalidtoken"
    assert TOKEN not in str(exc.value)
    assert TOKEN not in repr(exc.value)


def test_assignment_status_maps_submission_status():
    def handler(request):
        assert form(request)["assignid"] == "77"
        return httpx.Response(200, json={"lastattempt": {"submission": {"status": "submitted"}}})

    assert client_with(handler).assignment_status(77) == "submitted"


def test_assignment_status_unknown_when_missing():
    assert client_with(lambda r: httpx.Response(200, json={"lastattempt": {}})).assignment_status(1) == "unknown"


def test_quiz_finished_with_one_finished_attempt():
    def handler(request):
        f = form(request)
        assert f["quizid"] == "9" and f["userid"] == "42" and f["status"] == "all"
        return httpx.Response(200, json={"attempts": [{"state": "inprogress"}, {"state": "finished"}]})

    assert client_with(handler).quiz_finished(9, 42) is True
    assert client_with(lambda r: httpx.Response(200, json={"attempts": []})).quiz_finished(9, 42) is False


def test_http_error_never_leaks_token():
    with pytest.raises(MoodleError) as exc:
        client_with(lambda r: httpx.Response(503, text="down")).site_info()
    assert exc.value.code == "http_503"
    assert TOKEN not in str(exc.value)


def test_download_pluginfile_rejects_foreign_host():
    c = client_with(lambda r: httpx.Response(200, content=b"ok"))
    with pytest.raises(MoodleError) as exc:
        c.download_pluginfile("https://evil.example.com/pluginfile.php/1/mod_resource/content/a.pdf")
    assert exc.value.code == "invalid_host"


def test_download_pluginfile_fetches_pinned_url():
    def handler(request: httpx.Request):
        assert str(request.url).startswith(BASE + "/webservice/pluginfile.php/")
        return httpx.Response(200, content=b"%PDF-mock", headers={"content-type": "application/pdf"})

    data, ctype = client_with(handler).download_pluginfile(f"{BASE}/webservice/pluginfile.php/10/mod_resource/content/0/modul.pdf")
    assert data == b"%PDF-mock" and ctype == "application/pdf"


def test_fetch_moodle_token_success_and_error_redaction():
    def ok_handler(request: httpx.Request):
        assert str(request.url) == f"{BASE}/login/token.php"
        f = form(request)
        assert f == {"username": "dwiki", "password": "pw!", "service": "moodle_mobile_app"}
        return httpx.Response(200, json={"token": "minted-tok-99"})

    tok = fetch_moodle_token(BASE, "dwiki", "pw!", httpx.Client(transport=httpx.MockTransport(ok_handler)))
    assert tok == "minted-tok-99"

    def bad_handler(request: httpx.Request):
        return httpx.Response(200, json={"error": "Invalid login", "errorcode": "invalidlogin"})

    with pytest.raises(MoodleError) as exc:
        fetch_moodle_token(BASE, "dwiki", "pw-secret", httpx.Client(transport=httpx.MockTransport(bad_handler)))
    assert exc.value.code == "invalidlogin"
    assert "pw-secret" not in str(exc.value)

    def disabled_handler(request: httpx.Request):
        return httpx.Response(200, json={"errorcode": "servicenotavailable"})

    with pytest.raises(MoodleError) as exc2:
        fetch_moodle_token(BASE, "dwiki", "pw", httpx.Client(transport=httpx.MockTransport(disabled_handler)))
    assert exc2.value.code == "service_disabled"
