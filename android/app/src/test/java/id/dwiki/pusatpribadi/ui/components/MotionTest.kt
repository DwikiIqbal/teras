package id.dwiki.pusatpribadi.ui.components

import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.data.settings.SettingsStore
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.PusatTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MotionTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun staggerDelayMsCapsAtIndexFive() {
        assertEquals(0, TerasMotion.staggerDelayMs(-2))
        assertEquals(0, TerasMotion.staggerDelayMs(0))
        assertEquals(96, TerasMotion.staggerDelayMs(3))
        assertEquals(160, TerasMotion.staggerDelayMs(5))
        assertEquals(160, TerasMotion.staggerDelayMs(10))
    }

    @Test
    fun rollingRupiahRendersZeroNegativeAndTransitionInNormalMode() {
        var amount by mutableLongStateOf(0L)
        compose.setContent {
            PusatTheme {
                RollingRupiah(
                    value = amount,
                    style = MaterialTheme.typography.displaySmall,
                    color = PusatColors.textInk,
                    format = ::formatSignedRp,
                )
            }
        }
        compose.onNodeWithText("Rp0").assertExists()

        compose.runOnUiThread { amount = -45_000L }
        compose.waitForIdle()
        compose.onNodeWithText("−Rp45.000").assertExists()

        compose.runOnUiThread { amount = 950_000L }
        compose.waitForIdle()
        compose.onNodeWithText("Rp950.000").assertExists()

        compose.runOnUiThread { amount = 1_050_000L }
        compose.waitForIdle()
        compose.onNodeWithText("Rp1.050.000").assertExists()
    }

    @Test
    fun rollingRupiahRendersZeroNegativeAndTransitionInReducedMotionMode() {
        var amount by mutableLongStateOf(0L)
        compose.setContent {
            PusatTheme {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    RollingRupiah(
                        value = amount,
                        style = MaterialTheme.typography.displaySmall,
                        color = PusatColors.textInk,
                        format = ::formatSignedRp,
                    )
                }
            }
        }
        compose.onNodeWithText("Rp0").assertExists()

        compose.runOnUiThread { amount = -45_000L }
        compose.waitForIdle()
        compose.onNodeWithText("−Rp45.000").assertExists()

        compose.runOnUiThread { amount = 950_000L }
        compose.waitForIdle()
        compose.onNodeWithText("Rp950.000").assertExists()

        compose.runOnUiThread { amount = 1_050_000L }
        compose.waitForIdle()
        compose.onNodeWithText("Rp1.050.000").assertExists()
    }

    @Test
    fun oneUiInfoCardRendersContentAndTriggersClickInNormalMode() {
        var clicks = 0
        compose.setContent {
            PusatTheme {
                OneUiInfoCard(expanded = false, onClick = { clicks++ }) {
                    Text("Kartu Informasi")
                }
            }
        }
        compose.onNodeWithText("Kartu Informasi").assertExists().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun oneUiInfoCardRendersContentAndTriggersClickInReducedMotionMode() {
        var clicks = 0
        compose.setContent {
            PusatTheme {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    OneUiInfoCard(expanded = true, onClick = { clicks++ }) {
                        Text("Kartu Hemat Gerak")
                    }
                }
            }
        }
        compose.onNodeWithText("Kartu Hemat Gerak").assertExists().performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun staggerItemRendersContentInNormalAndReducedMotionModes() {
        compose.setContent {
            PusatTheme {
                StaggerItem(index = 2) {
                    Text("Item Normal")
                }
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    StaggerItem(index = 4) {
                        Text("Item Instan")
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Item Normal").assertExists()
        compose.onNodeWithText("Item Instan").assertExists()
    }

    @Test
    fun isSystemReducedMotionReadsAnimatorDurationScale() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        assertFalse(isSystemReducedMotion(context))

        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertTrue(isSystemReducedMotion(context))
    }

    @Test
    fun settingsStoreReduceMotionDefaultsFalseAndPersists() = runTest {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val ds = PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("motion.preferences_pb") }
            val store = SettingsStore(ds)
            assertFalse(store.reduceMotion.first())
            store.setReduceMotion(true)
            assertTrue(store.reduceMotion.first())
            store.setReduceMotion(false)
            assertFalse(store.reduceMotion.first())
        } finally {
            scope.cancel()
        }
    }
}

private fun formatSignedRp(value: Long): String {
    val absFormatted = "Rp" + String.format(java.util.Locale("id", "ID"), "%,d", kotlin.math.abs(value)).replace(',', '.')
    return if (value < 0) "−$absFormatted" else absFormatted
}
