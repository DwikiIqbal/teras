"""Read-only Moodle mobile web-service client.

All calls are strictly read-only toward Moodle (events, enrolled courses, assignments,
quizzes, submission/grading status, course contents, and pinned pluginfile downloads).
Tokens travel in the POST body (or pinned query fallback for file downloads only) and never appear in errors.
"""
from dataclasses import dataclass, field
from typing import Any, Literal

import httpx

from app.docs import strip_html

PAGE = 50
TIMEOUT = 15.0
FILE_TIMEOUT = 30.0
MAX_COURSE_FILE_BYTES = 15 * 1024 * 1024


class MoodleError(Exception):
    def __init__(self, code: str):
        super().__init__(code)
        self.code = code


@dataclass(frozen=True)
class SiteInfo:
    userid: int
    fullname: str
    sitename: str


@dataclass(frozen=True)
class MoodleEvent:
    id: int
    name: str
    modulename: str
    instance: int
    timesort: int
    course_name: str
    url: str


@dataclass(frozen=True)
class MoodleCourse:
    id: int
    fullname: str
    shortname: str


@dataclass(frozen=True)
class MoodleAssignment:
    id: int
    cmid: int
    course_id: int
    course_name: str
    name: str
    duedate: int
    intro: str
    url: str


@dataclass(frozen=True)
class MoodleQuiz:
    id: int
    cmid: int
    course_id: int
    course_name: str
    name: str
    timeclose: int
    intro: str
    url: str


@dataclass(frozen=True)
class AssignmentDetail:
    status: Literal["submitted", "draft", "new", "unknown"]
    grading_status: str | None = None
    grade_text: str | None = None


@dataclass(frozen=True)
class QuizDetail:
    state: Literal["finished", "inprogress", "new", "unknown"]


@dataclass(frozen=True)
class CourseMaterialFile:
    filename: str
    fileurl: str
    filesize: int
    mimetype: str


@dataclass(frozen=True)
class CourseModule:
    id: int
    name: str
    modname: str
    url: str
    description: str
    files: list[CourseMaterialFile] = field(default_factory=list)


@dataclass(frozen=True)
class CourseSection:
    name: str
    summary: str
    modules: list[CourseModule] = field(default_factory=list)


