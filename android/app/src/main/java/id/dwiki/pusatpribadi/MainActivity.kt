package id.dwiki.pusatpribadi

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import id.dwiki.pusatpribadi.capture.DirectReplyNotifier
import id.dwiki.pusatpribadi.capture.ListenerWatchdog
import id.dwiki.pusatpribadi.capture.PermissionChecks
import id.dwiki.pusatpribadi.capture.QuickNoteTarget
import id.dwiki.pusatpribadi.data.local.AppDatabase
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.ui.common.QuickNoteSheet
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.isSystemReducedMotion
import id.dwiki.pusatpribadi.ui.nav.AppNav
import id.dwiki.pusatpribadi.ui.onboarding.OnboardingScreen
import id.dwiki.pusatpribadi.ui.settings.SettingsScreen
import id.dwiki.pusatpribadi.ui.settings.SettingsViewModel
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import id.dwiki.pusatpribadi.ui.theme.ThemeMode
import id.dwiki.pusatpribadi.ui.theme.ThemePreset
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import id.dwiki.pusatpribadi.ui.theme.buildCustomPalette
import id.dwiki.pusatpribadi.ui.theme.decodeCustomPaletteConfig
import id.dwiki.pusatpribadi.ui.theme.encodeCustomPaletteConfig
import id.dwiki.pusatpribadi.ui.theme.presetConfig
import id.dwiki.pusatpribadi.ui.theme.resolveDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope

internal fun combinedPendingCount(database: AppDatabase): Flow<Int> = combine(
    database.outboxDao().countPending(),
    database.pendingNoteDao().countPending(),
) { outboxPending, notePending -> outboxPending + notePending }

/** Lives as long as the process: a cold start locks, rotating the phone does not. */
private val appLock = id.dwiki.pusatpribadi.lock.AppLock()

internal class QuickNoteViewModel : ViewModel() {
    var activeQuickNote by mutableStateOf<QuickNoteTarget?>(null)
    var savingQuickNote by mutableStateOf(false)
    var initialized = false

    fun observeSave(target: QuickNoteTarget, saveJob: Deferred<Boolean>) {
        viewModelScope.launch {
            var completed = false
            try {
                completed = saveJob.await()
            } finally {
                if (completed && activeQuickNote == target) {
                    activeQuickNote = null
                }
                savingQuickNote = false
            }
        }
    }
}

class MainActivity : androidx.fragment.app.FragmentActivity() {
    private var lockEnabled = false
    private var locked by mutableStateOf(false)

    private val quickNoteVm: QuickNoteViewModel by viewModels()
    private var openHermesTick by mutableIntStateOf(0)
    private var openRemoteLaptopTick by mutableIntStateOf(0)
    private var agentDeepLinkSession by mutableStateOf<String?>(null)
    private var agentSharedText by mutableStateOf<String?>(null)

