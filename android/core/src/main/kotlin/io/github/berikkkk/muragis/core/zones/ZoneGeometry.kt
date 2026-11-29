package io.github.berikkkk.muragis.core.zones

import io.github.berikkkk.muragis.core.geo.LatLon
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * «Қорғау аймағы»: аймақтарды есептеу — жұмыс үстеліндегі `src/qorgau/app.js` (computeZones, centerOffset, offsetRing,
 * cleanRing, hull, nwIndex, startFrom) **дәл көшірмесі**. Нәтиже desktop кодының өзімен салыстырылады
 * (`ZonesCompatTest` ↔ `tools/desktop-compat.mjs zones`). Бірін өзгертсеңіз — екіншісін де.
 *
 * ҚР МСМ 2020 ж. 14 сәуірдегі № 86 бұйрығы: 7-т. қорғау аймағы, 8-т. құрылыс салуды реттеу аймағы, 9-т. қорғалатын табиғи
 * ландшафт аймағы. Аймақтар ескерткіш шекарасынан сыртқа қарай ығысқан полигон ретінде жергілікті метрлік проекцияда есептеледі.
 */
object ZoneGeometry {
    const val MIN_POINTS = 4

    /** Аймақтың салыну тәсілі: CENTER — Орталық үлгісі (әдепкі), EXACT — әр қабырға алдыңғы шекарадан дәл d метрде. */
    enum class Method(val code: String) { CENTER("center"), EXACT("exact");
        companion object { fun of(s: String?) = entries.firstOrNull { it.code == s } ?: CENTER }
    }

    /** Жазықтықтағы нүкте; [v] — бастапқы сақинадағы бұрылыс нүктесінің индексі (JS-тегі `q.v`; жоқ болса −1). */
    class Pt(val x: Double, val y: Double, var v: Int = -1)

    /** Жергілікті метрлік проекция (солтүстікке бағытталған; JS makeProj). */
    class Proj(pts: List<LatLon>) {
        private val lat0 = pts.sumOf { it.lat } / pts.size
        private val lon0 = pts.sumOf { it.lon } / pts.size
        private val kx: Double
        private val ky: Double
        init {
            val f = lat0 * PI / 180
            kx = 111412.84 * cos(f) - 93.5 * cos(3 * f)
            ky = 111132.92 - 559.82 * cos(2 * f) + 1.175 * cos(4 * f)
        }
        fun fwd(p: LatLon) = Pt((p.lon - lon0) * kx, (p.lat - lat0) * ky)
        fun inv(q: Pt) = LatLon(lat0 + q.y / ky, lon0 + q.x / kx)
    }

    /** Есептеу кезіндегі ескерту (мәтіні интерфейс тілінде — UI-да). [zone] — 1 қорғау, 2 реттеу, 3 ландшафт. */
    sealed interface Note {
        data class CustomInvalid(val zone: Int) : Note
        data class CenterFallback(val zone: Int, val d: Double) : Note
        data class Hull(val zone: Int) : Note
        data class CustomUsed(val source: String) : Note
    }

    enum class Error { FEW, SELF, FLAT }

    /** [ccw] — GeoJSON үшін (сыртқы шекара CCW), [num] — сызба мен кесте үшін (сағат тілімен, 1-нүктесі — nwIndex). */
    data class Result(
        val ccw: List<List<LatLon>>,
        val num: List<List<LatLon>>,
        /** Әр шекараның ішіндегі толық аудан, м² (ескерткіш, қорғау, реттеу, ландшафт). */
        val outer: List<Double>,
        /** Әр аймақтың өз ауданы (сақина), м². */
        val ringArea: List<Double>,
        /** [0, d1, d2, d3]. */
        val dists: List<Double>,
        val notes: List<Note>,
        val custom: Boolean,
    )

    /** Импортталған дайын аймақ полигондары: [rings] — [қорғау, реттеу, ландшафт] (әрқайсысы не null). */
    data class Custom(val rings: List<List<LatLon>?>, val source: String = "", val accepted: Boolean = false)

