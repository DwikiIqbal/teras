package id.dwiki.pusatpribadi.ui.nav

import id.dwiki.pusatpribadi.capture.AllowedApps
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class BuiltInModule(val id: String, val label: String) {
    Ringkasan("ringkasan", "Ringkasan"),
    Duit("duit", "Duit"),
    Tugas("tugas", "Tugas"),
    Hermes("hermes", "Agent"),
    Keep("keep", "Catatan"),
    Server("server", "Server");

    companion object {
        fun fromId(id: String): BuiltInModule? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
sealed class NavSlot {
    abstract val label: String

    @Serializable
    @SerialName("builtin")
    data class BuiltIn(
        val moduleId: String,
        override val label: String = BuiltInModule.fromId(moduleId)?.label ?: moduleId,
    ) : NavSlot()

    @Serializable
    @SerialName("app")
    data class ExternalApp(
        val packageName: String,
        override val label: String,
    ) : NavSlot()

    @Serializable
    @SerialName("url")
    data class ExternalUrl(
        val url: String,
        override val label: String,
    ) : NavSlot()
}

object NavConfig {
    const val SELF_PACKAGE = "id.dwiki.pusatpribadi"
    const val MIN_BAR_SLOTS = 3
    const val MAX_BAR_SLOTS = 5

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val defaultSlots: List<NavSlot> = listOf(
        NavSlot.BuiltIn(BuiltInModule.Ringkasan.id, BuiltInModule.Ringkasan.label),
        NavSlot.BuiltIn(BuiltInModule.Duit.id, BuiltInModule.Duit.label),
        NavSlot.BuiltIn(BuiltInModule.Tugas.id, BuiltInModule.Tugas.label),
        NavSlot.BuiltIn(BuiltInModule.Hermes.id, BuiltInModule.Hermes.label),
    )

    /**
     * Anti-goal guardrail: block all 13 finance packages in [AllowedApps.packages],
     * empty/blank package names, and Teras itself so Teras stays 100% read-only toward money.
     */
    fun isAllowedExternalApp(pkg: String): Boolean {
        val clean = pkg.trim()
        if (clean.isEmpty()) return false
        if (clean.equals(SELF_PACKAGE, ignoreCase = true)) return false
        if (AllowedApps.packages.any { it.equals(clean, ignoreCase = true) }) return false
        return true
    }

    /** Only http:// and https:// URLs are allowed for external web shortcuts. */
    fun isValidExternalUrl(url: String): Boolean {
        val clean = url.trim()
        return (clean.startsWith("https://", ignoreCase = true) && clean.length > "https://".length) ||
            (clean.startsWith("http://", ignoreCase = true) && clean.length > "http://".length)
    }

    /**
     * Ergonomic bar: 3-5 items stay directly on the bar; if >5 items are enabled,
     * returns the first 4 items for the bar and the rest for the "Lainnya" overflow sheet.
     */
    fun splitBarAndOverflow(items: List<NavSlot>): Pair<List<NavSlot>, List<NavSlot>> {
        if (items.size <= MAX_BAR_SLOTS) return items to emptyList()
        return items.take(MAX_BAR_SLOTS - 1) to items.drop(MAX_BAR_SLOTS - 1)
    }

    fun encode(items: List<NavSlot>): String = json.encodeToString(items)

    fun decode(raw: String?): List<NavSlot> {
        if (raw.isNullOrBlank()) return defaultSlots
        val decoded = runCatching { json.decodeFromString<List<NavSlot>>(raw) }.getOrNull()
            ?: return defaultSlots
        val sanitized = decoded.mapNotNull { slot ->
            when (slot) {
                is NavSlot.BuiltIn -> {
                    val mod = BuiltInModule.fromId(slot.moduleId) ?: return@mapNotNull null
                    val label = slot.label.trim().ifEmpty { mod.label }
                    NavSlot.BuiltIn(mod.id, label)
                }
                is NavSlot.ExternalApp -> {
                    val pkg = slot.packageName.trim()
                    if (!isAllowedExternalApp(pkg)) return@mapNotNull null
                    val label = slot.label.trim().ifEmpty { pkg }
                    NavSlot.ExternalApp(pkg, label)
                }
                is NavSlot.ExternalUrl -> {
                    val url = slot.url.trim()
                    if (!isValidExternalUrl(url)) return@mapNotNull null
                    val label = slot.label.trim().ifEmpty { url }
                    NavSlot.ExternalUrl(url, label)
                }
            }
        }.distinctBy { slot ->
            when (slot) {
                is NavSlot.BuiltIn -> "builtin:${slot.moduleId}"
                is NavSlot.ExternalApp -> "app:${slot.packageName.lowercase()}"
                is NavSlot.ExternalUrl -> "url:${slot.url}"
            }
        }
        val hasBuiltIn = sanitized.any { it is NavSlot.BuiltIn }
        return if (sanitized.isEmpty() || !hasBuiltIn) defaultSlots else sanitized
    }

    /** Ordered list of active built-in modules for HorizontalPager; guaranteed non-empty. */
    fun activeBuiltInModules(slots: List<NavSlot>): List<BuiltInModule> {
        val mods = slots.mapNotNull { (it as? NavSlot.BuiltIn)?.let { b -> BuiltInModule.fromId(b.moduleId) } }
        return mods.ifEmpty { listOf(BuiltInModule.Ringkasan) }
    }
}
