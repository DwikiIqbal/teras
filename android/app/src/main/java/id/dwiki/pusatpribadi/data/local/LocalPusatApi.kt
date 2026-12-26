package id.dwiki.pusatpribadi.data.local

import id.dwiki.pusatpribadi.capture.AllowedApps
import id.dwiki.pusatpribadi.capture.GuessKind
import id.dwiki.pusatpribadi.capture.QuickGuess
import id.dwiki.pusatpribadi.data.remote.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import retrofit2.Response
import java.io.File
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@Serializable
private data class LocalReviewRecord(
    val id: Long,
    val pkg: String,
    val title: String,
    val text: String,
    val bigText: String? = null,
    val postedAt: String,
    val dismissed: Boolean = false,
)

@Serializable
private data class LocalState(
    var nextId: Long = 100L,
    val transactions: MutableList<TransactionDto> = mutableListOf(),
    val goals: MutableList<GoalDto> = mutableListOf(),
    val assetBalances: MutableMap<String, Long> = mutableMapOf(),
    var bibitBalance: Long? = null,
    var bibitAsOf: String? = null,
    var reptileStock: Long? = null,
    var reptileStockAsOf: String? = null,
    val reviews: MutableList<LocalReviewRecord> = mutableListOf(),
    val seenRawKeys: MutableSet<String> = mutableSetOf(),
    val rawTxByKey: MutableMap<String, Long> = mutableMapOf(),
    var budgetMonthlyIdr: Long? = null,
    var llmEnabled: Boolean = true,
    val tasks: MutableList<TaskDto> = mutableListOf(),
    val keepNotes: MutableList<KeepNoteDto> = mutableListOf(),
    val scans: MutableList<ScanDto> = mutableListOf(),
    val scanClientIds: MutableMap<String, Long> = mutableMapOf(),
    val scanFolders: MutableList<ScanFolderDto> = defaultScanFolders().toMutableList(),
    val agentSessions: MutableList<AgentSessionDto> = mutableListOf(),
    val agentMessages: MutableMap<String, MutableList<AgentMessageDto>> = mutableMapOf(),
    var preferences: JsonObject = JsonObject(emptyMap()),
    var preferencesUpdatedAt: String? = null,
)

private fun defaultScanFolders(): List<ScanFolderDto> = listOf(
    ScanFolderDto(1, "Tugas", "tugas", null, "tugas", isSystem = true),
    ScanFolderDto(2, "Berkas", "berkas", null, "berkas", isSystem = true),
    ScanFolderDto(3, "Pribadi", "pribadi", null, "pribadi", isSystem = true),
    ScanFolderDto(4, "Lainnya", "lainnya", null, "lainnya", isSystem = true),
)

/**
 * Full on-device [PusatApi] implementation for Teras Standalone Mode ("Tanpa Server").
 *
 * Persists Duit, Tugas, Catatan (Keep), Scan PDF archive, and BYOK Gemini Agent sessions
 * locally inside [rootDir] with zero external server required.
 */
