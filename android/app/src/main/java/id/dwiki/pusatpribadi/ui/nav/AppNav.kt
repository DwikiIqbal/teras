package id.dwiki.pusatpribadi.ui.nav

import id.dwiki.pusatpribadi.ui.server.ServerScreen
import id.dwiki.pusatpribadi.ui.settings.ServerStyle
import id.dwiki.pusatpribadi.ui.server.ServerViewModel
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.data.remote.ScanSummaryDto
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.reminder.ReminderScheduler
import id.dwiki.pusatpribadi.scan.ScanFolder
import id.dwiki.pusatpribadi.scan.rememberScanFlow
import id.dwiki.pusatpribadi.remote.LaptopRemoteService
import id.dwiki.pusatpribadi.remote.RemoteSessionHolder
import id.dwiki.pusatpribadi.ui.agent.AgentScreen
import id.dwiki.pusatpribadi.ui.agent.AgentViewModel
import id.dwiki.pusatpribadi.ui.akses.AksesStyle
import id.dwiki.pusatpribadi.ui.remote.RemoteLaptopScreen
import id.dwiki.pusatpribadi.ui.arsip.ArsipFolderScreen
import id.dwiki.pusatpribadi.ui.arsip.ArsipScreen
import id.dwiki.pusatpribadi.ui.arsip.ArsipViewModel
import id.dwiki.pusatpribadi.ui.arsip.ScanViewerScreen
import id.dwiki.pusatpribadi.ui.category.CategoryDetailScreen
import id.dwiki.pusatpribadi.ui.common.TerasLogo
import id.dwiki.pusatpribadi.ui.components.LocalAnimatedVisibilityScope
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.LocalSharedTransitionScope
import id.dwiki.pusatpribadi.ui.components.TerasMotion
import id.dwiki.pusatpribadi.ui.components.isSystemReducedMotion
import id.dwiki.pusatpribadi.ui.detail.TransactionDetailScreen
import id.dwiki.pusatpribadi.ui.detail.TransactionDetailViewModel
import id.dwiki.pusatpribadi.ui.duit.DuitScreen
import id.dwiki.pusatpribadi.ui.duit.DuitViewModel
import id.dwiki.pusatpribadi.ui.duit.hero.HeroStyle
import id.dwiki.pusatpribadi.ui.entry.EntryTab
import id.dwiki.pusatpribadi.ui.entry.QuickEntrySheet
import id.dwiki.pusatpribadi.ui.entry.QuickEntryViewModel
import id.dwiki.pusatpribadi.ui.goals.GoalsScreen
import id.dwiki.pusatpribadi.ui.hermes.HermesScreen
import id.dwiki.pusatpribadi.ui.hermes.HermesScreenContent
import id.dwiki.pusatpribadi.ui.hermes.HermesUi
import id.dwiki.pusatpribadi.ui.hermes.HermesViewModel
import id.dwiki.pusatpribadi.ui.investasi.InvestasiScreen
import id.dwiki.pusatpribadi.ui.keep.KeepScreen
import id.dwiki.pusatpribadi.ui.keep.KeepViewModel
import id.dwiki.pusatpribadi.ui.layout.Sections
import id.dwiki.pusatpribadi.ui.layout.parseLayout
import id.dwiki.pusatpribadi.ui.layout.visibleIds
import id.dwiki.pusatpribadi.ui.placeholder.PlaceholderScreen
import id.dwiki.pusatpribadi.ui.review.ReviewScreen
import id.dwiki.pusatpribadi.ui.review.ReviewViewModel
import id.dwiki.pusatpribadi.ui.ringkasan.RingkasanScreen
import id.dwiki.pusatpribadi.ui.ringkasan.RingkasanViewModel
import id.dwiki.pusatpribadi.ui.theme.Bricolage
import id.dwiki.pusatpribadi.ui.theme.LocalPusatDark
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import id.dwiki.pusatpribadi.ui.tugas.TugasScreen
import id.dwiki.pusatpribadi.ui.tugas.TugasViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

sealed interface DestIcon {
    data class Vector(val imageVector: ImageVector) : DestIcon
    data class Drawable(@DrawableRes val resId: Int) : DestIcon
}

