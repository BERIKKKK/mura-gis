package io.github.berikkkk.muragis.core

import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.gpkg.MuraProject
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.zones.ZoneGeoJson
import io.github.berikkkk.muragis.core.zones.ZoneGeometry
import io.github.berikkkk.muragis.core.zones.ZoneLegal
import io.github.berikkkk.muragis.core.zones.ZoneRecord
import io.github.berikkkk.muragis.core.zones.ZoneRecords
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Қорғау аймағы: Android-тағы есеп (core/zones) жұмыс үстелінің ӨЗ кодымен (src/qorgau/app.js, main/store.js, main/gpkg.js)
 * бірдей нәтиже береді — node:vm-да орындалатын desktop кодымен салыстырылады (tools/desktop-compat.mjs zones).
 */
class ZonesCompatTest {
    private data class Case(val pts: List<LatLon>, val dists: List<Double>, val custom: ZoneGeometry.Custom? = null,
                            val method: ZoneGeometry.Method = ZoneGeometry.Method.CENTER, val type: String = "archeo", val height: String = "")

    private fun rect(lat: Double, lon: Double, dLat: Double, dLon: Double) =
        listOf(LatLon(lat, lon), LatLon(lat, lon + dLon), LatLon(lat + dLat, lon + dLon), LatLon(lat + dLat, lon))

    /** Детерминді «жұлдыз» көпбұрыштар — ойыс бұрыштар, сүйір ұштар, дөңес қабықшаға көшу жолдарын тексеру үшін. */
    private fun stars(n: Int): List<List<LatLon>> {
        val rnd = java.util.Random(86)
        return List(n) {
            val k = 4 + rnd.nextInt(9)
            val lat0 = 42 + rnd.nextDouble() * 10; val lon0 = 50 + rnd.nextDouble() * 30
            val base = 20 + rnd.nextDouble() * 200
            List(k) { i ->
                val a = 2 * PI * i / k + rnd.nextDouble() * 0.3
                val r = base * (0.35 + rnd.nextDouble() * 0.9)
                LatLon(lat0 + r * cos(a) / 111_000, lon0 + r * sin(a) / (111_000 * cos(lat0 * PI / 180)))
            }
        }
    }

    private val cases: List<Case> by lazy {
        val r = rect(50.1, 57.1, 0.0006, 0.001)
        val lShape = listOf(LatLon(50.0, 57.0), LatLon(50.0, 57.002), LatLon(50.0005, 57.002), LatLon(50.0005, 57.0008),
            LatLon(50.0015, 57.0008), LatLon(50.0015, 57.0))
        val spike = listOf(LatLon(45.0, 60.0), LatLon(45.0, 60.003), LatLon(45.0002, 60.0001), LatLon(45.0004, 60.003), LatLon(45.0004, 60.0))
        val customOk = ZoneGeometry.Custom(listOf(rect(50.0995, 57.0994, 0.0016, 0.0022), null, null), "test.gpkg")
        val customBad = ZoneGeometry.Custom(listOf(listOf(LatLon(50.099, 57.099), LatLon(50.102, 57.103), LatLon(50.099, 57.103), LatLon(50.102, 57.099)), null, null), "bad")
        listOf(
            Case(r, listOf(40.0, 40.0, 40.0)),
            Case(r.reversed(), listOf(40.0, 40.0, 40.0)),
            Case(r, listOf(20.0, 30.0, 50.0), method = ZoneGeometry.Method.EXACT),
            Case(lShape, listOf(40.0, 40.0, 40.0)),
            Case(lShape, listOf(40.0, 40.0, 40.0), method = ZoneGeometry.Method.EXACT),
            Case(spike, listOf(40.0, 40.0, 40.0)),
            Case(spike, listOf(40.0, 40.0, 40.0), method = ZoneGeometry.Method.EXACT),
            Case(r, listOf(40.0, 40.0, 40.0), customOk),
            Case(r, listOf(40.0, 40.0, 40.0), customBad),
            Case(r, listOf(30.0, 30.0, 30.0), customOk, type = "arch", height = "15"),
            Case(r, listOf(60.0, 60.0, 60.0), customOk, type = "sacred", height = "60,5 м"),
            Case(r, listOf(20.0, 20.0, 20.0), customOk, type = "ensemble"),
            Case(r, listOf(20.0, 20.0, 20.0), customOk, type = "custom"),
            Case(r.take(3), listOf(40.0, 40.0, 40.0)),
            Case(listOf(LatLon(50.0, 57.0), LatLon(50.001, 57.001), LatLon(50.0, 57.001), LatLon(50.001, 57.0)), listOf(40.0, 40.0, 40.0)),
        ) + stars(40).mapIndexed { i, p -> Case(p, listOf(40.0, 40.0, 40.0), method = if (i % 3 == 2) ZoneGeometry.Method.EXACT else ZoneGeometry.Method.CENTER) }
    }

