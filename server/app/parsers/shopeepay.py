from app.parsers.common import AMT, ParseResult, match_patterns, pat

PATTERNS = [
    # real (2026-12-12): "Pengisian saldo sebesar Rp19.500 telah ditambahkan ke ShopeePay-mu. Saldo saat ini ..."
    pat(r"(?P<who>pengisian saldo) sebesar " + AMT + r" telah ditambahkan ke shopeepay", "in"),
    # Example: "Rp1.000 telah diterima dari RAMA PRATAMA. Klik untuk cek rinciannya."
    pat(AMT + r" telah diterima dari (?P<who>.+?)\.(?:\s|$)", "in"),
    # assumed (no sample yet): "Pembayaran Rp25.000 ke WARUNG BU SRI berhasil"
    pat(r"pembayaran (?:sebesar )?" + AMT + r" (?:ke|di) (?P<who>.+?) berhasil", "out"),
    # assumed: "Transfer Rp50.000 ke BUDI berhasil"
    pat(r"transfer (?:sebesar )?" + AMT + r" ke (?P<who>.+?) berhasil", "out"),
]


def parse(title: str, body: str) -> ParseResult | None:
    return match_patterns(PATTERNS, body)
