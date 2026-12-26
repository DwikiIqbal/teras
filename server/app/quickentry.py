"""Quick cash entry: "makan 15rb", "bensin 1,5jt", "+ jual stiker 50k" (spec §9)."""
import re
from dataclasses import dataclass
from typing import Literal

from app.categorize.rules import keyword_category, normalize_counterparty


@dataclass(frozen=True)
class QuickEntry:
    amount_idr: int
    direction: Literal["out", "in"]
    category_hint: str | None
    note: str


_NUM = r"(\d+(?:[.,]\d+)?)"
# Checked in order; the first match is the amount.
_FORMS: list[tuple[re.Pattern, int]] = [
    (re.compile(_NUM + r"\s*(?:jt|juta)\b", re.IGNORECASE), 1_000_000),
    (re.compile(_NUM + r"\s*(?:rb|ribu|k)\b", re.IGNORECASE), 1_000),
    (re.compile(r"(\d{1,3}(?:\.\d{3})+)(?!\d)"), 1),
    (re.compile(r"(\d+)"), 1),
]

# Everyday words for cash spending that the merchant keyword list does not cover.
QUICK_HINTS: dict[str, str] = {
    **dict.fromkeys(["makan", "jajan", "sarapan", "minum", "snack", "nasi"], "Makan"),
    **dict.fromkeys(["bensin", "parkir", "ojek", "angkot", "tol"], "Transport"),
    **dict.fromkeys(["sabun", "sampo", "galon", "laundry", "pulsa", "kuota"], "Kebutuhan"),
}


def _amount(num: str, multiplier: int) -> int:
    if multiplier == 1:
        return int(num.replace(".", ""))
    return round(float(num.replace(",", ".")) * multiplier)


def _hint(note: str) -> str | None:
    words = note.lower().split()
    for w in words:
        if w in QUICK_HINTS:
            return QUICK_HINTS[w]
    return keyword_category(normalize_counterparty(note)) if note else None


def parse_quick_entry(text: str) -> QuickEntry | None:
    t = (text or "").strip()
    direction: Literal["out", "in"] = "out"
    if t.startswith("+"):
        direction, t = "in", t[1:].strip()
    for pattern, multiplier in _FORMS:
        m = pattern.search(t)
        if m:
            amount = _amount(m.group(1), multiplier)
            note = re.sub(r"\s+", " ", (t[:m.start()] + " " + t[m.end():])).strip()
            return QuickEntry(amount, direction, _hint(note) if direction == "out" else None, note)
    return None
