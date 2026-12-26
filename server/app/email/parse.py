"""Deterministic receipt-email parser (spec §7). Wording is synthetic until Plan 2b Task 7 adds real fixtures."""
import re
from dataclasses import dataclass
from typing import Literal

from app.money import parse_amount_idr

_I = re.IGNORECASE
IDR = re.compile(r"(?:Rp|IDR)\.?\s?\d[\d.,]*", _I)
USD = re.compile(r"(?:\$|USD)\s?(\d+(?:,\d{3})*(?:\.\d{1,2})?)", _I)
TOTAL_HINT = re.compile(r"total|jumlah|tagihan|pembayaran|amount|nominal|paid|charged", _I)
OUT_WORDS = re.compile(r"pembayaran|membayar|tagihan|total|invoice|receipt|struk|pembelian|charged|paid|payment|"
                       r"langganan|subscription", _I)
# Refund mail also says total/pembayaran, so these win over the out words.
STRONG_IN = re.compile(r"refund|pengembalian dana|dana dikembalikan|dana masuk|uang masuk", _I)
IN_WORDS = re.compile(r"menerima|diterima|dana masuk|uang masuk|refund|pengembalian|received", _I)
PROMO = re.compile(r"promo|diskon|voucher|unsubscribe|berhenti berlangganan|newsletter", _I)
RECEIPT = re.compile(r"total|tagihan|pembayaran|receipt|invoice|struk|paid", _I)

# Sender (substring of the address) → name, for services whose receipts never need a question (spec §6/§7).
CLEAR_SENDERS = {
    "anthropic": "Anthropic", "openai": "OpenAI", "spotify": "Spotify", "netflix": "Netflix",
    "google": "Google Play", "pln.co.id": "PLN", "telkomsel": "Telkomsel",
}
_TLDS = {"com", "id", "co", "net", "org", "io", "ai", "app"}
_MAIL_PREFIX = {"mail", "email", "em", "e", "info", "noreply", "no-reply", "notification", "notifications", "billing"}


@dataclass(frozen=True)
class EmailParse:
    status: Literal["parsed", "ignored", "needs_review"]
    direction: Literal["out", "in"] | None = None
    currency: str | None = None
    amount_minor: int | None = None  # cents / sen: Rp45.000 → 4_500_000, $20.00 → 2000
    counterparty: str | None = None
    clear: bool = False


def sender_name(sender: str) -> tuple[str | None, bool]:
    """('Anthropic', True) for a known clear sender, else the domain's main label ('Zxqshop', False)."""
    s = sender.lower()
    for key, name in CLEAR_SENDERS.items():
        if key in s:
            return name, True
    domain = s.rsplit("@", 1)[-1]
    labels = [x for x in domain.split(".") if x and x not in _TLDS and x not in _MAIL_PREFIX]
    return (labels[-1].capitalize() if labels else None), False


def _amount(lines: list[str]) -> tuple[str, int] | None:
    for want_hint in (True, False):
        for line in lines:
            if want_hint and not TOTAL_HINT.search(line):
                continue
            if m := IDR.search(line):
                if (v := parse_amount_idr(m.group(0))) is not None:
                    return "IDR", v * 100
            if m := USD.search(line):
                dollars, _, cents = m.group(1).replace(",", "").partition(".")
                return "USD", int(dollars) * 100 + int((cents + "00")[:2])
    return None


def parse_email(sender: str, subject: str, body: str) -> EmailParse:
    text = f"{subject}\n{body}"
    if PROMO.search(text) and not RECEIPT.search(text):
        return EmailParse("ignored")
    found = _amount(text.splitlines())
    if found is None:
        return EmailParse("ignored")
    currency, minor = found
    name, clear = sender_name(sender)
    if STRONG_IN.search(text) or (IN_WORDS.search(text) and not OUT_WORDS.search(text)):
        direction = "in"
    elif OUT_WORDS.search(text):
        direction = "out"
    else:
        return EmailParse("needs_review", currency=currency, amount_minor=minor, counterparty=name, clear=clear)
    return EmailParse("parsed", direction, currency, minor, name, clear)
