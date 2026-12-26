package id.dwiki.pusatpribadi.remote

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

enum class RemoteQuality(val label: String, val qualityLevel: Int, val compressionLevel: Int) {
    FAST("Cepat", 2, 6),
    BALANCED("Seimbang", 6, 2),
    SHARP("Tajam", 9, 0),
}

data class RemoteSessionState(
    val active: Boolean = false,
    val status: String = "disconnected", // disconnected | connecting | connected | reconnecting | error
    val hostname: String = "Laptop",
    val detail: String = "",
    val fitScreen: Boolean = true,
    val zoom: Float = 1.0f,
    val directTouch: Boolean = false,
    val viewOnly: Boolean = false,
    val dragLock: Boolean = false,
    val cursorSpeed: Float = 1.5f,
    val quality: RemoteQuality = RemoteQuality.BALANCED,
    val landscape: Boolean = false,
    val httpBaseUrl: String = "",
    val token: String = "",
)

/**
 * Retains the live noVNC WebView inside the process while [LaptopRemoteService] is running
 * so switching away from Teras never drops the Tailscale VNC connection.
 */
object RemoteSessionHolder {
    private const val ASSET_HOST = "appassets.androidplatform.net"
    private const val ENTRY_URL = "https://$ASSET_HOST/assets/novnc/index.html"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(RemoteSessionState())
    val state: StateFlow<RemoteSessionState> = _state.asStateFlow()

    @SuppressLint("StaticFieldLeak")
    private var webView: WebView? = null

    @SuppressLint("StaticFieldLeak")
    private var attachedContainer: ViewGroup? = null
    private var pageReady: Boolean = false
    private var pendingWsUrl: String? = null
    private var lastFullWsUrl: String? = null
    private var reconnectAttempt: Int = 0
    private var reconnectRunnable: Runnable? = null
    private var screenshotCallback: ((String?) -> Unit)? = null

