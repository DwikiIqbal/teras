package id.dwiki.pusatpribadi.capture

/**
 * One-time codes (OTP) are secrets with no transaction in them: they are never stored or synced.
 * Mirrors server/app/sensitive.py — a "jangan berikan PIN/OTP" footer on a real transaction does not match.
 */
object OneTimeCode {
    private const val KEYWORD =
        """(?:otp|kode\s+verifikasi|verification\s+code|kode\s+rahasia|one[-\s]?time\s+(?:password|code))"""
    private const val CODE = """(?<!\d)(?<!\d[.,])\d{4,8}(?!\d|[.,]\d)"""
    private val PATTERN = Regex(
        KEYWORD + """(?:(?!\.\s)[^\n]){0,60}?""" + CODE + "|" + CODE + """[^\d.\n]{0,25}?""" + KEYWORD,
        RegexOption.IGNORE_CASE,
    )

    fun matches(vararg parts: String?): Boolean = PATTERN.containsMatchIn(parts.filterNotNull().joinToString(" "))
}