enum class Dest(val route: String, val label: String, val icon: DestIcon) {
    Ringkasan("ringkasan", "Ringkasan", DestIcon.Vector(Icons.Outlined.Home)),
    Duit("duit", "Duit", DestIcon.Vector(Icons.Outlined.AccountBalanceWallet)),
    Tugas("tugas", "Tugas", DestIcon.Vector(Icons.Outlined.TaskAlt)),
    Hermes("hermes", "Agent", DestIcon.Vector(Icons.Outlined.AutoAwesome)),
    Keep("keep", "Catatan", DestIcon.Vector(Icons.AutoMirrored.Outlined.StickyNote2)),
    Server("server", "Server", DestIcon.Vector(Icons.Outlined.Dns));

    companion object {
        fun fromModuleId(id: String): Dest? = entries.firstOrNull { it.route == id }
    }
}

internal const val TABS_ROUTE = "tabs"
private const val SETTINGS_ROUTE = "pengaturan"
private const val SERVER_ROUTE = "pengaturan/server"
private const val TX_ROUTE = "duit/tx"
private const val REVIEW_ROUTE = "duit/review"
private const val GOALS_ROUTE = "duit/goals"
private const val INVESTASI_ROUTE = "duit/investasi"
private const val ARSIP_ROUTE = "arsip"
internal const val KEEP_ROUTE = "keep"
private const val REMOTE_LAPTOP_ROUTE = "remote/laptop"

/** Maps any route (including nested sub-screens) to its owning bottom-nav tab, or null for global screens. */
internal fun tabForRoute(route: String?, currentTab: Dest = Dest.Ringkasan): Dest? = when {
    route == TABS_ROUTE -> currentTab
    route == Dest.Ringkasan.route || route == ARSIP_ROUTE || route?.startsWith("arsip/") == true || route == KEEP_ROUTE -> Dest.Ringkasan
    route == Dest.Duit.route || route?.startsWith("duit/") == true -> Dest.Duit
    route == Dest.Tugas.route -> Dest.Tugas
    route == Dest.Hermes.route -> Dest.Hermes
    else -> null
}

/** Title for routes below a tab (shown with a back arrow); null on the tabs themselves. */
private fun subTitle(route: String?): String? = when {
    route == SETTINGS_ROUTE -> "Pengaturan"
    route == SERVER_ROUTE -> "Server"
    route == TX_ROUTE -> "Transaksi"
    route == REVIEW_ROUTE -> "Perlu dicek"
    route == GOALS_ROUTE -> "Target"
    route == INVESTASI_ROUTE -> "Investasi"
    route?.startsWith("duit/category") == true -> "Kategori"
    route == ARSIP_ROUTE -> "Arsip scan"
    route == "arsip/{folder}" -> "Arsip"
    route == "arsip/doc/{id}" -> "Dokumen"
    route == KEEP_ROUTE -> "Catatan"
    route == REMOTE_LAPTOP_ROUTE -> "Remote Laptop"
    else -> null
}

