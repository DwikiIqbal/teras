package id.dwiki.pusatpribadi.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import id.dwiki.pusatpribadi.data.remote.PreferencesIn
import id.dwiki.pusatpribadi.data.remote.PreferencesOut
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.ui.nav.NavConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The app's single preferences file; shared by [SettingsStore] and [KeystoreSecretStore]. */
val Context.pusatDataStore: DataStore<Preferences> by preferencesDataStore(name = "pusat_settings")

class SettingsStore(private val dataStore: DataStore<Preferences>) {

    val serverUrl: Flow<String?> = dataStore.data.map { it[SERVER_URL] }

    /** Optional direct WebSocket URL for Remote Desktop Laptop without a self-hosted server. */
    val remoteLaptopUrl: Flow<String?> = dataStore.data.map { it[REMOTE_LAPTOP_URL] }
    suspend fun setRemoteLaptopUrl(url: String?) {
        val clean = url?.trim().orEmpty()
        dataStore.edit { prefs ->
            if (clean.isEmpty()) prefs.remove(REMOTE_LAPTOP_URL) else prefs[REMOTE_LAPTOP_URL] = clean
        }
    }

    /** True when the user chose on-device Standalone Mode (no self-hosted server required). */
    val standaloneMode: Flow<Boolean> = dataStore.data.map { it[STANDALONE_MODE] ?: false }
    suspend fun setStandaloneMode(enabled: Boolean) {
        dataStore.edit { it[STANDALONE_MODE] = enabled }
    }

    /** Saves the server base URL. Only https:// is accepted (Tailscale serve provides TLS). */
    suspend fun setServerUrl(url: String) {
        val clean = normalizeServerUrl(url)
        dataStore.edit { it[SERVER_URL] = clean }
    }

    /** Duit hero style id A..J (spec 2026-12-12 §7); C = budget arc. */
    val heroStyle: Flow<String> = dataStore.data.map { it[HERO_STYLE] ?: "C" }
    suspend fun setHeroStyle(id: String) { dataStore.edit { it[HERO_STYLE] = id } }

    /** Quick-access card style A..E on Ringkasan; B = dark card + folder chips. */
    val aksesStyle: Flow<String> = dataStore.data.map { it[stringPreferencesKey("akses_style")] ?: "B" }
    suspend fun setAksesStyle(id: String) { dataStore.edit { it[stringPreferencesKey("akses_style")] = id } }

    /** Quick card presentation: "pil" (pill first) | "penuh" (straight to full card). */
    val quickCardStyle: Flow<String> = dataStore.data.map { it[QUICK_CARD_STYLE] ?: "pil" }
    suspend fun setQuickCardStyle(id: String) { dataStore.edit { it[QUICK_CARD_STYLE] = id } }

    /** Server tab style A..C; A = bento + RAM arc. */
    val serverStyle: Flow<String> = dataStore.data.map { it[SERVER_STYLE] ?: "A" }
    suspend fun setServerStyle(id: String) { dataStore.edit { it[SERVER_STYLE] = id } }

    val assetCollapsed: Flow<Boolean> = dataStore.data.map { it[ASSET_COLLAPSED] ?: false }
    suspend fun setAssetCollapsed(v: Boolean) { dataStore.edit { it[ASSET_COLLAPSED] = v } }

    /** Optional fingerprint/face/PIN lock on opening Teras (off by default). */
    val appLockEnabled: Flow<Boolean> = dataStore.data.map { it[booleanPreferencesKey("app_lock")] ?: false }
    suspend fun setAppLockEnabled(v: Boolean) { dataStore.edit { it[booleanPreferencesKey("app_lock")] = v } }

    val quickCardEnabled: Flow<Boolean> = dataStore.data.map { it[QUICK_CARD] ?: true }
    suspend fun setQuickCardEnabled(v: Boolean) { dataStore.edit { it[QUICK_CARD] = v } }

    /** B1 opt-in: auto-detect receipt screenshots via MediaStore ContentObserver (spec §5.1). */
    val screenshotAutoDetect: Flow<Boolean> = dataStore.data.map { it[SCREENSHOT_AUTO_DETECT] ?: false }
    suspend fun setScreenshotAutoDetect(v: Boolean) { dataStore.edit { it[SCREENSHOT_AUTO_DETECT] = v } }

    /** Theme mode: "system" | "light" | "dark". Default "system". */
    val themeMode: Flow<String> = dataStore.data.map { it[THEME_MODE] ?: "system" }
    suspend fun setThemeMode(mode: String) { dataStore.edit { it[THEME_MODE] = mode } }

    /** Disables springs, stagger, rolling digits, and morph transitions (spec 2026-12-15 §4.1). */
    val reduceMotion: Flow<Boolean> = dataStore.data.map { it[REDUCE_MOTION] ?: false }
    suspend fun setReduceMotion(enabled: Boolean) { dataStore.edit { it[REDUCE_MOTION] = enabled } }

