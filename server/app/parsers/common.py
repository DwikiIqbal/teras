import re
from dataclasses import dataclass
from typing import Literal

from app.money import parse_amount_idr


@dataclass(frozen=True)
class ParseResult:
    status: Literal["parsed", "ignored", "needs_review"]
    direction: Literal["out", "in"] | None = None
    amount_idr: int | None = None
    counterparty: str | None = None
    balance_after_idr: int | None = None


IGNORED = ParseResult("ignored")
NEEDS_REVIEW = ParseResult("needs_review")

# Checked before any parser: OTP/security notices and payments that did not go through (spec §7).
IGNORE_PATTERNS = re.compile(
    r"kode otp|jangan berikan|gagal|dibatalkan|refund diproses", re.IGNORECASE)

# Only consulted when no transaction pattern matched: marketing pushes (Shopee "Puncak 12.12", coin missions)
# and login notices. A real payment with a "cek promo lainnya" footer is parsed first, so it is never dropped.
PROMO_PATTERNS = re.compile(
    r"promo|login|diskon|voucher|koin|cashback|gratis|\bsale\b|kuis|misi|klaim|cek sekarang|daftar|flash|s\.d\.|survei|👉"
    r"|hadiah|bonus|gratis ongkir|spaylater|pinjam|serbu|hemat|ekstra|spesial|jangan lewatkan",
    re.IGNORECASE)

BALANCE_AFTER_PATTERN = re.compile(
    r"(?:saldo saat ini|sisa saldo|saldo akhir)(?:\s+(?:anda|sebesar))?\s*:?\s*(Rp\s?[\d.,]+)",
    re.IGNORECASE,
)


def extract_balance_after(body: str) -> int | None:
    m = BALANCE_AFTER_PATTERN.search(body or "")
    if not m:
        return None
    return parse_amount_idr(m.group(1))


@dataclass(frozen=True)
class Pattern:
    """A regex with named groups `amt` and `who`; `direction` is what a match means."""
    regex: re.Pattern
    direction: Literal["out", "in"]


def match_patterns(patterns: list[Pattern], body: str) -> ParseResult | None:
    for p in patterns:
        m = p.regex.search(body)
        if not m:
            continue
        amount = parse_amount_idr(m.group("amt"))
        if amount is None:
            continue
        who = m.group("who").strip().rstrip(".") or None
        return ParseResult("parsed", p.direction, amount, who, extract_balance_after(body))
    return None


def pat(regex: str, direction: Literal["out", "in"]) -> Pattern:
    return Pattern(re.compile(regex, re.IGNORECASE), direction)


AMT = r"(?P<amt>Rp\s?[\d.,]+)"