/**
 * Bottom navigation with 4 tabs. When [settingsContent] is given, a gear in the top bar
 * opens it; clicking any bottom tab from any sub-screen returns directly to that tab's root.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AppNav(
    settingsContent: (@Composable (onBack: () -> Unit, onOpenServer: () -> Unit) -> Unit)? = null,
    isDark: Boolean = LocalPusatDark.current,
    onToggleTheme: (() -> Unit)? = null,
    openHermesTick: Int = 0,
    openRemoteLaptopTick: Int = 0,
    agentDeepLinkSession: String? = null,
    agentSharedText: String? = null,
    onConsumeAgentIntent: () -> Unit = {},
) {
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val sub = subTitle(route)
    val context = LocalContext.current
    val app = context.applicationContext as? PusatApp
    var openTx by remember { mutableStateOf<TransactionDto?>(null) }
    var entryTab by remember { mutableStateOf<EntryTab?>(null) }
    var entryDone by remember { mutableIntStateOf(0) }
    var scanTick by remember { mutableIntStateOf(0) }
    var scanSummary by remember { mutableStateOf<ScanSummaryDto?>(null) }
    val scope = rememberCoroutineScope()
    val settings = app?.container?.settings
    val reduceMotionSetting by (settings?.reduceMotion ?: flowOf(false)).collectAsStateWithLifecycle(false)
    val reducedMotion = LocalReducedMotion.current || isSystemReducedMotion(context) || reduceMotionSetting
    val heroStyleId by (settings?.heroStyle ?: flowOf("C")).collectAsStateWithLifecycle("C")
    val aksesStyleId by (settings?.aksesStyle ?: flowOf("B")).collectAsStateWithLifecycle("B")
    val serverStyleId by (settings?.serverStyle ?: flowOf("A")).collectAsStateWithLifecycle("A")
    val serverStyle = ServerStyle.fromId(serverStyleId)
    val assetCollapsed by (settings?.assetCollapsed ?: flowOf(false)).collectAsStateWithLifecycle(false)
    val heroCollapsedDuit by (settings?.heroCollapsed("duit") ?: flowOf(false)).collectAsStateWithLifecycle(false)
    val heroCollapsedRingkasan by (settings?.heroCollapsed("ringkasan") ?: flowOf(false)).collectAsStateWithLifecycle(false)
    val layoutDuitRaw by (settings?.layout("duit") ?: flowOf(null)).collectAsStateWithLifecycle(null)
    val layoutRingkasanRaw by (settings?.layout("ringkasan") ?: flowOf(null)).collectAsStateWithLifecycle(null)
    val navConfigRaw by (settings?.navConfigJson ?: flowOf(null)).collectAsStateWithLifecycle(null)
    val displayName by (settings?.displayName ?: flowOf("")).collectAsStateWithLifecycle("")
    val standaloneMode by (settings?.standaloneMode ?: flowOf(false)).collectAsStateWithLifecycle(false)
    var hasGeminiKey by remember { mutableStateOf(false) }
    var geminiKeyTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(standaloneMode, geminiKeyTick, route) {
        if (standaloneMode && app != null) {
            hasGeminiKey = !app.container.secrets.getGeminiKey().isNullOrBlank()
        }
    }
    val duitLayout = remember(layoutDuitRaw) { visibleIds(parseLayout(layoutDuitRaw, Sections.DUIT.map { it.first })) }
    val ringkasanLayout = remember(layoutRingkasanRaw) {
        val defaultRingkasan = Sections.RINGKASAN.map { it.first }
        val entries = parseLayout(layoutRingkasanRaw, defaultRingkasan)
        // Fresh installs (null layout) tuck Server into Settings; explicit saved layouts keep user's choice.
        if (layoutRingkasanRaw == null) visibleIds(entries).filterNot { it == "server" } else visibleIds(entries)
    }
    val navSlots = remember(navConfigRaw) { NavConfig.decode(navConfigRaw) }
    val (barSlots, overflowSlots) = remember(navSlots) { NavConfig.splitBarAndOverflow(navSlots) }
    val activeTabs = remember(navSlots) {
        NavConfig.activeBuiltInModules(navSlots).mapNotNull { Dest.fromModuleId(it.id) }
            .ifEmpty { listOf(Dest.Ringkasan) }
    }
    var showOverflowSheet by remember { mutableStateOf(false) }
    val pagerState = rememberPagerState(initialPage = 0) { activeTabs.size }
    val safePage = pagerState.currentPage.coerceIn(0, activeTabs.lastIndex)
    val pagerTab = activeTabs[safePage]
    LaunchedEffect(activeTabs) {
        if (pagerState.currentPage >= activeTabs.size) {
            pagerState.scrollToPage(activeTabs.lastIndex.coerceAtLeast(0))
        }
    }
    var lastTab by remember { mutableStateOf(activeTabs.first()) }
    LaunchedEffect(route, pagerTab) {
        tabForRoute(route, pagerTab)?.let { lastTab = it }
    }
    LaunchedEffect(route, pagerTab, scanTick) {
        if (route == TABS_ROUTE && pagerTab == Dest.Ringkasan) {
            runCatching { app?.container?.api()?.scanSummary() }.getOrNull()?.let { scanSummary = it }
        }
    }

    fun openTab(dest: Dest) {
        val targetIndex = activeTabs.indexOf(dest)
        if (targetIndex < 0) {
            when (dest) {
                Dest.Keep -> if (app != null) nav.navigate(KEEP_ROUTE) { launchSingleTop = true }
                Dest.Server -> if (settingsContent != null) nav.navigate(SERVER_ROUTE) { launchSingleTop = true }
                else -> Unit
            }
            return
        }
        val currentRoute = nav.currentDestination?.route ?: route
        val onTabs = currentRoute == TABS_ROUTE || currentRoute == null
        if (!onTabs) {
            if (!nav.popBackStack(TABS_ROUTE, inclusive = false)) {
                nav.navigate(TABS_ROUTE) { launchSingleTop = true }
            }
        }
        scope.launch {
            val bounded = targetIndex.coerceIn(0, activeTabs.lastIndex)
            if (reducedMotion || !onTabs) {
                pagerState.scrollToPage(bounded)
            } else if (pagerState.currentPage != bounded) {
                pagerState.animateScrollToPage(
                    page = bounded,
                    animationSpec = TerasMotion.gentleSpring(),
                )
            }
        }
    }

    fun openSlot(slot: NavSlot) {
        when (slot) {
            is NavSlot.BuiltIn -> Dest.fromModuleId(slot.moduleId)?.let { openTab(it) }
            is NavSlot.ExternalApp -> {
                if (!NavConfig.isAllowedExternalApp(slot.packageName)) return
                val launch = context.packageManager.getLaunchIntentForPackage(slot.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(launch) }
                } else {
                    Toast.makeText(context, "Aplikasi ${slot.label} tidak terpasang", Toast.LENGTH_SHORT).show()
                }
            }
            is NavSlot.ExternalUrl -> {
                if (!NavConfig.isValidExternalUrl(slot.url)) return
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(slot.url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }.onFailure {
                    Toast.makeText(context, "Tidak bisa membuka tautan", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val agentVm = if (app != null) agentViewModel() else null
    val askAgent: ((String) -> Unit)? = agentVm?.let { vm ->
        { prompt: String ->
            vm.sendMessage(prompt)
            openTab(Dest.Hermes)
        }
    }
    val agentState by (agentVm?.state ?: flowOf(id.dwiki.pusatpribadi.ui.agent.AgentUiState())).collectAsStateWithLifecycle(
        id.dwiki.pusatpribadi.ui.agent.AgentUiState()
    )
    val remoteState by RemoteSessionHolder.state.collectAsStateWithLifecycle()
    var openLaptopSheetTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(route, pagerTab) {
        if (route == TABS_ROUTE && pagerTab == Dest.Ringkasan) {
            agentVm?.refreshLaptop()
        }
    }

    LaunchedEffect(openRemoteLaptopTick) {
        if (openRemoteLaptopTick > 0 && app != null) {
            nav.navigate(REMOTE_LAPTOP_ROUTE) { launchSingleTop = true }
        }
    }

    LaunchedEffect(openHermesTick, agentDeepLinkSession, agentSharedText) {
        if (openHermesTick > 0 || agentDeepLinkSession != null || agentSharedText != null) {
            openTab(Dest.Hermes)
            agentDeepLinkSession?.let { agentVm?.openDeepLinkSession(it) }
            agentSharedText?.let { agentVm?.prefillSharedText(it) }
            if (agentDeepLinkSession != null || agentSharedText != null) onConsumeAgentIntent()
        }
    }

    val isRemoteRoute = route == REMOTE_LAPTOP_ROUTE
    var keepEditorOpen by remember { mutableStateOf(false) }
    LaunchedEffect(route, pagerTab) {
        val onKeep = route == KEEP_ROUTE || (route == TABS_ROUTE && pagerTab == Dest.Keep)
        if (!onKeep && keepEditorOpen) keepEditorOpen = false
    }
    val hideChrome = isRemoteRoute || keepEditorOpen
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    val hideAgentTopBar = isSiluet && !hideChrome && sub == null && (route == TABS_ROUTE || route == null) && pagerTab == Dest.Hermes && agentVm != null

    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        Scaffold(
            containerColor = PusatColors.bgCream,
            topBar = {
                if (settingsContent != null && !hideChrome && !hideAgentTopBar) {
                    TopAppBar(
                        title = {
                            when {
                                sub != null -> Text(sub, style = MaterialTheme.typography.headlineSmall)
                                pagerTab == Dest.Ringkasan -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    TerasLogo(modifier = Modifier.size(26.dp), tint = PusatColors.orangeMain)
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = "Teras",
                                        fontFamily = Bricolage,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 22.sp,
                                        color = PusatColors.textInk,
                                    )
                                }
                                else -> Text(pagerTab.label, style = MaterialTheme.typography.headlineSmall)
                            }
                        },
                        navigationIcon = {
                            if (sub != null) {
                                IconButton(onClick = { nav.popBackStack() }) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                                }
                            }
                        },
                        actions = {
                            if (sub == null) {
                                if (pagerTab == Dest.Ringkasan && onToggleTheme != null) {
                                    IconButton(onClick = onToggleTheme) {
                                        Icon(
                                            imageVector = if (isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                            contentDescription = if (isDark) "Mode terang" else "Mode gelap",
                                        )
                                    }
                                }
                                IconButton(onClick = { nav.navigate(SETTINGS_ROUTE) { launchSingleTop = true } }) {
                                    Icon(Icons.Outlined.Settings, contentDescription = "Pengaturan")
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = PusatColors.bgCream,
                            titleContentColor = PusatColors.textInk,
                            actionIconContentColor = PusatColors.textMuted,
                            navigationIconContentColor = PusatColors.textInk,
                        ),
                    )
                }
            },
            bottomBar = {
                if (hideChrome) return@Scaffold
                val activeTab = tabForRoute(route, pagerTab) ?: lastTab
                val navItemColors = NavigationBarItemDefaults.colors(
                    indicatorColor = PusatColors.orangeTint,
                    selectedIconColor = PusatColors.orangeDeep,
                    selectedTextColor = PusatColors.orangeDeep,
                    unselectedIconColor = PusatColors.textMuted,
                    unselectedTextColor = PusatColors.textMuted,
                )
                NavigationBar(containerColor = PusatColors.bgSurface) {
                    barSlots.forEach { slot ->
                        val selected = slot is NavSlot.BuiltIn && Dest.fromModuleId(slot.moduleId) == activeTab
                        val showBadge = slot is NavSlot.BuiltIn && slot.moduleId == Dest.Hermes.route && agentState.pendingApprovalCount > 0
                        NavigationBarItem(
                            selected = selected,
                            onClick = { openSlot(slot) },
                            icon = {
                                if (showBadge) {
                                    BadgedBox(badge = { Badge(containerColor = PusatColors.orangeMain) }) {
                                        NavSlotIcon(slot)
                                    }
                                } else {
                                    NavSlotIcon(slot)
                                }
                            },
                            label = { Text(slot.label, maxLines = 1) },
                            colors = navItemColors,
                        )
                    }
                    if (overflowSlots.isNotEmpty()) {
                        val overflowSelected = overflowSlots.any {
                            it is NavSlot.BuiltIn && Dest.fromModuleId(it.moduleId) == activeTab
                        }
                        NavigationBarItem(
                            selected = overflowSelected || showOverflowSheet,
                            onClick = { showOverflowSheet = true },
                            icon = { Icon(Icons.Outlined.MoreHoriz, contentDescription = null) },
                            label = { Text("Lainnya", maxLines = 1) },
                            colors = navItemColors,
                        )
                    }
                }
            },
        ) { padding ->
            SharedTransitionLayout(modifier = if (hideChrome) Modifier.fillMaxSize() else Modifier.padding(padding)) {
                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                    NavHost(
                        navController = nav,
                        startDestination = TABS_ROUTE,
                        enterTransition = {
                    if (reducedMotion) {
                        EnterTransition.None
                    } else {
                        fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 10 }
                    }
                },
                exitTransition = {
                    if (reducedMotion) {
                        ExitTransition.None
                    } else {
                        fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 14 } +
                            scaleOut(tween(220, easing = FastOutSlowInEasing), targetScale = 0.98f)
                    }
                },
                popEnterTransition = {
                    if (reducedMotion) {
                        EnterTransition.None
                    } else {
                        fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 14 }
                    }
                },
                popExitTransition = {
                    if (reducedMotion) {
                        ExitTransition.None
                    } else {
                        fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                            slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 10 } +
                            scaleOut(tween(220, easing = FastOutSlowInEasing), targetScale = 0.98f)
                    }
                },
            ) {
                composable(TABS_ROUTE) {
                    val tabVisibilityScope = this
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        key = { index -> activeTabs.getOrNull(index)?.route ?: "page-$index" },
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        val tabDest = activeTabs.getOrNull(page) ?: return@HorizontalPager
                        val isCurrentPage = safePage == page
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            CompositionLocalProvider(
                                LocalAnimatedVisibilityScope provides if (isCurrentPage) tabVisibilityScope else null,
                            ) {
                                when (tabDest) {
                                Dest.Tugas -> if (app != null && agentVm != null) {
                                    TugasScreen(
                                        tugasViewModel(),
                                        onOpenSources = { nav.navigate(SETTINGS_ROUTE) },
                                        onAskHermes = { prompt ->
                                            agentVm.sendMessage(prompt)
                                            openTab(Dest.Hermes)
                                        },
                                    )
                                } else {
                                    TugasScreen(tugasViewModel())
                                }
                                Dest.Duit -> {
                                    val vm = duitViewModel()
                                    DuitScreen(
                                        vm,
                                        onAdd = { entryTab = EntryTab.Keluar },
                                        onOpenTx = { openTx = it; nav.navigate(TX_ROUTE) },
                                        onOpenCategory = { nav.navigate("duit/category/" + Uri.encode(it)) },
                                        onOpenReview = { nav.navigate(REVIEW_ROUTE) },
                                        onOpenGoals = { nav.navigate(GOALS_ROUTE) },
                                        onOpenInvestasi = { nav.navigate(INVESTASI_ROUTE) },
                                        heroStyle = HeroStyle.fromId(heroStyleId),
                                        assetCollapsed = assetCollapsed,
                                        onToggleAssets = {
                                            if (settings != null) scope.launch { settings.setAssetCollapsed(!assetCollapsed) }
                                        },
                                        heroCollapsed = heroCollapsedDuit,
                                        onToggleHero = settings?.let { st ->
                                            { scope.launch { st.setHeroCollapsed("duit", !heroCollapsedDuit) } }
                                        },
                                        onAskAgent = askAgent,
                                        layout = duitLayout,
                                    )
                                    LaunchedEffect(entryDone) { if (entryDone > 0) vm.refresh() }
                                }
                                Dest.Ringkasan -> {
                                    val startScan = rememberScanFlow { scanTick++ }
                                    RingkasanScreen(
                                        ringkasanViewModel(),
                                        aksesStyle = AksesStyle.fromId(aksesStyleId),
                                        scanSummary = scanSummary,
                                        onScan = startScan,
                                        onOpenArsip = { f ->
                                            if (app != null) {
                                                nav.navigate(if (f == null) ARSIP_ROUTE else "arsip/${Uri.encode(f)}")
                                            }
                                        },
                                        onOpenKeep = {
                                            if (Dest.Keep in activeTabs) {
                                                openTab(Dest.Keep)
                                            } else if (app != null) {
                                                nav.navigate(KEEP_ROUTE) { launchSingleTop = true }
                                            }
                                        },
                                        laptopStatus = agentState.laptop,
                                        remoteConnected = remoteState.active,
                                        onRefreshLaptop = { agentVm?.refreshLaptop() },
                                        onOpenLaptopMonitor = {
                                            openLaptopSheetTick++
                                            openTab(Dest.Hermes)
                                        },
                                        onOpenRemoteLaptop = {
                                            val lap = agentState.laptop
                                            val url = lap.vncWsUrl
                                            val tok = lap.vncWsToken
                                            if (remoteState.active && app != null) {
                                                nav.navigate(REMOTE_LAPTOP_ROUTE) { launchSingleTop = true }
                                            } else if (lap.vncReady && url != null && tok != null && app != null) {
                                                LaptopRemoteService.start(context, url, tok, lap.hostname ?: "Laptop")
                                                nav.navigate(REMOTE_LAPTOP_ROUTE) { launchSingleTop = true }
                                            } else {
                                                openLaptopSheetTick++
                                                openTab(Dest.Hermes)
                                            }
                                        },
                                        onOpenDuit = { openTab(Dest.Duit) },
                                        heroStyle = HeroStyle.fromId(heroStyleId),
                                        heroCollapsed = heroCollapsedRingkasan,
                                        onToggleHero = settings?.let { st ->
                                            { scope.launch { st.setHeroCollapsed("ringkasan", !heroCollapsedRingkasan) } }
                                        },
                                        onOpenServer = {
                                            if (Dest.Server in activeTabs) {
                                                openTab(Dest.Server)
                                            } else if (settingsContent != null) {
                                                nav.navigate(SERVER_ROUTE) { launchSingleTop = true }
                                            }
                                        },
                                        displayName = displayName,
                                        onAskAgent = askAgent,
                                        layout = ringkasanLayout,
                                    ) { openTab(Dest.Tugas) }
                                }
                                Dest.Hermes -> if (agentVm != null) {
                                    AgentScreen(
                                        vm = agentVm,
                                        openLaptopSheetTick = openLaptopSheetTick,
                                        remoteConnected = remoteState.active,
                                        onOpenRemoteLaptop = { wsUrl, token, hostname ->
                                            if (!remoteState.active) {
                                                LaptopRemoteService.start(context, wsUrl, token, hostname)
                                            }
                                            nav.navigate(REMOTE_LAPTOP_ROUTE) { launchSingleTop = true }
                                        },
                                        onDisconnectRemoteLaptop = { LaptopRemoteService.stop(context) },
                                        onOpenSettings = if (hideAgentTopBar && settingsContent != null) {
                                            { nav.navigate(SETTINGS_ROUTE) { launchSingleTop = true } }
                                        } else {
                                            null
                                        },
                                        isStandalone = standaloneMode,
                                        hasGeminiKey = hasGeminiKey,
                                        onSaveGeminiKey = app?.let { a ->
                                            { key: String ->
                                                scope.launch {
                                                    val clean = key.trim()
                                                    if (clean.length >= 16) {
                                                        a.container.secrets.putGeminiKey(clean)
                                                        hasGeminiKey = true
                                                        geminiKeyTick++
                                                        agentVm.refreshAll()
                                                    }
                                                }
                                            }
                                        },
                                    )
                                } else {
                                    HermesScreenContent(HermesUi(), {}, {}, {}, {})
                                }
                                Dest.Keep -> if (app != null) {
                                    KeepScreen(
                                        keepViewModel(),
                                        onEditorOpenChanged = { keepEditorOpen = it },
                                        onAskAgent = askAgent,
                                    )
                                } else {
                                    PlaceholderScreen("Catatan")
                                }
                                Dest.Server -> if (app != null) {
                                    ServerScreen(serverViewModel(), serverStyle)
                                } else {
                                    PlaceholderScreen("Server")
                                }
                            }
                            }
                        }
                    }
                }
                if (app != null) {
                    val repo = app.container.duit
                    composable(TX_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            val tx = openTx
                            if (tx == null) {
                                LaunchedEffect(Unit) { nav.popBackStack() }
                            } else {
                                val vm: TransactionDetailViewModel = viewModel(
                                    key = "tx-${tx.id}",
                                    factory = viewModelFactory { initializer { TransactionDetailViewModel(repo, tx) } },
                                )
                                TransactionDetailScreen(vm) { nav.popBackStack() }
                            }
                        }
                    }
                    composable(REVIEW_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            ReviewScreen(viewModel(factory = viewModelFactory { initializer { ReviewViewModel(repo) } }))
                        }
                    }
                    composable(GOALS_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            GoalsScreen(repo)
                        }
                    }
                    composable(INVESTASI_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            InvestasiScreen(repo, entryDone) { entryTab = it }
                        }
                    }
                    composable(ARSIP_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            val vm = arsipViewModel()
                            val scan = rememberScanFlow { vm.loadSummary() }
                            ArsipScreen(
                                vm = vm,
                                onOpenFolder = { path -> nav.navigate("arsip/${Uri.encode(path)}") },
                                onScan = scan,
                            )
                        }
                    }
                    composable(KEEP_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            KeepScreen(
                                keepViewModel(),
                                onEditorOpenChanged = { keepEditorOpen = it },
                                onAskAgent = askAgent,
                            )
                        }
                    }
                    composable(REMOTE_LAPTOP_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            RemoteLaptopScreen(onClosed = { nav.popBackStack() })
                        }
                    }
                    composable("arsip/{folder}") { entry ->
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            val rawFolder = entry.arguments?.getString("folder").orEmpty()
                            val folder = Uri.decode(rawFolder)
                            val vm = arsipViewModel()
                            val scan = rememberScanFlow(initialFolderPath = folder) { vm.loadFolder(folder) }
                            ArsipFolderScreen(
                                vm = vm,
                                folder = folder,
                                onOpenDoc = { nav.navigate("arsip/doc/$it") },
                                onScan = scan,
                                onOpenFolder = { next -> nav.navigate("arsip/${Uri.encode(next)}") },
                                onNavigateBreadcrumb = { target ->
                                    if (target == null) {
                                        if (!nav.popBackStack(ARSIP_ROUTE, inclusive = false)) {
                                            nav.navigate(ARSIP_ROUTE) { launchSingleTop = true }
                                        }
                                    } else {
                                        nav.navigate("arsip/${Uri.encode(target)}") {
                                            popUpTo(ARSIP_ROUTE) { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    }
                                },
                            )
                        }
                    }
                    composable("arsip/doc/{id}") { entry ->
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            val docId = entry.arguments?.getString("id")?.toLongOrNull() ?: -1L
                            ScanViewerScreen(
                                vm = arsipViewModel(),
                                id = docId,
                                onDeleted = { nav.popBackStack() },
                                onAskAgent = askAgent,
                            )
                        }
                    }
                    composable("duit/category/{name}") { entry ->
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            CategoryDetailScreen(repo, entry.arguments?.getString("name").orEmpty()) {
                                openTx = it; nav.navigate(TX_ROUTE)
                            }
                        }
                    }
                }
                if (settingsContent != null) {
                    composable(SETTINGS_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            settingsContent(
                                { nav.popBackStack() },
                                { nav.navigate(SERVER_ROUTE) { launchSingleTop = true } },
                            )
                        }
                    }
                    composable(SERVER_ROUTE) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            val ctx = LocalContext.current
                            val serverVm: ServerViewModel = viewModel(
                                factory = viewModelFactory { initializer { ServerViewModel((ctx.applicationContext as PusatApp).container.server) } },
                            )
                            ServerScreen(serverVm, serverStyle)
                        }
                    }
                }
            }
                }
            }
        }
        val tab = entryTab
        if (tab != null && app != null) {
            val vm = remember(tab) { QuickEntryViewModel(app.container.duit) }
            QuickEntrySheet(vm, tab, onSaved = { entryDone++ }, onDismiss = { entryTab = null })
        }
        if (showOverflowSheet && overflowSlots.isNotEmpty()) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showOverflowSheet = false },
                sheetState = sheetState,
                containerColor = PusatColors.bgSurface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Lainnya",
                        style = MaterialTheme.typography.titleMedium,
                        color = PusatColors.textInk,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    overflowSlots.forEach { slot ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showOverflowSheet = false
                                    openSlot(slot)
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            NavSlotIcon(slot)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = slot.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = PusatColors.textInk,
                                )
                                val subtitle = when (slot) {
                                    is NavSlot.BuiltIn -> "Menu bawaan"
                                    is NavSlot.ExternalApp -> slot.packageName
                                    is NavSlot.ExternalUrl -> slot.url
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PusatColors.textMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun NavSlotIcon(slot: NavSlot) {
    when (slot) {
        is NavSlot.BuiltIn -> {
            val dest = Dest.fromModuleId(slot.moduleId)
            when (val ic = dest?.icon) {
                is DestIcon.Vector -> Icon(ic.imageVector, contentDescription = null)
                is DestIcon.Drawable -> Icon(
                    painter = painterResource(ic.resId),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                null -> Icon(Icons.Outlined.Apps, contentDescription = null)
            }
        }
        is NavSlot.ExternalApp -> Icon(Icons.Outlined.Apps, contentDescription = null)
        is NavSlot.ExternalUrl -> Icon(Icons.Outlined.Language, contentDescription = null)
    }
}

/** One TugasViewModel per activity, shared by the Tugas tab and Ringkasan. */
@Composable
fun tugasViewModel(): TugasViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory {
            initializer {
                TugasViewModel(app.container.tugas) {
                    app.container.appScope.launch { ReminderScheduler.refresh(app) }
                }
            }
        },
    )
}

