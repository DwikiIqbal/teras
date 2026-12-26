import re

_PREFIX = re.compile(r"^(?:pt|cv)\.?\s+")


def normalize_counterparty(s: str | None) -> str:
    """'PT INDOMARCO PRISMATAMA * 123' → 'indomarco prismatama'."""
    t = (s or "").lower().replace("*", " ")
    t = re.sub(r"\s+", " ", t).strip()
    t = _PREFIX.sub("", t)
    words = t.split(" ")
    while words and words[-1].isdigit():
        words.pop()
    return " ".join(words).strip()


# Built-in keyword rules, checked in order (substring of the normalized counterparty → category).
KEYWORDS: dict[str, str] = {
    **dict.fromkeys(["shopeefood", "gofood", "grabfood"], "Makan"),
    **dict.fromkeys(["indomaret", "alfamart", "alfamidi", "superindo"], "Kebutuhan"),
    **dict.fromkeys(["gojek", "grab", "maxim", "krl", "kai", "transjakarta", "pertamina", "shell"], "Transport"),
    **dict.fromkeys(["warung", "resto", "kopi", "bakso", "mie", "ayam", "geprek"], "Makan"),
    **dict.fromkeys(["netflix", "spotify", "youtube", "google one", "chatgpt", "claude"], "Langganan"),
    **dict.fromkeys(["gunadarma", "fotokopi", "print"], "Kuliah"),
    **dict.fromkeys(["xxi", "cgv", "steam"], "Hiburan"),
}
MARKETPLACES = ("tokopedia", "shopee", "lazada", "blibli")
_ELECTRONICS = re.compile(r"elektronik|komputer|\bhp\b|gadget")


def keyword_category(norm: str) -> str | None:
    # Longest keyword wins, so "fotokopi" (Kuliah) beats "kopi" (Makan) and "shopeefood" beats "shopee".
    hits = [w for w in KEYWORDS if w in norm]
    if hits:
        return KEYWORDS[max(hits, key=len)]
    if any(m in norm for m in MARKETPLACES):
        return "Elektronik" if _ELECTRONICS.search(norm) else "Kebutuhan"
    return None
