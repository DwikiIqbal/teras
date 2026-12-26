package id.dwiki.pusatpribadi.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class MoodleSsoTest {
    private val base = "https://v-class.gunadarma.ac.id"
    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray())

    @Test
    fun launchUrlAsksForTheMobileServiceWithPassport() {
        assertEquals(
            "https://v-class.gunadarma.ac.id/admin/tool/mobile/launch.php?service=moodle_mobile_app&passport=p123&urlscheme=moodlemobile",
            ssoLaunchUrl("$base/", "p123"),
        )
    }

    @Test
    fun validRedirectGivesTheToken() {
        val url = "moodlemobile://token=" + b64("${md5(base + "p123")}:::tok456")
        assertEquals("tok456", parseSsoToken(url, base, "p123"))
    }

    @Test
    fun privateTokenSuffixIsIgnored() {
        val url = "moodlemobile://token=" + b64("${md5(base + "p123")}:::tok456:::privXYZ")
        assertEquals("tok456", parseSsoToken(url, base, "p123"))
    }

    @Test
    fun wrongSignatureOrOtherUrlIsRejected() {
        assertNull(parseSsoToken("moodlemobile://token=" + b64("deadbeef:::tok456"), base, "p123"))
        assertNull(parseSsoToken("https://v-class.gunadarma.ac.id/my/", base, "p123"))
        assertNull(parseSsoToken("moodlemobile://token=%%%", base, "p123"))
    }

    @Test
    fun isSsoRedirectSpotsTheAppScheme() {
        assertTrue(isSsoRedirect("moodlemobile://token=abc"))
        assertEquals(false, isSsoRedirect("https://login.microsoftonline.com/x"))
    }
}
