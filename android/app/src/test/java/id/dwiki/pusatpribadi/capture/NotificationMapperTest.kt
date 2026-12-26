package id.dwiki.pusatpribadi.capture

import android.app.Notification
import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class NotificationMapperTest {

    private fun bundle(title: CharSequence? = null, text: CharSequence? = null, bigText: CharSequence? = null) =
        Bundle().apply {
            putCharSequence(Notification.EXTRA_TITLE, title)
            putCharSequence(Notification.EXTRA_TEXT, text)
            putCharSequence(Notification.EXTRA_BIG_TEXT, bigText)
        }

    @Test
    fun nonAllowListedAppIsDroppedEvenWithMoneyText() {
        assertNull(NotificationMapper.map("com.whatsapp", "k", 1L, bundle("Budi", "Transfer Rp50.000"), "Asia/Jakarta"))
        assertNull(NotificationMapper.map("com.google.android.gm", "k", 1L, bundle("Tagihan", "Rp99.000"), "Asia/Jakarta"))
    }

    @Test
    fun allowListedNotificationIsMapped() {
        val got = NotificationMapper.map(
            "id.dana", "k1", 1796967605000L, bundle("Pembayaran Berhasil", "Rp25.000"), "Asia/Jakarta",
        )
        assertEquals(
            CapturedNotification("k1", "id.dana", "Pembayaran Berhasil", "Rp25.000", null, 1796967605000L, "Asia/Jakarta"),
            got,
        )
    }

    @Test
    fun bigTextIsKept() {
        val got = NotificationMapper.map("id.co.bri.brimo", "k2", 5L, bundle("BRImo", "Transfer", "Transfer Rp1.250.000\nke 🦎"), "Asia/Jakarta")
        assertEquals("Transfer Rp1.250.000\nke 🦎", got?.bigText)
    }

    @Test
    fun allBlankExtrasAreDropped() {
        assertNull(NotificationMapper.map("id.dana", "k", 1L, bundle(" ", "", null), "Asia/Jakarta"))
        assertNull(NotificationMapper.map("id.dana", "k", 1L, Bundle(), "Asia/Jakarta"))
    }

    @Test
    fun allowListMatchesPackagesVerifiedOnThePhone() {
        val expected = setOf(
            "id.co.bri.brimo",
            "id.dana",
            "com.shopee.id",
            "com.shopeepay.id",
            "com.jago.digitalBanking",
            "com.gojek.gopay",
            "com.gojek.app",
            "com.dev.jakone.mbanking",
            "com.telkom.mwallet",
            "com.yup.bank.digital.kartu.kredit.debit.pascabayar.pinjaman.investasi",
            "com.bibit.bibitid",
            "com.stockbit.android",
            "com.EmasDigi",
        )
        assertEquals(expected, AllowedApps.packages)
        assertEquals(AllowedApps.packages, AllowedApps.labels.keys)
        assertTrue(AllowedApps.isInvestment("com.bibit.bibitid"))
        assertTrue(AllowedApps.isInvestment("com.stockbit.android"))
        assertTrue(AllowedApps.isInvestment("com.EmasDigi"))
        assertFalse(AllowedApps.isInvestment("id.dana"))
        assertTrue(AllowedApps.isAllowed("com.shopeepay.id"))
        assertFalse(AllowedApps.isAllowed("com.shopee.shopeeseller"))
        assertFalse(AllowedApps.isAllowed("com.whatsapp"))
    }
}
