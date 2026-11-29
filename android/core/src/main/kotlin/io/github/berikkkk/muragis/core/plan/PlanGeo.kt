package io.github.berikkkk.muragis.core.plan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * «Жоспар» геодезиясы — жұмыс үстеліндегі `src/plan/geo.js` → inverse (Винсенти, WGS-84) көшірмесі: бағыттауыштың
 * азимуты мен қашықтығы парақтағымен бірдей болуы үшін (кросс-тест: core/PlanGeoTest ↔ desktop-compat.mjs plan-inverse).
 */
object PlanGeo {
    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private const val B = A * (1 - F)
    private const val DEG = PI / 180

    /** Қашықтық (м) және бастапқы азимут (°, 0…360). */
    data class Inv(val dist: Double, val az: Double)

    fun inverse(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Inv {
        if (lat1 == lat2 && lon1 == lon2) return Inv(0.0, 0.0)
        val l = (lon2 - lon1) * DEG
        val u1 = atan((1 - F) * tan(lat1 * DEG)); val u2 = atan((1 - F) * tan(lat2 * DEG))
        val sU1 = sin(u1); val cU1 = cos(u1); val sU2 = sin(u2); val cU2 = cos(u2)
        var lam = l; var prev: Double; var sS: Double; var cS: Double; var sig: Double; var sA: Double; var c2A: Double; var c2Sm: Double; var it = 0
        do {
            val sl = sin(lam); val cl = cos(lam)
            sS = sqrt((cU2 * sl) * (cU2 * sl) + (cU1 * sU2 - sU1 * cU2 * cl) * (cU1 * sU2 - sU1 * cU2 * cl))
            if (sS == 0.0) return Inv(0.0, 0.0)
            cS = sU1 * sU2 + cU1 * cU2 * cl
            sig = atan2(sS, cS)
            sA = cU1 * cU2 * sl / sS
            c2A = 1 - sA * sA
            c2Sm = if (c2A != 0.0) cS - 2 * sU1 * sU2 / c2A else 0.0
            val c = F / 16 * c2A * (4 + F * (4 - 3 * c2A))
            prev = lam
            lam = l + (1 - c) * F * sA * (sig + c * sS * (c2Sm + c * cS * (-1 + 2 * c2Sm * c2Sm)))
        } while (abs(lam - prev) > 1e-12 && ++it < 200)
        if (it >= 200) {
            val p1 = lat1 * DEG; val p2 = lat2 * DEG
            val h = sin((p2 - p1) / 2).let { it * it } + cos(p1) * cos(p2) * sin(l / 2).let { it * it }
            val d = 2 * 6371008.8 * asin(sqrt(h))
            val az = atan2(sin(l) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(l))
            return Inv(d, jsMod(az / DEG + 360, 360.0))
        }
        val uu = c2A * (A * A - B * B) / (B * B)
        val aa = 1 + uu / 16384 * (4096 + uu * (-768 + uu * (320 - 175 * uu)))
        val bb = uu / 1024 * (256 + uu * (-128 + uu * (74 - 47 * uu)))
        val dS = bb * sS * (c2Sm + bb / 4 * (cS * (-1 + 2 * c2Sm * c2Sm) - bb / 6 * c2Sm * (-3 + 4 * sS * sS) * (-3 + 4 * c2Sm * c2Sm)))
        val dist = B * aa * (sig - dS)
        val sl = sin(lam); val cl = cos(lam)
        val az = atan2(cU2 * sl, cU1 * sU2 - sU1 * cU2 * cl)
        return Inv(dist, jsMod(az / DEG + 360, 360.0))
    }

    /** JS `%` (бөлінгіштің таңбасы — бөлінетіндікі). */
    private fun jsMod(a: Double, b: Double) = a.rem(b)
}
