from app.parsers.common import AMT, ParseResult, match_patterns, pat

# Synthetic wording (no real DANA sample captured yet); replace from real fixtures.
PATTERNS = [
    # "Kamu telah membayar Rp25.000 ke WARUNG BU SRI"
    pat(r"membayar " + AMT + r" ke (?P<who>.+?)(?:\.|$)", "out"),
    # "Kamu menerima Rp100.000 dari BUDI SANTOSO"
    pat(r"menerima " + AMT + r" dari (?P<who>.+?)(?:\.|$)", "in"),
    # "Top up saldo DANA Rp50.000 dari BRI berhasil"
    pat(r"top ?up saldo dana " + AMT + r" dari (?P<who>.+?) berhasil", "in"),
]


def parse(title: str, body: str) -> ParseResult | None:
    return match_patterns(PATTERNS, body)
