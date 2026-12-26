package id.dwiki.pusatpribadi.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.dwiki.pusatpribadi.ui.common.BodyText
import id.dwiki.pusatpribadi.ui.common.CardTitle
import id.dwiki.pusatpribadi.ui.common.PrimaryButton
import id.dwiki.pusatpribadi.ui.common.PusatTextField
import id.dwiki.pusatpribadi.ui.components.ChoiceChip
import id.dwiki.pusatpribadi.ui.components.Segmented
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Keluar/Masuk/Transfer are the main switch; Bibit, Reptil and Setor goal sit under "Lainnya". */
enum class EntryTab(val label: String) {
    Keluar("Pengeluaran"), Masuk("Pemasukan"), Transfer("Transfer"), Bibit("Bibit"), Reptil("Reptil"), Goal("Setor goal"),
}

private val MAIN = listOf(EntryTab.Keluar, EntryTab.Masuk, EntryTab.Transfer)
private val OTHER = listOf(EntryTab.Bibit, EntryTab.Reptil, EntryTab.Goal)
private val REPTILE_TYPES = listOf("reptile_cash_capital" to "Modal", "reptile_cash_profit" to "Bagi hasil", "reptile_stock" to "Nilai stok")
private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("id"))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(items: List<String>, selected: String?, tag: String = "", disabled: String? = null, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { name ->
            ChoiceChip(name, name == selected, { onPick(name) },
                Modifier.testTag(if (tag.isEmpty()) "chip-$name" else "$tag-$name"), enabled = name != disabled)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateChips(date: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val yesterday = today.minusDays(1)
    val custom = date != today && date != yesterday
    Chips(listOf("Hari ini", "Kemarin", if (custom) date.format(SHORT_DATE) else "Pilih…"),
        when (date) { today -> "Hari ini"; yesterday -> "Kemarin"; else -> date.format(SHORT_DATE) }) {
        when (it) {
            "Hari ini" -> onPick(today)
            "Kemarin" -> onPick(yesterday)
            else -> picking = true
        }
    }
    if (picking) {
        val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)
            })
        DatePickerDialog(onDismissRequest = { picking = false }, confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                picking = false
            }) { Text("Pilih") }
        }, dismissButton = { TextButton(onClick = { picking = false }) { Text("Batal") } }) { DatePicker(state) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickEntrySheet(
    vm: QuickEntryViewModel,
    start: EntryTab = EntryTab.Keluar,
    onSaved: () -> Unit,
    onDismiss: () -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PusatColors.bgSurface) {
        QuickEntryContent(vm, start, onSaved, onDismiss, today)
    }
}

