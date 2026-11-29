package io.github.berikkkk.muragis.core

import io.github.berikkkk.muragis.core.db.LocalStore
import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Localized
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.model.MonumentType
import io.github.berikkkk.muragis.core.zones.ZoneMarkSync
import io.github.berikkkk.muragis.core.zones.ZoneRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Қорғау аймағы ↔ белгі синхрондауы: desktop кодымен (syncDiff, ringCenter, normName) бірдей; сақтау кезіндегі ағын. */
class ZoneMarkSyncTest {
    private val base = mapOf("d1" to "40", "d2" to "40", "d3" to "40", "type" to "archeo")
    private val diffs = listOf(
        Triple(base + mapOf("name" to "Ақжар қорымы", "period" to "қола"), mapOf("name" to "Ақжар-ІІ қорымы", "period" to "", "type" to "archeo"), "mark"),
        Triple(base + mapOf("name" to "Ақжар қорымы", "gen" to "Ақжар қорымының"), mapOf("name" to "Ақжар-ІІ қорымы", "type" to "archeo"), "mark"),
        Triple(base + mapOf("name" to "Ақжар қорымы", "gen" to "қолмен"), mapOf("name" to "Ақжар-ІІ қорымы", "type" to "archeo"), "mark"),
        Triple(base + mapOf("name" to "Ақжар", "oblast" to "Ақтөбе облысы"), mapOf("name" to "Басқа", "district" to "Қарғалы ауданы", "type" to "archeo"), "zone"),
        Triple(base + mapOf("name" to "Мешіт", "type" to "archeo"), mapOf("name" to "Мешіт", "type" to "ensemble"), "mark"),
        Triple(base + mapOf("name" to "Мешіт", "type" to "arch", "height" to "12,3"), mapOf("name" to "Мешіт", "type" to "sacred"), "mark"),
        Triple(base + mapOf("name" to "Мешіт", "type" to "arch"), mapOf("name" to "Мешіт", "type" to "sacred"), "mark"),
        Triple(base + mapOf("name" to "Мешіт", "type" to "custom"), mapOf("name" to "Мешіт", "type" to "archeo"), "mark"),
        Triple(base + mapOf("name" to "Мешіт", "type" to "ensemble"), mapOf("name" to "Мешіт", "type" to "archeo"), "zone"),
        Triple(base + mapOf("name_ru" to "Курган Тест", "place_ru" to "у села"), mapOf("name" to "Тест қорғаны", "name_ru" to "Курганный могильник Тест", "type" to "archeo"), "mark"),
        Triple(base + mapOf("name" to "Х", "name_ru" to "  Х  "), mapOf("name" to "Х", "name_ru" to "Х", "type" to "archeo"), "zone"),
    )
    private val rings = listOf(
        listOf(LatLon(50.1, 57.1), LatLon(50.1, 57.101), LatLon(50.1006, 57.101), LatLon(50.1006, 57.1)),
        listOf(LatLon(43.0, 70.0), LatLon(43.0, 70.0), LatLon(43.0, 70.0)),
        listOf(LatLon(49.9, 57.6), LatLon(49.9004, 57.6012), LatLon(49.9011, 57.6009), LatLon(49.9012, 57.5996), LatLon(49.9005, 57.5991)),
    )
    private val names = listOf("«Ақжар-ІІ»  қорымы", "Мавзолей  \"Абат\"", "ҚАРАБҰТАҚ ІІІ")
    private val pairs = listOf(LatLon(50.1, 57.1) to LatLon(50.11, 57.12), LatLon(43.0, 70.0) to LatLon(43.0, 70.0))

    private fun obj(m: Map<String, String>) = buildJsonObject { m.forEach { (k, v) -> put(k, v) } }
    private fun ll(p: LatLon) = buildJsonObject { put("lat", p.lat); put("lon", p.lon) }