    private fun mimeFor(path: String): String = when {
        path.endsWith(".html") -> "text/html"
        path.endsWith(".js") || path.endsWith(".mjs") -> "application/javascript"
        path.endsWith(".css") -> "text/css"
        path.endsWith(".svg") -> "image/svg+xml"
        path.endsWith(".png") -> "image/png"
        else -> "application/octet-stream"
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun connect(appContext: Context, wsUrl: String, token: String, hostname: String) {
        cancelReconnect()
        val fullUrl = Uri.parse(wsUrl).buildUpon().appendQueryParameter("token", token).build().toString()
        lastFullWsUrl = fullUrl
        reconnectAttempt = 0
        val httpBase = RemoteLaptopClient.httpBaseFromWsUrl(wsUrl)
        _state.update {
            it.copy(
                active = true,
                status = "connecting",
                hostname = hostname,
                detail = "",
                dragLock = false,
                httpBaseUrl = httpBase,
                token = token,
            )
        }
        mainHandler.post {
            val wv = webView ?: WebView(appContext.applicationContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                addJavascriptInterface(JsBridge(), "TerasRemote")
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                        val u = request.url
                        if (u.host != ASSET_HOST) return null
                        val assetPath = u.path.orEmpty().removePrefix("/assets/")
                        return runCatching {
                            val stream = appContext.assets.open(assetPath)
                            WebResourceResponse(mimeFor(assetPath), "UTF-8", stream)
                        }.getOrNull()
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        pageReady = true
                        pendingWsUrl?.let { target ->
                            pendingWsUrl = null
                            invokeConnect(view, target)
                        }
                    }
                }
                pageReady = false
                loadUrl(ENTRY_URL)
            }.also { webView = it }

            attachedContainer?.let { attachWebView(wv, it) }

            if (pageReady) {
                invokeConnect(wv, fullUrl)
            } else {
                pendingWsUrl = fullUrl
            }
        }
    }

    private fun invokeConnect(wv: WebView, fullUrl: String) {
        val quoted = JSONObject.quote(fullUrl)
        wv.evaluateJavascript(
            "if (window.terasConnect) { window.terasConnect($quoted); } else { window.__terasPendingWsUrl = $quoted; }",
            null,
        )
    }

    private fun evalJs(script: String) {
        mainHandler.post { webView?.evaluateJavascript(script, null) }
    }

    private fun attachWebView(wv: WebView, container: ViewGroup) {
        if (wv.parent === container) {
            wv.onResume()
            wv.requestFocus()
            return
        }
        (wv.parent as? ViewGroup)?.removeView(wv)
        container.removeAllViews()
        container.addView(
            wv,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        wv.onResume()
        wv.requestFocus()
    }

    fun attachTo(container: ViewGroup) {
        attachedContainer = container
        val wv = webView ?: return
        attachWebView(wv, container)
    }

    fun detachFrom(container: ViewGroup) {
        if (attachedContainer === container) {
            attachedContainer = null
        }
        val wv = webView ?: return
        if (wv.parent === container) {
            container.removeView(wv)
        }
    }

    fun moveCursor(dx: Float, dy: Float) {
        val speed = _state.value.cursorSpeed
        evalJs("window.terasMoveCursor && window.terasMoveCursor(${dx * speed}, ${dy * speed});")
    }

    fun click(button: String) {
        evalJs("window.terasClick && window.terasClick(${JSONObject.quote(button)});")
    }

    fun toggleDragLock() {
        val next = !_state.value.dragLock
        _state.update { it.copy(dragLock = next) }
        evalJs("window.terasSetLeftHold && window.terasSetLeftHold($next);")
    }

    fun scroll(steps: Int) {
        if (steps == 0) return
        evalJs("window.terasScroll && window.terasScroll($steps);")
    }

    fun setCursorSpeed(speed: Float) {
        _state.update { it.copy(cursorSpeed = speed.coerceIn(0.6f, 3.0f)) }
    }

    fun setLandscape(enabled: Boolean) {
        _state.update { it.copy(landscape = enabled) }
    }

    fun setDirectTouch(enabled: Boolean) {
        _state.update { it.copy(directTouch = enabled) }
        evalJs("window.terasSetDirectTouch && window.terasSetDirectTouch($enabled);")
    }

    fun adjustZoom(delta: Float) {
        setZoom(_state.value.zoom + delta)
    }

    fun multiplyZoom(factor: Float) {
        if (!factor.isFinite() || factor <= 0f) return
        setZoom(_state.value.zoom * factor)
    }

    fun setZoom(target: Float) {
        val clamped = target.coerceIn(1.0f, 3.5f)
        val snapped = if (clamped < 1.04f) 1.0f else clamped
        _state.update { it.copy(zoom = snapped) }
        evalJs("window.terasSetZoom && window.terasSetZoom($snapped);")
    }

    fun setQuality(quality: RemoteQuality) {
        _state.update { it.copy(quality = quality) }
        evalJs("window.terasSetQuality && window.terasSetQuality(${quality.qualityLevel}, ${quality.compressionLevel});")
    }

    fun setViewOnly(enabled: Boolean) {
        _state.update { it.copy(viewOnly = enabled, dragLock = if (enabled) false else it.dragLock) }
        evalJs("window.terasSetViewOnly && window.terasSetViewOnly($enabled);")
    }

    fun toggleFitScreen() {
        val next = !_state.value.fitScreen
        _state.update { it.copy(fitScreen = next) }
        evalJs("window.terasSetScale && window.terasSetScale($next);")
    }

    fun sendKey(keysym: Int, code: String? = null) {
        val jsCode = if (code != null) JSONObject.quote(code) else "null"
        evalJs("window.terasSendKey && window.terasSendKey($keysym, $jsCode);")
    }

    fun sendKeyCombo(
        keysym: Int,
        code: String? = null,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
        meta: Boolean = false,
    ) {
        val jsCode = if (code != null) JSONObject.quote(code) else "null"
        evalJs("window.terasSendKeyCombo && window.terasSendKeyCombo($keysym, $jsCode, $ctrl, $alt, $shift, $meta);")
    }

    fun sendCtrlAltDel() {
        evalJs("window.terasSendCtrlAltDel && window.terasSendCtrlAltDel();")
    }

    fun typeText(text: String) {
        if (text.isEmpty()) return
        evalJs("window.terasTypeText && window.terasTypeText(${JSONObject.quote(text)});")
    }

    fun requestScreenshot(onBase64: (String?) -> Unit) {
        screenshotCallback = onBase64
        evalJs("window.terasCaptureScreenshot && window.terasCaptureScreenshot();")
    }

    fun focusInput() {
        mainHandler.post {
            webView?.requestFocus()
            webView?.evaluateJavascript("window.terasFocus && window.terasFocus();", null)
        }
    }

    private fun cancelReconnect() {
        reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        reconnectRunnable = null
    }

    private fun scheduleReconnectIfActive() {
        val url = lastFullWsUrl ?: return
        if (!_state.value.active) return
        cancelReconnect()
        val delayMs = (1000L shl reconnectAttempt.coerceAtMost(4)).coerceAtMost(15_000L)
        reconnectAttempt++
        _state.update {
            it.copy(status = "reconnecting", detail = "Sambung ulang dalam ${delayMs / 1000} dtk...")
        }
        val task = Runnable {
            val wv = webView ?: return@Runnable
            if (_state.value.active && pageReady) {
                invokeConnect(wv, url)
            }
        }
        reconnectRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    fun disconnectAndDestroy() {
        cancelReconnect()
        lastFullWsUrl = null
        pendingWsUrl = null
        pageReady = false
        attachedContainer = null
        screenshotCallback = null
        _state.value = RemoteSessionState()
        mainHandler.post {
            webView?.let { wv ->
                runCatching { wv.evaluateJavascript("window.terasDisconnect && window.terasDisconnect();", null) }
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
            webView = null
        }
    }

    private class JsBridge {
        @JavascriptInterface
        fun onState(status: String, detail: String) {
            if (status == "connected") {
                cancelReconnect()
                reconnectAttempt = 0
                val cur = _state.value
                evalJs("window.terasSetQuality && window.terasSetQuality(${cur.quality.qualityLevel}, ${cur.quality.compressionLevel});")
                evalJs("window.terasSetViewOnly && window.terasSetViewOnly(${cur.viewOnly});")
                evalJs("window.terasSetDirectTouch && window.terasSetDirectTouch(${cur.directTouch});")
            }
            val shouldReconnect = status == "disconnected" && detail != "user" && _state.value.active
            _state.update { st ->
                st.copy(
                    status = if (shouldReconnect) "reconnecting" else status,
                    detail = detail,
                    active = st.active && !(status == "disconnected" && detail == "user"),
                )
            }
            if (shouldReconnect) {
                mainHandler.post { scheduleReconnectIfActive() }
            }
        }

        @JavascriptInterface
        fun onZoom(scale: Double) {
            _state.update { it.copy(zoom = scale.toFloat().coerceIn(1.0f, 3.5f)) }
        }

        @JavascriptInterface
        fun onScreenshot(base64Png: String) {
            val cb = screenshotCallback
            screenshotCallback = null
            mainHandler.post { cb?.invoke(base64Png.ifBlank { null }) }
        }
    }
}
