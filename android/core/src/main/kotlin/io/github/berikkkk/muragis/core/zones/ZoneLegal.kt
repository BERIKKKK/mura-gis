package io.github.berikkkk.muragis.core.zones

import io.github.berikkkk.muragis.core.geo.LatLon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * ҚР МСМ 14.04.2020 № 86 бұйрығы, 7–9-тармақтар: аймақ ені (ескерткіш түрі мен биіктігіне қарай) және импортталған дайын
 * аймақ полигондарының заңнамаға сәйкестігі. Жұмыс үстеліндегі `src/qorgau/app.js` (legalDistance, ruleDistance,
 * checkLegal) көшірмесі — кросс-тест: `ZonesCompatTest`.
 */
object ZoneLegal {
    /** Ескерткіш түрлері («Мәліметтер» → Түрі). */
    val TYPES = listOf("archeo", "ensemble", "arch", "art", "sacred", "custom")

    /** Биіктігі керек түрлер (сәулет, монументалды өнер, киелі ғимарат). */
    fun needsHeight(type: String) = type in setOf("arch", "art", "sacred")

    /** JavaScript parseFloat: жолдың басындағы сан («12,5 м» → 12.5 — үтір нүктеге ауыстырылған соң). */
    fun parseNum(s: String?): Double {
        val m = Regex("^\\s*([+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?)").find((s ?: "").replace(',', '.')) ?: return Double.NaN
        return m.groupValues[1].toDoubleOrNull() ?: Double.NaN
    }

    /** Қорғау аймағының ені, м (null — бұл түрге ереже жоқ не биіктігі енгізілмеген). */
    fun legalDistance(type: String, height: String): Double? {
        val h = parseNum(height)
        if (type == "archeo" || type.isEmpty()) return 40.0
        if (type == "ensemble") return 20.0
        if (type == "custom" || !(h > 0)) return null
        return if (h <= 40) ZoneGeometry.jsRound(h * 2 * 10) / 10 else h
    }

    /** Ереже: [d] — ұсынылатын ені (null — қолмен), [clause] — тармақ (UI мәтінін таңдау үшін), [h] — биіктік. */
    data class Rule(val d: Double?, val clause: Clause, val h: Double = Double.NaN)
    enum class Clause { ARCHEO, ENSEMBLE, CUSTOM, NO_HEIGHT, LOW, HIGH }

    /** «Ережелер» бөлімі (ruleDistance): түрі мен биіктігіне қарай қашықтық және тармақ. */
    fun rule(type: String, height: String): Rule {
        val h = parseNum(height)
        return when {
            type == "archeo" -> Rule(40.0, Clause.ARCHEO)
            type == "ensemble" -> Rule(20.0, Clause.ENSEMBLE)
            type == "custom" -> Rule(null, Clause.CUSTOM)
            !(h > 0) -> Rule(null, Clause.NO_HEIGHT)
            h <= 40 -> Rule(ZoneGeometry.jsRound(h * 2 * 10) / 10, Clause.LOW, h)
            else -> Rule(h, Clause.HIGH, h)
        }
    }

    enum class Status { OK, OUTSIDE, NARROW, WIDE }
    data class Item(val zone: Int, val min: Double, val med: Double, val req: Double?, val status: Status)
    data class Check(val d: Double?, val items: List<Item>) {
        val ok get() = items.all { it.status == Status.OK }
        val noRule get() = d == null
    }

    private fun segDist(p: ZoneGeometry.Pt, a: ZoneGeometry.Pt, b: ZoneGeometry.Pt): Double {
        val dx = b.x - a.x; val dy = b.y - a.y; val l2 = dx * dx + dy * dy
        val t = if (l2 != 0.0) max(0.0, min(1.0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l2)) else 0.0
        return hypot(p.x - a.x - t * dx, p.y - a.y - t * dy)
    }

    /** Импортталған полигондардың сәйкестігі (checkLegal). null — тексеретін полигон жоқ. */
    fun check(pts: List<LatLon>, custom: ZoneGeometry.Custom?, type: String, height: String): Check? {
        val rs = custom?.rings ?: return null
        if (rs.none { it != null && it.size >= 3 } || pts.size < 3) return null
        val d = legalDistance(type, height)
        val proj = ZoneGeometry.Proj(pts)
        val m = pts.map(proj::fwd)
        fun toM(p: ZoneGeometry.Pt): Double { var r = Double.POSITIVE_INFINITY; for (i in m.indices) r = min(r, segDist(p, m[i], m[(i + 1) % m.size])); return r }
        val items = ArrayList<Item>()
        rs.forEachIndexed { i, r ->
            if (r == null || r.size < 3) return@forEachIndexed
            val z = r.map(proj::fwd)
            var per = 0.0
            for (k in z.indices) per += hypot(z[(k + 1) % z.size].x - z[k].x, z[(k + 1) % z.size].y - z[k].y)
            val step = max(0.5, per / 600)
            val ds = ArrayList<Double>()
            for (k in z.indices) {
                val a = z[k]; val b = z[(k + 1) % z.size]
                val len = hypot(b.x - a.x, b.y - a.y); val n = max(1.0, kotlin.math.ceil(len / step)).toInt()
                for (j in 0 until n) ds += toM(ZoneGeometry.Pt(a.x + (b.x - a.x) * j / n, a.y + (b.y - a.y) * j / n))
            }
            ds.sort()
            val mn = ds[0]; val med = ds[floor(ds.size / 2.0).toInt()]
            val req = d?.let { it * (i + 1) }
            val status = when {
                !m.all { ZoneGeometry.pointInRing(it, z) } -> Status.OUTSIDE
                req != null && mn < req * cos(PI / 8) - max(1.0, req * 0.02) -> Status.NARROW
                req != null && med > req + max(2.0, req * 0.1) -> Status.WIDE
                else -> Status.OK
            }
            items += Item(i + 1, mn, med, req, status)
        }
        return Check(d, items)
    }
}