    sealed interface Outcome {
        data class Ok(val r: Result) : Outcome
        data class Fail(val error: Error) : Outcome
    }

    private val CORNER_TH = 85 * PI / 180
    private const val OCT = PI / 4
    private const val START_AZ = 300.0

    internal fun signedArea(p: List<Pt>): Double {
        var s = 0.0
        val n = p.size
        for (i in 0 until n) { val a = p[i]; val b = p[(i + 1) % n]; s += a.x * b.y - b.x * a.y }
        return s / 2
    }

    private fun unit(x: Double, y: Double): DoubleArray { val l = hypot(x, y).let { if (it == 0.0) 1.0 else it }; return doubleArrayOf(x / l, y / l) }
    private fun rot(v: DoubleArray, a: Double) = doubleArrayOf(v[0] * cos(a) - v[1] * sin(a), v[0] * sin(a) + v[1] * cos(a))

    internal fun cleanRing(p: List<Pt>): List<Pt> {
        val out = p.filterIndexed { i, a -> val q = p[(i + 1) % p.size]; hypot(a.x - q.x, a.y - q.y) > 0.01 }.toMutableList()
        var changed = true
        while (changed && out.size > 3) {
            changed = false
            for (i in out.indices) {
                val a = out[(i - 1 + out.size) % out.size]; val q = out[i]; val b = out[(i + 1) % out.size]
                val t1 = unit(q.x - a.x, q.y - a.y); val t2 = unit(b.x - q.x, b.y - q.y)
                if (abs(t1[0] * t2[1] - t1[1] * t2[0]) < 1e-7 && t1[0] * t2[0] + t1[1] * t2[1] > 0) { out.removeAt(i); changed = true; break }
            }
        }
        return out
    }

    private class Offset(val ring: List<Pt>, val spike: Boolean)

    /** 'center' тәсілі: CCW полигонның d метрдегі аймағы. */
    private fun centerOffset(p: List<Pt>, d: Double): Offset {
        val n = p.size
        val out = ArrayList<Pt>()
        var spike = false
        for (i in 0 until n) {
            val a = p[(i - 1 + n) % n]; val q = p[i]; val b = p[(i + 1) % n]
            val t1 = unit(q.x - a.x, q.y - a.y); val t2 = unit(b.x - q.x, b.y - q.y)
            val n1 = doubleArrayOf(t1[1], -t1[0]); val n2 = doubleArrayOf(t2[1], -t2[0])
            val th = atan2(t1[0] * t2[1] - t1[1] * t2[0], t1[0] * t2[0] + t1[1] * t2[1])
            if (th > CORNER_TH) {
                val m = max(1.0, ceil(th / (2 * PI / 3) - 1e-9)).toInt()
                val al = th / m; val r = d / cos(al / 2)
                for (k in 0 until m) { val v = rot(n1, (k + 0.5) * al); out += Pt(q.x + r * v[0], q.y + r * v[1], i) }
            } else if (abs(th) > 1e-6) {
                if (th < 0 && 1 + n1[0] * n2[0] + n1[1] * n2[1] < 0.15) spike = true
                val az = jsRound(atan2(n1[0] + n2[0], n1[1] + n2[1]) / OCT) * OCT
                out += Pt(q.x + d * sin(az), q.y + d * cos(az), i)
            }
        }
        return Offset(cleanRing(out), spike)
    }

