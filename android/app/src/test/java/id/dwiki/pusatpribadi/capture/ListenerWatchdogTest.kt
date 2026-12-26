package id.dwiki.pusatpribadi.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerWatchdogTest {
    private val now = 100_000_000_000L
    private val hour = 3_600_000L

    @Test
    fun noRebindWithoutPermission() {
        assertFalse(ListenerWatchdog.shouldRebind(null, now, granted = false))
        assertFalse(ListenerWatchdog.shouldRebind(now - 10 * hour, now, granted = false))
    }

    @Test
    fun rebindWhenNeverSeen() {
        assertTrue(ListenerWatchdog.shouldRebind(null, now, granted = true))
    }

    @Test
    fun rebindWhenSilentMoreThanSixHours() {
        assertTrue(ListenerWatchdog.shouldRebind(now - 6 * hour - 1, now, granted = true))
    }

    @Test
    fun noRebindWhenSeenRecently() {
        assertFalse(ListenerWatchdog.shouldRebind(now - 5 * hour, now, granted = true))
        assertFalse(ListenerWatchdog.shouldRebind(now - 6 * hour, now, granted = true))
    }
}
