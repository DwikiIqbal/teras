from app.parsers.common import AMT, ParseResult, match_patterns, pat

# Synthetic wording (no real BRImo sample captured yet); replace from real fixtures.
PATTERNS = [
    # Example: "Sobat BRI! Dana Rp100.000 masuk ke rekening 0000... pada 12/12/2026 09:12:03 KET.:NBMB SITI RAHMA    TO USER DEMO"
    pat(r"dana " + AMT + r" masuk ke rekening .*?ket\.?:\s*(?:nbmb\s+)?(?P<who>.+?)(?:\s{2,}to\s|$)", "in"),
    # Real (2026-12-12): "12/12/2026 18:26:52 - Transaksi Top Up ShopeePay 0878... sebesar Rp20.250,00 BERHASIL."
    pat(r"transaksi (?P<who>top ?up [a-z]+)(?:\s+\d+)? sebesar " + AMT + r" berhasil", "out"),
    # Real (2026-12-16): "16/12/2026 11:57:06 - Transaksi Pembelian QRIS  sebesar Rp144.900,00 BERHASIL."
    pat(r"transaksi (?P<who>pembelian qris)\s+sebesar " + AMT + r" berhasil", "out"),
    # Example: "... -  Transfer dari XXXX0001 dengan nomor rekening tujuan XXXX1234 sebesar Rp40.000,00 BERHASIL."
    pat(r"transfer dari \S+ dengan nomor rekening tujuan (?P<who>\S+) sebesar " + AMT + r" berhasil", "out"),
    # "Transfer ke DANA - 081234567890 sebesar Rp100.000 berhasil"
    pat(r"transfer ke (?P<who>.+?) sebesar " + AMT + r" berhasil", "out"),
    # "Pembayaran QRIS sebesar Rp18.000 ke KOPI KENANGAN berhasil"
    pat(r"pembayaran (?:qris )?sebesar " + AMT + r" ke (?P<who>.+?) berhasil", "out"),
    # "Rekening Anda menerima dana sebesar Rp2.500.000 dari PT KAMPUS JAYA"
    pat(r"menerima dana sebesar " + AMT + r" dari (?P<who>.+?)(?:\.|$)", "in"),
]


def parse(title: str, body: str) -> ParseResult | None:
    return match_patterns(PATTERNS, body)
