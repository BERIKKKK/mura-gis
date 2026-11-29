package io.github.berikkkk.muragis.mobile.decree

import android.annotation.SuppressLint
import android.content.Context
import android.util.Base64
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
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Inflater

/**
 * Кіріктірілген «Атау сәйкестендіргіштің» орындау ортасы: плагиннің өз талдағыштары (assets/decree: files.js, decree.js,
 * match.js — өзгертілмеген көшірмелер) және bridge.js жасырын WebView-да орындалады — DOCX/PDF талдауы жұмыс үстеліндегі
 * плагинмен бірдей (кросс-тест: core/DecreeCompatTest). WebView-да желі толық бұғатталған, файлдық қатынас жоқ; тек
 * осы скрипттер. Ескі WebView-да DecompressionStream болмаса — Android Inflater (inflate-polyfill.js).
 */
class DecreeEngine(context: Context) {
    private val app = context.applicationContext
    private var web: WebView? = null
    private var ready = CompletableDeferred<Unit>()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<String>>()
    private val seq = AtomicInteger()
    private val lock = Mutex()
    /** Талданып жатқан файлдардың мазмұны (JS MuraAndroid.file(i) арқылы алады). */
    @Volatile private var files: List<ByteArray> = emptyList()

    private fun asset(name: String) = app.assets.open("decree/$name").use { it.readBytes().toString(Charsets.UTF_8) }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() {
        val scripts = listOf("inflate-polyfill.js", "files.js", "decree.js", "match.js", "bridge.js")
            .joinToString("\n") { "<script>" + asset(it).replace("</script", "<\\/script") + "</script>" }
        val html = "<!doctype html><html><head><meta charset=\"utf-8\"></head><body>$scripts</body></html>"
        web = WebView(app).apply {
            settings.javaScriptEnabled = true
            settings.blockNetworkLoads = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            addJavascriptInterface(Bridge(), "MuraAndroid")
            webViewClient = object : WebViewClient() {
                // Ешбір сыртқы сұраныс жоқ: бәрі бос жауаппен бұғатталады
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                    WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), "".byteInputStream())
                override fun onPageFinished(view: WebView, url: String?) { ready.complete(Unit) }
            }
            loadDataWithBaseURL("https://mura-decree.invalid/", html, "text/html", "utf-8", null)
        }
    }

    private inner class Bridge {
        @JavascriptInterface fun done(id: Int, json: String) { pending.remove(id)?.complete(json) }
        @JavascriptInterface fun file(i: Int): String = files.getOrNull(i)?.let { Base64.encodeToString(it, Base64.NO_WRAP) }.orEmpty()
        /** DecompressionStream алмастырғышы: 'deflate-raw' (ZIP) не 'deflate' (zlib, PDF FlateDecode). Қате — «!». */
        @JavascriptInterface fun inflate(b64: String, fmt: String): String = runCatching {
            val data = Base64.decode(b64, Base64.NO_WRAP)
            val inf = Inflater(fmt == "deflate-raw")
            inf.setInput(data)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            try {
                while (!inf.finished()) {
                    val n = try { inf.inflate(buf) } catch (e: java.util.zip.DataFormatException) { if (out.size() > 0) break else throw e }
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                    out.write(buf, 0, n)
                    if (out.size() > 300 * 1024 * 1024) error("too big")
                }
            } finally { inf.end() }
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("!")
    }

    /** bridge.js функциясын шақыру (бір уақытта біреу). Нәтиже — JSON; қате болса — { error }. */
    private suspend fun call(fn: String, args: JSONObject, timeoutMs: Long = 180_000): JSONObject = lock.withLock {
        withContext(Dispatchers.Main) { if (web == null) { ready = CompletableDeferred(); create() } }
        ready.await()
        val id = seq.incrementAndGet()
        val d = CompletableDeferred<String>()
        pending[id] = d
        withContext(Dispatchers.Main) { web?.evaluateJavascript("MuraDecree.call($id, ${JSONObject.quote(fn)}, ${JSONObject.quote(args.toString())})", null) }
        try { JSONObject(withTimeout(timeoutMs) { d.await() }) } finally { pending.remove(id) }
    }

    /** Файлдарды талдау: { ready: [...], errors: [...] }. */
    suspend fun analyze(named: List<Pair<String, ByteArray>>): JSONObject {
        files = named.map { it.second }
        try { return call("analyze", JSONObject().put("names", org.json.JSONArray(named.map { it.first }))) } finally { files = emptyList() }
    }

    suspend fun load(records: org.json.JSONArray) = call("load", JSONObject().put("list", records))
    suspend fun setPlaces(list: org.json.JSONArray) = call("places", JSONObject().put("list", list))
    suspend fun suggest(q: JSONObject, limit: Int = 6) = call("suggest", JSONObject().put("q", q).put("limit", limit), 20_000)

    fun release() { web?.destroy(); web = null }
}
