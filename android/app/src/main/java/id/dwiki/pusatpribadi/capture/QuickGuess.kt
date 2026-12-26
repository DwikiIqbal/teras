package id.dwiki.pusatpribadi.capture

enum class GuessKind { INCOME, SPENDING, TRANSFER }

/** A rough read of a money notification, only to pre-fill the quick card; the server's parser stays the truth. */
data class Guess(val amountIdr: Long?, val kind: GuessKind, val targetWallet: String?, val snippet: String)

object QuickGuess {
    private val AMOUNT = Regex("""\b(?:rp|idr)\.?\s*(\d{1,3}(?:[.,]\d{3})+|\d+)(?:,\d{2})?""", RegexOption.IGNORE_CASE)
    private val IGNORE = Regex(
        """kode\s+otp|\botp\b|jangan\s+berikan|kode\s+verifikasi|\blogin\b|gagal|dibatalkan|ditolak""",
        RegexOption.IGNORE_CASE)
    // Same family as the server's PROMO_PATTERNS.
    private val PROMO = Regex(
        """promo|diskon|voucher|koin|cashback|gratis|\bsale\b|kuis|misi|klaim|cek sekarang|daftar|flash|s\.d\.|survei|hadiah|👉""",
        RegexOption.IGNORE_CASE)
    private val IN_WORDS = Regex("""masuk|diterima|menerima|\bterima\b|kredit""", RegexOption.IGNORE_CASE)
    private val OUT_WORDS = Regex(
        """dikirim|transfer\s+ke|pembayaran|membayar|\bbayar\b|keluar|debit|dibayar|top\s*up""", RegexOption.IGNORE_CASE)
    private val OWN_WALLETS = listOf(
        Regex("""\bjago\b""", RegexOption.IGNORE_CASE) to "Jago",
        Regex("""\bbri\b|brimo""", RegexOption.IGNORE_CASE) to "BRImo",
        Regex("""\bdana\b""", RegexOption.IGNORE_CASE) to "DANA",
        Regex("""gopay""", RegexOption.IGNORE_CASE) to "GoPay",
        Regex("""shopeepay""", RegexOption.IGNORE_CASE) to "ShopeePay",
        Regex("""\bdki\b|jakone""", RegexOption.IGNORE_CASE) to "JakOne",
    )
    val WALLET_BY_PACKAGE = mapOf(
        "id.co.bri.brimo" to "BRImo", "id.dana" to "DANA", "com.shopee.id" to "ShopeePay",
        "com.shopeepay.id" to "ShopeePay", "com.jago.digitalBanking" to "Jago", "com.gojek.gopay" to "GoPay",
        "com.gojek.app" to "GoPay", "com.dev.jakone.mbanking" to "JakOne", "com.telkom.mwallet" to "LinkAja",
    )

    fun guess(pkg: String, title: String, text: String, bigText: String?, ownerName: String? = null): Guess? {
        if (!AllowedApps.isAllowed(pkg) || AllowedApps.isInvestment(pkg)) return null
        val body = bigText?.takeIf { it.isNotBlank() } ?: text
        val full = "$title $body"
        if (IGNORE.containsMatchIn(full) || PROMO.containsMatchIn(full)) return null
        val isIn = IN_WORDS.containsMatchIn(body)
        val isOut = OUT_WORDS.containsMatchIn(full)
        if (!isIn && !isOut) return null
        val amount = AMOUNT.find(body)?.groupValues?.get(1)?.replace(".", "")?.replace(",", "")?.toLongOrNull()
        val self = WALLET_BY_PACKAGE[pkg]
        val otherOwn = OWN_WALLETS.firstOrNull { (rx, name) -> name != self && rx.containsMatchIn(body) }?.second
        val target = if (isOut) otherOwn else null
        val ownerMatch = ownerName?.trim()?.takeIf { it.length >= 3 }
            ?.let { Regex(Regex.escape(it), RegexOption.IGNORE_CASE).containsMatchIn(body) } ?: false
        // Money in that names the owner or another own wallet is the receiving side of a move: target = this wallet.
        val source = Regex("""\bdari\b(.*)""", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1).orEmpty()
        val fromOwn = OWN_WALLETS.any { (rx, name) -> name != self && rx.containsMatchIn(source) }
        if (isIn && !isOut && self != null && (ownerMatch || fromOwn)) {
            return Guess(amount, GuessKind.TRANSFER, self, body.take(40))
        }
        val kind = when {
            target != null && (ownerMatch || Regex("top\\s*up", RegexOption.IGNORE_CASE).containsMatchIn(full)) ->
                GuessKind.TRANSFER
            isOut -> GuessKind.SPENDING
            else -> GuessKind.INCOME
        }
        return Guess(amount, kind, if (kind == GuessKind.TRANSFER) target else null, body.take(40))
    }
}
