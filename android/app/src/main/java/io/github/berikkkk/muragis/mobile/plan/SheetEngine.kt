package io.github.berikkkk.muragis.mobile.plan

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * «Жоспар» парағының орындау ортасы: жұмыс үстеліндегі `src/plan/sheet.js` пен `geo.js` (assets/plan — өзгертілмеген
 * көшірмелер, кросс-тест: core/PlanSheetTest) және `plan-bridge.js` жасырын WebView-да ES модуль ретінде орындалады —
 * парақ desktop-тағыдан айнымайды. Модульдер `https://mura-plan.invalid/` атымен тек assets-тен беріледі; басқа барлық
 * сұраныс бұғатталады (желіге шықпайды).
 */
class SheetEngine(context: Context) {
    private val app = context.applicationContext
    private var web: WebView? = null
    private var ready = CompletableDeferred<Unit>()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val seq = AtomicInteger()
    private val lock = Mutex()

    private val index = "<!doctype html><html><head><meta charset=\"utf-8\"></head><body><script type=\"module\" src=\"plan-bridge.js\"></script></body></html>"

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() {
        web = WebView(app).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            addJavascriptInterface(Bridge(), "MuraSheetAndroid")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val u = request.url
                    if (u.host == HOST) {
                        val name = u.lastPathSegment.orEmpty()
                        if (name == "index.html") return WebResourceResponse("text/html", "utf-8", index.byteInputStream())
                        if (name in FILES) return WebResourceResponse("text/javascript", "utf-8", app.assets.open("plan/$name"))
                    }
                    return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), "".byteInputStream())
                }
            }
            loadUrl("https://$HOST/plan/index.html")
        }
    }

    private inner class Bridge {
        @JavascriptInterface fun ready() { ready.complete(Unit) }
        @JavascriptInterface fun done(id: Int, json: String) { pending.remove(id)?.complete(json) }
    }

    /** Беттер: [ctx] — PlanSheetCtx, [kind] — general | detail | combined, [obj] — жеке жоспардың нысаны. */
    suspend fun pages(ctx: String, kind: String, obj: String?): JSONObject = lock.withLock {
        withContext(Dispatchers.Main) { if (web == null) { ready = CompletableDeferred(); create() } }
        withTimeout(20_000) { ready.await() }
        val id = seq.incrementAndGet()
        val d = CompletableDeferred<String>()
        pending[id] = d
        val args = "{\"ctx\":" + ctx + ",\"kind\":" + JSONObject.quote(kind) + ",\"obj\":" + (obj?.let { JSONObject.quote(it) } ?: "null") + "}"
        withContext(Dispatchers.Main) { web?.evaluateJavascript("MuraSheet.call($id, ${JSONObject.quote(args)})", null) }
        try { JSONObject(withTimeout(60_000) { d.await() }) } finally { pending.remove(id) }
    }

    fun release() { web?.destroy(); web = null }

    companion object {
        const val HOST = "mura-plan.invalid"
        val FILES = setOf("plan-bridge.js", "sheet.js", "geo.js")
    }
}