    @Test fun matchesDesktop() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val inp = buildJsonObject {
            put("diffs", buildJsonArray { diffs.forEach { (f, m, p) -> add(buildJsonObject { put("f", obj(f)); put("m", obj(m)); put("prefer", p) }) } })
            put("rings", buildJsonArray { rings.forEach { r -> add(buildJsonArray { r.forEach { add(ll(it)) } }) } })
            put("names", buildJsonArray { names.forEach { add(it) } })
            put("pairs", buildJsonArray { pairs.forEach { (a, b) -> add(buildJsonArray { add(ll(a)); add(ll(b)) }) } })
        }
        val f = TestUtil.tmp("zone-sync.json").apply { writeText(inp.toString()) }
        val out = Json.parseToJsonElement(TestUtil.desktop("zone-sync", f.path)).jsonObject
        fun map(e: kotlinx.serialization.json.JsonElement?) = if (e == null || e is JsonNull) null else (e as JsonObject).mapValues { it.value.jsonPrimitive.content }
        out["diffs"]!!.jsonArray.forEachIndexed { i, e ->
            val (fz, m, p) = diffs[i]
            val d = ZoneMarkSync.diff(fz, m, p == "zone")
            assertEquals("diff #$i zp", map(e.jsonObject["zp"]), d.zp)
            assertEquals("diff #$i mp", map(e.jsonObject["mp"]), d.mp)
        }
        out["centers"]!!.jsonArray.forEachIndexed { i, e ->
            val c = ZoneMarkSync.ringCenter(rings[i])!!
            assertEquals("center #$i", e.jsonObject["lat"]!!.jsonPrimitive.double, c.lat, 1e-12)
            assertEquals("center #$i", e.jsonObject["lon"]!!.jsonPrimitive.double, c.lon, 1e-12)
        }
        out["names"]!!.jsonArray.forEachIndexed { i, e -> assertEquals(e.jsonPrimitive.content, ZoneMarkSync.normName(names[i])) }
        out["dists"]!!.jsonArray.forEachIndexed { i, e -> assertEquals(e.jsonPrimitive.double, ZoneMarkSync.distLL(pairs[i].first, pairs[i].second), 1e-6) }
    }

    @Test fun saveFlows() {
        val s = LocalStore(JdbcSqlDb(TestUtil.tmp("sync.db").path))
        val m = s.saveMonument(Monument(lat = 50.1003, lon = 57.1005, name = Localized("Ақжар-ІІ қорымы", ""), type = MonumentType.ARCHEO))
        val pts = listOf(LatLon(50.1, 57.1), LatLon(50.1, 57.101), LatLon(50.1006, 57.101), LatLon(50.1006, 57.1))
        // Аймақ сақталғанда — белгіге (бос өріс толтырылады, аймақтікі басым)
        val z = s.saveZone(ZoneRecord(id = "", fields = base + mapOf("name" to "Ақжар-ІІ қорымы", "name_ru" to "Могильник Акжар-ІІ", "period" to "қола дәуірі",
            "oblast" to "Ақтөбе облысы", "district" to "Қарғалы ауданы"), pts = pts, markId = m.id))
        val m2 = ZoneMarkSync.pushToMark(s, z)
        assertNotNull(m2)
        assertEquals("Могильник Акжар-ІІ", m2!!.name.ru)
        assertEquals("Каргалинский район", s.monument(m.id)!!.district.ru)
        assertNull("өзгеріс жоқ — қайта жазылмайды", ZoneMarkSync.pushToMark(s, s.zone(z.id)!!))
        // Белгі сақталғанда — аймақтарға (белгінікі басым)
        val m3 = s.saveMonument(m2.copy(period = Localized("ерте темір дәуірі", "")))
        assertEquals(1, ZoneMarkSync.fromMark(s, m3).size)
        assertEquals("ерте темір дәуірі", s.zone(z.id)!!.f("period"))
        // «Белгілермен синхрондау»: байланыспаған аймақ — атауы бірдей жақын белгіге, табылмаса — жаңа белгі
        val z2 = s.saveZone(ZoneRecord(id = "", fields = base + mapOf("name" to "«Тест» қорғаны"), pts = pts.map { LatLon(it.lat + 0.001, it.lon) }))
        val far = s.saveZone(ZoneRecord(id = "", fields = base + mapOf("name" to "Жалғыз оба"), pts = pts.map { LatLon(it.lat + 1, it.lon) }))
        s.saveMonument(Monument(lat = 50.1015, lon = 57.1, name = Localized("Тест қорғаны", ""), type = MonumentType.ARCHEO))
        val plan = ZoneMarkSync.plan(s.zones(), s.monuments())
        assertEquals(1, plan.linked)
        assertEquals(1, plan.created.size)
        assertEquals("Жалғыз оба", plan.created[0].name.kk)
        assertEquals(0, ZoneMarkSync.apply(s, plan))
        assertTrue(s.zone(z2.id)!!.markId.isNotEmpty())
        assertEquals(plan.created[0].id, s.zone(far.id)!!.markId)
        assertTrue("екінші рет — бос жоспар", ZoneMarkSync.plan(s.zones(), s.monuments()).isEmpty)
    }
}
