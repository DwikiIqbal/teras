"""Gemini sorts the Perlu Dicek queue (notifications no parser could settle). Gemini only classifies; a payment is
recorded only when its amount is literally in the notification and the app maps to a known wallet, and it goes
through ingest_raw so dedup stays the single source of truth."""
import logging
import re
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.ingest import _wallet_id, close_twins, ingest_raw
from app.models import RawNotification
from app.parsers.common import ParseResult

log = logging.getLogger(__name__)

MAX_TRIES = 5
_NUM = re.compile(r"(\d[\d.,]*)(?:\s*(rb|ribu|jt|juta|k)\b)?", re.IGNORECASE)
# Numbers that are not the payment: balances and dates/times. They never count for the amount guard.
_NOT_AMOUNT = re.compile(r"(?:sisa\s+)?(?:saldo|sisa)\s*(?:anda|akhir)?\s*:?\s*(?:rp\.?\s*)?\d[\d.,]*|\d+(?:\s*[/:]\s*\d+)+",
                         re.IGNORECASE)
_IN_WORDS = ("masuk", "diterima", "menerima", "kiriman dari")
_OUT_WORDS = ("keluar", "membayar", "pembayaran", "transfer ke", "dibayar", "berhasil bayar")
_MULT = {"rb": 1000, "ribu": 1000, "k": 1000, "jt": 1_000_000, "juta": 1_000_000}


def amounts_in(text: str) -> set[int]:
    """Every rupiah amount that could be written in text: 25.000, 25,000, 25000, 25rb, 1,5jt ..."""
    out: set[int] = set()
    for m in _NUM.finditer(_NOT_AMOUNT.sub(" ", text or "")):
        num, suffix = m.group(1).rstrip(".,"), (m.group(2) or "").lower()
        if not num:
            continue
        try:
            if suffix:
                out.add(round(float(num.replace(",", ".")) * _MULT[suffix]))
                continue
            seps = [i for i, c in enumerate(num) if c in ".,"]
            if seps and len(num) - seps[-1] - 1 in (1, 2):
                num = num[:seps[-1]]  # trailing decimals (",00")
            out.add(int(re.sub(r"[.,]", "", num)))
        except ValueError:
            continue
    out.discard(0)
    return out


def _direction_conflicts(arah: str, text: str) -> bool:
    low = text.lower()
    has_in, has_out = any(w in low for w in _IN_WORDS), any(w in low for w in _OUT_WORDS)
    return (arah == "out" and has_in and not has_out) or (arah == "in" and has_out and not has_in)


def triage_pending(session: Session, llm, now: datetime, limit: int = 30) -> int:
    rows = session.scalars(select(RawNotification).where(
        RawNotification.status == "needs_review", RawNotification.triage.is_(None),
        RawNotification.triage_tries < MAX_TRIES, RawNotification.user_kind.is_(None),
        RawNotification.transaction_id.is_(None)).order_by(RawNotification.posted_at.desc()).limit(limit)).all()
    settled = 0
    for raw in rows:
        if raw.status != "needs_review":  # closed as a twin earlier in this batch
            continue
        verdict = llm.classify_notification(raw.package, raw.title, raw.big_text or raw.text)
        # The Gemini call can take seconds: the owner may have settled this row meanwhile (quick card, review).
        session.refresh(raw, with_for_update=True)
        if raw.status != "needs_review" or raw.user_kind is not None or raw.transaction_id is not None:
            session.commit()
            continue
        if verdict is None:
            raw.triage_tries += 1
            session.commit()
            continue
        raw.triaged_at = now
        body = f"{raw.title} {raw.text} {raw.big_text or ''}"
        if verdict["jenis"] == "info":
            raw.status, raw.triage = "ignored", "info"
        elif (verdict["jenis"] == "transaksi" and verdict["arah"] and verdict["nominal"]
              and verdict["nominal"] in amounts_in(body)
              and not _direction_conflicts(verdict["arah"], body)
              and _wallet_id(session, raw.package) is not None):
            result = ParseResult("parsed", verdict["arah"], verdict["nominal"], verdict["lawan"])
            try:
                with session.begin_nested():
                    ingest_raw(session, raw, llm, result=result)
                    if raw.transaction_id is not None:
                        close_twins(session, raw)
                raw.triage = "transaction" if raw.transaction_id is not None else "ragu"
            except Exception:
                log.exception("triage ingest failed for raw %s", raw.id)
                raw.status, raw.triage = "needs_review", "ragu"
        else:
            raw.triage = "ragu"
        session.commit()  # per row, so no row lock is held across the next Gemini call
        settled += 1
    return settled
