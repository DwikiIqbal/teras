"""Gmail pull: one label, read-only (EXAMINE + BODY.PEEK), forward-only UID cursor. Synthetic mail only."""
from datetime import datetime, timezone
from email.message import EmailMessage

from app import cli
from app.email import imap as imap_mod
from app.email.imap import ImapBox, pull_gmail
from app.models import ImapCursor, RawEmail

LABEL = "PusatPribadi/Transaksi"


def mail(msg_id: str, subject="Struk pembayaran", body="Total Rp 45.000", html=None) -> bytes:
    m = EmailMessage()
    m["From"] = "DANA <no-reply@dana.id>"
    m["To"] = "owner@example.com"
    m["Subject"] = subject
    m["Date"] = "Thu, 10 Dec 2026 12:04:00 +0700"
    m["Message-ID"] = f"<{msg_id}@example.com>"
    m.set_content(body)
    if html:
        m.add_alternative(html, subtype="html")
    return m.as_bytes()


class FakeBox:
    def __init__(self, uid_validity=1, messages=None):
        self.uid_validity = uid_validity
        self.messages = dict(messages or {})

    def examine(self, label):
        assert label == LABEL
        return self.uid_validity, max(self.messages, default=0) + 1

    def uids_after(self, last_uid):
        return sorted(u for u in self.messages if u > last_uid)

    def fetch(self, uid):
        return self.messages[uid]


def test_first_run_starts_at_uidnext_and_stores_nothing(session):
    box = FakeBox(messages={u: mail(f"m{u}") for u in range(1, 6)})
    assert pull_gmail(session, box, LABEL) == 0
    assert session.get(ImapCursor, LABEL).last_uid == 5
    assert session.query(RawEmail).count() == 0


def test_new_mail_after_cursor_is_stored_once(session):
    box = FakeBox(messages={u: mail(f"m{u}") for u in range(1, 6)})
    pull_gmail(session, box, LABEL)
    box.messages[6] = mail("m6", html="<p>Total <b>Rp 45.000</b></p>")
    assert pull_gmail(session, box, LABEL) == 1
    assert pull_gmail(session, box, LABEL) == 0
    e = session.query(RawEmail).one()
    assert (e.imap_uid, e.message_id, e.sender, e.subject) == (6, "<m6@example.com>", "no-reply@dana.id", "Struk pembayaran")
    assert e.received_at == datetime(2026, 12, 10, 5, 4, tzinfo=timezone.utc)
    assert "Total Rp 45.000" in e.text_body and e.status == "received"
    assert session.get(ImapCursor, LABEL).last_uid == 6


def test_same_message_id_twice_is_one_row(session):
    box = FakeBox(messages={1: mail("old")})
    pull_gmail(session, box, LABEL)
    box.messages.update({2: mail("dup"), 3: mail("dup")})
    assert pull_gmail(session, box, LABEL) == 1
    assert session.query(RawEmail).count() == 1 and session.get(ImapCursor, LABEL).last_uid == 3


def test_html_only_mail_is_stripped_to_text(session):
    box = FakeBox(messages={1: mail("old")})
    pull_gmail(session, box, LABEL)
    m = EmailMessage()
    m["From"], m["Subject"], m["Message-ID"] = "x@shop.id", "Invoice", "<h1@example.com>"
    m.set_content("<html><body><p>Total</p><p>Rp 12.000</p><script>x()</script></body></html>", subtype="html")
    box.messages[2] = m.as_bytes()
    pull_gmail(session, box, LABEL)
    e = session.query(RawEmail).one()
    assert "Total" in e.text_body and "Rp 12.000" in e.text_body and "<p>" not in e.text_body and "x()" not in e.text_body


def test_uidvalidity_change_restarts_forward_only(session):
    box = FakeBox(messages={1: mail("a"), 2: mail("b")})
    pull_gmail(session, box, LABEL)
    box2 = FakeBox(uid_validity=2, messages={u: mail(f"n{u}") for u in range(1, 10)})
    assert pull_gmail(session, box2, LABEL) == 0
    c = session.get(ImapCursor, LABEL)
    assert (c.uid_validity, c.last_uid) == (2, 9)


def test_new_mail_hook_runs_for_each_stored_email(session):
    box = FakeBox(messages={1: mail("a")})
    pull_gmail(session, box, LABEL)
    box.messages[2] = mail("b")
    seen = []
    pull_gmail(session, box, LABEL, on_new=lambda s, e: seen.append(e.message_id))
    assert seen == ["<b@example.com>"]


class FakeImap:
    calls: list = []

    def __init__(self, host, port):
        FakeImap.calls = [("connect", host, port)]

    def login(self, user, password):
        FakeImap.calls.append(("login",))
        return "OK", [b""]

    def status(self, mailbox, names):
        FakeImap.calls.append(("STATUS", mailbox))
        return "OK", [b'"PusatPribadi/Transaksi" (UIDVALIDITY 7 UIDNEXT 12)']

    def select(self, mailbox, readonly=False):
        FakeImap.calls.append(("EXAMINE" if readonly else "SELECT", mailbox))
        return "OK", [b"3"]

    def uid(self, command, *args):
        FakeImap.calls.append((command.upper(),) + args)
        if command.upper() == "SEARCH":
            return "OK", [b"11 12 13"]
        return "OK", [(b"12 (UID 12 BODY[] {3}", b"abc"), b")"]

    def logout(self):
        FakeImap.calls.append(("logout",))


def test_imap_client_only_examines_and_peeks(monkeypatch):
    monkeypatch.setattr(imap_mod.imaplib, "IMAP4_SSL", FakeImap)
    with ImapBox("u@gmail.com", "app-pass") as box:
        assert box.examine(LABEL) == (7, 12)
        assert box.uids_after(11) == [12, 13]
        assert box.fetch(12) == b"abc"
    verbs = [c[0] for c in FakeImap.calls]
    assert ("connect", "imap.gmail.com", 993) in FakeImap.calls
    assert ("EXAMINE", '"PusatPribadi/Transaksi"') in FakeImap.calls
    assert ("FETCH", "12", "(BODY.PEEK[])") in FakeImap.calls
    assert not {"SELECT", "STORE", "COPY", "MOVE", "EXPUNGE"} & set(verbs)
    assert verbs[-1] == "logout"


def test_run_gmail_without_credentials_is_noop(monkeypatch):
    monkeypatch.setattr(cli, "get_settings", lambda: type("S", (), {"gmail_user": None, "gmail_app_password": None})())
    assert cli.run_gmail() == 0


def test_loop_once_runs_tasks_gmail_and_llm(monkeypatch):
    called = []
    monkeypatch.setattr(cli, "run_once", lambda force=False: called.append("tasks"))

    def broken_gmail():
        called.append("gmail")
        raise OSError("imap down")
    monkeypatch.setattr(cli, "run_gmail", broken_gmail)
    monkeypatch.setattr(cli, "run_retry_llm", lambda: called.append("llm") or 0)
    cli.loop_once()
    assert called == ["tasks", "gmail", "llm"]
