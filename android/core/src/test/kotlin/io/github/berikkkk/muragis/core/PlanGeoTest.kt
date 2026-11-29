package io.github.berikkkk.muragis.core

import io.github.berikkkk.muragis.core.plan.PlanGeo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import org.junit.Test
import org.junit.Assert.assertTrue

/** Бағыттауыштың азимуты мен қашықтығы: Android (PlanGeo.inverse) ↔ жұмыс үстелі (src/plan/geo.js → inverse). */
class PlanGeoTest {
    private val cases = listOf(
        doubleArrayOf(50.1, 57.1, 50.1, 57.1), doubleArrayOf(50.1, 57.1, 50.2, 57.1), doubleArrayOf(50.1, 57.1, 50.1, 57.3),
        doubleArrayOf(42.6512345, 68.1234567, 42.6, 68.0), doubleArrayOf(43.1, 69.2, 43.0999, 69.2001), doubleArrayOf(49.0, 82.5, 51.2, 71.4),
        doubleArrayOf(0.0, 0.0, 0.5, 179.7), doubleArrayOf(-10.0, 30.0, 10.0, -30.0), doubleArrayOf(48.0, 60.0, 47.9, 59.9),
    )

    @Test fun matchesDesktop() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val f = TestUtil.tmp("inv.json")
        f.writeText(cases.joinToString(",", "[", "]") { c -> c.joinToString(",", "[", "]") })
        val out = Json.parseToJsonElement(TestUtil.desktop("plan-inverse", f.path)) as JsonArray
        cases.forEachIndexed { i, c ->
            val d = out[i] as JsonObject
            val r = PlanGeo.inverse(c[0], c[1], c[2], c[3])
            val dd = d["dist"]!!.jsonPrimitive.double; val da = d["az"]!!.jsonPrimitive.double
            assertTrue("#$i: Android ${r.dist}/${r.az} ≠ desktop $dd/$da", abs(r.dist - dd) < 1e-6 && abs(r.az - da) < 1e-9)
        }
    }
}
