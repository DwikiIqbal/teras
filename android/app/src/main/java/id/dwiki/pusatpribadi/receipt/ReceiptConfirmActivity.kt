package id.dwiki.pusatpribadi.receipt

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.AppContainer
import id.dwiki.pusatpribadi.PusatApp
import id.dwiki.pusatpribadi.data.remote.ReceiptParseOut
import id.dwiki.pusatpribadi.data.remote.ReceiptSaveIn
import id.dwiki.pusatpribadi.quickcard.parseAmountInput
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import id.dwiki.pusatpribadi.ui.theme.ThemeMode
import id.dwiki.pusatpribadi.ui.theme.resolveDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val RECEIPT_WALLETS = listOf(
    "ShopeePay", "BRImo", "DANA", "GoPay", "Jago", "JakOne", "LinkAja", "Yup", "Tunai",
    "Bibit", "Stockbit", "EmasDigi",
)
private val SPENDING_CATEGORIES = listOf(
    "Makan", "Kebutuhan", "Elektronik", "Transport", "Hiburan", "Kuliah", "Langganan", "Lainnya",
)
private val INCOME_CATEGORIES = listOf(
    "Gaji", "Kiriman", "Penjualan", "Pemasukan lain",
)

private sealed interface ReceiptUiState {
    data object Loading : ReceiptUiState
    data object NotReceipt : ReceiptUiState
    data class Error(val message: String, val canRetry: Boolean) : ReceiptUiState
    data class Confirm(val initial: ReceiptParseOut) : ReceiptUiState
    data class Saved(val deduplicated: Boolean) : ReceiptUiState
}

/**
 * Translucent 1-tap receipt confirmation card handling:
 * - B2 (`ACTION_SEND` image MIME type): downscales, calls `POST /v1/receipts/parse`, then displays the card.
 * - B1 (pre-parsed extras from [ScreenshotWatcher]): opens the 1-tap confirmation card directly.
 *
 * Saving only occurs when the user explicitly taps **Simpan** (`POST /v1/entries/receipt`).
 */
class ReceiptConfirmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preParsed = parseExtras(intent)
        val sharedUri = if (preParsed == null) extractSharedImageUri(intent) else null
        if (preParsed == null && sharedUri == null) {
            finish()
            return
        }

        val container = (application as PusatApp).container
        val reducedMotion = isReducedMotion(this)

        setContent {
            val modeId by remember { container.settings.themeMode }.collectAsState("system")
            PusatTheme(darkTheme = resolveDarkTheme(ThemeMode.fromId(modeId))) {
                ReceiptConfirmHost(
                    container = container,
                    preParsed = preParsed,
                    sharedUri = sharedUri,
                    reducedMotion = reducedMotion,
                    onClose = {
                        finish()
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, 0)
                    },
                )
            }
        }
    }

    private fun extractSharedImageUri(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        return streamUri ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }

    companion object {
        private const val EXTRA_PRE_PARSED = "id.dwiki.pusatpribadi.extra.RECEIPT_PRE_PARSED"
        private const val EXTRA_CONFIDENCE = "id.dwiki.pusatpribadi.extra.RECEIPT_CONFIDENCE"
        private const val EXTRA_WALLET = "id.dwiki.pusatpribadi.extra.RECEIPT_WALLET"
        private const val EXTRA_DIRECTION = "id.dwiki.pusatpribadi.extra.RECEIPT_DIRECTION"
        private const val EXTRA_KIND = "id.dwiki.pusatpribadi.extra.RECEIPT_KIND"
        private const val EXTRA_TARGET_WALLET = "id.dwiki.pusatpribadi.extra.RECEIPT_TARGET_WALLET"
        private const val EXTRA_AMOUNT_IDR = "id.dwiki.pusatpribadi.extra.RECEIPT_AMOUNT_IDR"
        private const val EXTRA_COUNTERPARTY = "id.dwiki.pusatpribadi.extra.RECEIPT_COUNTERPARTY"
        private const val EXTRA_OCCURRED_AT = "id.dwiki.pusatpribadi.extra.RECEIPT_OCCURRED_AT"
        private const val EXTRA_CATEGORY = "id.dwiki.pusatpribadi.extra.RECEIPT_CATEGORY"

        fun intentForParsed(context: Context, parsed: ReceiptParseOut): Intent =
            Intent(context, ReceiptConfirmActivity::class.java).apply {
                putExtra(EXTRA_PRE_PARSED, true)
                putExtra(EXTRA_CONFIDENCE, parsed.confidence)
                parsed.wallet?.let { putExtra(EXTRA_WALLET, it) }
                putExtra(EXTRA_DIRECTION, parsed.direction)
                putExtra(EXTRA_KIND, parsed.kind)
                parsed.targetWallet?.let { putExtra(EXTRA_TARGET_WALLET, it) }
                parsed.amountIdr?.let { putExtra(EXTRA_AMOUNT_IDR, it) }
                parsed.counterparty?.let { putExtra(EXTRA_COUNTERPARTY, it) }
                parsed.occurredAt?.let { putExtra(EXTRA_OCCURRED_AT, it) }
                parsed.suggestedCategory?.let { putExtra(EXTRA_CATEGORY, it) }
            }

        internal fun parseExtras(intent: Intent?): ReceiptParseOut? {
            if (intent?.getBooleanExtra(EXTRA_PRE_PARSED, false) != true) return null
            val amount = if (intent.hasExtra(EXTRA_AMOUNT_IDR)) {
                intent.getLongExtra(EXTRA_AMOUNT_IDR, -1L).takeIf { it > 0L }
            } else {
                null
            }
            return ReceiptParseOut(
                isReceipt = true,
                confidence = intent.getStringExtra(EXTRA_CONFIDENCE) ?: "medium",
                wallet = intent.getStringExtra(EXTRA_WALLET),
                direction = intent.getStringExtra(EXTRA_DIRECTION) ?: "out",
                kind = intent.getStringExtra(EXTRA_KIND) ?: "spending",
                targetWallet = intent.getStringExtra(EXTRA_TARGET_WALLET),
                amountIdr = amount,
                counterparty = intent.getStringExtra(EXTRA_COUNTERPARTY),
                occurredAt = intent.getStringExtra(EXTRA_OCCURRED_AT),
                suggestedCategory = intent.getStringExtra(EXTRA_CATEGORY),
            )
        }

        private fun isReducedMotion(context: Context): Boolean = try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }
}

