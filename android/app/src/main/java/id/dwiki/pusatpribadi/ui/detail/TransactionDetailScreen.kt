package id.dwiki.pusatpribadi.ui.detail

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.PusatCard
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.common.SecondaryButton
import id.dwiki.pusatpribadi.ui.components.Chip
import id.dwiki.pusatpribadi.ui.components.ChoiceChip
import id.dwiki.pusatpribadi.ui.components.LocalReducedMotion
import id.dwiki.pusatpribadi.ui.components.RotatingChevron
import id.dwiki.pusatpribadi.ui.components.Segmented
import id.dwiki.pusatpribadi.ui.components.formatRupiah
import id.dwiki.pusatpribadi.ui.components.sharedCardBounds
import id.dwiki.pusatpribadi.ui.components.timeLabel
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

private val JAKARTA: ZoneId = ZoneId.of("Asia/Jakarta")

private val KIND_LABEL = mapOf(
    "spending" to "Pengeluaran",
    "income" to "Pemasukan",
    "transfer" to "Pindah dompet",
    "investment" to "Investasi",
    "adjustment" to "Penyesuaian saldo",
)

fun dateLabel(iso: String): String = runCatching {
    val d = Instant.parse(iso).atZone(JAKARTA).toLocalDate()
    "${d.dayOfMonth} ${id.dwiki.pusatpribadi.ui.duit.MONTH_NAMES[d.monthValue - 1]} ${d.year}"
}.getOrDefault("")

private fun formatLocalDate(d: LocalDate): String =
    "${d.dayOfMonth} ${id.dwiki.pusatpribadi.ui.duit.MONTH_NAMES[d.monthValue - 1]} ${d.year}"

private fun formatLocalTime(hour: Int, minute: Int): String =
    String.format(Locale.US, "%02d:%02d WIB", hour, minute)

private fun parseJakartaDateTime(iso: String): ZonedDateTime = runCatching {
    Instant.parse(iso).atZone(JAKARTA)
}.getOrElse { ZonedDateTime.now(JAKARTA) }

@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

private object ThousandSeparatorTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val formatted = formatDigitsWithDots(raw)
        val origToTrans = IntArray(raw.length + 1)
        val transToOrig = IntArray(formatted.length + 1)
        var oi = 0
        for (ti in formatted.indices) {
            transToOrig[ti] = oi
            if (formatted[ti] != '.') {
                if (oi < raw.length) {
                    origToTrans[oi] = ti
                    oi++
                }
            }
        }
        while (oi <= raw.length) {
            origToTrans[oi] = formatted.length
            oi++
        }
        transToOrig[formatted.length] = raw.length
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, raw.length)]

            override fun transformedToOriginal(offset: Int): Int =
                transToOrig[offset.coerceIn(0, formatted.length)]
        }
        return TransformedText(AnnotatedString(formatted), mapping)
    }
}