    private fun ptsJson(p: List<LatLon>) = buildJsonArray { p.forEach { add(buildJsonObject { put("lat", it.lat); put("lon", it.lon) }) } }

    private fun input(geo: List<JsonElement>) = buildJsonObject {
        put("cases", buildJsonArray {
            for (c in cases) add(buildJsonObject {
                put("pts", ptsJson(c.pts))
                put("dists", buildJsonArray { c.dists.forEach { add(it) } })
                c.custom?.let { cu -> put("custom", buildJsonObject {
                    put("rings", buildJsonArray { cu.rings.forEach { r -> add(if (r == null) JsonNull else ptsJson(r)) } }); put("source", cu.source) }) }
                put("method", c.method.code)
                put("f", buildJsonObject { put("type", c.type); put("height", c.height) })
            })
        })
        put("geojson", JsonArray(geo))
        put("rects", buildJsonArray { for (r in rects) add(buildJsonObject {
            put("origin", buildJsonObject { put("lat", r.origin.lat); put("lon", r.origin.lon) }); put("L", r.l); put("W", r.w); put("az", r.az); put("fromP1", r.fromP1) }) })
        put("measures", buildJsonArray { for ((a, b) in measures) add(buildJsonObject {
            put("a", buildJsonObject { put("lat", a.lat); put("lon", a.lon) }); put("b", buildJsonObject { put("lat", b.lat); put("lon", b.lon) }) }) })
    }

    private data class Rect(val origin: LatLon, val l: Double, val w: Double, val az: Double, val fromP1: Boolean)
    private val rects = listOf(Rect(LatLon(50.1, 57.1), 30.0, 30.0, 0.0, false), Rect(LatLon(43.25, 76.95), 120.5, 40.25, 37.5, true),
        Rect(LatLon(48.0, 67.0), 10.0, 22.0, 359.9, false))
    private val measures = listOf(LatLon(50.1, 57.1) to LatLon(50.1006, 57.101), LatLon(43.0, 70.0) to LatLon(42.99, 69.98), LatLon(50.0, 57.0) to LatLon(50.0, 57.0001))

    private fun assertRings(msg: String, exp: JsonArray, act: List<List<LatLon>>) {
        assertEquals("$msg: сақиналар саны", exp.size, act.size)
        exp.forEachIndexed { i, r ->
            val e = r.jsonArray
            assertEquals("$msg: $i-сақинаның нүктелері", e.size, act[i].size)
            e.forEachIndexed { k, p ->
                assertEquals("$msg: [$i][$k].lat", p.jsonArray[0].jsonPrimitive.double, act[i][k].lat, 1e-9)
                assertEquals("$msg: [$i][$k].lon", p.jsonArray[1].jsonPrimitive.double, act[i][k].lon, 1e-9)
            }
        }
    }