@Composable
private fun ReceiptConfirmHost(
    container: AppContainer,
    preParsed: ReceiptParseOut?,
    sharedUri: Uri?,
    reducedMotion: Boolean,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(reducedMotion) }
    var retryTick by remember { mutableIntStateOf(0) }
    var uiState by remember {
        mutableStateOf<ReceiptUiState>(
            if (preParsed != null) ReceiptUiState.Confirm(preParsed) else ReceiptUiState.Loading,
        )
    }

    LaunchedEffect(Unit) {
        if (!reducedMotion) visible = true
    }

    fun dismissSmooth() {
        if (reducedMotion) {
            onClose()
        } else {
            scope.launch {
                visible = false
                delay(170L)
                onClose()
            }
        }
    }

    val activityContext = LocalContext.current

    // B2 Share flow: downscale and parse via server
    LaunchedEffect(sharedUri, retryTick) {
        if (sharedUri == null) return@LaunchedEffect
        uiState = ReceiptUiState.Loading
        uiState = withContext(Dispatchers.IO) {
            val api = container.api()
                ?: return@withContext ReceiptUiState.Error("Server belum diatur di Pengaturan.", canRetry = false)
            val jpeg = ReceiptDownscaler.downscaleToJpeg(activityContext.contentResolver, sharedUri)
                ?: return@withContext ReceiptUiState.Error("Gambar struk tidak bisa dibaca dari aplikasi pengirim.", canRetry = false)
            try {
                val parsed = api.parseReceipt(ReceiptDownscaler.toMultipartPart(jpeg))
                if (parsed.isReceipt) {
                    ReceiptUiState.Confirm(parsed)
                } else {
                    ReceiptUiState.NotReceipt
                }
            } catch (e: Exception) {
                android.util.Log.w("ReceiptConfirm", "parseReceipt failed", e)
                val hint = e.javaClass.simpleName
                ReceiptUiState.Error("Gagal membaca struk ($hint). Cek koneksi Tailscale lalu coba lagi.", canRetry = true)
            }
        }
    }

    // Auto-close shortly after saving
    LaunchedEffect(uiState) {
        if (uiState is ReceiptUiState.Saved) {
            delay(if (reducedMotion) 450L else 850L)
            dismissSmooth()
        }
    }

    val backdropEnter = if (reducedMotion) EnterTransition.None else fadeIn(tween(180))
    val backdropExit = if (reducedMotion) ExitTransition.None else fadeOut(tween(150))
    val cardEnter = if (reducedMotion) {
        EnterTransition.None
    } else {
        slideInVertically(
            animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
            initialOffsetY = { it / 2 },
        ) + fadeIn(tween(180))
    }
    val cardExit = if (reducedMotion) {
        ExitTransition.None
    } else {
        slideOutVertically(
            animationSpec = tween(150),
            targetOffsetY = { it / 2 },
        ) + fadeOut(tween(150))
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = backdropEnter,
            exit = backdropExit,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .clickable(remember { MutableInteractionSource() }, null) { dismissSmooth() },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = cardEnter,
                exit = cardExit,
            ) {
                val cardModifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .background(PusatColors.bgSurface, RoundedCornerShape(28.dp))
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .let { base ->
                        if (reducedMotion) base else base.animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 420f,
                            ),
                        )
                    }
                    .padding(22.dp)

                Box(modifier = cardModifier) {
                    AnimatedContent(
                        targetState = uiState,
                        transitionSpec = {
                            if (reducedMotion) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                (fadeIn(tween(160)) + slideInVertically(tween(180)) { IntOffset(0, it / 8).y })
                                    .togetherWith(fadeOut(tween(120)))
                            }
                        },
                        label = "receipt_state",
                    ) { state ->
                        when (state) {
                            ReceiptUiState.Loading -> LoadingCard(onDismiss = { dismissSmooth() })
                            ReceiptUiState.NotReceipt -> NotReceiptCard(
                                onManual = {
                                    uiState = ReceiptUiState.Confirm(
                                        ReceiptParseOut(
                                            isReceipt = true,
                                            confidence = "low",
                                            wallet = "ShopeePay",
                                            direction = "out",
                                            kind = "spending",
                                        ),
                                    )
                                },
                                onDismiss = { dismissSmooth() },
                            )
                            is ReceiptUiState.Error -> ErrorCard(
                                message = state.message,
                                canRetry = state.canRetry,
                                onRetry = { retryTick++ },
                                onDismiss = { dismissSmooth() },
                            )
                            is ReceiptUiState.Confirm -> ConfirmReceiptForm(
                                initial = state.initial,
                                container = container,
                                onSaved = { dedup -> uiState = ReceiptUiState.Saved(dedup) },
                                onDismiss = { dismissSmooth() },
                            )
                            is ReceiptUiState.Saved -> SavedCard(deduplicated = state.deduplicated)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingCard(onDismiss: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle("Membaca struk…")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Tutup", color = PusatColors.textMuted) }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.5.dp,
                color = PusatColors.orangeDeep,
            )
            BodyText("Mengekstrak nominal, merchant, dan dompet dari gambar.")
        }
    }
}

