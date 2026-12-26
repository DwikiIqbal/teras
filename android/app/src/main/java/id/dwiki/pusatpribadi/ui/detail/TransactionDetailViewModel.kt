package id.dwiki.pusatpribadi.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.remote.GoalDto
import id.dwiki.pusatpribadi.data.remote.TransactionDto
import id.dwiki.pusatpribadi.data.remote.TxPatch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Categories the server knows (server/app/models.py CATEGORIES). */
val CATEGORY_NAMES = listOf("Makan", "Kebutuhan", "Elektronik", "Transport", "Hiburan", "Kuliah", "Langganan", "Lainnya")

/** "Tandai sebagai → Investasi" choices: server investment_type → label. */
val INVESTMENT_CHOICES = listOf(
    "reptile_capital" to "Modal reptil",
    "reptile_profit" to "Bagi hasil reptil",
    "bibit_in" to "Setor Bibit",
    "bibit_out" to "Tarik Bibit",
    "stockbit_in" to "Setor Stockbit",
    "stockbit_out" to "Tarik Stockbit",
    "emas_in" to "Beli emas",
    "emas_out" to "Jual emas",
)

const val ADJUSTMENT_READ_ONLY = "Penyesuaian saldo tidak bisa diedit"
const val INVALID_AMOUNT = "Nominal harus lebih dari 0"
const val SAME_WALLET_ERROR = "Dompet asal dan tujuan harus berbeda"

/** Formats raw numeric input with Indonesian thousand separators ("25000" → "25.000"). */
fun formatDigitsWithDots(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    if (digits.isEmpty()) return ""
    val normalized = digits.trimStart('0').ifEmpty { "0" }
    return normalized.reversed().chunked(3).joinToString(".").reversed()
}

/** Parses a formatted or plain digit string to rupiah Long (0L when blank/invalid). */
fun parseRupiahDigits(raw: String): Long = raw.filter { it.isDigit() }.toLongOrNull() ?: 0L

data class DetailUi(
    val tx: TransactionDto,
    val remember: Boolean = true,
    val goals: List<GoalDto> = emptyList(),
    val wallets: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
    val deleted: Boolean = false,
) {
    val isAdjustment: Boolean get() = tx.kind == "adjustment"
    val isEditable: Boolean get() = !isAdjustment
    val canDelete: Boolean get() = !isAdjustment
}

class TransactionDetailViewModel(private val repo: DuitRepository, tx: TransactionDto) : ViewModel() {
    private val _ui = MutableStateFlow(DetailUi(tx))
    val ui: StateFlow<DetailUi> = _ui.asStateFlow()

    fun setRemember(on: Boolean) = _ui.update { it.copy(remember = on) }

    fun clearMessage() = _ui.update { it.copy(message = null) }

    fun setCategory(name: String) = patch(TxPatch(category = name, remember = _ui.value.remember))

    fun applyToPast() {
        if (_ui.value.isAdjustment) {
            _ui.update { it.copy(message = ADJUSTMENT_READ_ONLY) }
            return
        }
        val category = _ui.value.tx.category ?: return
        patch(TxPatch(category = category, remember = _ui.value.remember, applyPast = true), "Diterapkan ke transaksi lama")
    }

    /** "spending" (Pengeluaran), "income" (Pemasukan) or "transfer" (Pindah dompet). */
    fun markKind(kind: String) = patch(TxPatch(kind = kind, remember = _ui.value.remember))

    /** Pindah dompet with the other wallet: "ke X" for money out, "dari X" for money in. */
    fun markTransfer(otherWallet: String) =
        patch(TxPatch(kind = "transfer", remember = _ui.value.remember, otherWallet = otherWallet), "Dicatat sebagai pindah dompet")

    fun markInvestment(type: String) = patch(TxPatch(kind = "investment", investmentType = type, remember = _ui.value.remember))

    fun linkGoal(id: Long) = patch(TxPatch(goalId = id), "Disetor ke goal")
    fun unlinkGoal() = patch(TxPatch(unlinkGoal = true))