    @Test fun zonesMatchDesktop() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        // Android экспорттаған GeoJSON-ды жұмыс үстелі қалай танитыны да тексеріледі
        val r0 = (ZoneGeometry.compute(cases[0].pts, cases[0].dists) as ZoneGeometry.Outcome.Ok).r
        val f = mapOf("name" to "Домбар-II", "period" to "қола дәуірі", "district" to "Қобда ауданы", "d1" to "40", "d2" to "40", "d3" to "40")
        val exported = ZoneGeoJson.collection("Домбар-II", Lang.KK, ZoneGeoJson.features(r0, f, "0123456789abcdef", Lang.KK, full = false))
        val foreign = Json.parseToJsonElement("""{"type":"FeatureCollection","features":[
            {"type":"Feature","properties":{"name":"А"},"geometry":{"type":"MultiPolygon","coordinates":[[[[57,50],[57.001,50],[57.001,50.001],[57,50]]],[[[58,51],[58.002,51],[58.002,51.002],[58,51.002],[58,51]]]]}},
            {"type":"Feature","properties":{"name":"Б","period":"ортағасыр"},"geometry":{"type":"LineString","coordinates":[[1,2],[3,4]]}}]}""")
        val points = Json.parseToJsonElement("""{"type":"FeatureCollection","features":[
            {"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[57,50]}},
            {"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[57.001,50.0005]}}]}""")
        val geo = listOf(exported, foreign, points)
        val inFile = TestUtil.tmp("zones.json").apply { writeText(input(geo).toString()) }
        val out = Json.parseToJsonElement(TestUtil.desktop("zones", inFile.path)).jsonObject
        val exp = out["cases"]!!.jsonArray
        assertEquals(cases.size, exp.size)
        var ok = 0; var fallbacks = 0
        cases.forEachIndexed { i, c ->
            val e = exp[i].jsonObject
            val res = ZoneGeometry.compute(c.pts, c.dists, c.custom, c.method)
            val err = e["error"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
            if (err != null) {
                assertTrue("#$i: desktop қате ($err), Android — нәтиже", res is ZoneGeometry.Outcome.Fail)
                assertEquals("#$i", err, (res as ZoneGeometry.Outcome.Fail).error.name.lowercase())
            } else {
                assertTrue("#$i: Android қате қайтарды: $res", res is ZoneGeometry.Outcome.Ok)
                val r = (res as ZoneGeometry.Outcome.Ok).r
                assertRings("#$i ccw", e["ccw"]!!.jsonArray, r.ccw)
                assertRings("#$i num", e["num"]!!.jsonArray, r.num)
                e["outer"]!!.jsonArray.forEachIndexed { k, v -> assertEquals("#$i outer[$k]", v.jsonPrimitive.double, r.outer[k], 1e-4) }
                e["ha"]!!.jsonArray.forEachIndexed { k, v -> assertEquals("#$i ha[$k]", v.jsonPrimitive.double, ZoneGeometry.roundHa(r.ringArea[k]), 0.0) }
                assertEquals("#$i notes", e["notes"]!!.jsonPrimitive.int, r.notes.size)
                assertEquals("#$i custom", e["custom"]!!.jsonPrimitive.boolean, r.custom)
                if (r.notes.isNotEmpty()) fallbacks++
                ok++
            }
            // Заңнамаға сәйкестік
            val le = e["legal"]
            val la = ZoneLegal.check(c.pts, c.custom, c.type, c.height)
            if (le == null || le is JsonNull) assertNull("#$i legal", la)
            else {
                assertNotNull("#$i legal", la)
                val lo = le.jsonObject
                assertEquals("#$i legal.d", lo["d"]?.jsonPrimitive?.doubleOrNull, la!!.d)
                lo["items"]!!.jsonArray.forEachIndexed { k, it ->
                    val x = it.jsonObject; val y = la.items[k]
                    assertEquals("#$i legal[$k].status", x["status"]!!.jsonPrimitive.content, y.status.name.lowercase())
                    assertEquals("#$i legal[$k].min", x["min"]!!.jsonPrimitive.double, y.min, 1e-6)
                    assertEquals("#$i legal[$k].med", x["med"]!!.jsonPrimitive.double, y.med, 1e-6)
                }
            }
            assertEquals("#$i legalDistance", e["legalDistance"]?.jsonPrimitive?.doubleOrNull, ZoneLegal.legalDistance(c.type, c.height))
        }
        assertTrue("есептелген жағдайлар аз: $ok", ok > 30)
        assertTrue("баламалы тәсілге көшу жолдары тексерілмеді", fallbacks > 0)

        // Дәл өлшемді тіктөртбұрыш және өлшеу көмекшілері
        out["rects"]!!.jsonArray.forEachIndexed { i, e ->
            val r = rects[i]; val a = ZoneGeometry.rectangle(r.origin, r.l, r.w, r.az, r.fromP1)
            e.jsonArray.forEachIndexed { k, p ->
                assertEquals("rect #$i[$k].lat", p.jsonArray[0].jsonPrimitive.double, a[k].lat, 1e-11)
                assertEquals("rect #$i[$k].lon", p.jsonArray[1].jsonPrimitive.double, a[k].lon, 1e-11)
            }
        }
        out["measures"]!!.jsonArray.forEachIndexed { i, e ->
            val (a, b) = measures[i]
            assertEquals("bearing #$i", e.jsonObject["az"]!!.jsonPrimitive.double, ZoneGeometry.bearing(a, b), 1e-9)
            assertEquals("distM #$i", e.jsonObject["len"]!!.jsonPrimitive.double, ZoneGeometry.distM(a, b), 1e-7)
        }
        out["circles"]!!.jsonArray.forEachIndexed { i, e ->
            val (a, b) = measures[i]
            val c = ZoneGeometry.circleRing(a, ZoneGeometry.distM(a, b), 16)
            e.jsonArray.forEachIndexed { k, p -> assertEquals("circle #$i[$k]", p.jsonArray[0].jsonPrimitive.double, c[k].lat, 1e-11); assertEquals(p.jsonArray[1].jsonPrimitive.double, c[k].lon, 1e-11) }
        }
        // GeoJSON импорты: жұмыс үстеліндегі parseZonesGeojson-мен бірдей
        val ge = out["geojson"]!!.jsonArray
        geo.forEachIndexed { i, g ->
            val e = ge[i].jsonArray
            val a = ZoneGeoJson.parse(g)
            assertEquals("geojson #$i саны", e.size, a.size)
            e.forEachIndexed { k, m ->
                val mo = m.jsonObject
                assertEquals("geojson #$i/$k name", mo["name"]!!.jsonPrimitive.content, a[k].name)
                val ep = mo["pts"]!!.jsonArray
                assertEquals("geojson #$i/$k pts", ep.size, a[k].pts.size)
                ep.forEachIndexed { j, p -> assertEquals(p.jsonObject["lat"]!!.jsonPrimitive.double, a[k].pts[j].lat, 0.0) }
                for ((fk, fv) in mo["fields"]!!.jsonObject) assertEquals("geojson #$i/$k fields.$fk", fv.jsonPrimitive.content, a[k].fields[fk].orEmpty())
            }
        }
    }