@Composable
fun ringkasanViewModel(): RingkasanViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory { initializer { RingkasanViewModel(app.container.tugas, app.container.duit) } },
    )
}

@Composable
fun duitViewModel(): DuitViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory { initializer { DuitViewModel(app.container.duit) } },
    )
}

@Composable
fun hermesViewModel(): HermesViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory { initializer { HermesViewModel(app.container.hermes) } },
    )
}

@Composable
fun agentViewModel(): AgentViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory {
            initializer {
                AgentViewModel(
                    apiProvider = { app.container.api() },
                    credentialsProvider = { app.container.credentials() },
                    streamClient = app.container.agentStream,
                )
            }
        },
    )
}

@Composable
fun arsipViewModel(): ArsipViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory {
            initializer { ArsipViewModel({ app.container.api() }, app.container.database.pendingScanDao()) }
        },
    )
}

@Composable
fun keepViewModel(): KeepViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory {
            initializer { KeepViewModel(api = { app.container.api() }) }
        },
    )
}

@Composable
fun serverViewModel(): ServerViewModel {
    val app = LocalContext.current.applicationContext as PusatApp
    val owner = checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    return viewModel(
        viewModelStoreOwner = (LocalContext.current as? androidx.activity.ComponentActivity) ?: owner,
        factory = viewModelFactory {
            initializer { ServerViewModel(app.container.server) }
        },
    )
}
