package id.dwiki.pusatpribadi.lock

/**
 * When the optional app lock is on, Teras asks for fingerprint/face/PIN on a cold start and after it has been
 * in the background for [timeoutMs]. A quick trip to another app (e.g. to copy an amount) stays open.
 */
class AppLock(private val timeoutMs: Long = 60_000, private val now: () -> Long = System::currentTimeMillis) {
    private var open = false
    private var backgroundAt: Long? = null

    fun shouldLock(enabled: Boolean): Boolean {
        if (!enabled) return false
        if (!open) return true
        val since = backgroundAt ?: return false
        return now() - since >= timeoutMs
    }

    fun unlocked() {
        open = true
        backgroundAt = null
    }

    fun backgrounded() {
        if (open) backgroundAt = now()
    }

    fun relock() {
        open = false
        backgroundAt = null
    }
}
