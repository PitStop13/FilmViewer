package com.filmviewer.standalone.data.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.filmviewer.standalone.FilmViewerApp
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

data class CloudflareSolveResult(
    val cookieHeader: String,
    val html: String
)

object CloudflareCookieHelper {

    fun getCookieHeader(url: String): String =
        runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")

    /**
     * Resolves a Cloudflare JS challenge using an off-screen WebView on the main thread
     * so we reuse its CookieManager clearance cookie and rendered HTML in OkHttp.
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun solveChallenge(
        context: Context,
        targetUrl: String,
        referer: String,
        timeoutMs: Long = 8_000L
    ): CloudflareSolveResult? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            handler.post {
                var webView: WebView? = null
                var finished = false
                var pollRunnable: Runnable? = null

                fun cleanup() {
                    pollRunnable?.let { handler.removeCallbacks(it) }
                    runCatching {
                        webView?.let { wv ->
                            (wv.parent as? ViewGroup)?.removeView(wv)
                            wv.stopLoading()
                            wv.destroy()
                        }
                    }
                    webView = null
                }

                fun complete(result: CloudflareSolveResult?) {
                    if (finished) return
                    finished = true
                    cleanup()
                    if (cont.isActive) cont.resume(result)
                }

                cont.invokeOnCancellation { handler.post { cleanup() } }

                try {
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    val hostActivity = FilmViewerApp.currentActivity
                    val wv = WebView(hostActivity ?: context.applicationContext)
                    webView = wv
                    cm.setAcceptThirdPartyCookies(wv, true)
                    wv.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        userAgentString = DomainRecoveryService.DESKTOP_USER_AGENT
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    }

                    // Attach 1x1 invisible WebView to current Activity decorView if available so JS/Turnstile timers run smoothly
                    if (hostActivity != null) {
                        val decor = hostActivity.window?.decorView as? ViewGroup
                        if (decor != null) {
                            wv.alpha = 0f
                            wv.visibility = View.INVISIBLE
                            decor.addView(wv, ViewGroup.LayoutParams(1, 1))
                        }
                    }

                    fun inspectHtml(view: WebView?, onNotReady: (() -> Unit)? = null) {
                        if (finished || view == null) return
                        view.evaluateJavascript("document.documentElement.outerHTML") { raw ->
                            if (finished) return@evaluateJavascript
                            val decoded = decodeJsString(raw)
                            val hasContent = decoded.contains("window.video") ||
                                decoded.contains("masterPlaylist") ||
                                decoded.contains("data-page=")
                            val hasChallenge = decoded.contains("Just a moment", ignoreCase = true) ||
                                decoded.contains("cf-browser-verification", ignoreCase = true)
                            if (hasContent && !hasChallenge) {
                                cm.flush()
                                complete(CloudflareSolveResult(cm.getCookie(targetUrl).orEmpty(), decoded))
                            } else {
                                onNotReady?.invoke()
                            }
                        }
                    }

                    wv.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean = false

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true) {
                                complete(null)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            inspectHtml(view)
                        }
                    }

                    val headers = mutableMapOf<String, String>()
                    if (referer.isNotBlank()) headers["Referer"] = referer
                    wv.loadUrl(targetUrl, headers)

                    // Fast poll every 350ms until target HTML or timeout triggers
                    val checker = object : Runnable {
                        override fun run() {
                            if (finished) return
                            inspectHtml(wv) {
                                if (!finished) handler.postDelayed(this, 350L)
                            }
                        }
                    }
                    pollRunnable = checker
                    handler.postDelayed(checker, 450L)
                } catch (_: Throwable) {
                    complete(null)
                }
            }
        }
    }

    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            val v = JSONTokener(raw).nextValue()
            v as? String ?: ""
        }.getOrElse {
            val trimmed = if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length >= 2) {
                raw.substring(1, raw.length - 1)
            } else raw
            trimmed
                .replace("\\u003C", "<")
                .replace("\\u003c", "<")
                .replace("\\u003E", ">")
                .replace("\\u003e", ">")
                .replace("\\/", "/")
                .replace("\\\"", "\"")
                .replace("\\n", "\n")
                .replace("\\r", "")
                .replace("\\\\", "\\")
        }
    }
}
