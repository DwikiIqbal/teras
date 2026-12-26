package id.dwiki.pusatpribadi

import android.content.Context
import id.dwiki.pusatpribadi.capture.CaptureHandler
import id.dwiki.pusatpribadi.capture.DirectReplyNotifier
import id.dwiki.pusatpribadi.capture.NoteRepository
import id.dwiki.pusatpribadi.data.DataStoreJsonCache
import id.dwiki.pusatpribadi.data.DuitRepository
import id.dwiki.pusatpribadi.data.HermesRepository
import id.dwiki.pusatpribadi.data.TugasRepository
import id.dwiki.pusatpribadi.data.local.AppDatabase
import id.dwiki.pusatpribadi.data.pusatCacheStore
import id.dwiki.pusatpribadi.data.remote.AgentStreamClient
import id.dwiki.pusatpribadi.data.remote.ApiFactory
import id.dwiki.pusatpribadi.data.remote.PusatApi
import id.dwiki.pusatpribadi.data.settings.KeystoreSecretStore
import id.dwiki.pusatpribadi.data.settings.SecretStore
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.data.settings.pusatDataStore
import id.dwiki.pusatpribadi.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

/** Manual dependency container. */
class AppContainer(val context: Context) {
    /** Lives as long as the process; never cancelled (capture writes must not be dropped). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settings: SettingsStore by lazy { SettingsStore(context.pusatDataStore) }
    val secrets: SecretStore by lazy { KeystoreSecretStore(context) }
    val database: AppDatabase by lazy { AppDatabase.create(context) }

    val tugas: TugasRepository by lazy { TugasRepository(api = ::api, cache = DataStoreJsonCache(context.pusatCacheStore)) }

    val server: id.dwiki.pusatpribadi.data.ServerRepository by lazy { id.dwiki.pusatpribadi.data.ServerRepository(api = ::api) }

    val duit: DuitRepository by lazy { DuitRepository(api = ::api, cache = DataStoreJsonCache(context.pusatCacheStore)) }

    val hermes: HermesRepository by lazy { HermesRepository(api = ::api) }

    val agentStream: AgentStreamClient by lazy { AgentStreamClient() }

    val noteRepository: NoteRepository by lazy {
        NoteRepository(
            outbox = database.outboxDao(),
            pendingNotes = database.pendingNoteDao(),
            enqueueSync = { SyncScheduler.enqueueSoon(context) },
        )
    }

    val directReplyNotifier: DirectReplyNotifier by lazy { DirectReplyNotifier(context) }

    val scans: id.dwiki.pusatpribadi.scan.ScanRepository by lazy {
        id.dwiki.pusatpribadi.scan.ScanRepository(context, database.pendingScanDao(), enqueueSync = { SyncScheduler.enqueueSoon(context) })
    }

    val quickCard: id.dwiki.pusatpribadi.quickcard.QuickCardController by lazy {
        id.dwiki.pusatpribadi.quickcard.QuickCardController(
            context = context,
            queue = id.dwiki.pusatpribadi.quickcard.CardQueue(),
            choices = database.pendingChoiceDao(),
            enqueueSync = { SyncScheduler.enqueueSoon(context) },
            themeMode = { settings.themeMode },
            quickCardStyle = { settings.quickCardStyle },
            reduceMotion = { settings.reduceMotion },
            onSaved = { directReplyNotifier.cancel(DirectReplyNotifier.notificationId(it.pkg, it.key, it.postedAtEpochMs)) },
        )
    }

    val captureHandler: CaptureHandler by lazy {
        CaptureHandler(
            dao = database.outboxDao(),
            markSeen = settings::markSeen,
            enqueueSync = { SyncScheduler.enqueueSoon(context) },
            onPromptCandidate = { outboxId, captured ->
                directReplyNotifier.prompt(outboxId, captured)
            },
            onCardCandidate = { _, captured ->
                val item = id.dwiki.pusatpribadi.quickcard.shouldShowCard(
                    quickCard.canDraw(), settings.quickCardEnabled.first(), captured)
                item?.let { quickCard.queue.offer(it) }
            },
        )
    }

    suspend fun credentials(): Pair<String, String>? {
        val url = settings.serverUrl.first() ?: return null
        val token = secrets.getToken() ?: return null
        return url to token
    }

    /** The API client, or null until both server URL and token are saved. */
    suspend fun api(): PusatApi? {
        val (url, token) = credentials() ?: return null
        return ApiFactory.create(url, token)
    }
}
