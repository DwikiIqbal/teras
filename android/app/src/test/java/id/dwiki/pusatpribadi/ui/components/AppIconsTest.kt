package id.dwiki.pusatpribadi.ui.components

import androidx.test.ext.junit.runners.AndroidJUnit4
import id.dwiki.pusatpribadi.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class AppIconsTest {
    @Test fun knownGroupsMapToTheirLogo() {
        assertEquals(AppIcon.Res(R.drawable.srv_immich), serverIconFor("Immich"))
        assertEquals(AppIcon.Res(R.drawable.srv_chrome), serverIconFor("Browser Hermes"))
        assertEquals(AppIcon.Res(R.drawable.ic_hermes_face), serverIconFor("Hermes Agent"))
        assertEquals(AppIcon.Monogram("9R"), serverIconFor("9router"))
        assertEquals(AppIcon.Monogram("S"), serverIconFor("Samba"))
    }
    @Test fun unknownOrBlankGroupsGetAMonogram() {
        assertEquals(AppIcon.Monogram("M"), serverIconFor("minecraft"))
        assertEquals(AppIcon.Monogram("?"), serverIconFor(""))
    }
    @Test fun walletsMapToLogoOrMonogram() {
        assertEquals(AppIcon.Res(R.drawable.wallet_shopee), walletIconFor("ShopeePay"))
        assertEquals(AppIcon.Monogram("D"), walletIconFor("DANA"))
        assertEquals(AppIcon.Monogram("JK"), walletIconFor("JakOne"))
    }
}