    private val zone = ZoneRecord(
        id = "fedcba9876543210",
        fields = mapOf("name" to "Ақжар-ІІ қорымы", "name_ru" to "Могильник Акжар-ІІ", "type" to "archeo", "d1" to "40", "d2" to "40", "d3" to "40",
            "district" to "Қобда ауданы", "desc" to "Сипаттама", "desc_ru" to "Описание", "period" to "қола дәуірі", "period_ru" to "эпоха бронзы"),
        pts = rect(50.1, 57.1, 0.0006, 0.001), markId = "0123456789abcdef",
        custom = ZoneGeometry.Custom(listOf(rect(50.0995, 57.0994, 0.0016, 0.0022), null, null), "file.gpkg", accepted = true),
    )

    @Test fun recordCleanAndJsonRoundTrip() {
        val rec = ZoneRecords.record(zone, null, "2026-01-01T00:00:00.000Z", "tab")
        assertEquals(zone.id, rec.id)
        assertEquals("2026-01-01T00:00:00.000Z", rec.createdAt)
        assertEquals(ZoneRecords.LIMITS.keys.toList(), rec.fields.keys.toList())
        val back = ZoneRecords.parse(ZoneRecords.encode(rec))!!
        assertEquals(rec.copy(extra = emptyMap()), back.copy(extra = emptyMap()))
        // Белгісіз кілттер жоғалмайды
        val withExtra = ZoneRecords.fromJson(Json.parseToJsonElement(ZoneRecords.encode(rec)).jsonObject.let { JsonObject(it + ("status_x" to JsonPrimitive("approved"))) })
        assertTrue(ZoneRecords.encode(withExtra).contains("status_x"))
        // Қате жағдайлар
        for ((f, code) in listOf(zone.fields - "name" - "name_ru" to ZoneRecords.Code.NO_NAME, zone.fields + ("d2" to "0") to ZoneRecords.Code.NO_DISTANCES)) {
            val e = runCatching { ZoneRecords.record(zone.copy(fields = f), null) }.exceptionOrNull()
            assertEquals(code, (e as ZoneRecords.Invalid).code)
        }
        val e = runCatching { ZoneRecords.record(zone.copy(pts = zone.pts.take(3)), null) }.exceptionOrNull()
        assertEquals(ZoneRecords.Code.FEW_POINTS, (e as ZoneRecords.Invalid).code)
    }

