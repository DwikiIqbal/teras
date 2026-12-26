package id.dwiki.pusatpribadi.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockTest {
    private var now = 0L
    private val lock = AppLock(timeoutMs = 60_000) { now }

    @Test
    fun disabledNeverLocks() {
        assertFalse(lock.shouldLock(enabled = false))
    }

    @Test
    fun locksOnColdStartUntilUnlocked() {
        assertTrue(lock.shouldLock(enabled = true))
        lock.unlocked()
        assertFalse(lock.shouldLock(enabled = true))
    }

    @Test
    fun shortTripToAnotherAppStaysOpen() {
        lock.unlocked()
        lock.backgrounded(); now += 30_000
        assertFalse(lock.shouldLock(enabled = true))
    }

    @Test
    fun aMinuteAwayLocksAgain() {
        lock.unlocked()
        lock.backgrounded(); now += 60_000
        assertTrue(lock.shouldLock(enabled = true))
    }

    @Test
    fun turningLockOnWhileOpenDoesNotKickTheOwnerOut() {
        lock.unlocked()
        assertFalse(lock.shouldLock(enabled = true))
    }
}
