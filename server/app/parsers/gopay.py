from app.parsers.common import AMT, ParseResult, match_patterns, pat

# Real GoPay wording (owner's phone, 2026-12-12).
PATTERNS = [
    # "Rp16.000 udah dikirim ke BANK JAGO DWIKI IQBAL KHADAFI."
    pat(AMT + r" udah dikirim ke (?P<who>.+?)\.?$", "out"),
]


def parse(title: str, body: str) -> ParseResult | None:
    return match_patterns(PATTERNS, body)
