import re

# "Rp25.000", "Rp 25.000,00", "IDR 25,000", "sebesar Rp 500.000 berhasil"
_AMOUNT = re.compile(r"(?:Rp|IDR)\s?(\d[\d.,]*)", re.IGNORECASE)
_GROUPED = re.compile(r"^\d{1,3}(?:[.,]\d{3})+$")


def _to_int(num: str) -> int | None:
    num = num.rstrip(".,")
    # Drop a two-digit decimal tail (",00" / ".00") when the rest is thousands-grouped.
    m = re.match(r"^(.*\d)[.,](\d{2})$", num)
    if m and (_GROUPED.match(m.group(1)) or m.group(1).isdigit()):
        num = m.group(1)
    if num.isdigit():
        return int(num)
    if _GROUPED.match(num):
        return int(re.sub(r"[.,]", "", num))
    return None


def parse_amount_idr(s: str) -> int | None:
    """First rupiah amount in the text, in whole rupiah."""
    for m in _AMOUNT.finditer(s or ""):
        v = _to_int(m.group(1))
        if v is not None:
            return v
    return None


def format_rupiah(amount: int) -> str:
    """45000 → 'Rp45.000' (dot thousands, like the app)."""
    return "Rp" + f"{abs(amount):,}".replace(",", ".")