@Composable
private fun RupiahField(
    digits: String,
    onDigitsChange: (String) -> Unit,
    label: String,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = digits,
        onValueChange = { raw ->
            val clean = raw.filter { it.isDigit() }
            val normalized = if (clean.isEmpty()) "" else clean.trimStart('0').ifEmpty { "0" }
            if (normalized.length <= 15) onDigitsChange(normalized)
        },
        enabled = enabled,
        label = { Text(label) },
        prefix = { Text("Rp", color = PusatColors.textMuted) },
        singleLine = true,
        visualTransformation = ThousandSeparatorTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PusatColors.orangeDeep,
            unfocusedBorderColor = PusatColors.lineSoft,
            focusedLabelColor = PusatColors.orangeDeep,
            unfocusedLabelColor = PusatColors.textMuted,
            focusedTextColor = PusatColors.textInk,
            unfocusedTextColor = PusatColors.textInk,
            cursorColor = PusatColors.orangeDeep,
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailScreen(vm: TransactionDetailViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reducedMotion = LocalReducedMotion.current || rememberReducedMotion()
    var marking by rememberSaveable { mutableStateOf(false) }
    var pickingWallet by rememberSaveable { mutableStateOf(false) }
    var editExpanded by rememberSaveable { mutableStateOf(false) }
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }

    val tx = ui.tx
    val initialDt = remember(tx.occurredAt) { parseJakartaDateTime(tx.occurredAt) }

    var amountDigits by remember(tx.id) { mutableStateOf(tx.amountIdr.toString()) }
    var toAmountDigits by remember(tx.id) { mutableStateOf((tx.toAmountIdr ?: tx.amountIdr).toString()) }
    var counterparty by remember(tx.id) { mutableStateOf(tx.counterparty.orEmpty()) }
    var wallet by remember(tx.id) { mutableStateOf(tx.wallet) }
    var otherWallet by remember(tx.id) { mutableStateOf(tx.toWallet) }
    var direction by remember(tx.id) { mutableStateOf(tx.direction) }
    var editDate by remember(tx.id) { mutableStateOf(initialDt.toLocalDate()) }
    var editHour by remember(tx.id) { mutableIntStateOf(initialDt.hour) }
    var editMinute by remember(tx.id) { mutableIntStateOf(initialDt.minute) }
    var note by remember(tx.id) { mutableStateOf(tx.note.orEmpty()) }

    LaunchedEffect(tx) {
        val dt = parseJakartaDateTime(tx.occurredAt)
        amountDigits = tx.amountIdr.toString()
        toAmountDigits = (tx.toAmountIdr ?: tx.amountIdr).toString()
        counterparty = tx.counterparty.orEmpty()
        wallet = tx.wallet
        otherWallet = tx.toWallet
        direction = tx.direction
        editDate = dt.toLocalDate()
        editHour = dt.hour
        editMinute = dt.minute
        note = tx.note.orEmpty()
    }
    LaunchedEffect(ui.deleted) { if (ui.deleted) onBack() }
    LaunchedEffect(tx.kind, ui.isEditable) { if (ui.isEditable) vm.loadOptions() }

    val walletOptions = remember(ui.wallets, tx.wallet, tx.toWallet) {
        (ui.wallets.ifEmpty { id.dwiki.pusatpribadi.quickcard.OWN_WALLETS } + listOfNotNull(tx.wallet, tx.toWallet)).distinct()
    }
    val categoryOptions = remember(ui.categories) {
        ui.categories.ifEmpty { CATEGORY_NAMES }
    }

    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            PusatCard(modifier = Modifier.sharedCardBounds("tx-card-${tx.id}")) {
                if (isSiluet) {
                    val (icon, wellBg, wellTint) = when (tx.kind) {
                        "income" -> Triple(Icons.Outlined.ArrowDownward, PusatColors.statusOkTint, PusatColors.statusOk)
                        "transfer" -> Triple(Icons.Outlined.SwapHoriz, PusatColors.bgSunken, PusatColors.textMuted)
                        "investment" -> Triple(Icons.AutoMirrored.Outlined.TrendingUp, PusatColors.orangeTint, PusatColors.orangeDeep)
                        else -> Triple(Icons.Outlined.ArrowUpward, PusatColors.orangeTint, PusatColors.orangeDeep)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).background(wellBg, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, tint = wellTint, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(tx.counterparty ?: tx.wallet, style = MaterialTheme.typography.titleLarge, color = PusatColors.textInk, modifier = Modifier.weight(1f))
                    }
                } else {
                    Text(tx.counterparty ?: tx.wallet, style = MaterialTheme.typography.titleLarge, color = PusatColors.textInk)
                }
                Text(
                    signedAmount(tx),
                    style = MaterialTheme.typography.displaySmall,
                    color = if (isSiluet && tx.kind == "income") PusatColors.statusOk else PusatColors.textInk,
                )
                val where = tx.toWallet?.let { "${tx.wallet} → $it" } ?: tx.wallet
                BodyText("$where · ${dateLabel(tx.occurredAt)} · ${timeLabel(tx.occurredAt)}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(KIND_LABEL[tx.kind] ?: tx.kind, PusatColors.bgSunken, PusatColors.textMuted)
                    tx.investmentType?.let { t ->
                        Chip(INVESTMENT_CHOICES.firstOrNull { it.first == t }?.second ?: t, PusatColors.orangeTint, PusatColors.orangeDeep)
                    }
                    if (tx.goalId != null) Chip("Setoran goal", PusatColors.statusOkTint, PusatColors.statusOk)
                }
                tx.note?.let { BodyText(it) }
            }
        }

        if (ui.isAdjustment) {
            item {
                PusatCard {
                    CardTitle("Penyesuaian saldo otomatis")
                    BodyText(
                        "Transaksi penyesuaian saldo bersifat hanya-baca dan tidak bisa diedit di sini. " +
                            "Untuk mengubah saldo dompet, gunakan kartu Aset di tab Duit."
                    )
                }
            }
        } else {
            item {
                PusatCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { editExpanded = !editExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            CardTitle("Edit transaksi")
                            BodyText("Nominal, merchant, dompet, tanggal & waktu")
                        }
                        RotatingChevron(expanded = editExpanded, contentDescription = "Buka form edit")
                    }
                    AnimatedVisibility(
                        visible = editExpanded,
                        enter = if (reducedMotion) EnterTransition.None else {
                            expandVertically(tween(220, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) +
                                fadeIn(tween(180, delayMillis = 30, easing = FastOutSlowInEasing))
                        },
                        exit = if (reducedMotion) ExitTransition.None else {
                            shrinkVertically(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                                fadeOut(tween(140, easing = FastOutSlowInEasing))
                        },
                    ) {
                        Column(
                            Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RupiahField(
                                digits = amountDigits,
                                onDigitsChange = { amountDigits = it; vm.clearMessage() },
                                label = if (tx.kind == "transfer") "Nominal kirim (Rp)" else "Nominal (Rp)",
                                enabled = !ui.busy,
                            )
                            if (tx.kind == "transfer" && tx.toWallet != null) {
                                RupiahField(
                                    digits = toAmountDigits,
                                    onDigitsChange = { toAmountDigits = it; vm.clearMessage() },
                                    label = "Nominal diterima (Rp)",
                                    enabled = !ui.busy,
                                )
                            }
                            PusatTextField(
                                value = counterparty,
                                onValueChange = { counterparty = it; vm.clearMessage() },
                                label = "Nama / Merchant",
                                placeholder = "Contoh: Warung Padang",
                                enabled = !ui.busy,
                            )
                            if (tx.kind == "spending" || tx.kind == "income") {
                                Text("Jenis", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                                Segmented(
                                    options = listOf("out" to "Pengeluaran", "in" to "Pemasukan"),
                                    selected = direction,
                                    onSelect = { direction = it; vm.clearMessage() },
                                )
                            }
                            Text(
                                if (tx.kind == "transfer") "Dompet asal" else "Dompet",
                                style = MaterialTheme.typography.labelLarge,
                                color = PusatColors.textMuted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                walletOptions.forEach { w ->
                                    ChoiceChip(
                                        text = w,
                                        on = w == wallet,
                                        onClick = {
                                            wallet = w
                                            if (otherWallet == w) otherWallet = null
                                            vm.clearMessage()
                                        },
                                        enabled = !ui.busy,
                                    )
                                }
                            }
                            if (tx.kind == "transfer") {
                                Text("Dompet tujuan", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    walletOptions.forEach { w ->
                                        ChoiceChip(
                                            text = w,
                                            on = w == otherWallet,
                                            onClick = { otherWallet = w; vm.clearMessage() },
                                            enabled = !ui.busy && w != wallet,
                                        )
                                    }
                                }
                            }
                            Text("Tanggal & Waktu", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ChoiceChip(
                                    text = formatLocalDate(editDate),
                                    on = false,
                                    onClick = { pickingDate = true },
                                    enabled = !ui.busy,
                                )
                                ChoiceChip(
                                    text = formatLocalTime(editHour, editMinute),
                                    on = false,
                                    onClick = { pickingTime = true },
                                    enabled = !ui.busy,
                                )
                            }
                            PusatTextField(
                                value = note,
                                onValueChange = { note = it; vm.clearMessage() },
                                label = "Catatan",
                                placeholder = "Catatan opsional",
                                enabled = !ui.busy,
                            )
                            val dtChanged = editDate != initialDt.toLocalDate() ||
                                editHour != initialDt.hour ||
                                editMinute != initialDt.minute
                            val newOccurredAt = if (dtChanged) {
                                ZonedDateTime.of(editDate, LocalTime.of(editHour, editMinute), JAKARTA).toInstant().toString()
                            } else {
                                null
                            }
                            ui.message?.let { msg ->
                                val isError = msg == INVALID_AMOUNT || msg == SAME_WALLET_ERROR || msg == ADJUSTMENT_READ_ONLY
                                Text(
                                    msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isError) PusatColors.statusAlert else PusatColors.textMuted,
                                )
                            }
                            PrimaryButton(
                                text = "Simpan perubahan",
                                enabled = !ui.busy,
                                onClick = {
                                    val parsedAmount = parseRupiahDigits(amountDigits)
                                    val parsedToAmount = if (tx.kind == "transfer" && tx.toWallet != null) {
                                        parseRupiahDigits(toAmountDigits)
                                    } else {
                                        null
                                    }
                                    vm.saveEdits(
                                        amountIdr = parsedAmount,
                                        toAmountIdr = parsedToAmount,
                                        counterparty = counterparty,
                                        wallet = wallet,
                                        otherWallet = if (tx.kind == "transfer") otherWallet else null,
                                        direction = if (tx.kind == "spending" || tx.kind == "income") direction else null,
                                        occurredAt = newOccurredAt,
                                        note = note,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (tx.kind == "spending" || tx.kind == "income") {
                item {
                    PusatCard {
                        CardTitle("Kategori")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            categoryOptions.forEach { c ->
                                val on = c == tx.category
                                Chip(
                                    c,
                                    if (on) PusatColors.orangeMain else PusatColors.bgSunken,
                                    if (on) MaterialTheme.colorScheme.onSecondary else PusatColors.textInk,
                                    Modifier.clickable(enabled = !ui.busy && !on) { vm.setCategory(c) },
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            BodyText("Ingat untuk merchant ini", muted = false)
                            Spacer(Modifier.weight(1f))
                            Switch(checked = ui.remember, onCheckedChange = vm::setRemember)
                        }
                        SecondaryButton(
                            "Terapkan juga ke transaksi lama",
                            onClick = vm::applyToPast,
                            enabled = !ui.busy && tx.category != null,
                        )
                    }
                }
            }

            item {
                PusatCard {
                    SecondaryButton("Tandai sebagai", onClick = { vm.loadGoals(); marking = true }, enabled = !ui.busy)
                    if (tx.goalId != null) SecondaryButton("Lepas dari goal", onClick = vm::unlinkGoal, enabled = !ui.busy)
                    if (ui.canDelete) SecondaryButton("Hapus transaksi", onClick = vm::delete, enabled = !ui.busy)
                    ui.message?.let { msg ->
                        val isError = msg == INVALID_AMOUNT || msg == SAME_WALLET_ERROR || msg == ADJUSTMENT_READ_ONLY
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isError) PusatColors.statusAlert else PusatColors.textMuted,
                        )
                    }
                }
            }
        }
    }

    if (pickingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = editDate.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        editDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    pickingDate = false
                }) { Text("Pilih") }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text("Batal") }
            },
        ) {
            DatePicker(state)
        }
    }

    if (pickingTime) {
        val timeState = rememberTimePickerState(
            initialHour = editHour,
            initialMinute = editMinute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            containerColor = PusatColors.bgSurface,
            title = { CardTitle("Pilih waktu") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    editHour = timeState.hour
                    editMinute = timeState.minute
                    pickingTime = false
                }) { Text("Pilih") }
            },
            dismissButton = {
                TextButton(onClick = { pickingTime = false }) { Text("Batal") }
            },
        )
    }

    if (marking && ui.isEditable) {
        ModalBottomSheet(onDismissRequest = { marking = false }, containerColor = PusatColors.bgSurface) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                CardTitle("Tandai sebagai")
                @Composable
                fun Option(label: String, action: () -> Unit) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = PusatColors.textInk,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { action(); marking = false }
                            .padding(vertical = 12.dp),
                    )
                }
                if (tx.direction == "out") Option("Pengeluaran") { vm.markKind("spending") }
                else Option("Pemasukan") { vm.markKind("income") }
                Text(
                    if (tx.direction == "out") "Pindah dompet — ke…" else "Pindah dompet — dari…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = PusatColors.textInk,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { pickingWallet = true; marking = false }
                        .padding(vertical = 12.dp),
                )
                HorizontalDivider(color = PusatColors.lineSoft)
                BodyText("Investasi")
                INVESTMENT_CHOICES.forEach { (type, label) -> Option(label) { vm.markInvestment(type) } }
                HorizontalDivider(color = PusatColors.lineSoft)
                BodyText("Setor ke goal…")
                if (ui.goals.isEmpty()) BodyText("Belum ada target nabung.")
                ui.goals.forEach { g -> Option(g.name) { vm.linkGoal(g.id) } }
            }
        }
    }

    if (pickingWallet && ui.isEditable) {
        ModalBottomSheet(onDismissRequest = { pickingWallet = false }, containerColor = PusatColors.bgSurface) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                CardTitle(if (tx.direction == "out") "Pindah dari ${tx.wallet} ke…" else "Masuk ke ${tx.wallet} dari…")
                walletOptions.filter { it != tx.wallet }.forEach { w ->
                    Text(
                        w,
                        style = MaterialTheme.typography.bodyLarge,
                        color = PusatColors.textInk,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.markTransfer(w); pickingWallet = false }
                            .padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

private fun signedAmount(tx: TransactionDto): String = when {
    tx.kind == "transfer" -> formatRupiah(tx.amountIdr)
    tx.direction == "in" -> "+" + formatRupiah(tx.amountIdr)
    else -> formatRupiah(-tx.amountIdr)
}
