"""Command line entry points: `python -m app.cli sync-tasks [--force]` and `python -m app.cli sync-loop`."""
import logging
import sys
import time
from datetime import datetime, timezone

import httpx
from sqlalchemy.orm import Session

from app.config import get_settings
from app.db import make_engine
from app.categorize import retry_pending
from app.importers.money_manager import import_money_manager, read_mmbak
from app.ingest import llm_categorizer, llm_enabled, reparse_all
from app.models import ServiceHeartbeat, utcnow
from app.tugas.sync import sync_all

LOOP_SECONDS = 300  # every 5 min (Gmail, spec §7); the 60-min rule in sync_all keeps tasks hourly per source

log = logging.getLogger("app.cli")


def run_once(force: bool = False) -> None:
    settings = get_settings()
    engine = make_engine(settings.database_url)
    try:
        with Session(engine) as session, httpx.Client(follow_redirects=False) as http:
            reports = sync_all(session, datetime.now(timezone.utc), http, settings, force=force)
        for name, r in reports.items():
            log.info("sync %s: +%d ~%d %s", name, r.added, r.updated, r.error or "ok")
    finally:
        engine.dispose()


def run_reparse() -> int:
    """Re-run the parsers on raw rows still in needs_review (after a parser update)."""
    engine = make_engine(get_settings().database_url)
    try:
        with Session(engine) as session:
            n = reparse_all(session)
        log.info("reparse: %d rows became transactions", n)
        return n
    finally:
        engine.dispose()


def run_retry_llm() -> int:
    """Retry Gemini for up to 50 transactions that fell back to Lainnya."""
    engine = make_engine(get_settings().database_url)
    try:
        with Session(engine) as session, llm_categorizer() as llm:
            if not llm_enabled(session):
                return 0
            n = retry_pending(session, llm, 50)
            session.commit()
        log.info("retry-llm: %d transactions categorised", n)
        return n
    finally:
        engine.dispose()


def run_autocat() -> int:
    """Gemini names categories for repeated fallback notes, then retires stale ones."""
    from app.categorize.autocat import hide_stale, propose_categories

    engine = make_engine(get_settings().database_url)
    try:
        with Session(engine) as session, llm_categorizer() as llm:
            if llm is None or not llm_enabled(session):
                return 0
            now = utcnow()
            n = len(propose_categories(session, llm, now))
            hidden = hide_stale(session, now)
            session.commit()
        log.info("autocat: %d created, %d hidden", n, hidden)
        return n
    finally:
        engine.dispose()


def run_triage() -> int:
    """Gemini sorts the Perlu Dicek queue: info goes away, clear payments become transactions."""
    from app.triage import triage_pending

    engine = make_engine(get_settings().database_url)
    try:
        with Session(engine) as session, llm_categorizer() as llm:
            if llm is None or not llm_enabled(session):
                return 0
            n = triage_pending(session, llm, utcnow())
            session.commit()
        log.info("triage: %d notifications settled", n)
        return n
    finally:
        engine.dispose()


def configure_logging() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    # httpx logs every request URL at INFO; an iCal export URL carries the owner's auth token.
    logging.getLogger("httpx").setLevel(logging.WARNING)
    logging.getLogger("httpcore").setLevel(logging.WARNING)


def run_import_mm(since: str) -> int:
    """Read a Money Manager .mmbak from stdin; import transactions from `since` (YYYY-MM-DD) and all balances."""
    import datetime as dt
    import tempfile
    from pathlib import Path

    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "backup.mmbak"
        path.write_bytes(sys.stdin.buffer.read())
        data = read_mmbak(path)
    engine = make_engine(get_settings().database_url)
    try:
        with Session(engine) as session:
            r = import_money_manager(session, data, since=dt.date.fromisoformat(since))
    finally:
        engine.dispose()
    print(f"transaksi: ditambah {r.added}, duplikat {r.duplicates}, sudah ada {r.already_imported}")
    for name, balance in r.assets:
        print(f"aset: {name} = {balance}")
    return 0


def run_gmail() -> int:
    """Pull new receipt emails from the Gmail label; a no-op until the owner sets the App Password."""
    settings = get_settings()
    if not settings.gmail_user or not settings.gmail_app_password:
        return 0
    from app.email.imap import ImapBox, pull_gmail
    from app.email.match import process_email

    engine = make_engine(settings.database_url)
    try:
        with Session(engine) as session, ImapBox(settings.gmail_user, settings.gmail_app_password) as box:
            return pull_gmail(session, box, settings.gmail_label, on_new=process_email)
    finally:
        engine.dispose()


def run_keep() -> None:
    """Two-way Google Keep sync; degrades gracefully without disrupting other worker steps."""
    settings = get_settings()
    from app.keep.sync import sync_keep

    engine = make_engine(settings.database_url)
    try:
        with Session(engine) as session:
            result = sync_keep(session, settings)
        log.info("sync keep: pulled=%d pushed=%d %s", result.pulled, result.pushed, result.error or "ok")
    finally:
        engine.dispose()


def beat(name: str, error: Exception | None = None, *, session: Session | None = None) -> None:
    """Upsert ServiceHeartbeat with last_ok_at or error class name only (never the error message text)."""
    def _write(s: Session) -> None:
        row = s.get(ServiceHeartbeat, name)
        if row is None:
            row = ServiceHeartbeat(name=name)
            s.add(row)
        now = utcnow()
        if error is None:
            row.last_ok_at = now
        else:
            row.last_error_at = now
            row.last_error = type(error).__name__[:200]
        s.commit()

    if session is not None:
        _write(session)
        return
    engine = make_engine(get_settings().database_url)
    try:
        with Session(engine) as s:
            _write(s)
    finally:
        engine.dispose()


def _beat_safe(name: str, error: Exception | None = None) -> None:
    try:
        beat(name, error)
    except Exception:  # noqa: BLE001 - heartbeat failure must not crash the worker
        log.exception("heartbeat failed for %s", name)


def loop_once() -> None:
    """One sync-loop pass: task sources, Gmail, Gemini for pending categories, and Google Keep."""
    for name, fn in (("tasks", run_once), ("gmail", run_gmail), ("llm", run_retry_llm), ("triage", run_triage), ("autocat", run_autocat)):
        try:
            fn()
        except Exception as exc:  # noqa: BLE001 - one failing pass must not stop the others
            log.exception("%s pass failed", name)
            _beat_safe(name, exc)
        else:
            _beat_safe(name)
    try:
        run_keep()
    except Exception as exc:  # noqa: BLE001 - Keep failure must never disrupt other worker steps
        log.exception("keep pass failed")
        _beat_safe("keep", exc)


def main(argv: list[str]) -> int:
    configure_logging()
    cmd = argv[0] if argv else ""
    if cmd == "sync-tasks":
        run_once(force="--force" in argv)
        return 0
    if cmd == "reparse":
        run_reparse()
        return 0
    if cmd == "retry-llm":
        run_retry_llm()
        return 0
    if cmd == "import-mm":
        since = argv[argv.index("--since") + 1] if "--since" in argv else "1970-01-01"
        return run_import_mm(since)
    if cmd == "sync-loop":
        while True:
            try:
                loop_once()
            except Exception:  # noqa: BLE001 - keep the worker alive (e.g. DB not migrated yet)
                log.exception("sync loop iteration failed")
            time.sleep(LOOP_SECONDS)
    print("usage: python -m app.cli sync-tasks [--force] | sync-loop | reparse | retry-llm | import-mm --since YYYY-MM-DD < backup.mmbak", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