    private val settingsVm: SettingsViewModel by viewModels {
        viewModelFactory {
            initializer {
                val app = application as PusatApp
                val c = app.container
                SettingsViewModel(
                    settings = c.settings,
                    secrets = c.secrets,
                    pendingCount = combinedPendingCount(c.database),
                    listenerGranted = { ListenerWatchdog.isGranted(app) },
                    apiFactory = ApiFactory::create,
                    postNotifGranted = { PermissionChecks.hasPostNotifications(app) },
                    batteryUnrestricted = { PermissionChecks.isIgnoringBatteryOptimizations(app) },
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (!quickNoteVm.initialized) {
            quickNoteVm.activeQuickNote = if (savedInstanceState == null) {
                extractQuickNoteTarget(intent)
            } else {
                QuickNoteTarget.fromBundle(savedInstanceState)
            }
            quickNoteVm.initialized = true
        }
        if (savedInstanceState == null && shouldOpenHermes(intent)) {
            openHermesTick++
        }
        if (savedInstanceState == null) {
            extractAgentIntent(intent)
        }
        val appSettings = (application as PusatApp).container.settings
        var initialThemeMode = "system"
        var initialCustomThemeJson: String? = null
        var initialCompactDensity = false
        var initialUiStyle = "siluet"
        runBlocking {
            lockEnabled = appSettings.appLockEnabled.first()
            initialThemeMode = appSettings.themeMode.first()
            initialCustomThemeJson = appSettings.customThemeJson.first()
            initialCompactDensity = appSettings.compactDensity.first()
            initialUiStyle = appSettings.uiStyle.first()
        }
        if (lockEnabled) locked = appLock.shouldLock(true) else appLock.unlocked()
        lifecycleScope.launch {
            appSettings.appLockEnabled.collect { on ->
                if (!on) {
                    appLock.unlocked()
                    locked = false
                }
                lockEnabled = on
            }
        }
        setContent {
            val settings = (application as PusatApp).container.settings
            val themeModeId by settings.themeMode.collectAsStateWithLifecycle(initialThemeMode)
            val customThemeJson by settings.customThemeJson.collectAsStateWithLifecycle(initialCustomThemeJson)
            val compactDensity by settings.compactDensity.collectAsStateWithLifecycle(initialCompactDensity)
            val uiStyleId by settings.uiStyle.collectAsStateWithLifecycle(initialUiStyle)
            val reduceMotionSetting by settings.reduceMotion.collectAsStateWithLifecycle(false)
            val reducedMotion = isSystemReducedMotion(LocalContext.current) || reduceMotionSetting
            val dark = resolveDarkTheme(ThemeMode.fromId(themeModeId))
            val customConfig = remember(customThemeJson) { decodeCustomPaletteConfig(customThemeJson) }
            val effectiveDark = remember(customConfig, dark) {
                customConfig?.let { buildCustomPalette(it, dark).second } ?: dark
            }
            val scope = rememberCoroutineScope()
            LaunchedEffect(effectiveDark) {
                val barStyle = if (effectiveDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                PusatTheme(
                    darkTheme = dark,
                    customConfig = customConfig,
                    compactDensity = compactDensity,
                    uiStyle = UiStyle.fromId(uiStyleId),
                ) {
                    if (locked) {
                        id.dwiki.pusatpribadi.lock.LockScreen {
                            id.dwiki.pusatpribadi.lock.promptUnlock(this@MainActivity) {
                                appLock.unlocked()
                                locked = false
                            }
                        }
                        return@PusatTheme
                    }
                    PusatRoot(
                        vm = settingsVm,
                        quickNote = quickNoteVm.activeQuickNote,
                        savingQuickNote = quickNoteVm.savingQuickNote,
                        onSaveQuickNote = { target, note -> saveQuickNote(target, note) },
                        onDismissQuickNote = { quickNoteVm.activeQuickNote = null },
                        isDark = effectiveDark,
                        onToggleTheme = {
                            scope.launch {
                                val nextMode = if (effectiveDark) ThemeMode.Light.id else ThemeMode.Dark.id
                                // Preserve active dual-mode preset / Color Box accent; migrate legacy fixed-dark presets gracefully.
                                when (customConfig?.let { ThemePreset.fromId(it.presetId) }) {
                                    ThemePreset.GelapCharcoal -> settings.setCustomThemeJson(encodeCustomPaletteConfig(presetConfig(ThemePreset.KremElegan)))
                                    ThemePreset.BiruMalam -> settings.setCustomThemeJson(encodeCustomPaletteConfig(presetConfig(ThemePreset.SlateKobalt)))
                                    ThemePreset.Kustom -> settings.setCustomThemeJson(null)
                                    else -> Unit
                                }
                                settings.setThemeMode(nextMode)
                            }
                        },
                        openHermesTick = openHermesTick,
                        openRemoteLaptopTick = openRemoteLaptopTick,
                        agentDeepLinkSession = agentDeepLinkSession,
                        agentSharedText = agentSharedText,
                        onConsumeAgentIntent = {
                            agentDeepLinkSession = null
                            agentSharedText = null
                        },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (appLock.shouldLock(lockEnabled)) {
            appLock.relock()
            locked = true
        }
    }

    override fun onStop() {
        super.onStop()
        appLock.backgrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractQuickNoteTarget(intent)?.let { quickNoteVm.activeQuickNote = it }
        if (shouldOpenHermes(intent)) {
            openHermesTick++
        }
        extractAgentIntent(intent)
    }

    private fun extractAgentIntent(intent: Intent?) {
        if (intent == null) return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        if (intent.action == id.dwiki.pusatpribadi.remote.LaptopRemoteService.ACTION_OPEN_REMOTE) {
            openRemoteLaptopTick++
            return
        }
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme == "teras" && intent.data?.host == "agent") {
            intent.data?.lastPathSegment?.takeIf { it.isNotBlank() }?.let {
                agentDeepLinkSession = it
                openHermesTick++
            }
        } else if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/plain") == true) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let {
                agentSharedText = it
                openHermesTick++
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        quickNoteVm.activeQuickNote?.writeTo(outState)
    }

    private fun extractQuickNoteTarget(intent: Intent?): QuickNoteTarget? {
        if (intent == null) return null
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null
        if (intent.action != DirectReplyNotifier.ACTION_QUICK_NOTE) return null
        val target = QuickNoteTarget.fromIntent(intent) ?: return null
        setIntent(Intent(intent).also(QuickNoteTarget::clearFrom))
        return target
    }

    private fun shouldOpenHermes(intent: Intent?): Boolean {
        if (intent == null) return false
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return false
        if (intent.action != DirectReplyNotifier.ACTION_OPEN_HERMES) return false
        setIntent(Intent(intent).apply { action = null })
        return true
    }

    private fun saveQuickNote(target: QuickNoteTarget, rawNote: String) {
        if (quickNoteVm.savingQuickNote) return
        quickNoteVm.savingQuickNote = true
        val container = (application as PusatApp).container
        val saveJob = container.appScope.async {
            try {
                val saved = container.noteRepository.saveNote(
                    outboxId = target.outboxId,
                    pkg = target.pkg,
                    key = target.key,
                    postedAtEpochMs = target.postedAtEpochMs,
                    zoneId = target.zoneId,
                    rawNote = rawNote,
                )
                if (saved) {
                    container.directReplyNotifier.cancel(
                        DirectReplyNotifier.notificationId(target.pkg, target.key, target.postedAtEpochMs),
                    )
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "failed to save quick note for ${target.pkg}", e)
                false
            }
        }
        quickNoteVm.observeSave(target, saveJob)
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}

/** Shows onboarding until listener access, server URL and token are all set; then the main app. */
@Composable
fun PusatRoot(
    vm: SettingsViewModel,
    quickNote: QuickNoteTarget? = null,
    savingQuickNote: Boolean = false,
    onSaveQuickNote: (QuickNoteTarget, String) -> Unit = { _, _ -> },
    onDismissQuickNote: () -> Unit = {},
    isDark: Boolean = false,
    onToggleTheme: (() -> Unit)? = null,
    openHermesTick: Int = 0,
    openRemoteLaptopTick: Int = 0,
    agentDeepLinkSession: String? = null,
    agentSharedText: String? = null,
    onConsumeAgentIntent: () -> Unit = {},
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        vm.refreshListenerState()
        onPauseOrDispose { }
    }
    Box(Modifier.fillMaxSize().background(PusatColors.bgCream)) {
        when {
            !ui.loaded -> Unit
            ui.needsOnboarding -> OnboardingScreen(vm)
            else -> AppNav(
                settingsContent = { _, openServer -> SettingsScreen(vm, onOpenServer = openServer) },
                isDark = isDark,
                onToggleTheme = onToggleTheme,
                openHermesTick = openHermesTick,
                openRemoteLaptopTick = openRemoteLaptopTick,
                agentDeepLinkSession = agentDeepLinkSession,
                agentSharedText = agentSharedText,
                onConsumeAgentIntent = onConsumeAgentIntent,
            )
        }
        if (quickNote != null) {
            QuickNoteSheet(
                target = quickNote,
                onSave = { note -> onSaveQuickNote(quickNote, note) },
                onDismiss = onDismissQuickNote,
                saving = savingQuickNote,
            )
        }
    }
}
