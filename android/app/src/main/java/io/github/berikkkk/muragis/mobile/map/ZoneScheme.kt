package io.github.berikkkk.muragis.mobile.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import io.github.berikkkk.muragis.core.zones.ZoneDoc
import io.github.berikkkk.muragis.core.zones.ZoneGeoJson
import io.github.berikkkk.muragis.core.zones.ZoneGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Қорғау аймағының сызбасы (DOCX-тегі сурет және PNG) — жұмыс үстеліндегі `renderScheme` (src/qorgau/app.js) тәсілімен:
 * сыртқы шекара + 14 % шет, ені ≤ 2000, биіктігі ≤ 1800 px сыятын ең үлкен масштаб, фон — Esri спутник суреті не OSM
 * (онлайн, көрсетілетін аумақтың тайлдары ғана), төрт шекара өз түсімен, нүкте нөмірлері, масштаб сызғышы, солтүстік,
 * дереккөз. Интернет болмаса — фонсыз (сызба бәрібір салынады, [Result.tilesFailed] — ескерту үшін).
 */
object ZoneScheme {
    private const val SAT_URL = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
    private const val OSM_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    private const val UA = "MuraGIS-Android (heritage zones scheme)"
    private val ZCOLORS = ZoneGeoJson.ZONES.map { Color.parseColor(it.color) }

    class Result(val bitmap: Bitmap, val tilesFailed: Boolean) {
        val w get() = bitmap.width
        val h get() = bitmap.height
        fun jpeg(q: Int = 90): ByteArray = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
        fun png(): ByteArray = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val img get() = ZoneDoc.Img(w, h)
    }

    private fun mercX(lon: Double, z: Int) = (lon + 180) / 360 * 256 * 2.0.pow(z)
    private fun mercY(lat: Double, z: Int): Double { val s = sin(lat * PI / 180); return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * 256 * 2.0.pow(z) }

