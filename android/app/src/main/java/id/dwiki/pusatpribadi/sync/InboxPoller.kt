package id.dwiki.pusatpribadi.sync

import android.content.Context
import id.dwiki.pusatpribadi.data.remote.InboxItemDto
import id.dwiki.pusatpribadi.data.remote.PusatApi
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal fun parseSeenKeys(raw: String): List<String> = raw.split(',').mapNotNull { token ->
    val t = token.trim()
    when {
        t.isEmpty() -> null
        ':' in t -> t
        t.toLongOrNull() != null -> "gmail:$t"
        else -> null
    }
}

/** Inbox keys ("<kind>:<id>") already shown as a notification, so a poll never shows the same one twice. Newest 200 kept. */
interface SeenInbox {
    operator fun contains(key: String): Boolean
    fun add(key: String)

    operator fun contains(id: Long): Boolean = contains("gmail:$id")
    fun add(id: Long) = add("gmail:$id")
}

open class MemorySeenInbox : SeenInbox {
    protected val keys = ArrayDeque<String>()
    override operator fun contains(key: String) = key in keys
    override fun add(key: String) {
        if (key in keys) return
        keys.addLast(key)
        while (keys.size > MAX_SEEN) keys.removeFirst()
    }

    companion object { const val MAX_SEEN = 200 }
}

class PrefsSeenInbox(context: Context) : MemorySeenInbox() {
    private val prefs = context.getSharedPreferences("inbox_seen", Context.MODE_PRIVATE)

    init {
        parseSeenKeys(prefs.getString(KEY, "").orEmpty()).forEach(keys::addLast)
    }

    override fun add(key: String) {
        super.add(key)
        prefs.edit().putString(KEY, keys.joinToString(",")).apply()
    }

    private companion object { const val KEY = "ids" }
}

/** Gmail-only transactions and Hermes proactive events polled every 15m (spec §7/§8): shows each open item once. */
class InboxPoller(
    private val api: suspend () -> PusatApi?,
    private val seen: SeenInbox,
    private val show: (InboxItemDto) -> Boolean,
) {
    /** Returns how many new items were shown; an item that could not be shown is tried on the next poll. */
    suspend fun pollOnce(): Int {
        val client = api() ?: return 0
        var shown = 0
        for (item in client.inbox()) {
            val key = "${item.kind}:${item.id}"
            if (key in seen) continue
            if (show(item)) {
                seen.add(key)
                if (item.kind == "hermes") {
                    try {
                        client.inboxHermesDone(item.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Local seen key still deduplicates; server retry happens on subsequent events.
                    }
                }
                shown++
            }
        }
        return shown
    }
}

/** A Direct Reply typed on a Gmail-only prompt: note on the transaction, then the inbox item is closed. */
class InboxReplySender(private val api: suspend () -> PusatApi?) {
    suspend fun send(transactionId: Long, inboxId: Long, note: String): Boolean = try {
        val client = api() ?: throw IllegalStateException("not configured")
        client.patchTransaction(transactionId, buildJsonObject { put("note", JsonPrimitive(note.trim())) })
        client.inboxDone(inboxId)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** The prompt was swiped away: the owner chose not to add a note, so the server stops listing it. */
    suspend fun dismiss(inboxId: Long): Boolean = try {
        (api() ?: throw IllegalStateException("not configured")).inboxDone(inboxId)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
}