    /** 'exact' тәсілі: CCW полигонды d метрге сыртқа ығыстыру. */
    private fun offsetRing(p: List<Pt>, d: Double): Offset {
        val n = p.size
        val out = ArrayList<Pt>()
        var spike = false
        for (i in 0 until n) {
            val a = p[(i - 1 + n) % n]; val q = p[i]; val b = p[(i + 1) % n]
            val t1 = unit(q.x - a.x, q.y - a.y); val t2 = unit(b.x - q.x, b.y - q.y)
            val n1 = doubleArrayOf(t1[1], -t1[0]); val n2 = doubleArrayOf(t2[1], -t2[0])
            val th = atan2(t1[0] * t2[1] - t1[1] * t2[0], t1[0] * t2[0] + t1[1] * t2[1])
            if (th > 1e-6) {
                val m = max(1.0, ceil(th / (2 * PI / 3) - 1e-9)).toInt()
                val al = th / m; val r = d / cos(al / 2)
                for (k in 0 until m) { val v = rot(n1, (k + 0.5) * al); out += Pt(q.x + r * v[0], q.y + r * v[1], i) }
            } else if (th < -1e-6) {
                val dt = n1[0] * n2[0] + n1[1] * n2[1]
                if (1 + dt < 0.15) spike = true
                val k = d / (1 + dt)
                out += Pt(q.x + (n1[0] + n2[0]) * k, q.y + (n1[1] + n2[1]) * k, i)
            }
        }
        return Offset(cleanRing(out), spike)
    }

    private fun segCross(p1: Pt, p2: Pt, p3: Pt, p4: Pt): Boolean {
        fun d(a: Pt, b: Pt, c: Pt) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        val d1 = d(p3, p4, p1); val d2 = d(p3, p4, p2); val d3 = d(p1, p2, p3); val d4 = d(p1, p2, p4)
        return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
    }

    internal fun selfIntersects(p: List<Pt>): Boolean {
        val n = p.size
        for (i in 0 until n) for (j in i + 1 until n) {
            if (j == i + 1 || (i == 0 && j == n - 1)) continue
            if (segCross(p[i], p[(i + 1) % n], p[j], p[(j + 1) % n])) return true
        }
        return false
    }

    /** Дөңес қабықша (Эндрю тәсілі) — бастапқы нүкте нысандарының тізімі (JS hull). */
    private fun hull(p: List<Pt>): List<Pt> {
        val pts = p.sortedWith { a, b -> if (a.x - b.x != 0.0) (a.x - b.x).compareTo(0.0) else (a.y - b.y).compareTo(0.0) }
        fun cr(o: Pt, a: Pt, b: Pt) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val lo = ArrayList<Pt>(); val up = ArrayList<Pt>()
        for (q in pts) { while (lo.size >= 2 && cr(lo[lo.size - 2], lo[lo.size - 1], q) <= 0) lo.removeAt(lo.size - 1); lo += q }
        for (i in pts.indices.reversed()) { val q = pts[i]; while (up.size >= 2 && cr(up[up.size - 2], up[up.size - 1], q) <= 0) up.removeAt(up.size - 1); up += q }
        return lo.dropLast(1) + up.dropLast(1)
    }