    /** Saves changed transaction fields via PATCH /v1/transactions/{id} with local validation. */
    fun saveEdits(
        amountIdr: Long? = null,
        toAmountIdr: Long? = null,
        counterparty: String? = null,
        wallet: String? = null,
        otherWallet: String? = null,
        direction: String? = null,
        occurredAt: String? = null,
        note: String? = null,
    ) {
        val current = _ui.value.tx
        if (_ui.value.isAdjustment) {
            _ui.update { it.copy(message = ADJUSTMENT_READ_ONLY) }
            return
        }
        if (amountIdr != null && amountIdr <= 0L) {
            _ui.update { it.copy(message = INVALID_AMOUNT) }
            return
        }
        if (toAmountIdr != null && toAmountIdr <= 0L) {
            _ui.update { it.copy(message = INVALID_AMOUNT) }
            return
        }
        val effectiveWallet = wallet?.trim()?.takeIf { it.isNotEmpty() } ?: current.wallet
        val effectiveOtherWallet = otherWallet?.trim()?.takeIf { it.isNotEmpty() } ?: current.toWallet
        if (current.kind == "transfer" && effectiveOtherWallet != null && effectiveWallet == effectiveOtherWallet) {
            _ui.update { it.copy(message = SAME_WALLET_ERROR) }
            return
        }

        val changedAmount = amountIdr?.takeIf { it != current.amountIdr }
        val changedToAmount = toAmountIdr?.takeIf { current.kind == "transfer" && it != current.toAmountIdr }
        var changedCounterparty: String? = null
        var clearCounterparty = false
        if (counterparty != null) {
            val trimmed = counterparty.trim()
            if (trimmed.isEmpty()) {
                if (current.counterparty != null) clearCounterparty = true
            } else if (trimmed != current.counterparty) {
                changedCounterparty = trimmed
            }
        }
        val changedWallet = wallet?.trim()?.takeIf { it.isNotEmpty() && it != current.wallet }
        val changedOtherWallet = otherWallet?.trim()?.takeIf { current.kind == "transfer" && it.isNotEmpty() && it != current.toWallet }
        val changedDirection = direction?.takeIf { it != current.direction }
        val changedOccurredAt = occurredAt?.takeIf { it.isNotBlank() && it != current.occurredAt }
        var changedNote: String? = null
        var clearNote = false
        if (note != null) {
            val trimmed = note.trim()
            if (trimmed.isEmpty()) {
                if (current.note != null) clearNote = true
            } else if (trimmed != current.note) {
                changedNote = trimmed
            }
        }

        val req = TxPatch(
            amountIdr = changedAmount,
            toAmountIdr = changedToAmount,
            counterparty = changedCounterparty,
            clearCounterparty = clearCounterparty,
            wallet = changedWallet,
            otherWallet = changedOtherWallet,
            direction = changedDirection,
            occurredAt = changedOccurredAt,
            note = changedNote,
            clearNote = clearNote,
        )
        if (req.isEmpty()) {
            _ui.update { it.copy(message = "Tidak ada perubahan") }
            return
        }
        patch(req, "Perubahan disimpan")
    }

    fun loadGoals() {
        viewModelScope.launch {
            repo.goals().collect { l -> l.data?.let { g -> _ui.update { it.copy(goals = g.filter { x -> x.type == "saving" && !x.archived }) } } }
        }
    }

    fun loadOptions() {
        viewModelScope.launch {
            repo.wallets().onSuccess { list ->
                if (list.isNotEmpty()) _ui.update { it.copy(wallets = list.map { w -> w.name }) }
            }
            val kind = _ui.value.tx.kind
            if (kind == "spending" || kind == "income") {
                repo.categories(kind).onSuccess { list ->
                    if (list.isNotEmpty()) _ui.update { it.copy(categories = list.map { c -> c.name }) }
                }
            }
        }
    }

    fun delete() {
        if (!_ui.value.canDelete) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch {
            repo.deleteTransaction(_ui.value.tx.id)
                .onSuccess { _ui.update { it.copy(busy = false, deleted = true) } }
                .onFailure { e -> _ui.update { it.copy(busy = false, message = e.message) } }
        }
    }

    private fun patch(p: TxPatch, done: String? = null) {
        if (_ui.value.isAdjustment) {
            _ui.update { it.copy(message = ADJUSTMENT_READ_ONLY) }
            return
        }
        _ui.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            repo.patchTransaction(_ui.value.tx.id, p)
                .onSuccess { t -> _ui.update { it.copy(tx = t, busy = false, message = done) } }
                .onFailure { e -> _ui.update { it.copy(busy = false, message = e.message) } }
        }
    }
}
