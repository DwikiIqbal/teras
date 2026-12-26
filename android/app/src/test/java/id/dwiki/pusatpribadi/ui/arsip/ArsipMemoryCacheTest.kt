package id.dwiki.pusatpribadi.ui.arsip

import android.graphics.Bitmap
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.local.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ArsipMemoryCacheTest {

    private fun dummyBitmap(): Bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.RGB_565)

    @Test
    fun thumbCacheCapsAt24EntriesAndEvictsOldest() {
        val cache = ThumbCache()
        assertEquals(24, cache.maxSize)

        for (id in 1L..30L) {
            cache[id] = dummyBitmap()
        }

        assertTrue("Expected cache size <= 24, got ${cache.size}", cache.size <= 24)
        assertEquals(24, cache.size)
        for (evictedId in 1L..6L) {
            assertNull("Expected oldest entry $evictedId to be evicted", cache[evictedId])
        }
        for (retainedId in 7L..30L) {
            assertNotNull("Expected recent entry $retainedId to be retained", cache[retainedId])
        }
    }

    @Test
    fun thumbCacheEvictAllAndClearEmptyCacheCompletely() {
        val cache = ThumbCache()
        for (id in 1L..10L) {
            cache[id] = dummyBitmap()
        }
        assertEquals(10, cache.size)

        cache.clear()
        assertEquals(0, cache.size)
        assertNull(cache[1L])
        assertNull(cache[10L])

        cache[42L] = dummyBitmap()
        assertEquals(1, cache.size)
        cache.evictAll()
        assertEquals(0, cache.size)
        assertNull(cache[42L])
    }

    @Test
    fun arsipViewModelBoundsThumbCacheAndEvictsOnCleared() {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            val store = ViewModelStore()
            val vm = ArsipViewModel(api = { null }, pendingDao = db.pendingScanDao())
            // Register via ViewModelProvider-style clearing using reflection-free ViewModelStore
            val provider = androidx.lifecycle.ViewModelProvider(
                store,
                object : androidx.lifecycle.ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = vm as T
                },
            )
            val managed = provider[ArsipViewModel::class.java]

            for (id in 1L..30L) {
                managed.thumbs[id] = dummyBitmap()
            }
            assertEquals(24, managed.thumbs.size)

            store.clear()
            assertEquals(0, managed.thumbs.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun pdfPageCacheCapIsThreePages() {
        assertEquals(3, MAX_PDF_PAGE_CACHE_ENTRIES)
    }
}