    @Test fun desktopOpensAndroidZones() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val f = TestUtil.tmp("zones-android.gpkg")
        val rec = ZoneRecords.record(zone, null, "2026-01-01T00:00:00.000Z", "tab")
        JdbcSqlDb(f.path).use { MuraProject.export(it, emptyList(), emptyList(), Lang.KK, "Тест", zones = listOf(rec)) }
        val o = Json.parseToJsonElement(TestUtil.desktop("zones-gpkg", f.path)).jsonObject
        val z = o["zones"]!!.jsonArray.single().jsonObject
        assertEquals(true, o["valid"]!!.jsonArray.single().jsonPrimitive.boolean)
        assertEquals(rec.id, z["id"]!!.jsonPrimitive.content)
        assertEquals("0123456789abcdef", z["mark_id"]!!.jsonPrimitive.content)
        assertEquals("Могильник Акжар-ІІ", z["fields"]!!.jsonObject["name_ru"]!!.jsonPrimitive.content)
        assertEquals("Описание", z["fields"]!!.jsonObject["desc_ru"]!!.jsonPrimitive.content)
        assertEquals(4, z["pts"]!!.jsonArray.size)
        assertEquals("file.gpkg", z["custom"]!!.jsonObject["source"]!!.jsonPrimitive.content)
        // Android өзі де қайта оқиды
        JdbcSqlDb(f.path).use { db -> assertEquals(rec.copy(extra = emptyMap()), MuraProject.readZones(db).single().copy(extra = emptyMap())) }
    }

    @Test fun androidOpensDesktopZones() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val f = TestUtil.tmp("zones-desktop.gpkg")
        TestUtil.desktop("zones-gpkg", f.path, "write")
        val z = JdbcSqlDb(f.path).use { MuraProject.readZones(it) }.single()
        assertEquals("Домбар-II қорымы", z.f("name"))
        assertEquals("Могильник Домбар-II", z.f("name_ru"))
        assertEquals("сипаттама", z.f("desc"))
        assertEquals("0123456789abcdef", z.markId)
        assertEquals(4, z.pts.size)
        assertEquals(50.1006, z.pts[2].lat, 0.0)
        assertEquals("test.gpkg", z.custom!!.source)
        assertTrue(ZoneGeometry.compute(z.pts, z.dists, z.custom) is ZoneGeometry.Outcome.Ok)
        // Store арқылы сақтау және қайта оқу
        val s = io.github.berikkkk.muragis.core.db.LocalStore(JdbcSqlDb(TestUtil.tmp("local.db").path))
        assertEquals(1, s.importZones(listOf(z)).added)
        assertEquals(0, s.importZones(listOf(z)).updated)
        val saved = s.saveZone(s.zones().single().copy(fields = s.zones().single().fields + ("place" to "өзен жағасы")))
        assertEquals("өзен жағасы", s.zone(saved.id)!!.f("place"))
        assertEquals(z.createdAt, saved.createdAt)
        s.deleteZone(saved.id)
        assertTrue(s.zones().isEmpty())
    }
}
