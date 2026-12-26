from app.parsers.common import AMT, ParseResult, match_patterns, pat

# Synthetic wording for JakOne Mobile (Bank DKI); enrich once real fixtures arrive in raw_notification.
PATTERNS = [
    # "Pembayaran QRIS sebesar Rp25.000 ke WARUNG BU SRI berhasil"
    pat(r"pembayaran (?:qris )?(?:sebesar )?" + AMT + r" (?:ke|di) (?P<who>.+?)(?:\s+berhasil|\.|$)", "out"),
    # "Transfer ke BANK JAGO DWIKI IQBAL KHADAFI sebesar Rp100.000 berhasil"
    pat(r"transfer ke (?P<who>.+?) sebesar " + AMT + r"(?:\s+berhasil|\.|$)", "out"),
    # "Transfer sebesar Rp100.000 ke BRImo berhasil"
    pat(r"transfer (?:sebesar )?" + AMT + r" ke (?P<who>.+?)(?:\s+berhasil|\.|$)", "out"),
    # "Transaksi debit sebesar Rp35.000 di ALFAMART berhasil"
    pat(r"debit (?:sebesar )?" + AMT + r" (?:ke|di|untuk) (?P<who>.+?)(?:\s+berhasil|\.|$)", "out"),
    # "Anda menerima dana sebesar Rp500.000 dari PT KAMPUS JAYA."
    pat(r"menerima (?:dana |transfer )?(?:sebesar )?" + AMT + r" dari (?P<who>.+?)(?:\.|$)", "in"),
    # "Dana masuk sebesar Rp500.000 dari BUDI SANTOSO"
    pat(r"dana (?:masuk )?(?:sebesar )?" + AMT + r"(?: masuk ke rekening.*?)? dari (?P<who>.+?)(?:\.|$)", "in"),
    # "Kredit sebesar Rp150.000 dari TRANSFER MASUK"
    pat(r"kredit (?:sebesar )?" + AMT + r" dari (?P<who>.+?)(?:\.|$)", "in"),
]


def parse(title: str, body: str) -> ParseResult | None:
    return match_patterns(PATTERNS, body)
