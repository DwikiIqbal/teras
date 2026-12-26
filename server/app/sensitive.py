"""One-time codes (OTP) must never be stored: they carry no transaction and are secrets."""
import re

# A keyword near a 4-8 digit code. A "jangan berikan PIN/OTP" footer on a real transaction has no code next to it.
_KEYWORD = r"(?:otp|kode\s+verifikasi|verification\s+code|kode\s+rahasia|one[-\s]?time\s+(?:password|code))"
# not part of a longer number or an amount like 50.000 / 1,250
_CODE = r"(?<!\d)(?<!\d[.,])\d{4,8}(?!\d|[.,]\d)"
_PATTERN = re.compile(
    # keyword -> code may cross an amount ("OTP transaksi Rp50.000 adalah 908172") but not a sentence end;
    # code -> keyword stays short and inside one sentence ("482913 adalah kode OTP")
    _KEYWORD + r"(?:(?!\.\s)[^\n]){0,60}?" + _CODE + "|" + _CODE + r"[^\d.\n]{0,25}?" + _KEYWORD,
    re.IGNORECASE,
)


def is_one_time_code(*parts: str | None) -> bool:
    return bool(_PATTERN.search(" ".join(p for p in parts if p)))
