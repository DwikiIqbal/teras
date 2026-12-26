package id.dwiki.pusatpribadi.capture

/**
 * Smart Suppression filter for Smart Direct Reply.
 *
 * Records-first capture still stores every allow-listed notification in Room; this filter only
 * decides whether a pop-up Direct Reply prompt should ask the user for context on an ambiguous
 * transaction (QRIS, warung, person-to-person transfer, unknown merchant).
 */
object DirectReplyFilter {
    private val CURRENCY_SIGNAL = Regex("""\b(?:rp|idr)\.?\s*\d""", RegexOption.IGNORE_CASE)
    private val AMOUNT_TOKEN = Regex("""\b(?:rp|idr)\.?\s*\d+(?:[.,]\d+)*""", RegexOption.IGNORE_CASE)
    private val WHITESPACE = Regex("""\s+""")

    private val NON_ACTIONABLE_SIGNAL = Regex(
        """\b(?:otp|kode\s+verifikasi|pin|login|promo|cashback\s+promo|voucher|gagal|dibatalkan|ditolak)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val OWN_WALLET_SIGNAL = Regex(
        """\b(?:top\s*up\s+(?:dana|gopay|shopeepay|ovo|linkaja)|pindah\s+saldo|isi\s+saldo\s+ke\s+rekening\s+sendiri)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val INVESTMENT_PRODUCT_SIGNAL = Regex(
        """\b(?:reksa\s*dana|reksadana|obligasi|sbn|sucorinvest|manulife|bni-am|trimegah|saham|emas|gram)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val EXTERNAL_INVESTMENT_SIGNAL = Regex(
        """\b(?:reksa\s*dana|reksadana|obligasi|sbn|sucorinvest|manulife|bni-am|trimegah|saham|bibit|stockbit|emasdigi)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val SUBSCRIPTION_OR_UTILITY_SIGNAL = Regex(
        """\b(?:spotify|netflix|youtube|google\s+play|chatgpt|openai|claude|anthropic|icloud|canva|pln|token\s+listrik|telkomsel|xl\s+axiata|indosat|by\.u|bpjs|pdam)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val TRAILING_STATUS = Regex("""\s+(?:berhasil|sukses)$""", RegexOption.IGNORE_CASE)

    fun shouldPrompt(pkg: String, title: String, text: String, bigText: String?): Boolean {
        if (!AllowedApps.isAllowed(pkg)) return false

        val combined = listOfNotNull(title, text, bigText)
            .joinToString(" ")
            .replace(WHITESPACE, " ")
            .trim()

        if (!CURRENCY_SIGNAL.containsMatchIn(combined)) return false
        if (NON_ACTIONABLE_SIGNAL.containsMatchIn(combined)) return false
        if (OWN_WALLET_SIGNAL.containsMatchIn(combined)) return false

        if (AllowedApps.isInvestment(pkg)) {
            if (INVESTMENT_PRODUCT_SIGNAL.containsMatchIn(combined)) return false
        } else {
            if (EXTERNAL_INVESTMENT_SIGNAL.containsMatchIn(combined)) return false
        }

        if (SUBSCRIPTION_OR_UTILITY_SIGNAL.containsMatchIn(combined)) return false

        return true
    }

    fun summaryTitle(pkg: String, title: String, text: String, bigText: String? = null): String {
        val appLabel = AllowedApps.labels[pkg] ?: pkg
        val amount = (AMOUNT_TOKEN.find("$title $text") ?: bigText?.let { AMOUNT_TOKEN.find(it) })
            ?.value
            ?.replace(WHITESPACE, " ")
            ?.trim()

        var subject = title.replace(WHITESPACE, " ").trim()
        if (amount != null) {
            subject = subject.replace(AMOUNT_TOKEN, "").replace(WHITESPACE, " ").trim()
        }
        subject = subject.replace(TRAILING_STATUS, "").trim()

        if (subject.isBlank() || subject.equals(appLabel, ignoreCase = true)) {
            subject = "Transaksi"
        } else if (subject.length > MAX_SUBJECT_LENGTH) {
            subject = subject.take(MAX_SUBJECT_LENGTH - 1).trimEnd() + "…"
        }

        return if (amount != null) "$appLabel · $subject $amount" else "$appLabel · $subject"
    }

    private const val MAX_SUBJECT_LENGTH = 32
}
