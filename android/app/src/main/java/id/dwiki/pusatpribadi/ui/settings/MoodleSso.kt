package id.dwiki.pusatpribadi.ui.settings

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/*
 * Moodle "SSO launch" login, the same flow the official Moodle app uses for sites whose accounts sign in through
 * Microsoft/Google (spec: V-Class students log in with Microsoft, so login/token.php always says "invalid login").
 * The site redirects to moodlemobile://token=base64(md5(wwwroot + passport) ":::" token [":::" privatetoken]).
 */

private const val SCHEME = "moodlemobile"

fun ssoLaunchUrl(base: String, passport: String): String =
    base.trimEnd('/') + "/admin/tool/mobile/launch.php?service=moodle_mobile_app&passport=$passport&urlscheme=$SCHEME"

fun isSsoRedirect(url: String): Boolean = url.startsWith("$SCHEME://")

private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/** The webservice token from the app-scheme redirect, or null when it is not one or the signature does not match. */
fun parseSsoToken(url: String, base: String, passport: String): String? {
    if (!isSsoRedirect(url)) return null
    val encoded = url.substringAfter("token=", "").substringBefore('&').trim()
    if (encoded.isEmpty()) return null
    val decoded = runCatching {
        String(Base64.getDecoder().decode(java.net.URLDecoder.decode(encoded, "UTF-8")))
    }.getOrNull() ?: return null
    val parts = decoded.split(":::")
    if (parts.size < 2) return null
    val root = base.trimEnd('/')
    val expected = setOf(md5(root + passport), md5("$root/" + passport))
    if (parts[0] !in expected) return null
    return parts[1].trim().takeIf { it.isNotEmpty() }
}

/**
 * Full-screen login page of [base] (Microsoft/Google buttons included). Calls [onToken] once Moodle hands the
 * token back; cookies of this login are cleared afterwards so nothing of the session stays on the phone.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MoodleSsoDialog(siteName: String, base: String, onToken: (String) -> Unit, onCancel: () -> Unit) {
    val passport = remember { UUID.randomUUID().toString().replace("-", "") }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    fun finish() = CookieManager.getInstance().removeAllCookies(null)

    Dialog(onDismissRequest = { finish(); onCancel() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(PusatColors.bgCream)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { finish(); onCancel() }) { Text("Batal") }
                Text("Login $siteName", style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = PusatColors.orangeDeep)
            failed?.let {
                Text(it, color = PusatColors.statusAlert, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            private fun handle(url: String): Boolean {
                                if (!isSsoRedirect(url)) return false
                                val token = parseSsoToken(url, base, passport)
                                if (token == null) {
                                    failed = "Token dari $siteName tidak cocok. Coba lagi."
                                } else if (!done) {
                                    done = true
                                    finish()
                                    onToken(token)
                                }
                                return true
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                handle(request.url.toString())

                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                if (isSsoRedirect(url)) { view.stopLoading(); handle(url) } else loading = true
                            }

                            override fun onPageFinished(view: WebView, url: String) { loading = false }
                        }
                        loadUrl(ssoLaunchUrl(base, passport))
                    }
                }, onRelease = { it.destroy() })
            }
        }
    }
}
