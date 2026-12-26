"""Read-only Gmail pull on one label.

Only EXAMINE (read-only select) and UID FETCH ... BODY.PEEK[] are used, so no flag ever changes and nothing is moved
or deleted. The first run starts at UIDNEXT (forward-only); a UIDVALIDITY change restarts forward-only too.
Logs carry counts and UIDs only — never addresses, subjects, bodies or the App Password.
"""
from __future__ import annotations

import email
import email.policy
import html.parser
import imaplib
import logging
import re
from collections.abc import Callable
from datetime import datetime, timezone
from email.utils import parseaddr, parsedate_to_datetime
from typing import Protocol

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import ImapCursor, RawEmail

log = logging.getLogger(__name__)

HOST, PORT = "imap.gmail.com", 993
TEXT_LIMIT, HTML_LIMIT = 20_000, 2_000


class MailBox(Protocol):
    def examine(self, label: str) -> tuple[int, int]: ...  # (UIDVALIDITY, UIDNEXT)
    def uids_after(self, last_uid: int) -> list[int]: ...
    def fetch(self, uid: int) -> bytes: ...


def _quote(label: str) -> str:
    return '"' + label.replace("\\", "\\\\").replace('"', '\\"') + '"'


class ImapBox:
    """imaplib wrapper exposing only read-only operations."""

    def __init__(self, user: str, password: str):
        self._user, self._password = user, password
        self._conn: imaplib.IMAP4_SSL | None = None

    def __enter__(self) -> ImapBox:
        self._conn = imaplib.IMAP4_SSL(HOST, PORT)
        self._conn.login(self._user, self._password)
        return self

    def __exit__(self, *exc) -> None:
        if self._conn is not None:
            try:
                self._conn.logout()
            except (imaplib.IMAP4.error, OSError):
                pass

    def examine(self, label: str) -> tuple[int, int]:
        typ, data = self._conn.status(_quote(label), "(UIDVALIDITY UIDNEXT)")
        if typ != "OK":
            raise imaplib.IMAP4.error("status failed")
        text = data[0].decode() if isinstance(data[0], bytes) else str(data[0])
        validity = int(re.search(r"UIDVALIDITY (\d+)", text).group(1))
        uid_next = int(re.search(r"UIDNEXT (\d+)", text).group(1))
        typ, _ = self._conn.select(_quote(label), readonly=True)  # imaplib sends EXAMINE when readonly=True
        if typ != "OK":
            raise imaplib.IMAP4.error("examine failed")
        return validity, uid_next

    def uids_after(self, last_uid: int) -> list[int]:
        typ, data = self._conn.uid("SEARCH", None, f"UID {last_uid + 1}:*")
        if typ != "OK" or not data or not data[0]:
            return []
        return sorted(u for u in (int(x) for x in data[0].split()) if u > last_uid)  # "n:*" can return the last UID

    def fetch(self, uid: int) -> bytes:
        typ, data = self._conn.uid("FETCH", str(uid), "(BODY.PEEK[])")
        if typ != "OK":
            raise imaplib.IMAP4.error("fetch failed")
        for part in data:
            if isinstance(part, tuple) and len(part) == 2:
                return part[1]
        return b""


class _Text(html.parser.HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts: list[str] = []
        self._skip = 0

    def handle_starttag(self, tag, attrs):
        if tag in ("script", "style"):
            self._skip += 1

    def handle_endtag(self, tag):
        if tag in ("script", "style") and self._skip:
            self._skip -= 1

    def handle_data(self, data):
        if not self._skip and data.strip():
            self.parts.append(data.strip())


def html_to_text(markup: str) -> str:
    p = _Text()
    p.feed(markup)
    return "\n".join(p.parts)


def _parse(raw: bytes) -> dict:
    msg = email.message_from_bytes(raw, policy=email.policy.default)
    plain = msg.get_body(preferencelist=("plain",))
    html_part = msg.get_body(preferencelist=("html",))
    markup = html_part.get_content() if html_part is not None else None
    text = plain.get_content() if plain is not None else html_to_text(markup or "")
    try:
        received = parsedate_to_datetime(msg["Date"]).astimezone(timezone.utc) if msg["Date"] else None
    except (TypeError, ValueError):
        received = None
    return {
        "message_id": (msg["Message-ID"] or "").strip()[:512],
        "sender": parseaddr(msg["From"] or "")[1].lower()[:320],
        "subject": str(msg["Subject"] or "")[:500],
        "received_at": received or datetime.now(timezone.utc),
        "text_body": text.strip()[:TEXT_LIMIT],
        "html_excerpt": markup[:HTML_LIMIT] if markup else None,
    }


def _store(session: Session, uid: int, validity: int, raw: bytes,
           on_new: Callable[[Session, RawEmail], None] | None) -> bool:
    """Store one mail; failures are logged by uid and error type only (no addresses or bodies)."""
    try:
        fields = _parse(raw)
        mid = fields["message_id"] or f"<uid-{validity}-{uid}@imap>"
        if session.scalar(select(RawEmail.id).where(RawEmail.message_id == mid)) is not None:
            return False
        with session.begin_nested():
            row = RawEmail(imap_uid=uid, **{**fields, "message_id": mid})
            session.add(row)
    except Exception as e:  # noqa: BLE001 - any bad mail is skipped, never retried forever
        log.warning("gmail: uid %d unreadable (%s), skipped", uid, type(e).__name__)
        return False
    if on_new is not None:
        try:
            with session.begin_nested():
                on_new(session, row)
        except Exception as e:  # noqa: BLE001
            log.warning("gmail: uid %d not processed (%s), left in Perlu dicek", uid, type(e).__name__)
            row.status = "needs_review"
    return True


def pull_gmail(session: Session, box: MailBox, label: str,
               on_new: Callable[[Session, RawEmail], None] | None = None) -> int:
    """Store mail that arrived after the cursor. Returns how many new emails were stored."""
    validity, uid_next = box.examine(label)
    cursor = session.get(ImapCursor, label)
    if cursor is None or cursor.uid_validity != validity:
        if cursor is None:
            cursor = ImapCursor(label=label)
            session.add(cursor)
        cursor.uid_validity, cursor.last_uid = validity, uid_next - 1
        session.commit()
        log.info("gmail: cursor set to uid %d (forward-only)", cursor.last_uid)
        return 0
    stored = 0
    for uid in box.uids_after(cursor.last_uid):
        raw = box.fetch(uid)  # a network error stops the pass without moving the cursor
        if _store(session, uid, validity, raw, on_new):
            stored += 1
        cursor.last_uid = uid  # one unreadable mail never blocks the ones after it
        session.commit()  # the email and the cursor move together
    log.info("gmail: %d new", stored)
    return stored