class MoodleClient:
    def __init__(self, base_url: str, token: str, http: httpx.Client):
        self._base_url = base_url.rstrip("/")
        self._endpoint = self._base_url + "/webservice/rest/server.php"
        self._token = token
        self._http = http

    def _call(self, function: str, **params) -> Any:
        data: dict[str, str] = {"wstoken": self._token, "wsfunction": function, "moodlewsrestformat": "json"}
        for k, v in params.items():
            if isinstance(v, (list, tuple)):
                for idx, item in enumerate(v):
                    data[f"{k}[{idx}]"] = str(item)
            else:
                data[k] = str(v)
        resp = self._http.post(self._endpoint, data=data, timeout=TIMEOUT)
        if resp.status_code != 200:
            raise MoodleError(f"http_{resp.status_code}")
        try:
            body = resp.json()
        except ValueError:
            raise MoodleError("bad_response") from None
        if isinstance(body, dict) and "exception" in body:
            raise MoodleError(str(body.get("errorcode") or "unknown"))
        return body

    def site_info(self) -> SiteInfo:
        b = self._call("core_webservice_get_site_info")
        return SiteInfo(userid=int(b["userid"]), fullname=b.get("fullname", ""), sitename=b.get("sitename", ""))

    def action_events(self, time_from: int, time_to: int) -> list[MoodleEvent]:
        out: list[MoodleEvent] = []
        after = 0
        while True:
            params = {"timesortfrom": time_from, "timesortto": time_to, "limitnum": PAGE}
            if after:
                params["aftereventid"] = after
            page = self._call("core_calendar_get_action_events_by_timesort", **params).get("events", [])
            for e in page:
                out.append(MoodleEvent(
                    id=int(e["id"]),
                    name=e.get("name", ""),
                    modulename=e.get("modulename") or "",
                    instance=int(e.get("instance") or 0),
                    timesort=int(e["timesort"]),
                    course_name=(e.get("course") or {}).get("fullname", ""),
                    url=e.get("url") or "",
                ))
            if len(page) < PAGE:
                return out
            after = int(page[-1]["id"])

    def user_courses(self, userid: int) -> list[MoodleCourse]:
        body = self._call("core_enrol_get_users_courses", userid=userid)
        if not isinstance(body, list):
            return []
        return [
            MoodleCourse(
                id=int(c["id"]),
                fullname=(c.get("fullname") or c.get("displayname") or "").strip(),
                shortname=(c.get("shortname") or "").strip(),
            )
            for c in body
            if isinstance(c, dict) and c.get("id") is not None
        ]

    def course_assignments(self, course_ids: list[int]) -> list[MoodleAssignment]:
        if not course_ids:
            return []
        body = self._call("mod_assign_get_assignments", courseids=course_ids)
        if not isinstance(body, dict):
            return []
        out: list[MoodleAssignment] = []
        for c in body.get("courses", []) or []:
            cid = int(c.get("id") or 0)
            cname = (c.get("fullname") or c.get("shortname") or "").strip()
            for a in c.get("assignments", []) or []:
                cmid = int(a.get("cmid") or 0)
                aid = int(a["id"])
                url = f"{self._base_url}/mod/assign/view.php?id={cmid}" if cmid else ""
                out.append(MoodleAssignment(
                    id=aid,
                    cmid=cmid,
                    course_id=cid,
                    course_name=cname,
                    name=(a.get("name") or "").strip(),
                    duedate=int(a.get("duedate") or 0),
                    intro=strip_html(a.get("intro") or ""),
                    url=url,
                ))
        return out

    def course_quizzes(self, course_ids: list[int]) -> list[MoodleQuiz]:
        if not course_ids:
            return []
        body = self._call("mod_quiz_get_quizzes_by_courses", courseids=course_ids)
        if not isinstance(body, dict):
            return []
        out: list[MoodleQuiz] = []
        for q in body.get("quizzes", []) or []:
            qid = int(q["id"])
            cmid = int(q.get("coursemodule") or 0)
            cid = int(q.get("course") or 0)
            url = f"{self._base_url}/mod/quiz/view.php?id={cmid}" if cmid else ""
            out.append(MoodleQuiz(
                id=qid,
                cmid=cmid,
                course_id=cid,
                course_name=(q.get("coursefullname") or "").strip(),
                name=(q.get("name") or "").strip(),
                timeclose=int(q.get("timeclose") or 0),
                intro=strip_html(q.get("intro") or ""),
                url=url,
            ))
        return out

    def assignment_detail(self, assign_id: int) -> AssignmentDetail:
        b = self._call("mod_assign_get_submission_status", assignid=assign_id)
        last = b.get("lastattempt") or {}
        sub_status = (last.get("submission") or {}).get("status")
        mapped: Literal["submitted", "draft", "new", "unknown"] = (
            sub_status if sub_status in ("submitted", "draft", "new") else "unknown"
        )
        grading = last.get("gradingstatus")
        feedback = b.get("feedback") or {}
        raw_grade = feedback.get("gradefordisplay") or (feedback.get("grade") or {}).get("grade")
        grade_text = strip_html(str(raw_grade)) if raw_grade not in (None, "") else None
        if grade_text and len(grade_text) > 64:
            grade_text = grade_text[:61] + "..."
        return AssignmentDetail(status=mapped, grading_status=grading, grade_text=grade_text or None)

    def assignment_status(self, assign_id: int) -> Literal["submitted", "draft", "new", "unknown"]:
        return self.assignment_detail(assign_id).status

    def quiz_detail(self, quiz_id: int, userid: int) -> QuizDetail:
        b = self._call("mod_quiz_get_user_attempts", quizid=quiz_id, userid=userid, status="all")
        attempts = b.get("attempts", []) or []
        states = {a.get("state") for a in attempts if isinstance(a, dict)}
        if "finished" in states:
            return QuizDetail(state="finished")
        if "inprogress" in states:
            return QuizDetail(state="inprogress")
        return QuizDetail(state="new")

    def quiz_finished(self, quiz_id: int, userid: int) -> bool:
        return self.quiz_detail(quiz_id, userid).state == "finished"

    def course_contents(self, course_id: int) -> list[CourseSection]:
        body = self._call("core_course_get_contents", courseid=course_id)
        if not isinstance(body, list):
            return []
        sections: list[CourseSection] = []
        for sec in body:
            if not isinstance(sec, dict):
                continue
            mods: list[CourseModule] = []
            for mod in sec.get("modules", []) or []:
                if not isinstance(mod, dict):
                    continue
                files: list[CourseMaterialFile] = []
                for c in mod.get("contents", []) or []:
                    if not isinstance(c, dict) or not c.get("fileurl"):
                        continue
                    files.append(CourseMaterialFile(
                        filename=(c.get("filename") or "materi").strip(),
                        fileurl=str(c["fileurl"]),
                        filesize=int(c.get("filesize") or 0),
                        mimetype=(c.get("mimetype") or "application/octet-stream").strip(),
                    ))
                mods.append(CourseModule(
                    id=int(mod.get("id") or 0),
                    name=(mod.get("name") or "").strip(),
                    modname=(mod.get("modname") or "").strip(),
                    url=(mod.get("url") or "").strip(),
                    description=strip_html(mod.get("description") or ""),
                    files=files,
                ))
            sections.append(CourseSection(
                name=(sec.get("name") or "").strip(),
                summary=strip_html(sec.get("summary") or ""),
                modules=mods,
            ))
        return sections

    def download_pluginfile(self, file_url: str, max_bytes: int = MAX_COURSE_FILE_BYTES) -> tuple[bytes, str]:
        if not self._base_url or not file_url.startswith(self._base_url + "/"):
            raise MoodleError("invalid_host")
        resp = self._http.post(file_url, data={"token": self._token}, timeout=FILE_TIMEOUT)
        if resp.status_code == 405:
            sep = "&" if "?" in file_url else "?"
            resp = self._http.get(f"{file_url}{sep}token={self._token}", timeout=FILE_TIMEOUT)
        if resp.status_code != 200:
            raise MoodleError(f"http_{resp.status_code}")
        data = resp.content
        if len(data) > max_bytes:
            raise MoodleError("file_too_large")
        return data, resp.headers.get("content-type", "application/octet-stream")


def fetch_moodle_token(
    base_url: str,
    username: str,
    password: str,
    http: httpx.Client,
    service: str = "moodle_mobile_app",
) -> str:
    """Exchange one-time Moodle credentials for an official webservice token (never logs or stores password)."""
    endpoint = base_url.rstrip("/") + "/login/token.php"
    resp = http.post(
        endpoint,
        data={"username": username, "password": password, "service": service},
        timeout=TIMEOUT,
    )
    if resp.status_code != 200:
        raise MoodleError(f"http_{resp.status_code}")
    try:
        body = resp.json()
    except ValueError:
        raise MoodleError("bad_response") from None
    if not isinstance(body, dict):
        raise MoodleError("bad_response")

    token = body.get("token")
    if isinstance(token, str) and token.strip():
        return token.strip()

    errorcode = str(body.get("errorcode") or "").strip().lower()
    err_msg = str(body.get("error") or "").strip().lower()
    if "invalidlogin" in errorcode or "invalid login" in err_msg:
        raise MoodleError("invalidlogin")
    if errorcode in ("servicenotavailable", "enablewsdescription", "wsdisabled"):
        raise MoodleError("service_disabled")
    raise MoodleError(errorcode or "login_failed")
