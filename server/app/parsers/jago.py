from app.parsers.common import AMT, ParseResult, match_patterns, pat

# Synthetic wording (no real Jago sample captured yet); replace from real fixtures.
PATTERNS = [
    # "Rp42.500 dibayar ke GEPREK MAS BRO dari Kantong Utama"
    pat(AMT + r" dibayar ke (?P<who>.+?) dari ", "out"),
    # "Rp500.000 masuk ke Kantong Utama dari BUDI SANTOSO"
    pat(AMT + r" masuk ke .+? dari (?P<who>.+?)(?:\.|$)", "in"),
]


def parse(title: str, body: str) -> ParseResult | None:
    return match_patterns(PATTERNS, body)