    private fun get(url: String, timeout: Int = 10_000): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        c.setRequestProperty("User-Agent", UA)
        try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } finally { c.disconnect() }
    }.getOrNull()

    private val satZoomCache = HashMap<String, Int>()
    /** Esri спутник суреті бар ең үлкен масштаб (кей өңірде 18-масштабта сурет жоқ). Тексеру мүмкін болмаса — әдепкі. */
    private fun satMaxZoom(lat: Double, lon: Double, zTop: Int = 18): Int {
        val key = "%.3f,%.3f,%d".format(java.util.Locale.ROOT, lat, lon, zTop)
        satZoomCache[key]?.let { return it }
        var found = 13
        for (z in zTop downTo 14) {
            val x = floor(mercX(lon, z) / 256).toInt(); val y = floor(mercY(lat, z) / 256).toInt()
            val b = get(SAT_URL.replace("/tile/{z}/{y}/{x}", "/tilemap/$z/$y/$x/1/1"), 6000)
            if (b == null) { found = zTop; break }
            val ok = runCatching { JSONObject(b.toString(Charsets.UTF_8)).optJSONArray("data")?.optInt(0) == 1 }.getOrDefault(false)
            if (ok) { found = z; break }
        }
        satZoomCache[key] = found
        return found
    }

    private fun unit(x: Float, y: Float): Pair<Float, Float> { val l = hypot(x, y).let { if (it == 0f) 1f else it }; return x / l to y / l }

    suspend fun render(r: ZoneGeometry.Result, sat: Boolean, attribution: String): Result = withContext(Dispatchers.IO) {
        val outer = r.num[3]
        var minLat = outer.minOf { it.lat }; var maxLat = outer.maxOf { it.lat }; var minLon = outer.minOf { it.lon }; var maxLon = outer.maxOf { it.lon }
        val pl = (maxLat - minLat) * 0.14; val pn = (maxLon - minLon) * 0.14
        minLat -= pl; maxLat += pl; minLon -= pn; maxLon += pn
        val wMax = 2000.0; val hMax = 1800.0
        val zMax = if (sat) satMaxZoom((minLat + maxLat) / 2, (minLon + maxLon) / 2) else 19
        var z = zMax
        while (z > 3) {
            val w = mercX(maxLon, z) - mercX(minLon, z); val h = mercY(minLat, z) - mercY(maxLat, z)
            if (w <= wMax && h <= hMax) break
            z--
        }
        val x0 = mercX(minLon, z); val y0 = mercY(maxLat, z); val x1 = mercX(maxLon, z); val y1 = mercY(minLat, z)
        val s = min(wMax / (x1 - x0), hMax / (y1 - y0))
        val cw = ((x1 - x0) * s).roundToInt().coerceAtLeast(1); val ch = ((y1 - y0) * s).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val g = Canvas(bmp)
        g.drawColor(if (sat) Color.parseColor("#5b5f50") else Color.parseColor("#eceae4"))
        // Тайлдар (параллель, 6 қатар)
        val tiles = ArrayList<Pair<Int, Int>>()
        for (tx in floor(x0 / 256).toInt()..floor(x1 / 256).toInt()) for (ty in floor(y0 / 256).toInt()..floor(y1 / 256).toInt()) tiles += tx to ty
        val sem = Semaphore(6)
        val got = coroutineScope {
            tiles.map { (tx, ty) -> async {
                sem.withPermit {
                    val url = (if (sat) SAT_URL else OSM_URL).replace("{z}", z.toString()).replace("{x}", tx.toString()).replace("{y}", ty.toString())
                    Triple(tx, ty, get(url)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) })
                }
            } }.awaitAll()
        }
        val tp = Paint(Paint.FILTER_BITMAP_FLAG)
        for ((tx, ty, im) in got) {
            if (im == null) continue
            val l = ((tx * 256 - x0) * s).toFloat(); val t = ((ty * 256 - y0) * s).toFloat(); val sz = (256 * s + 0.6).toFloat()
            g.drawBitmap(im, null, RectF(l, t, l + sz, t + sz), tp)
            im.recycle()
        }
        val failed = got.none { it.third != null }
        fun p(lat: Double, lon: Double) = ((mercX(lon, z) - x0) * s).toFloat() to ((mercY(lat, z) - y0) * s).toFloat()
        val lw = max(4f, cw / 380f); val fs = max(22f, cw / 62f).roundToInt().toFloat()
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
        for (i in 3 downTo 0) {
            val pts = r.num[i].map { p(it.lat, it.lon) }
            val path = Path().apply { pts.forEachIndexed { k, q -> if (k == 0) moveTo(q.first, q.second) else lineTo(q.first, q.second) }; close() }
            line.color = Color.argb(89, 0, 0, 0); line.strokeWidth = lw + 3; g.drawPath(path, line)
            line.color = ZCOLORS[i]; line.strokeWidth = lw; g.drawPath(path, line)
        }
        val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = serifBold; textSize = fs; textAlign = Paint.Align.CENTER }
        val txtStroke = Paint(txt).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.argb(204, 0, 0, 0); strokeJoin = Paint.Join.ROUND }
        val mid = (txt.descent() + txt.ascent()) / 2
        for (i in 3 downTo 0) {
            val pts = r.num[i].map { p(it.lat, it.lon) }
            val cx = pts.sumOf { it.first.toDouble() }.toFloat() / pts.size; val cy = pts.sumOf { it.second.toDouble() }.toFloat() / pts.size
            val off = if (i == 0) fs * 0.75f else fs * 0.95f
            txt.color = ZCOLORS[i]
            pts.forEachIndexed { k, q ->
                val (ux, uy) = unit(q.first - cx, q.second - cy)
                val x = q.first + ux * off; val y = q.second + uy * off - mid
                g.drawText((k + 1).toString(), x, y, txtStroke); g.drawText((k + 1).toString(), x, y, txt)
            }
        }
        // Масштаб сызғышы
        val mpp = 156543.03392 * cos(((minLat + maxLat) / 2) * PI / 180) / 2.0.pow(z) / s
        val want = cw * 0.18 * mpp
        val nice = listOf(5, 10, 20, 25, 50, 100, 200, 250, 500, 1000, 2000, 5000).fold(5) { b, v -> if (v <= want) v else b }
        val bw = (nice / mpp).toFloat(); val bx = 30f; val by = ch - 40f; val sf = (fs * 0.75f).roundToInt().toFloat()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = Color.argb(217, 255, 255, 255); g.drawRect(bx - 14, by - sf - 22, bx - 14 + bw + 28 + sf * 3, by - sf - 22 + sf + 44, fill)
        fill.color = Color.parseColor("#111111")
        g.drawRect(bx, by, bx + bw, by + 6, fill); g.drawRect(bx, by - 8, bx + 3, by + 6, fill); g.drawRect(bx + bw - 3, by - 8, bx + bw, by + 6, fill)
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = serifBold; textSize = sf; color = Color.parseColor("#111111") }
        g.drawText(if (nice >= 1000) "${nice / 1000} км" else "$nice м", bx + bw + 10, by + 8, small)
        // Солтүстік бағыты
        val nx = cw - 48f; val ny = 30f; val na = fs * 1.6f
        fill.color = Color.argb(217, 255, 255, 255); g.drawCircle(nx, ny + na / 2 + 6, na * 0.75f, fill)
        fill.color = Color.parseColor("#111111")
        g.drawPath(Path().apply { moveTo(nx, ny); lineTo(nx + na * 0.32f, ny + na); lineTo(nx, ny + na * 0.75f); lineTo(nx - na * 0.32f, ny + na); close() }, fill)
        small.textAlign = Paint.Align.CENTER
        g.drawText("С", nx, ny + na + 4 - small.ascent(), small)
        // Карта дереккөзі
        val attr = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SANS_SERIF; textSize = (sf * 0.7f).roundToInt().toFloat(); color = Color.parseColor("#222222"); textAlign = Paint.Align.RIGHT }
        val text = if (sat) attribution else "© OpenStreetMap contributors"
        val aw = attr.measureText(text)
        fill.color = Color.argb(191, 255, 255, 255); g.drawRect(cw - aw - 16, ch - sf - 4, cw.toFloat(), ch.toFloat(), fill)
        g.drawText(text, cw - 8f, ch - 4f - attr.descent(), attr)
        Result(bmp, failed)
    }

    /** Қосымша белгісінің мәтін ені: Times New Roman 14 pt-ке жақын serif қаріп, CSS px (1 pt = 4/3 px). */
    val measure = ZoneDoc.Measure { line -> Paint().apply { typeface = Typeface.SERIF; textSize = 14f * 4f / 3f }.measureText(line).toDouble() }
}
