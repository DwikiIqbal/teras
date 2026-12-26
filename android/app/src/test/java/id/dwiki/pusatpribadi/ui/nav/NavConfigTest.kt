package id.dwiki.pusatpribadi.ui.nav

import id.dwiki.pusatpribadi.capture.AllowedApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavConfigTest {

    @Test
    fun isAllowedExternalAppBlocksAllThirteenFinancePackages() {
        assertEquals(13, AllowedApps.packages.size)
        AllowedApps.packages.forEach { financePkg ->
            assertFalse(
                "Finance package $financePkg must be blocked",
                NavConfig.isAllowedExternalApp(financePkg),
            )
            assertFalse(
                "Case-variant finance package ${financePkg.lowercase()} must be blocked",
                NavConfig.isAllowedExternalApp(financePkg.lowercase()),
            )
        }
    }

    @Test
    fun isAllowedExternalAppBlocksEmptyAndSelfPackage() {
        assertFalse(NavConfig.isAllowedExternalApp(""))
        assertFalse(NavConfig.isAllowedExternalApp("   "))
        assertFalse(NavConfig.isAllowedExternalApp("id.dwiki.pusatpribadi"))
    }

    @Test
    fun isAllowedExternalAppAllowsNonFinanceApps() {
        assertTrue(NavConfig.isAllowedExternalApp("com.google.android.keep"))
        assertTrue(NavConfig.isAllowedExternalApp("com.whatsapp"))
        assertTrue(NavConfig.isAllowedExternalApp("com.android.chrome"))
    }

    @Test
    fun splitBarAndOverflowKeepsThreeToFiveItemsDirectlyOnBar() {
        val three = NavConfig.defaultSlots.take(3)
        val (bar3, overflow3) = NavConfig.splitBarAndOverflow(three)
        assertEquals(3, bar3.size)
        assertTrue(overflow3.isEmpty())

        val four = NavConfig.defaultSlots
        val (bar4, overflow4) = NavConfig.splitBarAndOverflow(four)
        assertEquals(4, bar4.size)
        assertTrue(overflow4.isEmpty())

        val five = NavConfig.defaultSlots + NavSlot.BuiltIn("keep", "Catatan")
        val (bar5, overflow5) = NavConfig.splitBarAndOverflow(five)
        assertEquals(5, bar5.size)
        assertTrue(overflow5.isEmpty())
    }

    @Test
    fun splitBarAndOverflowSplitsSixOrMoreIntoFourBarPlusOverflow() {
        val six = NavConfig.defaultSlots + listOf(
            NavSlot.BuiltIn("keep", "Catatan"),
            NavSlot.BuiltIn("server", "Server"),
        )
        val (bar6, overflow6) = NavConfig.splitBarAndOverflow(six)
        assertEquals(4, bar6.size)
        assertEquals(2, overflow6.size)
        assertEquals(six.take(4), bar6)
        assertEquals(six.drop(4), overflow6)

        val seven = six + NavSlot.ExternalApp("com.whatsapp", "WhatsApp")
        val (bar7, overflow7) = NavConfig.splitBarAndOverflow(seven)
        assertEquals(4, bar7.size)
        assertEquals(3, overflow7.size)
        assertEquals(seven.take(4), bar7)
        assertEquals(seven.drop(4), overflow7)
    }

    @Test
    fun encodeDecodeRoundTripPreservesBuiltInExternalAppAndExternalUrl() {
        val input = listOf(
            NavSlot.BuiltIn("ringkasan", "Ringkasan"),
            NavSlot.BuiltIn("duit", "Duit"),
            NavSlot.BuiltIn("keep", "Catatan"),
            NavSlot.BuiltIn("server", "Server"),
            NavSlot.ExternalApp("com.google.android.keep", "Google Keep"),
            NavSlot.ExternalUrl("https://calendar.google.com", "Kalender"),
        )
        val encoded = NavConfig.encode(input)
        val decoded = NavConfig.decode(encoded)
        assertEquals(input, decoded)
    }

    @Test
    fun decodeFallsBackToDefaultFourTabsOnNullBlankOrCorruptJson() {
        val expected = listOf(
            NavSlot.BuiltIn("ringkasan", "Ringkasan"),
            NavSlot.BuiltIn("duit", "Duit"),
            NavSlot.BuiltIn("tugas", "Tugas"),
            NavSlot.BuiltIn("hermes", "Agent"),
        )
        assertEquals(expected, NavConfig.decode(null))
        assertEquals(expected, NavConfig.decode(""))
        assertEquals(expected, NavConfig.decode("   "))
        assertEquals(expected, NavConfig.decode("{not-valid-json"))
        assertEquals(expected, NavConfig.decode("[]"))
    }

    @Test
    fun decodeStripsBlockedFinanceExternalAppsFromJson() {
        val input = listOf(
            NavSlot.BuiltIn("ringkasan", "Ringkasan"),
            NavSlot.BuiltIn("duit", "Duit"),
            NavSlot.BuiltIn("tugas", "Tugas"),
            NavSlot.ExternalApp("id.co.bri.brimo", "BRImo"),
            NavSlot.ExternalApp("com.whatsapp", "WhatsApp"),
        )
        val encoded = NavConfig.encode(input)
        val decoded = NavConfig.decode(encoded)
        assertEquals(4, decoded.size)
        assertFalse(decoded.any { it is NavSlot.ExternalApp && it.packageName == "id.co.bri.brimo" })
        assertTrue(decoded.any { it is NavSlot.ExternalApp && it.packageName == "com.whatsapp" })
    }
}