@Composable
private fun NotReceiptCard(onManual: () -> Unit, onDismiss: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CardTitle("Bukan struk transaksi")
        BodyText("Gambar ini tidak terlihat seperti bukti pembayaran atau transfer.")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onManual,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PusatColors.orangeDeep),
            ) {
                Text("Catat manual")
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PusatColors.bgSunken,
                    contentColor = PusatColors.textInk,
                ),
            ) {
                Text("Tutup")
            }
        }
    }
}

@Composable
private fun ErrorCard(
    message: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CardTitle("Gagal membaca struk")
        Text(message, style = MaterialTheme.typography.bodyMedium, color = PusatColors.statusAlert)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (canRetry) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PusatColors.orangeDeep,
                        contentColor = PusatColors.bgSurface,
                    ),
                ) {
                    Text("Coba lagi")
                }
            }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PusatColors.textMuted),
            ) {
                Text("Tutup")
            }
        }
    }
}

@Composable
private fun SavedCard(deduplicated: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (deduplicated) "Sudah tercatat sebelumnya" else "Transaksi tersimpan",
            style = MaterialTheme.typography.titleMedium,
            color = PusatColors.statusOk,
        )
        BodyText(
            if (deduplicated) {
                "Struk cocok dengan transaksi yang sudah ada, duplikat dicegah."
            } else {
                "Masuk ke catatan Duit kamu."
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfirmReceiptForm(
    initial: ReceiptParseOut,
    container: AppContainer,
    onSaved: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var kind by remember(initial) { mutableStateOf(initial.kind.ifBlank { "spending" }) }
    var direction by remember(initial) {
        mutableStateOf(
            when (initial.kind) {
                "income" -> "in"
                "transfer" -> initial.direction.ifBlank { "out" }
                else -> "out"
            },
        )
    }
    var wallet by remember(initial) { mutableStateOf(initial.wallet ?: "ShopeePay") }
    var targetWallet by remember(initial) { mutableStateOf(initial.targetWallet) }
    var amountText by remember(initial) { mutableStateOf(initial.amountIdr?.toString().orEmpty()) }
    var counterparty by remember(initial) { mutableStateOf(initial.counterparty.orEmpty()) }
    var category by remember(initial) { mutableStateOf(initial.suggestedCategory) }
    var note by remember(initial) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    val parsedAmount = parseAmountInput(amountText)
    val categories = if (kind == "income") INCOME_CATEGORIES else SPENDING_CATEGORIES
    val ready = parsedAmount != null && parsedAmount > 0L && wallet.isNotBlank() && !saving

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                CardTitle("Konfirmasi struk")
                if (parsedAmount != null) {
                    Text(
                        text = formatRupiah(parsedAmount),
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (kind == "income") PusatColors.statusOk else PusatColors.textInk,
                    )
                }
            }
            TextButton(onClick = onDismiss) { Text("✕", color = PusatColors.textMuted) }
        }

        // Kind selector
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "spending" to "Pengeluaran",
                "income" to "Pemasukan",
                "transfer" to "Transfer",
            ).forEach { (k, label) ->
                FilterChip(
                    selected = kind == k,
                    onClick = {
                        kind = k
                        direction = if (k == "income") "in" else "out"
                        if (k == "transfer") {
                            category = null
                        } else if (category != null && category !in (if (k == "income") INCOME_CATEGORIES else SPENDING_CATEGORIES)) {
                            category = null
                        }
                    },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PusatColors.orangeTint,
                        selectedLabelColor = PusatColors.orangeDeep,
                    ),
                )
            }
        }

        PusatTextField(
            value = amountText,
            onValueChange = { amountText = it; saveError = null },
            label = "Nominal (Rp)",
            placeholder = "25000",
            keyboardType = KeyboardType.Text,
            enabled = !saving,
        )

        PusatTextField(
            value = counterparty,
            onValueChange = { counterparty = it },
            label = "Merchant / Keterangan",
            placeholder = "Nama toko atau penerima",
            enabled = !saving,
        )

        Text("Dompet", style = MaterialTheme.typography.labelMedium, color = PusatColors.textMuted)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            RECEIPT_WALLETS.forEach { w ->
                FilterChip(
                    selected = wallet == w,
                    onClick = {
                        wallet = w
                        if (targetWallet == w) targetWallet = null
                    },
                    label = { Text(w) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PusatColors.orangeTint,
                        selectedLabelColor = PusatColors.orangeDeep,
                    ),
                )
            }
        }

        if (kind == "transfer") {
            Text("Dompet tujuan", style = MaterialTheme.typography.labelMedium, color = PusatColors.textMuted)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RECEIPT_WALLETS.filter { it != wallet }.forEach { w ->
                    FilterChip(
                        selected = targetWallet == w,
                        onClick = { targetWallet = if (targetWallet == w) null else w },
                        label = { Text("ke $w") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PusatColors.orangeTint,
                            selectedLabelColor = PusatColors.orangeDeep,
                        ),
                    )
                }
            }
        } else {
            Text("Kategori", style = MaterialTheme.typography.labelMedium, color = PusatColors.textMuted)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                categories.forEach { c ->
                    FilterChip(
                        selected = category == c,
                        onClick = { category = if (category == c) null else c },
                        label = { Text(c) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = PusatColors.orangeTint,
                            selectedLabelColor = PusatColors.orangeDeep,
                        ),
                    )
                }
            }
        }

        PusatTextField(
            value = note,
            onValueChange = { note = it },
            label = "Catatan (opsional)",
            placeholder = "Tambahan singkat",
            enabled = !saving,
        )

        saveError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = PusatColors.statusAlert)
        }

        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onDismiss,
                enabled = !saving,
            ) {
                Text("Abaikan", color = PusatColors.textMuted)
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    val amount = parsedAmount ?: return@Button
                    saving = true
                    saveError = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            val api = container.api()
                                ?: return@withContext Result.failure<Boolean>(IllegalStateException("Server belum diatur."))
                            runCatching {
                                val resp = api.saveReceiptEntry(
                                    ReceiptSaveIn(
                                        wallet = wallet,
                                        direction = direction,
                                        kind = kind,
                                        targetWallet = if (kind == "transfer") targetWallet else null,
                                        amountIdr = amount,
                                        counterparty = counterparty.trim().ifBlank { null },
                                        category = if (kind != "transfer") category else null,
                                        occurredAt = initial.occurredAt,
                                        note = note.trim().ifBlank { null },
                                    ),
                                )
                                resp.deduplicated
                            }
                        }
                        saving = false
                        result.onSuccess { dedup -> onSaved(dedup) }
                            .onFailure { saveError = it.message ?: "Gagal menyimpan transaksi." }
                    }
                },
                enabled = ready,
                modifier = Modifier.heightIn(min = 46.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PusatColors.orangeDeep,
                    contentColor = PusatColors.bgSurface,
                ),
            ) {
                Text(if (saving) "Menyimpan…" else "Simpan")
            }
        }
    }
}