    /** Serialized CustomPaletteConfig JSON; null uses default ThemeMode (Krem Elegan / Warm Charcoal). */
    val customThemeJson: Flow<String?> = dataStore.data.map { it[CUSTOM_THEME_JSON] }
    suspend fun setCustomThemeJson(json: String?) {
        dataStore.edit { prefs ->
            if (json == null) prefs.remove(CUSTOM_THEME_JSON) else prefs[CUSTOM_THEME_JSON] = json
        }
    }

    /** Display density: false = Lega (default), true = Padat (spec §10.2). */
    val compactDensity: Flow<Boolean> = dataStore.data.map { it[COMPACT_DENSITY] ?: false }
    suspend fun setCompactDensity(compact: Boolean) { dataStore.edit { it[COMPACT_DENSITY] = compact } }

    /** UI presentation style: "siluet" (Siluet Studio v3 default) | "klasik" (saved v2 layout). */
    val uiStyle: Flow<String> = dataStore.data.map { it[UI_STYLE] ?: "siluet" }
    suspend fun setUiStyle(id: String) { dataStore.edit { it[UI_STYLE] = id } }

    /** User greeting display name shown on Ringkasan (editable in Settings; blank = generic greeting). */
    val displayName: Flow<String> = dataStore.data.map { it[DISPLAY_NAME] ?: "" }
    suspend fun setDisplayName(name: String) {
        val clean = name.trim().take(32)
        dataStore.edit { prefs ->
            if (clean.isEmpty()) prefs.remove(DISPLAY_NAME) else prefs[DISPLAY_NAME] = clean
        }
    }

    /** Serialized List<NavSlot> JSON for dynamic bottom navigation bar; null uses default 4 tabs. */
    val navConfigJson: Flow<String?> = dataStore.data.map { it[NAV_CONFIG_JSON] }
    suspend fun setNavConfigJson(json: String?) {
        dataStore.edit { prefs ->
            if (json == null) prefs.remove(NAV_CONFIG_JSON) else prefs[NAV_CONFIG_JSON] = json
        }
    }

    /** Export UI customization preferences into a JSON object for PUT /v1/preferences. */
    suspend fun exportPreferencesPayload(): JsonObject {
        val prefs = dataStore.data.first()
        return buildJsonObject {
            put("theme_mode", JsonPrimitive(prefs[THEME_MODE] ?: "system"))
            prefs[CUSTOM_THEME_JSON]?.let { put("custom_theme_json", JsonPrimitive(it)) }
                ?: put("custom_theme_json", JsonNull)
            put("compact_density", JsonPrimitive(prefs[COMPACT_DENSITY] ?: false))
            put("ui_style", JsonPrimitive(prefs[UI_STYLE] ?: "siluet"))
            prefs[DISPLAY_NAME]?.let { put("display_name", JsonPrimitive(it)) }
                ?: put("display_name", JsonNull)
            put("reduce_motion", JsonPrimitive(prefs[REDUCE_MOTION] ?: false))
            put("hero_style", JsonPrimitive(prefs[HERO_STYLE] ?: "C"))
            put("akses_style", JsonPrimitive(prefs[AKSES_STYLE] ?: "B"))
            put("quick_card_style", JsonPrimitive(prefs[QUICK_CARD_STYLE] ?: "pil"))
            put("server_style", JsonPrimitive(prefs[SERVER_STYLE] ?: "A"))
            prefs[NAV_CONFIG_JSON]?.let { put("nav_config_json", JsonPrimitive(it)) }
                ?: put("nav_config_json", JsonNull)
            prefs[layoutKey("ringkasan")]?.let { put("layout_ringkasan", JsonPrimitive(it)) }
                ?: put("layout_ringkasan", JsonNull)
            prefs[layoutKey("duit")]?.let { put("layout_duit", JsonPrimitive(it)) }
                ?: put("layout_duit", JsonNull)
        }
    }