class LocalPusatApi(
    private val rootDir: File,
    private val geminiKeyProvider: suspend () -> String?,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val geminiBaseUrl: String = DEFAULT_GEMINI_BASE_URL,
    private val zoneId: ZoneId = ZoneId.of("Asia/Jakarta"),
    private val nowInstant: () -> Instant = Instant::now,
    private val ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : PusatApi {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val stateFile: File get() = File(rootDir, "state.json")
    private val scansDir: File get() = File(rootDir, "scans")
    private var cached: LocalState? = null

    private val agentEvents = MutableSharedFlow<Pair<String, AgentStreamEvent>>(extraBufferCapacity = 64)
    private val activeAgentJobs = ConcurrentHashMap<String, Job>()

    /** Emits live events for [sessionId] when [AgentStreamClient] connects to [LOCAL_BASE_URL]. */
    fun streamEvents(sessionId: String): Flow<AgentStreamEvent> =
        agentEvents.filter { it.first == sessionId }.map { it.second }

    private fun loadStateLocked(): LocalState {
        cached?.let { return it }
        rootDir.mkdirs()
        scansDir.mkdirs()
        val loaded = if (stateFile.exists()) {
            runCatching { json.decodeFromString<LocalState>(stateFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        } ?: LocalState()
        if (loaded.scanFolders.isEmpty()) {
            loaded.scanFolders.addAll(defaultScanFolders())
        }
        cached = loaded
        return loaded
    }

    private fun saveStateLocked(st: LocalState) {
        rootDir.mkdirs()
        val tmp = File(rootDir, "state.json.tmp")
        tmp.writeText(json.encodeToString(st), Charsets.UTF_8)
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private suspend fun <T> readState(block: (LocalState) -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock { block(loadStateLocked()) }
    }

    private suspend fun <T> writeState(block: (LocalState) -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            val st = loadStateLocked()
            val result = block(st)
            saveStateLocked(st)
            result
        }
    }

    private fun nextId(st: LocalState): Long {
        st.nextId += 1L
        return st.nextId
    }

    private fun nowIso(): String = nowInstant().atZone(zoneId).toOffsetDateTime().toString()
    private fun todayDate(): LocalDate = nowInstant().atZone(zoneId).toLocalDate()

    private fun txDate(tx: TransactionDto): LocalDate =
        runCatching { OffsetDateTime.parse(tx.occurredAt).atZoneSameInstant(zoneId).toLocalDate() }
            .recoverCatching { Instant.parse(tx.occurredAt).atZone(zoneId).toLocalDate() }
            .recoverCatching { LocalDate.parse(tx.occurredAt.take(10)) }
            .getOrElse { todayDate() }

    // -------------------------------------------------------------------------
    // Health & Preferences
    // -------------------------------------------------------------------------

    override suspend fun health(): Health = Health(status = "ok", version = "local-1.1.0")

    override suspend fun preferences(): PreferencesOut = readState {
        PreferencesOut(payload = it.preferences, updatedAt = it.preferencesUpdatedAt)
    }

    override suspend fun putPreferences(body: PreferencesIn): PreferencesOut = writeState {
        it.preferences = body.payload
        it.preferencesUpdatedAt = nowIso()
        PreferencesOut(payload = it.preferences, updatedAt = it.preferencesUpdatedAt)
    }

    override suspend fun appSettings(): AppSettingsDto = readState {
        AppSettingsDto(llmEnabled = it.llmEnabled, budgetMonthlyIdr = it.budgetMonthlyIdr)
    }

    override suspend fun putAppSettings(body: AppSettingsDto): AppSettingsDto = writeState {
        it.llmEnabled = body.llmEnabled
        body.budgetMonthlyIdr?.let { b ->
            it.budgetMonthlyIdr = if (b <= 0L) null else b
        }
        AppSettingsDto(llmEnabled = it.llmEnabled, budgetMonthlyIdr = it.budgetMonthlyIdr)
    }

    // -------------------------------------------------------------------------
    // Duit (Transactions, Summary, Wallets, Categories, Goals, Investments, Assets, Review)
    // -------------------------------------------------------------------------

    override suspend fun wallets(): List<WalletDto> = DEFAULT_WALLETS

    override suspend fun categories(kind: String): List<CategoryDto> =
        if (kind == "income") INCOME_CATEGORIES else SPENDING_CATEGORIES

    override suspend fun undoCategory(id: Long): Response<Unit> = Response.success(Unit)

    override suspend fun summary(period: String, date: String): SummaryDto = readState { st ->
        val anchor = runCatching { LocalDate.parse(date.take(10)) }.getOrElse { todayDate() }
        val (curStart, curEnd, prevStart, prevEnd) = when (period) {
            "week" -> {
                val start = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val end = start.plusDays(6)
                RangePair(start, end, start.minusWeeks(1), end.minusWeeks(1))
            }
            "year" -> {
                val start = LocalDate.of(anchor.year, 1, 1)
                val end = LocalDate.of(anchor.year, 12, 31)
                RangePair(start, end, start.minusYears(1), end.minusYears(1))
            }
            else -> {
                val ym = YearMonth.from(anchor)
                val prevYm = ym.minusMonths(1)
                RangePair(ym.atDay(1), ym.atEndOfMonth(), prevYm.atDay(1), prevYm.atEndOfMonth())
            }
        }

        val today = todayDate()
        val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekEnd = weekStart.plusDays(6)

        val curTxs = st.transactions.filter { val d = txDate(it); !d.isBefore(curStart) && !d.isAfter(curEnd) }
        val prevTxs = st.transactions.filter { val d = txDate(it); !d.isBefore(prevStart) && !d.isAfter(prevEnd) }

        val spent = curTxs.filter { it.kind == "spending" }.sumOf { it.amountIdr }
        val income = curTxs.filter { it.kind == "income" }.sumOf { it.amountIdr }
        val prevSpent = prevTxs.filter { it.kind == "spending" }.sumOf { it.amountIdr }
        val prevIncome = prevTxs.filter { it.kind == "income" }.sumOf { it.amountIdr }

        val spentThisWeek = st.transactions
            .filter { it.kind == "spending" && valInRange(txDate(it), weekStart, weekEnd) }
            .sumOf { it.amountIdr }
        val spentToday = st.transactions
            .filter { it.kind == "spending" && txDate(it) == today }
            .sumOf { it.amountIdr }

        val spendingShares = buildShares(curTxs.filter { it.kind == "spending" }, spent, SPENDING_CATEGORIES)
        val incomeShares = buildShares(curTxs.filter { it.kind == "income" }, income, INCOME_CATEGORIES)
        val arc = spendingShares.take(4).map { ArcShare(it.name, it.share) }

        val days = buildDays(curStart, curEnd, curTxs)
        val prevDays = buildDays(prevStart, prevEnd, prevTxs)
        val weeks = buildWeekPairs(curStart, curEnd, prevStart, curTxs, prevTxs)

        val budget = st.budgetMonthlyIdr?.takeIf { it > 0L }?.let { limit ->
            val ym = YearMonth.from(anchor)
            val totalDays = ym.lengthOfMonth().toDouble().coerceAtLeast(1.0)
            val elapsedDays = when {
                today.isBefore(ym.atDay(1)) -> 0.0
                today.isAfter(ym.atEndOfMonth()) -> totalDays
                else -> today.dayOfMonth.toDouble()
            }
            val elapsedPct = (elapsedDays / totalDays) * 100.0
            val usedPct = (spent.toDouble() / limit.toDouble()) * 100.0
            val pace = when {
                usedPct > 100.0 -> "over"
                usedPct > elapsedPct + 12.0 -> "tight"
                else -> "safe"
            }
            BudgetDto(amount = limit, usedPct = usedPct, elapsedPct = elapsedPct, pace = pace)
        }

        SummaryDto(
            period = period,
            range = DateRange(curStart.toString(), curEnd.toString()),
            spent = spent,
            income = income,
            spentThisWeek = spentThisWeek,
            spentToday = spentToday,
            previous = PreviousRange(prevStart.toString(), prevEnd.toString(), prevSpent, prevIncome),
            changePct = pctChange(spent, prevSpent),
            categories = spendingShares,
            arc = arc,
            weeks = weeks,
            needsReview = st.reviews.count { !it.dismissed },
            incomeChangePct = pctChange(income, prevIncome),
            incomeCategories = incomeShares,
            budget = budget,
            days = days,
            previousDays = prevDays,
        )
    }

    override suspend fun transactions(
        from: String?,
        to: String?,
        category: String?,
        kind: String?,
        limit: Int,
        beforeId: Long?,
        q: String?,
    ): List<TransactionDto> = readState { st ->
        val fromDate = from?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        val toDate = to?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        val needle = q?.trim()?.lowercase(Locale.ROOT).orEmpty()

        st.transactions
            .asSequence()
            .filter { tx ->
                val d = txDate(tx)
                (fromDate == null || !d.isBefore(fromDate)) &&
                    (toDate == null || !d.isAfter(toDate)) &&
                    (category.isNullOrBlank() || tx.category.equals(category, ignoreCase = true)) &&
                    (kind.isNullOrBlank() || tx.kind.equals(kind, ignoreCase = true)) &&
                    (beforeId == null || tx.id < beforeId) &&
                    (needle.isEmpty() ||
                        (tx.note?.lowercase(Locale.ROOT)?.contains(needle) == true) ||
                        (tx.counterparty?.lowercase(Locale.ROOT)?.contains(needle) == true) ||
                        (tx.category?.lowercase(Locale.ROOT)?.contains(needle) == true) ||
                        tx.wallet.lowercase(Locale.ROOT).contains(needle))
            }
            .sortedWith(compareByDescending<TransactionDto> { it.occurredAt }.thenByDescending { it.id })
            .take(limit.coerceAtLeast(1))
            .toList()
    }

    override suspend fun noteSuggest(prefix: String, kind: String): List<NoteSuggestionDto> = readState { st ->
        val p = prefix.trim().lowercase(Locale.ROOT)
        if (p.length < 2) return@readState emptyList()
        st.transactions
            .asSequence()
            .filter { it.kind == kind && !it.note.isNullOrBlank() && it.note.lowercase(Locale.ROOT).contains(p) }
            .sortedByDescending { it.id }
            .distinctBy { it.note!!.lowercase(Locale.ROOT) }
            .take(5)
            .map { NoteSuggestionDto(note = it.note!!, category = it.category) }
            .toList()
    }

    override suspend fun postEntry(body: EntryRequest): EntryResultDto = writeState { st ->
        val occurredAt = body.date?.let { d ->
            runCatching {
                LocalDate.parse(d.take(10)).atTime(LocalTime.NOON).atZone(zoneId).toOffsetDateTime().toString()
            }.getOrNull()
        } ?: nowIso()

        when (body.type) {
            "bibit_snapshot" -> {
                val amt = body.amountIdr ?: throw IllegalArgumentException("Nominal Bibit wajib diisi")
                st.bibitBalance = amt
                st.bibitAsOf = todayDate().toString()
                EntryResultDto(id = nextId(st), type = body.type)
            }
            "reptile_stock" -> {
                val amt = body.amountIdr ?: throw IllegalArgumentException("Nilai stok wajib diisi")
                st.reptileStock = amt
                st.reptileStockAsOf = todayDate().toString()
                EntryResultDto(id = nextId(st), type = body.type)
            }
            "reptile_cash_capital" -> {
                val amt = body.amountIdr ?: throw IllegalArgumentException("Nominal wajib diisi")
                val id = nextId(st)
                st.transactions.add(
                    TransactionDto(
                        id = id,
                        occurredAt = occurredAt,
                        wallet = body.wallet ?: "Tunai",
                        direction = "out",
                        amountIdr = amt,
                        counterparty = "Modal Reptil",
                        category = "Investasi",
                        kind = "investment",
                        investmentType = "reptile_capital",
                        source = "manual",
                        note = body.note,
                    ),
                )
                EntryResultDto(id = id, type = body.type)
            }
            "reptile_cash_profit" -> {
                val amt = body.amountIdr ?: throw IllegalArgumentException("Nominal wajib diisi")
                val id = nextId(st)
                st.transactions.add(
                    TransactionDto(
                        id = id,
                        occurredAt = occurredAt,
                        wallet = body.wallet ?: "Tunai",
                        direction = "in",
                        amountIdr = amt,
                        counterparty = "Profit Reptil",
                        category = "Investasi",
                        kind = "investment",
                        investmentType = "reptile_profit",
                        source = "manual",
                        note = body.note,
                    ),
                )
                EntryResultDto(id = id, type = body.type)
            }
            "goal_deposit" -> {
                val amt = body.amountIdr ?: throw IllegalArgumentException("Nominal wajib diisi")
                val id = nextId(st)
                st.transactions.add(
                    TransactionDto(
                        id = id,
                        occurredAt = occurredAt,
                        wallet = body.wallet ?: "Tunai",
                        direction = "out",
                        amountIdr = amt,
                        counterparty = st.goals.firstOrNull { it.id == body.goalId }?.name ?: "Target",
                        category = "Tabungan",
                        kind = "saving",
                        goalId = body.goalId,
                        source = "manual",
                        note = body.note,
                    ),
                )
                EntryResultDto(id = id, type = body.type)
            }
            "transfer" -> {
                val amt = body.amountIdr ?: throw IllegalArgumentException("Nominal transfer wajib diisi")
                val id = nextId(st)
                st.transactions.add(
                    TransactionDto(
                        id = id,
                        occurredAt = occurredAt,
                        wallet = body.fromWallet ?: body.wallet ?: "Tunai",
                        direction = "out",
                        amountIdr = amt,
                        counterparty = body.toWallet,
                        category = null,
                        kind = "transfer",
                        source = "manual",
                        note = body.note,
                        toWallet = body.toWallet,
                        toAmountIdr = amt,
                    ),
                )
                EntryResultDto(id = id, type = body.type)
            }
            else -> {
                val parsed = if (body.amountIdr == null && !body.text.isNullOrBlank()) {
                    parseQuickCashLine(body.text)
                } else {
                    null
                }
                val amt = body.amountIdr ?: parsed?.amountIdr
                    ?: throw IllegalArgumentException("Nominal tidak terbaca")
                val direction = body.direction ?: parsed?.direction ?: "out"
                val kind = if (direction == "in") "income" else "spending"
                val note = body.note?.takeIf { it.isNotBlank() } ?: parsed?.note
                val category = body.category?.takeIf { it.isNotBlank() }
                    ?: guessCategory(note.orEmpty(), kind)
                val id = nextId(st)
                st.transactions.add(
                    TransactionDto(
                        id = id,
                        occurredAt = occurredAt,
                        wallet = body.wallet ?: "Tunai",
                        direction = direction,
                        amountIdr = amt,
                        counterparty = note?.take(40),
                        category = category,
                        kind = kind,
                        source = "manual",
                        note = note,
                    ),
                )
                EntryResultDto(id = id, type = "cash")
            }
        }
    }

    override suspend fun patchTransaction(id: Long, body: JsonObject): TransactionDto = writeState { st ->
        val idx = st.transactions.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Transaksi #$id tidak ditemukan")
        var tx = st.transactions[idx]
        body["category"]?.jsonPrimitive?.contentOrNull?.let { tx = tx.copy(category = it) }
        body["kind"]?.jsonPrimitive?.contentOrNull?.let { tx = tx.copy(kind = it) }
        body["investment_type"]?.jsonPrimitive?.contentOrNull?.let { tx = tx.copy(investmentType = it) }
        if ("goal_id" in body) {
            tx = tx.copy(goalId = if (body["goal_id"] is JsonNull) null else body["goal_id"]?.jsonPrimitive?.longOrNull)
        }
        if ("note" in body) {
            tx = tx.copy(note = if (body["note"] is JsonNull) null else body["note"]?.jsonPrimitive?.contentOrNull)
        }
        body["other_wallet"]?.jsonPrimitive?.contentOrNull?.let { tx = tx.copy(toWallet = it) }
        body["amount_idr"]?.jsonPrimitive?.longOrNull?.let { tx = tx.copy(amountIdr = it) }
        body["to_amount_idr"]?.jsonPrimitive?.longOrNull?.let { tx = tx.copy(toAmountIdr = it) }
        if ("counterparty" in body) {
            tx = tx.copy(
                counterparty = if (body["counterparty"] is JsonNull) null else body["counterparty"]?.jsonPrimitive?.contentOrNull,
            )
        }
        body["wallet"]?.jsonPrimitive?.contentOrNull?.let { tx = tx.copy(wallet = it) }
        body["direction"]?.jsonPrimitive?.contentOrNull?.let { tx = tx.copy(direction = it) }
        body["occurred_at"]?.jsonPrimitive?.contentOrNull?.let { tx = tx.copy(occurredAt = it) }
        st.transactions[idx] = tx
        tx
    }

    override suspend fun deleteTransaction(id: Long): Response<Unit> = writeState { st ->
        st.transactions.removeAll { it.id == id }
        Response.success(Unit)
    }

    override suspend fun goals(): List<GoalDto> = readState { st ->
        val ym = YearMonth.from(todayDate())
        st.goals.map { g -> recomputeGoal(g, st.transactions, ym) }
    }

    override suspend fun createGoal(body: GoalIn): GoalDto = writeState { st ->
        val id = nextId(st)
        val raw = GoalDto(
            id = id,
            type = body.type,
            name = body.name.trim(),
            targetIdr = body.targetIdr,
            category = body.category,
            deadline = body.deadline,
            archived = false,
            status = GoalStatusDto(0L, body.targetIdr, 0.0, "on_track"),
        )
        st.goals.add(raw)
        recomputeGoal(raw, st.transactions, YearMonth.from(todayDate()))
    }

    override suspend fun patchGoal(id: Long, body: GoalPatchIn): GoalDto = writeState { st ->
        val idx = st.goals.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Target #$id tidak ditemukan")
        val cur = st.goals[idx]
        val updated = cur.copy(
            name = body.name?.trim() ?: cur.name,
            targetIdr = body.targetIdr ?: cur.targetIdr,
            category = body.category ?: cur.category,
            deadline = body.deadline ?: cur.deadline,
            archived = body.archived ?: cur.archived,
        )
        st.goals[idx] = updated
        recomputeGoal(updated, st.transactions, YearMonth.from(todayDate()))
    }

    override suspend fun investments(): InvestmentsDto = readState { st ->
        val invTxs = st.transactions.filter { it.kind == "investment" }
        val bibitNet = invTxs.filter { it.investmentType == "bibit" }
            .sumOf { if (it.direction == "out") it.amountIdr else -it.amountIdr }
        val stockbitNet = invTxs.filter { it.investmentType == "stockbit" }
            .sumOf { if (it.direction == "out") it.amountIdr else -it.amountIdr }
        val emasNet = invTxs.filter { it.investmentType == "emas" }
            .sumOf { if (it.direction == "out") it.amountIdr else -it.amountIdr }
        val reptileCap = invTxs.filter { it.investmentType == "reptile_capital" }.sumOf { it.amountIdr }
        val reptileProfit = invTxs.filter { it.investmentType == "reptile_profit" }.sumOf { it.amountIdr }
        val movements = invTxs.sortedByDescending { it.occurredAt }.take(30).map {
            MovementDto(it.id, it.occurredAt, it.investmentType, it.amountIdr, it.counterparty)
        }
        InvestmentsDto(
            bibit = BibitDto(balanceIdr = st.bibitBalance, asOf = st.bibitAsOf, netIn = bibitNet),
            reptile = ReptileDto(
                capitalIn = reptileCap,
                profitReceived = reptileProfit,
                stockValue = st.reptileStock,
                stockAsOf = st.reptileStockAsOf,
            ),
            stockbit = NetInDto(stockbitNet),
            emas = NetInDto(emasNet),
            movements = movements,
        )
    }

    override suspend fun assets(): AssetsDto = readState { st ->
        val today = todayDate()
        val items = DEFAULT_WALLETS.map { w ->
            val opening = st.assetBalances[w.name] ?: 0L
            val delta = walletDelta(w.name, st.transactions)
            val todayDelta = walletDelta(w.name, st.transactions.filter { txDate(it) == today })
            AssetItemDto(
                name = w.name,
                group = if (w.kind == "bank") "Bank" else if (w.kind == "cash") "Tunai" else "E-Wallet",
                balanceIdr = opening + delta,
                wallet = w.name,
                changeTodayIdr = todayDelta,
                needsOpening = w.name !in st.assetBalances && delta == 0L,
            )
        }
        AssetsDto(
            totalIdr = items.sumOf { it.balanceIdr },
            changeTodayIdr = items.sumOf { it.changeTodayIdr },
            asOf = today.toString(),
            items = items,
        )
    }

    override suspend fun setAssetBalance(name: String, body: BalanceIn) {
        writeState { st ->
            // Store opening offset so reported balance equals requested body.balanceIdr right away.
            val currentDelta = walletDelta(name, st.transactions)
            st.assetBalances[name] = body.balanceIdr - currentDelta
        }
    }

    override suspend fun review(): List<ReviewItemDto> = readState { st ->
        st.reviews.filter { !it.dismissed }.sortedByDescending { it.id }.map { it.toDto() }
    }

    override suspend fun reviewDismissed(): List<ReviewItemDto> = readState { st ->
        st.reviews.filter { it.dismissed }.sortedByDescending { it.id }.map { it.toDto() }
    }

    override suspend fun restoreReview(id: Long): Response<Unit> = writeState { st ->
        val idx = st.reviews.indexOfFirst { it.id == id }
        if (idx >= 0) st.reviews[idx] = st.reviews[idx].copy(dismissed = false)
        Response.success(Unit)
    }

    override suspend fun resolveReview(id: Long, body: ReviewActionIn): ReviewResultDto = writeState { st ->
        val idx = st.reviews.indexOfFirst { it.id == id }
        if (idx < 0) return@writeState ReviewResultDto(id = id, status = "not_found")
        val item = st.reviews[idx]
        if (body.action == "dismiss" || body.action == "ignore") {
            st.reviews[idx] = item.copy(dismissed = true)
            return@writeState ReviewResultDto(id = id, status = "dismissed")
        }
        val amt = body.amountIdr ?: 0L
        val direction = body.direction ?: "out"
        val kind = if (direction == "in") "income" else "spending"
        val txId = nextId(st)
        st.transactions.add(
            TransactionDto(
                id = txId,
                occurredAt = item.postedAt,
                wallet = QuickGuess.WALLET_BY_PACKAGE[item.pkg] ?: "Tunai",
                direction = direction,
                amountIdr = amt,
                counterparty = body.counterparty ?: item.title.take(40),
                category = body.category ?: guessCategory(item.text, kind),
                kind = kind,
                source = "notification",
                note = item.text.take(120),
            ),
        )
        st.reviews.removeAt(idx)
        ReviewResultDto(id = id, status = "resolved", transactionId = txId)
    }

    override suspend fun resolveEmailReview(id: Long, body: ReviewActionIn): ReviewResultDto =
        resolveReview(id, body)

    override suspend fun postRaw(b: RawBatchIn): RawBatchOut = writeState { st ->
        var accepted = 0
        var duplicates = 0
        for (item in b.items) {
            val dedupKey = "${item.pkg}|${item.notificationKey}|${item.postedAt}"
            if (!st.seenRawKeys.add(dedupKey)) {
                duplicates += 1
                continue
            }
            accepted += 1
            val guess = QuickGuess.guess(item.pkg, item.title, item.text, item.bigText)
            if (guess != null && guess.amountIdr != null && guess.amountIdr > 0L) {
                val (direction, kind) = when (guess.kind) {
                    GuessKind.INCOME -> "in" to "income"
                    GuessKind.SPENDING -> "out" to "spending"
                    GuessKind.TRANSFER -> "out" to "transfer"
                }
                val txId = nextId(st)
                val note = item.userNote?.takeIf { it.isNotBlank() } ?: guess.snippet
                st.transactions.add(
                    TransactionDto(
                        id = txId,
                        occurredAt = item.postedAt,
                        wallet = QuickGuess.WALLET_BY_PACKAGE[item.pkg] ?: "Tunai",
                        direction = direction,
                        amountIdr = guess.amountIdr,
                        counterparty = item.title.take(40),
                        category = if (kind == "transfer") null else guessCategory("${item.title} $note", kind),
                        kind = kind,
                        source = "notification",
                        note = note,
                        toWallet = guess.targetWallet,
                        toAmountIdr = if (kind == "transfer") guess.amountIdr else null,
                    ),
                )
                st.rawTxByKey[dedupKey] = txId
            } else if (AllowedApps.isAllowed(item.pkg) && looksLikeMoneyText("${item.title} ${item.bigText ?: item.text}")) {
                st.reviews.add(
                    LocalReviewRecord(
                        id = nextId(st),
                        pkg = item.pkg,
                        title = item.title,
                        text = item.text,
                        bigText = item.bigText,
                        postedAt = item.postedAt,
                    ),
                )
            }
        }
        RawBatchOut(accepted = accepted, duplicates = duplicates)
    }

    override suspend fun postChoice(body: ChoiceIn): ChoiceOut = writeState { st ->
        val key = "${body.pkg}|${body.notificationKey}|${body.postedAt}"
        val existingId = st.rawTxByKey[key]
        if (existingId != null) {
            val idx = st.transactions.indexOfFirst { it.id == existingId }
            if (idx >= 0) {
                val cur = st.transactions[idx]
                val direction = when (body.kind) {
                    "income" -> "in"
                    else -> "out"
                }
                st.transactions[idx] = cur.copy(
                    kind = body.kind,
                    direction = direction,
                    note = body.note ?: cur.note,
                    category = body.category ?: cur.category,
                    toWallet = body.targetWallet ?: cur.toWallet,
                    amountIdr = body.amountIdr ?: cur.amountIdr,
                )
                return@writeState ChoiceOut(rawId = existingId, transactionId = existingId)
            }
        }
        val amt = body.amountIdr
        if (amt != null && amt > 0L) {
            val txId = nextId(st)
            st.transactions.add(
                TransactionDto(
                    id = txId,
                    occurredAt = body.postedAt,
                    wallet = QuickGuess.WALLET_BY_PACKAGE[body.pkg] ?: "Tunai",
                    direction = if (body.kind == "income") "in" else "out",
                    amountIdr = amt,
                    counterparty = body.note?.take(40),
                    category = body.category ?: if (body.kind == "transfer") null else guessCategory(body.note.orEmpty(), body.kind),
                    kind = body.kind,
                    source = "notification",
                    note = body.note,
                    toWallet = body.targetWallet,
                    toAmountIdr = if (body.kind == "transfer") amt else null,
                ),
            )
            st.rawTxByKey[key] = txId
            return@writeState ChoiceOut(rawId = txId, transactionId = txId)
        }
        ChoiceOut(rawId = nextId(st), transactionId = null)
    }

    override suspend fun postNote(body: RawNoteIn): RawNoteOut = writeState { st ->
        val key = "${body.pkg}|${body.notificationKey}|${body.postedAt}"
        val txId = st.rawTxByKey[key]
        if (txId != null) {
            val idx = st.transactions.indexOfFirst { it.id == txId }
            if (idx >= 0) {
                st.transactions[idx] = st.transactions[idx].copy(note = body.userNote)
                return@writeState RawNoteOut(updated = true, rawId = txId.toInt())
            }
        }
        RawNoteOut(updated = false, rawId = 0)
    }

    override suspend fun parseReceipt(image: MultipartBody.Part): ReceiptParseOut =
        ReceiptParseOut(isReceipt = false, confidence = "low")

    override suspend fun saveReceiptEntry(body: ReceiptSaveIn): ReceiptSaveOut = writeState { st ->
        val id = nextId(st)
        st.transactions.add(
            TransactionDto(
                id = id,
                occurredAt = body.occurredAt ?: nowIso(),
                wallet = body.wallet,
                direction = body.direction,
                amountIdr = body.amountIdr,
                counterparty = body.counterparty,
                category = body.category ?: guessCategory(body.counterparty ?: body.note.orEmpty(), body.kind),
                kind = body.kind,
                source = "receipt",
                note = body.note,
                toWallet = body.targetWallet,
                toAmountIdr = if (body.kind == "transfer") body.amountIdr else null,
            ),
        )
        ReceiptSaveOut(id = id, deduplicated = false)
    }

    // -------------------------------------------------------------------------
    // Tugas (Local tasks + quick Indonesian date parser)
    // -------------------------------------------------------------------------

    override suspend fun tasks(state: String): List<TaskDto> = readState { st ->
        val wantDone = state == "done"
        st.tasks
            .filter { (it.status == "done") == wantDone }
            .sortedWith(compareBy<TaskDto> { it.dueAt == null }.thenBy { it.dueAt ?: "" }.thenByDescending { it.id })
    }

    override suspend fun parseTask(body: TaskTextIn): TaskPreviewDto = parseLocalTaskLine(body.text)

    override suspend fun createTask(body: TaskCreateIn): TaskDto = writeState { st ->
        val parsed = body.text?.takeIf { it.isNotBlank() }?.let { parseLocalTaskLine(it) }
        val title = body.title?.trim()?.takeIf { it.isNotBlank() } ?: parsed?.title ?: body.text?.trim().orEmpty()
        val dueAt = body.dueAt ?: parsed?.dueAt
        val label = body.label?.takeIf { it.isNotBlank() } ?: parsed?.label ?: "pribadi"
        val task = TaskDto(
            id = nextId(st),
            sourceId = 0L,
            title = title.ifBlank { "Tugas baru" },
            type = "manual",
            dueAt = dueAt,
            status = "open",
            label = label,
        )
        st.tasks.add(task)
        task
    }

    override suspend fun patchTask(id: Long, body: TaskPatchIn): TaskDto = writeState { st ->
        val idx = st.tasks.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Tugas #$id tidak ditemukan")
        val updated = st.tasks[idx].copy(status = if (body.done) "done" else "open")
        st.tasks[idx] = updated
        updated
    }

    override suspend fun deleteTask(id: Long): Response<Unit> = writeState { st ->
        st.tasks.removeAll { it.id == id }
        Response.success(Unit)
    }

    override suspend fun taskSources(): List<TaskSourceDto> = emptyList()

    override suspend fun saveTaskSource(body: TaskSourceIn): TaskSourceDto =
        throw IllegalStateException("Sinkronisasi LMS otomatis butuh Server Pribadi.")

    override suspend fun moodleLoginTaskSource(body: MoodleLoginIn): TaskSourceDto =
        throw IllegalStateException("Login V-Class otomatis butuh Server Pribadi.")

    override suspend fun syncTaskSource(id: Long): TaskSourceDto =
        throw IllegalStateException("Sinkronisasi LMS otomatis butuh Server Pribadi.")

    // -------------------------------------------------------------------------
    // Catatan (Keep-style Notes & Checklists)
    // -------------------------------------------------------------------------

    override suspend fun keepNotes(archived: Boolean, label: String, q: String): List<KeepNoteDto> = readState { st ->
        val lbl = label.trim()
        val needle = q.trim().lowercase(Locale.ROOT)
        st.keepNotes
            .asSequence()
            .filter { it.archived == archived }
            .filter { lbl.isEmpty() || it.labels.any { l -> l.equals(lbl, ignoreCase = true) } }
            .filter { note ->
                needle.isEmpty() ||
                    note.title.lowercase(Locale.ROOT).contains(needle) ||
                    note.body.lowercase(Locale.ROOT).contains(needle) ||
                    note.listItems.orEmpty().any { it.text.lowercase(Locale.ROOT).contains(needle) } ||
                    note.labels.any { it.lowercase(Locale.ROOT).contains(needle) }
            }
            .sortedWith(compareByDescending<KeepNoteDto> { it.pinned }.thenByDescending { it.updatedAt }.thenByDescending { it.id })
            .toList()
    }

    override suspend fun createKeepNote(body: KeepNoteCreateIn): KeepNoteDto = writeState { st ->
        val note = KeepNoteDto(
            id = nextId(st),
            title = body.title,
            body = body.body,
            listItems = body.listItems,
            color = body.color,
            pinned = body.pinned,
            archived = false,
            labels = body.labels,
            updatedAt = nowIso(),
        )
        st.keepNotes.add(note)
        note
    }

    override suspend fun patchKeepNote(id: Long, body: JsonObject): KeepNoteDto = writeState { st ->
        val idx = st.keepNotes.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Catatan #$id tidak ditemukan")
        var note = st.keepNotes[idx]
        body["title"]?.jsonPrimitive?.contentOrNull?.let { note = note.copy(title = it) }
        body["body"]?.jsonPrimitive?.contentOrNull?.let { note = note.copy(body = it) }
        if ("list_items" in body) {
            val elem = body["list_items"]
            note = if (elem == null || elem is JsonNull) {
                note.copy(listItems = null)
            } else {
                val items = elem.jsonArray.map { row ->
                    val o = row.jsonObject
                    ChecklistItemDto(
                        text = o["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        checked = o["checked"]?.jsonPrimitive?.booleanOrNull ?: false,
                    )
                }
                note.copy(listItems = items)
            }
        }
        body["color"]?.jsonPrimitive?.contentOrNull?.let { note = note.copy(color = it) }
        body["pinned"]?.jsonPrimitive?.booleanOrNull?.let { note = note.copy(pinned = it) }
        body["archived"]?.jsonPrimitive?.booleanOrNull?.let { note = note.copy(archived = it) }
        if ("labels" in body) {
            val labels = body["labels"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
            note = note.copy(labels = labels)
        }
        note = note.copy(updatedAt = nowIso())
        st.keepNotes[idx] = note
        note
    }

    override suspend fun deleteKeepNote(id: Long): Response<Unit> = writeState { st ->
        st.keepNotes.removeAll { it.id == id }
        Response.success(Unit)
    }

    override suspend fun keepStatus(): KeepStatusDto = KeepStatusDto(configured = true, lastOkAt = nowIso())
    override suspend fun syncKeep(): KeepSyncDto = KeepSyncDto(ok = true)

    // -------------------------------------------------------------------------
    // Scan & Arsip PDF (Local filesDir/local_teras/scans/)
    // -------------------------------------------------------------------------

    override suspend fun uploadScan(
        clientId: RequestBody,
        folder: RequestBody,
        title: RequestBody,
        pages: RequestBody,
        pdf: MultipartBody.Part,
        thumb: MultipartBody.Part?,
    ): ScanDto = writeState { st ->
        val cid = readBodyString(clientId)
        st.scanClientIds[cid]?.let { existingId ->
            st.scans.firstOrNull { it.id == existingId }?.let { return@writeState it }
        }
        val folderPath = readBodyString(folder).trim().trim('/').lowercase(Locale.ROOT).ifBlank { "lainnya" }
        val titleText = readBodyString(title).trim().ifBlank { "Scan" }
        val pageCount = readBodyString(pages).toIntOrNull()?.coerceAtLeast(1) ?: 1

        val id = nextId(st)
        scansDir.mkdirs()
        val pdfBytes = readBodyBytes(pdf.body)
        val pdfFile = File(scansDir, "scan_$id.pdf")
        pdfFile.writeBytes(pdfBytes)
        thumb?.let { t ->
            File(scansDir, "scan_$id.jpg").writeBytes(readBodyBytes(t.body))
        }
        val dto = ScanDto(
            id = id,
            folder = folderPath,
            title = titleText,
            pages = pageCount,
            sizeBytes = pdfBytes.size.toLong(),
            createdAt = nowIso(),
        )
        st.scans.add(dto)
        if (cid.isNotBlank()) st.scanClientIds[cid] = id
        dto
    }

    override suspend fun scans(folder: String?): List<ScanDto> = readState { st ->
        val f = folder?.trim()?.trim('/')?.lowercase(Locale.ROOT)
        st.scans
            .filter { f.isNullOrBlank() || it.folder.equals(f, ignoreCase = true) }
            .sortedByDescending { it.id }
    }

    override suspend fun scanSummary(): ScanSummaryDto = readState { st ->
        val counts = st.scans.groupingBy { it.folder }.eachCount()
        ScanSummaryDto(counts = counts, latest = st.scans.maxByOrNull { it.id })
    }

    override suspend fun scanPdf(id: Long): ResponseBody = withContext(Dispatchers.IO) {
        val file = File(scansDir, "scan_$id.pdf")
        if (!file.exists()) throw NoSuchElementException("PDF #$id tidak ditemukan")
        file.readBytes().toResponseBody("application/pdf".toMediaType())
    }

    override suspend fun scanThumb(id: Long): ResponseBody = withContext(Dispatchers.IO) {
        val file = File(scansDir, "scan_$id.jpg")
        if (!file.exists()) throw NoSuchElementException("Thumbnail #$id tidak ditemukan")
        file.readBytes().toResponseBody("image/jpeg".toMediaType())
    }

    override suspend fun patchScan(id: Long, body: ScanPatch): ScanDto = writeState { st ->
        val idx = st.scans.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Dokumen #$id tidak ditemukan")
        val cur = st.scans[idx]
        val updated = cur.copy(
            title = body.title?.trim()?.takeIf { it.isNotBlank() } ?: cur.title,
            folder = body.folder?.trim()?.trim('/')?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: cur.folder,
        )
        st.scans[idx] = updated
        updated
    }

    override suspend fun appendScanPages(id: Long, pdf: MultipartBody.Part): ScanDto = writeState { st ->
        val idx = st.scans.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Dokumen #$id tidak ditemukan")
        val bytes = readBodyBytes(pdf.body)
        val target = File(scansDir, "scan_$id.pdf")
        target.writeBytes(bytes)
        val updated = st.scans[idx].copy(pages = st.scans[idx].pages + 1, sizeBytes = bytes.size.toLong())
        st.scans[idx] = updated
        updated
    }

    override suspend fun deleteScan(id: Long): Response<Unit> = writeState { st ->
        st.scans.removeAll { it.id == id }
        File(scansDir, "scan_$id.pdf").delete()
        File(scansDir, "scan_$id.jpg").delete()
        Response.success(Unit)
    }

    override suspend fun scanFolders(): List<ScanFolderDto> = readState { st ->
        st.scanFolders.map { f ->
            val docCount = st.scans.count { it.folder == f.path }
            val childCount = st.scanFolders.count { it.parentId == f.id }
            f.copy(docCount = docCount, childCount = childCount)
        }
    }

    override suspend fun createScanFolder(body: ScanFolderCreate): ScanFolderDto = writeState { st ->
        val name = body.name.trim()
        require(name.isNotBlank()) { "Nama folder tidak boleh kosong" }
        val slug = slugify(name)
        val parent = when {
            body.parentId != null -> st.scanFolders.firstOrNull { it.id == body.parentId }
            !body.parentPath.isNullOrBlank() -> st.scanFolders.firstOrNull { it.path == body.parentPath.trim().trim('/') }
            else -> null
        }
        val path = if (parent != null) "${parent.path}/$slug" else slug
        if (st.scanFolders.any { it.path == path }) {
            throw IllegalStateException("Folder '$name' sudah ada")
        }
        val dto = ScanFolderDto(
            id = nextId(st),
            name = name,
            slug = slug,
            parentId = parent?.id,
            path = path,
            isSystem = false,
        )
        st.scanFolders.add(dto)
        dto
    }

    override suspend fun patchScanFolder(id: Long, body: ScanFolderPatch): ScanFolderDto = writeState { st ->
        val idx = st.scanFolders.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Folder #$id tidak ditemukan")
        val cur = st.scanFolders[idx]
        val newName = body.name?.trim()?.takeIf { it.isNotBlank() } ?: cur.name
        val newSlug = slugify(newName)
        val newParentId = when {
            body.moveToRoot -> null
            body.parentId != null -> body.parentId
            else -> cur.parentId
        }
        val parentPath = newParentId?.let { pid -> st.scanFolders.firstOrNull { it.id == pid }?.path }
        val newPath = if (parentPath != null) "$parentPath/$newSlug" else newSlug
        val oldPath = cur.path
        val updated = cur.copy(name = newName, slug = newSlug, parentId = newParentId, path = newPath)
        st.scanFolders[idx] = updated
        if (oldPath != newPath) {
            for (i in st.scans.indices) {
                val s = st.scans[i]
                if (s.folder == oldPath) st.scans[i] = s.copy(folder = newPath)
                else if (s.folder.startsWith("$oldPath/")) {
                    st.scans[i] = s.copy(folder = newPath + s.folder.removePrefix(oldPath))
                }
            }
            for (i in st.scanFolders.indices) {
                val f = st.scanFolders[i]
                if (f.id != id && f.path.startsWith("$oldPath/")) {
                    st.scanFolders[i] = f.copy(path = newPath + f.path.removePrefix(oldPath))
                }
            }
        }
        updated
    }

    override suspend fun deleteScanFolder(id: Long, moveDocsTo: String?): Response<Unit> = writeState { st ->
        val target = st.scanFolders.firstOrNull { it.id == id } ?: return@writeState Response.success(Unit)
        if (target.isSystem) throw IllegalStateException("Folder sistem tidak bisa dihapus")
        val dest = moveDocsTo?.trim()?.trim('/')?.ifBlank { null } ?: "lainnya"
        for (i in st.scans.indices) {
            if (st.scans[i].folder == target.path || st.scans[i].folder.startsWith("${target.path}/")) {
                st.scans[i] = st.scans[i].copy(folder = dest)
            }
        }
        st.scanFolders.removeAll { it.id == id || it.path.startsWith("${target.path}/") }
        Response.success(Unit)
    }

    // -------------------------------------------------------------------------
    // BYOK Gemini Agent (Direct REST call to generativelanguage.googleapis.com)
    // -------------------------------------------------------------------------

    override suspend fun agentStatus(): AgentStatusDto {
        val hasKey = !geminiKeyProvider().isNullOrBlank()
        return AgentStatusDto(
            daemonConfigured = hasKey,
            authState = if (hasKey) "ok" else "api_key_required",
            activeRuns = activeAgentJobs.size,
            pendingApprovals = 0,
            quotaMessage = if (hasKey) null else "Mode Tanpa Server · Masukkan Gemini API Key gratis",
        )
    }

    override suspend fun listAgentModels(): List<AgentModelDto> = BYOK_GEMINI_MODELS

    override suspend fun listAgentSessions(kind: String): List<AgentSessionDto> = readState { st ->
        if (kind == "cron") emptyList()
        else st.agentSessions.sortedWith(compareByDescending<AgentSessionDto> { it.pinned }.thenByDescending { it.updatedAt })
    }

    override suspend fun createAgentSession(body: AgentSessionCreateIn): AgentSessionDto = writeState { st ->
        val now = nowIso()
        val resolvedModel = resolveGeminiModel(body.model)
        val dto = AgentSessionDto(
            id = "local-${UUID.randomUUID().toString().take(8)}",
            kind = "chat",
            title = body.title.ifBlank { "Chat Baru" },
            status = "idle",
            model = resolvedModel,
            mode = "byok",
            createdAt = now,
            updatedAt = now,
        )
        st.agentSessions.add(0, dto)
        st.agentMessages[dto.id] = mutableListOf()
        dto
    }

    override suspend fun patchAgentSession(id: String, body: AgentSessionPatchIn): AgentSessionDto = writeState { st ->
        val idx = st.agentSessions.indexOfFirst { it.id == id }
        if (idx < 0) throw NoSuchElementException("Sesi $id tidak ditemukan")
        val cur = st.agentSessions[idx]
        val updated = cur.copy(
            title = body.title ?: cur.title,
            model = body.model?.let(::resolveGeminiModel) ?: cur.model,
            mode = body.mode ?: cur.mode,
            pinned = body.pinned ?: cur.pinned,
            archived = body.archived ?: cur.archived,
            updatedAt = nowIso(),
        )
        st.agentSessions[idx] = updated
        updated
    }

    override suspend fun deleteAgentSession(id: String) {
        activeAgentJobs.remove(id)?.cancel()
        writeState { st ->
            st.agentSessions.removeAll { it.id == id }
            st.agentMessages.remove(id)
        }
    }

    override suspend fun listAgentMessages(id: String): List<AgentMessageDto> = readState { st ->
        st.agentMessages[id]?.toList().orEmpty()
    }

    override suspend fun sendAgentMessage(id: String, body: AgentMessageIn): AgentAcceptedOut {
        val text = body.content.trim()
        val (modelId, history, contextBrief) = writeState { st ->
            val sIdx = st.agentSessions.indexOfFirst { it.id == id }
            val session = if (sIdx >= 0) {
                st.agentSessions[sIdx]
            } else {
                val created = AgentSessionDto(
                    id = id,
                    title = text.take(42).ifBlank { "Chat Baru" },
                    model = DEFAULT_BYOK_MODEL,
                    mode = "byok",
                    createdAt = nowIso(),
                    updatedAt = nowIso(),
                )
                st.agentSessions.add(0, created)
                created
            }
            val list = st.agentMessages.getOrPut(id) { mutableListOf() }
            list.add(
                AgentMessageDto(
                    id = "u-${nextId(st)}",
                    sessionId = id,
                    role = "user",
                    content = text,
                    createdAt = nowIso(),
                ),
            )
            val updatedTitle = if (session.title == "New Chat" || session.title == "Chat Baru") {
                text.lineSequence().firstOrNull()?.take(48)?.ifBlank { session.title } ?: session.title
            } else {
                session.title
            }
            val updatedIdx = st.agentSessions.indexOfFirst { it.id == id }
            if (updatedIdx >= 0) {
                st.agentSessions[updatedIdx] = session.copy(title = updatedTitle, status = "running", updatedAt = nowIso())
            }
            Triple(resolveGeminiModel(session.model), list.toList(), buildLocalContextBrief(st))
        }

        activeAgentJobs.remove(id)?.cancel()
        val job = ioScope.launch {
            try {
                val apiKey = geminiKeyProvider()?.trim().orEmpty()
                if (apiKey.isBlank()) {
                    markSessionStatus(id, "idle")
                    agentEvents.emit(
                        id to AgentStreamEvent.Error(
                            "Gemini API Key belum dipasang. Tambahkan key gratis dari Google AI Studio di kartu atas atau Pengaturan.",
                        ),
                    )
                    return@launch
                }
                val reply = callGeminiApi(apiKey, modelId, contextBrief, history)
                writeState { st ->
                    val list = st.agentMessages.getOrPut(id) { mutableListOf() }
                    list.add(
                        AgentMessageDto(
                            id = "a-${nextId(st)}",
                            sessionId = id,
                            role = "assistant",
                            content = reply,
                            createdAt = nowIso(),
                        ),
                    )
                    val idx = st.agentSessions.indexOfFirst { it.id == id }
                    if (idx >= 0) {
                        st.agentSessions[idx] = st.agentSessions[idx].copy(status = "idle", updatedAt = nowIso())
                    }
                }
                agentEvents.emit(id to AgentStreamEvent.Token(reply))
                agentEvents.emit(id to AgentStreamEvent.Done("idle"))
            } catch (e: CancellationException) {
                markSessionStatus(id, "idle")
                throw e
            } catch (e: Exception) {
                markSessionStatus(id, "error")
                agentEvents.emit(id to AgentStreamEvent.Error(e.message ?: "Gagal menghubungi Gemini API"))
            } finally {
                activeAgentJobs.remove(id)
            }
        }
        activeAgentJobs[id] = job
        return AgentAcceptedOut(accepted = true, sessionId = id)
    }

    override suspend fun cancelAgentSession(id: String): AgentCancelOut {
        val cancelled = activeAgentJobs.remove(id)?.let { it.cancel(); true } ?: false
        markSessionStatus(id, "idle")
        return AgentCancelOut(cancelled = cancelled)
    }

    override suspend fun getAgentSummaryItems(id: String): AgentSummaryItemsDto = AgentSummaryItemsDto()

    override suspend fun getAgentFilePreview(id: String, path: String): AgentFilePreviewDto =
        AgentFilePreviewDto(path = path, content = "Preview file workspace hanya tersedia pada mode Server Pribadi.")

    override suspend fun listAgentApprovals(status: String): List<AgentApprovalDto> = emptyList()

    override suspend fun resolveAgentApproval(id: String, body: AgentApprovalResolveIn): AgentApprovalDto =
        throw IllegalStateException("Approval hanya aktif pada mode Server Pribadi.")

    override suspend fun listAgentCrons(): List<AgentCronDto> = emptyList()
    override suspend fun createAgentCron(body: AgentCronCreateIn): AgentCronDto =
        throw IllegalStateException("Jadwal cron otomatis butuh Server Pribadi 24/7.")
    override suspend fun patchAgentCron(id: String, body: AgentCronPatchIn): AgentCronDto =
        throw IllegalStateException("Jadwal cron otomatis butuh Server Pribadi 24/7.")
    override suspend fun deleteAgentCron(id: String) = Unit
    override suspend fun runAgentCronNow(id: String): AgentAcceptedOut = AgentAcceptedOut(accepted = false)

    // -------------------------------------------------------------------------
    // Server-only modules (graceful local stubs)
    // -------------------------------------------------------------------------

    override suspend fun laptopStatus(): LaptopStatusDto = LaptopStatusDto(online = false)

    override suspend fun laptopIntervene(body: LaptopInterveneIn): LaptopInterveneOut =
        throw IllegalStateException("Pantau & Remote Laptop butuh Server Pribadi.")

    override suspend fun serverStats(): ServerStatsDto = ServerStatsDto(
        uptimeS = 0,
        cpuPercent = 0.0,
        cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
        mem = ServerMemDto(totalMb = 0, availableMb = 0, usedMb = 0, swapTotalMb = 0, swapUsedMb = 0),
        teras = listOf(TerasServiceDto("mode-lokal", "running", "Data tersimpan langsung di HP")),
    )

    override suspend fun serverAction(id: String): ServerActionDto =
        ServerActionDto(id = id, message = "Aksi server hanya tersedia saat tersambung ke Server Pribadi.")

    override suspend fun inbox(): List<InboxItemDto> = emptyList()
    override suspend fun inboxDone(id: Long): Response<Unit> = Response.success(Unit)
    override suspend fun inboxHermesDone(id: Long): Response<Unit> = Response.success(Unit)

    override suspend fun hermesSessions(): List<HermesSessionDto> = emptyList()
    override suspend fun createHermesSession(body: HermesSessionCreateIn): HermesSessionDto =
        HermesSessionDto(1L, body.title ?: "Chat")
    override suspend fun renameHermesSession(id: Long, body: HermesSessionPatchIn): HermesSessionDto =
        HermesSessionDto(id, body.title)
    override suspend fun deleteHermesSession(id: Long): Response<Unit> = Response.success(Unit)
    override suspend fun hermesChat(body: HermesChatIn): List<HermesMessageDto> = emptyList()
    override suspend fun uploadHermesAttachment(file: MultipartBody.Part): AttachmentDto =
        throw IllegalStateException("Lampiran server tidak aktif di Mode Lokal.")
    override suspend fun hermesAttachments(): List<AttachmentDto> = emptyList()
    override suspend fun hermesMessages(sessionId: Long?, afterId: Long, limit: Int): List<HermesMessageDto> = emptyList()
    override suspend fun hermesApprove(id: Long): HermesDecisionDto = HermesDecisionDto(id, "rejected")
    override suspend fun hermesReject(id: Long): HermesDecisionDto = HermesDecisionDto(id, "rejected")
    override suspend fun hermesStatus(): HermesStatusDto = HermesStatusDto(reachable = false)

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private suspend fun markSessionStatus(id: String, status: String) {
        writeState { st ->
            val idx = st.agentSessions.indexOfFirst { it.id == id }
            if (idx >= 0) st.agentSessions[idx] = st.agentSessions[idx].copy(status = status, updatedAt = nowIso())
        }
    }

    private fun buildLocalContextBrief(st: LocalState): String {
        val today = todayDate()
        val ym = YearMonth.from(today)
        val monthTxs = st.transactions.filter {
            val d = txDate(it)
            d.year == ym.year && d.monthValue == ym.monthValue
        }
        val spentMonth = monthTxs.filter { it.kind == "spending" }.sumOf { it.amountIdr }
        val incomeMonth = monthTxs.filter { it.kind == "income" }.sumOf { it.amountIdr }
        val topCats = monthTxs.filter { it.kind == "spending" }
            .groupBy { it.category ?: "Lainnya" }
            .mapValues { (_, list) -> list.sumOf { it.amountIdr } }
            .entries.sortedByDescending { it.value }.take(4)
            .joinToString(", ") { "${it.key}: Rp${it.value}" }
            .ifBlank { "belum ada" }
        val openTasks = st.tasks.filter { it.status != "done" }
            .sortedBy { it.dueAt ?: "9999" }
            .take(8)
            .joinToString("; ") { t ->
                val due = t.dueAt?.take(10)?.let { " (deadline $it)" }.orEmpty()
                "${t.title}$due"
            }
            .ifBlank { "tidak ada" }
        val noteCount = st.keepNotes.count { !it.archived }
        val scanCount = st.scans.size
        return buildString {
            appendLine("Kamu adalah Asisten AI pribadi di dalam aplikasi Android 'Teras' (Mode Tanpa Server / Lokal).")
            appendLine("Jawab ringkas, ramah, terstruktur pakai Markdown, dalam bahasa Indonesia (kecuali user minta bahasa lain).")
            appendLine("Ringkasan data lokal pengguna per $today:")
            appendLine("- Pengeluaran bulan ini: Rp$spentMonth | Pemasukan bulan ini: Rp$incomeMonth | Kategori teratas: $topCats")
            st.budgetMonthlyIdr?.let { appendLine("- Budget bulanan: Rp$it") }
            appendLine("- Tugas aktif (${st.tasks.count { it.status != "done" }}): $openTasks")
            appendLine("- Catatan aktif: $noteCount | Dokumen arsip scan: $scanCount")
        }
    }

    private fun callGeminiApi(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        history: List<AgentMessageDto>,
    ): String {
        val payload = buildJsonObject {
            put(
                "system_instruction",
                buildJsonObject {
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", JsonPrimitive(systemPrompt)) }) })
                },
            )
            put(
                "contents",
                buildJsonArray {
                    history.takeLast(20).forEach { m ->
                        val role = if (m.role == "assistant") "model" else "user"
                        add(
                            buildJsonObject {
                                put("role", JsonPrimitive(role))
                                put("parts", buildJsonArray { add(buildJsonObject { put("text", JsonPrimitive(m.content)) }) })
                            },
                        )
                    }
                },
            )
        }

        val url = "${geminiBaseUrl.trimEnd('/')}/v1beta/models/$modelId:generateContent"
        val req = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val apiMsg = runCatching {
                    json.parseToJsonElement(raw).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                val hint = when (resp.code) {
                    400, 401, 403 -> "API Key Gemini tidak valid atau ditolak (${resp.code}). Cek ulang di Pengaturan."
                    404 -> "Model $modelId tidak tersedia. Coba pilih Gemini 2.5 Flash di chip model."
                    429 -> "Kuota gratis Gemini sedang penuh (429). Coba lagi sebentar atau ganti ke Flash-Lite."
                    else -> "Gemini API error (${resp.code})"
                }
                throw IllegalStateException(if (apiMsg != null) "$hint ($apiMsg)" else hint)
            }
            val root = json.parseToJsonElement(raw).jsonObject
            val parts = root["candidates"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                .orEmpty()
            val text = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("")
                .trim()
            return text.ifBlank { "(Gemini tidak mengembalikan teks jawaban.)" }
        }
    }

    private fun resolveGeminiModel(requested: String?): String {
        val clean = requested?.trim().orEmpty()
        return if (BYOK_GEMINI_MODELS.any { it.id == clean }) clean else DEFAULT_BYOK_MODEL
    }

    private fun parseLocalTaskLine(raw: String): TaskPreviewDto {
        val clean = raw.trim()
        val lower = clean.lowercase(Locale.ROOT)
        val today = todayDate()
        var targetDate: LocalDate? = null
        var title = clean

        when {
            Regex("""\bhari\s+ini\b""").containsMatchIn(lower) -> {
                targetDate = today
                title = title.replace(Regex("""(?i)\bhari\s+ini\b"""), "")
            }
            Regex("""\bbesok\b""").containsMatchIn(lower) -> {
                targetDate = today.plusDays(1)
                title = title.replace(Regex("""(?i)\bbesok\b"""), "")
            }
            Regex("""\blusa\b""").containsMatchIn(lower) -> {
                targetDate = today.plusDays(2)
                title = title.replace(Regex("""(?i)\blusa\b"""), "")
            }
            else -> {
                for ((name, dow) in ID_WEEKDAYS) {
                    val rx = Regex("""(?i)\b$name\b""")
                    if (rx.containsMatchIn(title)) {
                        targetDate = today.with(TemporalAdjusters.nextOrSame(dow))
                        title = title.replace(rx, "")
                        break
                    }
                }
            }
        }

        var hour = 23
        var minute = 59
        val timeRx = Regex("""(?i)\b(?:jam\s+)?(\d{1,2})[:.](\d{2})\b""")
        val timeMatch = timeRx.find(title)
        if (timeMatch != null) {
            hour = timeMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 23
            minute = timeMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 59
            title = title.replaceFirst(timeMatch.value, "")
            if (targetDate == null) targetDate = today
        }

        val dueAt = targetDate?.let { d ->
            ZonedDateTime.of(d, LocalTime.of(hour, minute), zoneId).toInstant().toString()
        }
        val finalTitle = title.replace(Regex("""\s+"""), " ").trim().ifBlank { clean.ifBlank { "Tugas baru" } }
        return TaskPreviewDto(title = finalTitle, dueAt = dueAt, label = "pribadi")
    }

    private fun walletDelta(walletName: String, txs: List<TransactionDto>): Long {
        var sum = 0L
        for (tx in txs) {
            when (tx.kind) {
                "income" -> if (tx.wallet.equals(walletName, ignoreCase = true)) sum += tx.amountIdr
                "spending", "saving" -> if (tx.wallet.equals(walletName, ignoreCase = true)) sum -= tx.amountIdr
                "investment" -> if (tx.wallet.equals(walletName, ignoreCase = true)) {
                    sum += if (tx.direction == "in") tx.amountIdr else -tx.amountIdr
                }
                "transfer" -> {
                    if (tx.wallet.equals(walletName, ignoreCase = true)) sum -= tx.amountIdr
                    if (tx.toWallet.equals(walletName, ignoreCase = true)) sum += (tx.toAmountIdr ?: tx.amountIdr)
                }
            }
        }
        return sum
    }

    private fun recomputeGoal(g: GoalDto, txs: List<TransactionDto>, ym: YearMonth): GoalDto {
        val progress = when (g.type) {
            "spending_cap" -> txs.filter {
                val d = txDate(it)
                it.kind == "spending" &&
                    d.year == ym.year && d.monthValue == ym.monthValue &&
                    (g.category.isNullOrBlank() || it.category.equals(g.category, ignoreCase = true))
            }.sumOf { it.amountIdr }
            else -> txs.filter { it.goalId == g.id }.sumOf { it.amountIdr }
        }
        val pct = if (g.targetIdr > 0L) (progress.toDouble() / g.targetIdr.toDouble()) * 100.0 else 0.0
        val state = when {
            g.type == "spending_cap" && pct >= 100.0 -> "over"
            g.type == "spending_cap" && pct >= 80.0 -> "warn"
            g.type != "spending_cap" && pct >= 100.0 -> "reached"
            else -> "on_track"
        }
        return g.copy(status = GoalStatusDto(progress, g.targetIdr, pct, state))
    }

    private fun buildShares(txs: List<TransactionDto>, total: Long, catalog: List<CategoryDto>): List<CategoryShare> {
        if (total <= 0L) return emptyList()
        val tokenMap = catalog.associate { it.name.lowercase(Locale.ROOT) to it.colourToken }
        return txs.groupBy { it.category ?: "Lainnya" }
            .map { (name, list) ->
                val sum = list.sumOf { it.amountIdr }
                CategoryShare(
                    name = name,
                    amount = sum,
                    share = sum.toDouble() / total.toDouble(),
                    colourToken = tokenMap[name.lowercase(Locale.ROOT)] ?: "gray/charcoal",
                )
            }
            .sortedByDescending { it.amount }
    }

    private fun buildDays(start: LocalDate, end: LocalDate, txs: List<TransactionDto>): List<DayDto> {
        val byDay = txs.filter { it.kind == "spending" }.groupBy { txDate(it) }
            .mapValues { (_, list) -> list.sumOf { it.amountIdr } }
        val result = mutableListOf<DayDto>()
        var d = start
        var guard = 0
        while (!d.isAfter(end) && guard < 40) {
            result.add(DayDto(date = d.toString(), spent = byDay[d] ?: 0L))
            d = d.plusDays(1)
            guard++
        }
        return result
    }

    private fun buildWeekPairs(
        curStart: LocalDate,
        curEnd: LocalDate,
        prevStart: LocalDate,
        curTxs: List<TransactionDto>,
        prevTxs: List<TransactionDto>,
    ): List<WeekPair> {
        val pairs = mutableListOf<WeekPair>()
        var idx = 1
        var s = curStart
        var ps = prevStart
        while (!s.isAfter(curEnd) && idx <= 5) {
            val e = minOf(s.plusDays(6), curEnd)
            val pe = ps.plusDays(6)
            val curSpend = curTxs.filter { it.kind == "spending" && valInRange(txDate(it), s, e) }.sumOf { it.amountIdr }
            val prevSpend = prevTxs.filter { it.kind == "spending" && valInRange(txDate(it), ps, pe) }.sumOf { it.amountIdr }
            val curInc = curTxs.filter { it.kind == "income" && valInRange(txDate(it), s, e) }.sumOf { it.amountIdr }
            val prevInc = prevTxs.filter { it.kind == "income" && valInRange(txDate(it), ps, pe) }.sumOf { it.amountIdr }
            pairs.add(WeekPair("M$idx", curSpend, prevSpend, s.toString(), e.toString(), curInc, prevInc))
            s = s.plusDays(7)
            ps = ps.plusDays(7)
            idx++
        }
        return pairs
    }

    private fun pctChange(cur: Long, prev: Long): Double? =
        if (prev <= 0L) null else ((cur - prev).toDouble() / prev.toDouble()) * 100.0

    private fun valInRange(d: LocalDate, start: LocalDate, end: LocalDate): Boolean =
        !d.isBefore(start) && !d.isAfter(end)

    private fun readBodyBytes(body: RequestBody): ByteArray {
        val buf = Buffer()
        body.writeTo(buf)
        return buf.readByteArray()
    }

    private fun readBodyString(body: RequestBody): String =
        readBodyBytes(body).toString(Charsets.UTF_8)

    private fun slugify(name: String): String =
        name.lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9]+"""), "-")
            .trim('-')
            .ifBlank { "folder" }

    private fun LocalReviewRecord.toDto() = ReviewItemDto(
        id = id,
        source = "notification",
        `package` = pkg,
        title = title,
        text = text,
        bigText = bigText,
        postedAt = postedAt,
    )

    private data class RangePair(
        val curStart: LocalDate,
        val curEnd: LocalDate,
        val prevStart: LocalDate,
        val prevEnd: LocalDate,
    )

    private data class QuickCashParsed(
        val amountIdr: Long,
        val direction: String,
        val note: String?,
    )

    private fun parseQuickCashLine(raw: String): QuickCashParsed? {
        val trimmed = raw.trim()
        val isIncome = trimmed.startsWith("+") ||
            Regex("""(?i)\b(masuk|gaji|bonus|kiriman|terima|pemasukan)\b""").containsMatchIn(trimmed)
        val tokens = trimmed.removePrefix("+").removePrefix("-").trim().split(Regex("""\s+"""))
        var amount: Long? = null
        val kept = mutableListOf<String>()
        for (tok in tokens) {
            val candidate = if (amount == null) parseCompactAmount(tok) else null
            if (candidate != null) {
                amount = candidate
            } else {
                kept.add(tok)
            }
        }
        val finalAmount = amount ?: return null
        return QuickCashParsed(
            amountIdr = finalAmount,
            direction = if (isIncome) "in" else "out",
            note = kept.joinToString(" ").trim().ifBlank { null },
        )
    }

    private fun parseCompactAmount(raw: String): Long? {
        val s = raw.lowercase(Locale.ROOT).replace("rp", "").replace("idr", "")
        val m = Regex("""^(\d+(?:[.,]\d+)*)(rb|ribu|k|jt|juta)?$""").matchEntire(s) ?: return null
        val (num, suffix) = m.destructured
        val value = when (suffix) {
            "" -> num.replace(".", "").replace(",", "").toBigDecimalOrNull()
            else -> {
                val mult = if (suffix == "jt" || suffix == "juta") 1_000_000L else 1_000L
                num.replace(",", ".").toBigDecimalOrNull()?.multiply(BigDecimal(mult))
            }
        } ?: return null
        return runCatching { value.longValueExact() }.getOrNull()?.takeIf { it > 0L }
    }

    private fun guessCategory(text: String, kind: String): String {
        val s = text.lowercase(Locale.ROOT)
        if (kind == "income") {
            return when {
                Regex("""gaji|payroll|salary""").containsMatchIn(s) -> "Gaji"
                Regex("""bonus|hadiah|thr|insentif""").containsMatchIn(s) -> "Bonus"
                Regex("""jual|order|proyek|client|freelance""").containsMatchIn(s) -> "Usaha"
                Regex("""kirim|ortu|orang tua|transfer""").containsMatchIn(s) -> "Kiriman"
                else -> "Lainnya"
            }
        }
        return when {
            Regex("""makan|kopi|cafe|kafe|warteg|bakso|mie|nasi|ayam|sate|minum|snack|gofood|grabfood|shopeefood|roti|teh|es""").containsMatchIn(s) -> "Makan"
            Regex("""bensin|pertamina|parkir|gojek|grab|maxim|ojek|kereta|krl|mrt|bus|transjakarta|tol""").containsMatchIn(s) -> "Transport"
            Regex("""listrik|pln|air|pdam|pulsa|kuota|internet|wifi|kos|sewa|tagihan|bpjs""").containsMatchIn(s) -> "Tagihan"
            Regex("""shopee|tokopedia|lazada|indomaret|alfamart|supermarket|belanja|baju|sepatu""").containsMatchIn(s) -> "Belanja"
            Regex("""obat|apotek|dokter|klinik|rs|rumah sakit|vitamin""").containsMatchIn(s) -> "Kesehatan"
            Regex("""buku|print|fotokopi|kuliah|kampus|kursus|ujian""").containsMatchIn(s) -> "Kuliah"
            Regex("""bioskop|netflix|spotify|game|steam|nonton|hiburan""").containsMatchIn(s) -> "Hiburan"
            else -> "Lainnya"
        }
    }

    private fun looksLikeMoneyText(full: String): Boolean {
        val s = full.lowercase(Locale.ROOT)
        if (Regex("""otp|verifikasi|login|promo|diskon|voucher|cashback|sale""").containsMatchIn(s)) return false
        return Regex("""\b(?:rp|idr)\.?\s*\d""").containsMatchIn(s)
    }

    companion object {
        const val LOCAL_BASE_URL = "local://teras"
        const val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com"
        const val DEFAULT_BYOK_MODEL = "gemini-2.5-flash"

        val BYOK_GEMINI_MODELS = listOf(
            AgentModelDto("gemini-2.5-flash", "Gemini 2.5 Flash (Stabil & Cepat)", "Gemini BYOK"),
            AgentModelDto("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite (Super Ringan)", "Gemini BYOK"),
            AgentModelDto("gemini-3.6-flash", "Gemini 3.6 Flash (Terbaru)", "Gemini BYOK"),
        )

        private val DEFAULT_WALLETS = listOf(
            WalletDto(1, "Tunai", "cash"),
            WalletDto(2, "BRImo", "bank"),
            WalletDto(3, "Jago", "bank"),
            WalletDto(4, "GoPay", "ewallet"),
            WalletDto(5, "DANA", "ewallet"),
            WalletDto(6, "ShopeePay", "ewallet"),
            WalletDto(7, "LinkAja", "ewallet"),
            WalletDto(8, "JakOne", "bank"),
        )

        private val SPENDING_CATEGORIES = listOf(
            CategoryDto(1, "Makan", "orange/main", "restaurant", "spending"),
            CategoryDto(2, "Transport", "blue/slate", "directions_car", "spending"),
            CategoryDto(3, "Belanja", "pink/coral", "shopping_bag", "spending"),
            CategoryDto(4, "Tagihan", "amber/gold", "receipt_long", "spending"),
            CategoryDto(5, "Hiburan", "purple/iris", "movie", "spending"),
            CategoryDto(6, "Kesehatan", "green/sage", "medical_services", "spending"),
            CategoryDto(7, "Kuliah", "teal/ocean", "school", "spending"),
            CategoryDto(8, "Lainnya", "gray/charcoal", "category", "spending"),
        )

        private val INCOME_CATEGORIES = listOf(
            CategoryDto(101, "Gaji", "green/sage", "payments", "income"),
            CategoryDto(102, "Kiriman", "blue/slate", "account_balance", "income"),
            CategoryDto(103, "Bonus", "amber/gold", "card_giftcard", "income"),
            CategoryDto(104, "Usaha", "orange/main", "storefront", "income"),
            CategoryDto(105, "Lainnya", "gray/charcoal", "category", "income"),
        )

        private val ID_WEEKDAYS = listOf(
            "senin" to DayOfWeek.MONDAY,
            "selasa" to DayOfWeek.TUESDAY,
            "rabu" to DayOfWeek.WEDNESDAY,
            "kamis" to DayOfWeek.THURSDAY,
            "jumat" to DayOfWeek.FRIDAY,
            "sabtu" to DayOfWeek.SATURDAY,
            "minggu" to DayOfWeek.SUNDAY,
        )

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
