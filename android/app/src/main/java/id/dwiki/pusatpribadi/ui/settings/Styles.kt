package id.dwiki.pusatpribadi.ui.settings

/** Quick-card (notification-style) presentation: pill first, or straight to the full card. */
enum class QuickCardStyle(val id: String, val label: String) {
    Pil("pil", "Pil dulu"),
    Penuh("penuh", "Langsung penuh");

    companion object {
        fun fromId(id: String?): QuickCardStyle = entries.firstOrNull { it.id == id } ?: Pil
    }
}

/** Server tab layout style. */
enum class ServerStyle(val id: String, val label: String) {
    A("A", "Bento + busur RAM"),
    B("B", "Tiga cincin + daftar"),
    C("C", "Rak server");

    companion object {
        fun fromId(id: String?): ServerStyle = entries.firstOrNull { it.id == id } ?: A
    }
}