/** The sheet's body, separate so tests can drive it without the bottom-sheet window. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickEntryContent(
    vm: QuickEntryViewModel,
    start: EntryTab = EntryTab.Keluar,
    onSaved: () -> Unit = {},
    onDismiss: () -> Unit = {},
    today: LocalDate = LocalDate.now(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(start) }
    var quick by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var wallet by rememberSaveable { mutableStateOf("Tunai") }
    var toWallet by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var date by rememberSaveable { mutableStateOf(today) }
    var reptile by rememberSaveable { mutableStateOf(REPTILE_TYPES[0].first) }
    var goalId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { vm.loadGoals(); vm.loadOptions() }
    LaunchedEffect(ui.saved) { if (ui.saved) { onSaved(); onDismiss() } }
    fun pick(t: EntryTab) { if (t != tab) category = null; tab = t; vm.clearMessage(); vm.clearSuggestions() }
    val when_ = date.takeIf { it != today }

    run {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CardTitle("Catat")
            Segmented(MAIN.map { it to it.label }, if (tab in MAIN) tab else EntryTab.Keluar, ::pick,
                Modifier.testTag("catat-switch"))
            when (tab) {
                EntryTab.Keluar, EntryTab.Masuk -> {
                    val income = tab == EntryTab.Masuk
                    PusatTextField(amount, { amount = it; vm.clearMessage() }, "Nominal", if (income) "500rb" else "25rb",
                        keyboardType = KeyboardType.Text)
                    PusatTextField(note, { note = it; vm.suggest(it, if (income) "income" else "spending") }, "Keterangan",
                        if (income) "gaji, kiriman…" else "nasi padang")
                    if (ui.suggestions.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ui.suggestions.forEach { s ->
                                ChoiceChip(s.note, false, {
                                    note = s.note
                                    category = categoryAfterSuggestion(s, category)
                                    vm.clearSuggestions()
                                }, Modifier.testTag("saran-${s.note}"))
                            }
                        }
                    }
                    Text("Dompet", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                    Chips(ui.wallets, wallet, tag = "dompet") { wallet = it }
                    Text("Kategori", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                    Chips(listOf("Otomatis") + if (income) ui.incomeCategories else ui.spendingCategories,
                        category ?: "Otomatis") { category = it.takeIf { c -> c != "Otomatis" } }
                    Text("Tanggal", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                    DateChips(date, today) { date = it }
                    if (!income) {
                        PusatTextField(quick, { quick = it; vm.clearMessage() }, "Ketik cepat", "makan 15rb")
                    }
                }
                EntryTab.Transfer -> {
                    Text("Dari", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                    Chips(ui.wallets, wallet, tag = "dari") { wallet = it; if (toWallet == it) toWallet = null }
                    Text("Ke", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                    Chips(ui.wallets, toWallet, tag = "ke", disabled = wallet) { toWallet = it }
                    PusatTextField(amount, { amount = it; vm.clearMessage() }, "Nominal", "200rb")
                    Text("Tanggal", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
                    DateChips(date, today) { date = it }
                    PusatTextField(note, { note = it }, "Catatan", "setor tunai")
                    BodyText("Transfer antar dompet sendiri tidak dihitung sebagai pengeluaran atau pemasukan.")
                }
                EntryTab.Bibit -> PusatTextField(amount, { amount = it; vm.clearMessage() }, "Saldo Bibit sekarang", "2,4jt")
                EntryTab.Reptil -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        REPTILE_TYPES.forEach { (k, label) -> ChoiceChip(label, k == reptile, { reptile = k }) }
                    }
                    PusatTextField(amount, { amount = it; vm.clearMessage() }, "Nominal", "300rb")
                }
                EntryTab.Goal -> {
                    if (ui.goals.isEmpty()) BodyText("Belum ada target nabung. Buat dulu di Duit → Target.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ui.goals.forEach { g -> ChoiceChip(g.name, g.id == goalId, { goalId = g.id }) }
                    }
                    PusatTextField(amount, { amount = it; vm.clearMessage() }, "Nominal", "100rb")
                }
            }
            Text("Lainnya", style = MaterialTheme.typography.labelLarge, color = PusatColors.textMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OTHER.forEach { t -> ChoiceChip(t.label, t == tab, { pick(t) }) }
            }
            ui.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = PusatColors.statusAlert) }
            val quickOnly = tab == EntryTab.Keluar && quick.isNotBlank() && amount.isBlank()
            val ready = when (tab) {
                EntryTab.Keluar -> amount.isNotBlank() || quick.isNotBlank()
                EntryTab.Masuk -> amount.isNotBlank()
                EntryTab.Transfer -> amount.isNotBlank() && toWallet != null && toWallet != wallet
                EntryTab.Goal -> goalId != null && amount.isNotBlank()
                else -> amount.isNotBlank()
            }
            PrimaryButton("Simpan", enabled = ready && !ui.busy, onClick = {
                when (tab) {
                    EntryTab.Keluar -> if (quickOnly) vm.cash(quick) else vm.saveFlow("out", amount, note, wallet, category, when_)
                    EntryTab.Masuk -> vm.saveFlow("in", amount, note, wallet, category, when_)
                    EntryTab.Transfer -> toWallet?.let { vm.saveTransfer(wallet, it, amount, when_, note) }
                    EntryTab.Bibit -> vm.bibit(amount)
                    EntryTab.Reptil -> vm.reptile(reptile, amount)
                    EntryTab.Goal -> goalId?.let { vm.goal(it, amount) }
                }
            })
        }
    }
}