    internal fun pointInRing(p: Pt, r: List<Pt>): Boolean {
        var c = false
        var j = r.size - 1
        for (i in r.indices) {
            val a = r[i]; val b = r[j]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) c = !c
            j = i
        }
        return c
    }

    /** 1-нүктенің индексі: центрден 300° азимуттан бастап сағат тілімен бірінші нүкте. */
    internal fun nwIndex(p: List<Pt>): Int {
        var a = 0.0; var cx = 0.0; var cy = 0.0
        val n = p.size
        for (i in 0 until n) { val q = p[i]; val b = p[(i + 1) % n]; val c = q.x * b.y - b.x * q.y; a += c; cx += (q.x + b.x) * c; cy += (q.y + b.y) * c }
        if (abs(a) > 1e-9) { cx /= 3 * a; cy /= 3 * a } else { cx = p.sumOf { it.x } / n; cy = p.sumOf { it.y } / n }
        var best = 0; var bd = Double.POSITIVE_INFINITY
        p.forEachIndexed { i, q ->
            val az = jsMod(jsMod(atan2(q.x - cx, q.y - cy) * 180 / PI - START_AZ, 360.0) + 720, 360.0)
            if (az < bd - 1e-9) { bd = az; best = i }
        }
        return best
    }

    private fun <T> cwFrom(p: List<T>, s: Int): List<T> = p.indices.map { k -> p[((s - k) % p.size + p.size) % p.size] }

    private fun startFrom(ring: List<Pt>, s: Int): Int {
        var best = -1
        ring.forEachIndexed { i, q -> if (q.v == s) best = i }
        return if (best >= 0) best else nwIndex(ring)
    }

    /** Негізгі есеп. [pts] — ескерткіш шекарасы, [dists] — [d1, d2, d3] метр, [custom] — импортталған дайын полигондар. */
    fun compute(pts: List<LatLon>, dists: List<Double>, custom: Custom? = null, method: Method = Method.CENTER): Outcome {
        if (pts.size < MIN_POINTS) return Outcome.Fail(Error.FEW)
        val proj = Proj(pts)
        val pP = pts.map(proj::fwd)
        if (selfIntersects(pP)) return Outcome.Fail(Error.SELF)
        pP.forEachIndexed { i, q -> q.v = i }
        val userCW = signedArea(pP) < 0
        val c = cleanRing(if (userCW) pP.reversed() else pP.toList())
        val monArea = abs(signedArea(c))
        if (c.size < 3 || monArea < 1) return Outcome.Fail(Error.FLAT)
        val notes = ArrayList<Note>()
        val rings = arrayListOf(c)
        val s0 = nwIndex(pP); val dir = if (userCW) 1 else -1
        val monNum = pts.indices.map { k -> pts[((s0 + dir * k) % pts.size + pts.size) % pts.size] }
        val starts = arrayListOf(max(0, c.indexOfFirst { it.v == s0 }))
        if (c[starts[0]].v != s0) starts[0] = nwIndex(c)
        var src: List<Pt> = c
        var usedCustom = false
        var iter = method != Method.CENTER
        var base: List<Pt> = c
        var baseStart = starts[0]
        var acc = 0.0
        for (i in 0 until 3) {
            val cr = custom?.rings?.getOrNull(i)
            if (cr != null && cr.size >= 3) {
                val q = cleanRing(cr.map { proj.fwd(it) }).let { if (signedArea(it) < 0) it.reversed() else it }
                if (q.size >= 3 && !selfIntersects(q)) {
                    rings += q; starts += nwIndex(q); src = q; base = q; baseStart = starts.last(); acc = 0.0; usedCustom = true
                    continue
                }
                notes += Note.CustomInvalid(i + 1)
            }
            val d = dists[i]
            if (!iter) {
                acc += d
                val res = centerOffset(base, acc)
                val ok = !res.spike && res.ring.size >= 3 && !selfIntersects(res.ring) && signedArea(res.ring) > signedArea(src) &&
                    src.all { pointInRing(it, res.ring) }
                if (ok) {
                    rings += res.ring
                    starts += startFrom(res.ring, baseStart)
                    src = res.ring
                    continue
                }
                iter = true
                notes += Note.CenterFallback(i + 1, d)
            }
            var res = offsetRing(src, d)
            if (res.spike || res.ring.size < 3 || selfIntersects(res.ring) || signedArea(res.ring) <= signedArea(src)) {
                val h = hull(src)
                res = offsetRing(h, d)
                res.ring.forEach { q -> q.v = src.indexOfFirst { it === h[q.v] } }
                notes += Note.Hull(i + 1)
            }
            rings += res.ring
            starts += startFrom(res.ring, starts[i])
            src = res.ring
        }
        if (usedCustom) notes += Note.CustomUsed(custom?.source.orEmpty())
        val outer = rings.map { abs(signedArea(it)) }
        val ringArea = outer.mapIndexed { i, a -> if (i == 0) a else a - outer[i - 1] }
        fun toLL(r: List<Pt>) = r.map(proj::inv)
        return Outcome.Ok(Result(
            ccw = rings.map(::toLL),
            num = listOf(monNum) + rings.drop(1).mapIndexed { i, r -> toLL(cwFrom(r, starts[i + 1])) },
            outer = outer, ringArea = ringArea, dists = listOf(0.0) + dists, notes = notes, custom = usedCustom,
        ))
    }

    /* ---------- Өлшеу көмекшілері және дәл өлшемді тіктөртбұрыш (app.js: bearing, distM, sides, rectangle) ---------- */
    private const val DEG = PI / 180
    private fun norm360(a: Double) = ((a % 360) + 360) % 360

    /** a → b азимуты, градус. */
    fun bearing(a: LatLon, b: LatLon): Double { val q = Proj(listOf(a)).fwd(b); return norm360(atan2(q.x, q.y) / DEG) }
    /** a мен b арасы, метр. */
    fun distM(a: LatLon, b: LatLon): Double { val pr = Proj(listOf(a, b)); val p = pr.fwd(a); val q = pr.fwd(b); return hypot(q.x - p.x, q.y - p.y) }

    data class Side(val i: Int, val az: Double, val len: Double)
    /** Шекараның қабырғалары: i-нүктеден келесіге (нүкте ≥ 3 болса — тұйық). */
    fun sides(p: List<LatLon>): List<Side> {
        val n = p.size; val m = if (n >= 3) n else n - 1
        return (0 until maxOf(0, m)).map { i -> val a = p[i]; val b = p[(i + 1) % n]; Side(i, bearing(a, b), distM(a, b)) }
    }

    /** Циркуль: [c] центрлі, [r] метр радиусты шеңбердің нүктелері (жергілікті метрлік проекцияда — сызғышпен бірдей есеп). */
    fun circleRing(c: LatLon, r: Double, n: Int = 128): List<LatLon> {
        val pr = Proj(listOf(c))
        return (0 until n).map { i -> val t = 2 * PI * i / n; pr.inv(Pt(r * sin(t), r * cos(t))) }
    }

    /** Тіктөртбұрыштың 4 бұрышы: 1→2 — [az] бағытында [l] метр, 2→3 — az+90° бағытында [w] метр; [fromP1] — [origin] 1-нүкте (әйтпесе ортасы). */
    fun rectangle(origin: LatLon, l: Double, w: Double, az: Double, fromP1: Boolean): List<LatLon> {
        val pr = Proj(listOf(origin))
        val u = doubleArrayOf(sin(az * DEG), cos(az * DEG)); val v = doubleArrayOf(sin((az + 90) * DEG), cos((az + 90) * DEG))
        val o = if (fromP1) doubleArrayOf(0.0, 0.0) else doubleArrayOf(-u[0] * l / 2 - v[0] * w / 2, -u[1] * l / 2 - v[1] * w / 2)
        return listOf(0.0 to 0.0, l to 0.0, l to w, 0.0 to w).map { (a, b) -> pr.inv(Pt(o[0] + u[0] * a + v[0] * b, o[1] + u[1] * a + v[1] * b)) }
    }

    /** Гектар (жұмыс үстеліндегі roundHa): ≥ 0,1 га — 2, ≥ 0,01 — 3, әйтпесе 4 ондық таңба. */
    fun roundHa(m2: Double): Double {
        val v = m2 / 10000
        val dec = if (v >= 0.1) 2 else if (v >= 0.01) 3 else 4
        return toFixed(v, dec)
    }

    /** Аймақтардың гектардағы аудандары және қосындысы (haValues). */
    fun haValues(r: Result): Pair<List<Double>, Double> {
        val parts = r.ringArea.map(::roundHa)
        return parts to toFixed(parts.sum(), 4)
    }

    /* ---------- JavaScript сандарымен бірдей әрекет ---------- */
    /** Math.round: жартысы +∞ жаққа. */
    internal fun jsRound(x: Double): Double = kotlin.math.floor(x + 0.5)
    private fun jsMod(a: Double, b: Double): Double = a % b    // JS % — Kotlin % сияқты (таңбасы бөлінгіштікі)
    /** Number(x.toFixed(n)). */
    internal fun toFixed(x: Double, n: Int): Double = java.math.BigDecimal(x).setScale(n, java.math.RoundingMode.HALF_UP).toDouble()
}
