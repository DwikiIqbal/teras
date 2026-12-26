package id.dwiki.pusatpribadi.receipt

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotFilterTest {

    @Test
    fun acceptsPicturesScreenshotsWithin30Seconds() {
        val nowSec = 1_797_240_000L
        assertTrue(
            ScreenshotWatcher.isCandidateScreenshot(
                relativePath = "Pictures/Screenshots/",
                displayName = "capture.png",
                dateAddedSec = nowSec - 10L,
                nowSec = nowSec,
            ),
        )
    }

    @Test
    fun acceptsScreenshotDisplayNameWithin30Seconds() {
        val nowSec = 1_797_240_000L
        assertTrue(
            ScreenshotWatcher.isCandidateScreenshot(
                relativePath = "DCIM/Other/",
                displayName = "Screenshot_20261214_101500_Shopee.png",
                dateAddedSec = nowSec - 30L,
                nowSec = nowSec,
            ),
        )
    }

    @Test
    fun rejectsCameraPhotos() {
        val nowSec = 1_797_240_000L
        assertFalse(
            ScreenshotWatcher.isCandidateScreenshot(
                relativePath = "DCIM/Camera/",
                displayName = "20261214_101500.jpg",
                dateAddedSec = nowSec - 2L,
                nowSec = nowSec,
            ),
        )
    }

    @Test
    fun rejectsScreenshotsOlderThan30Seconds() {
        val nowSec = 1_797_240_000L
        assertFalse(
            ScreenshotWatcher.isCandidateScreenshot(
                relativePath = "Pictures/Screenshots/",
                displayName = "Screenshot_20261214_101400.png",
                dateAddedSec = nowSec - 31L,
                nowSec = nowSec,
            ),
        )
    }

    @Test
    fun deduplicatesRepeatedMediaId() {
        val dedup = ScreenshotDeduplicator()
        assertTrue(dedup.claim(101L))
        assertFalse(dedup.claim(101L))
        assertTrue(dedup.claim(102L))
        assertFalse(dedup.claim(102L))
    }
}