    /** Apply UI customization preferences pulled from GET /v1/preferences cleanly to local DataStore. */
    suspend fun applyPreferencesPayload(payload: JsonObject) {
        if (payload.isEmpty()) return
        dataStore.edit { prefs ->
            payload["theme_mode"]?.jsonPrimitive?.contentOrNull?.let { prefs[THEME_MODE] = it }
            if ("custom_theme_json" in payload) {
                val raw = payload["custom_theme_json"]?.jsonPrimitive?.contentOrNull
                if (raw.isNullOrBlank()) prefs.remove(CUSTOM_THEME_JSON) else prefs[CUSTOM_THEME_JSON] = raw
            }
            payload["compact_density"]?.jsonPrimitive?.booleanOrNull?.let { prefs[COMPACT_DENSITY] = it }
            payload["ui_style"]?.jsonPrimitive?.contentOrNull?.let { prefs[UI_STYLE] = it }
            if ("display_name" in payload) {
                val raw = payload["display_name"]?.jsonPrimitive?.contentOrNull?.trim()?.take(32)
                if (raw.isNullOrBlank()) prefs.remove(DISPLAY_NAME) else prefs[DISPLAY_NAME] = raw
            }
            payload["reduce_motion"]?.jsonPrimitive?.booleanOrNull?.let { prefs[REDUCE_MOTION] = it }
            payload["hero_style"]?.jsonPrimitive?.contentOrNull?.let { prefs[HERO_STYLE] = it }
            payload["akses_style"]?.jsonPrimitive?.contentOrNull?.let { prefs[AKSES_STYLE] = it }
            payload["quick_card_style"]?.jsonPrimitive?.contentOrNull?.let { prefs[QUICK_CARD_STYLE] = it }
            payload["server_style"]?.jsonPrimitive?.contentOrNull?.let { prefs[SERVER_STYLE] = it }
            if ("nav_config_json" in payload) {
                val raw = payload["nav_config_json"]?.jsonPrimitive?.contentOrNull
                if (raw.isNullOrBlank()) {
                    prefs.remove(NAV_CONFIG_JSON)
                } else {
                    // Always re-sanitize synced nav config so finance packages can never enter the bar.
                    val sanitized = NavConfig.decode(raw)
                    prefs[NAV_CONFIG_JSON] = NavConfig.encode(sanitized)
                }
            }
            if ("layout_ringkasan" in payload) {
                val raw = payload["layout_ringkasan"]?.jsonPrimitive?.contentOrNull
                if (raw.isNullOrBlank()) prefs.remove(layoutKey("ringkasan")) else prefs[layoutKey("ringkasan")] = raw
            }
            if ("layout_duit" in payload) {
                val raw = payload["layout_duit"]?.jsonPrimitive?.contentOrNull
                if (raw.isNullOrBlank()) prefs.remove(layoutKey("duit")) else prefs[layoutKey("duit")] = raw
            }
        }
    }

    /** Best-effort push of local UI preferences to server (/v1/preferences). */
    suspend fun pushPreferencesToServer(api: PusatApi): Result<PreferencesOut> = runCatching {
        api.putPreferences(PreferencesIn(exportPreferencesPayload()))
    }

    /** Best-effort pull of UI preferences from server (/v1/preferences). Returns true if applied. */
    suspend fun pullPreferencesFromServer(api: PusatApi): Result<Boolean> = runCatching {
        val out = api.preferences()
        if (out.payload.isEmpty()) {
            false
        } else {
            applyPreferencesPayload(out.payload)
            true
        }
    }

    /** Collapsed state for SwipeHero per screen ("ringkasan", "duit"). */
    fun heroCollapsed(screen: String): Flow<Boolean> = dataStore.data.map { it[heroCollapsedKey(screen)] ?: false }
    suspend fun setHeroCollapsed(screen: String, collapsed: Boolean) {
        dataStore.edit { it[heroCollapsedKey(screen)] = collapsed }
    }

    /** Section order/visibility per screen ("ringkasan", "duit"), see ui/layout/SectionLayout.kt. */
    fun layout(screen: String): Flow<String?> = dataStore.data.map { it[stringPreferencesKey("layout_$screen")] }
    suspend fun setLayout(screen: String, value: String) {
        dataStore.edit { it[stringPreferencesKey("layout_$screen")] = value }
    }

    fun lastSeen(pkg: String): Flow<Long?> = dataStore.data.map { it[seenKey(pkg)] }

    suspend fun markSeen(pkg: String, epochMs: Long) {
        dataStore.edit { it[seenKey(pkg)] = epochMs }
    }

    companion object {
        private val SERVER_URL = stringPreferencesKey("server_url")
        private val REMOTE_LAPTOP_URL = stringPreferencesKey("remote_laptop_url")
        private val STANDALONE_MODE = booleanPreferencesKey("standalone_mode")
        private val HERO_STYLE = stringPreferencesKey("hero_style")
        private val AKSES_STYLE = stringPreferencesKey("akses_style")
        private val QUICK_CARD_STYLE = stringPreferencesKey("quick_card_style")
        private val SERVER_STYLE = stringPreferencesKey("server_style")
        private val ASSET_COLLAPSED = booleanPreferencesKey("asset_collapsed")
        private val QUICK_CARD = booleanPreferencesKey("quick_card_enabled")
        private val SCREENSHOT_AUTO_DETECT = booleanPreferencesKey("screenshot_auto_detect")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        private val CUSTOM_THEME_JSON = stringPreferencesKey("custom_theme_json")
        private val COMPACT_DENSITY = booleanPreferencesKey("compact_density")
        private val UI_STYLE = stringPreferencesKey("ui_style")
        private val DISPLAY_NAME = stringPreferencesKey("display_name")
        private val NAV_CONFIG_JSON = stringPreferencesKey("nav_config_json")
        private fun layoutKey(screen: String) = stringPreferencesKey("layout_$screen")
        private fun heroCollapsedKey(screen: String) = booleanPreferencesKey("hero_collapsed_$screen")
        private fun seenKey(pkg: String) = longPreferencesKey("last_seen_$pkg")

        fun normalizeServerUrl(url: String): String {
            val clean = url.trim().trimEnd('/')
            require(clean.startsWith("https://") && clean.length > "https://".length) {
                "Alamat server harus diawali https://"
            }
            return clean
        }
    }
}
