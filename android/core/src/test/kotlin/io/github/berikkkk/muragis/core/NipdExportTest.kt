package io.github.berikkkk.muragis.core

import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Category
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.model.Localized
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.model.MonumentType
import io.github.berikkkk.muragis.core.zones.NipdExport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Кіріктірілген НИПД экспорты = nipd-exporter плагинінің ережелері (plugin-sdk/lib/attrs.js, geo.js — Node-та салыстырылады). */
class NipdExportTest {
    private val schemaFile get() = File(TestUtil.repo, "plugin-sdk/examples/nipd-exporter/config/nipd-schema.json")
    private val schema by lazy { NipdExport.parseSchema(schemaFile.readText()) }

    @Test fun assetCopyIsUpToDate() {
        val asset = File(TestUtil.repo, "android/app/src/main/assets/nipd/nipd-schema.json")
        assertEquals("app/src/main/assets/nipd/nipd-schema.json — плагиннің config/nipd-schema.json көшірмесі болуы керек", schemaFile.readText(), asset.readText())
    }

    @Test fun buildsRecords() {
        val m = Monument(lat = 50.1, lon = 57.1, name = Localized("Ақжар-ІІ қорымы", "Могильник Акжар-ІІ"), category = Category.LOCAL, type = MonumentType.ARCHEO)
        val common = mapOf("inclusion_date" to "2020-08-18", "included_by_authority" to "Акимат Актюбинской области",
            "responsible_organization" to "Управление культуры", "website_link" to "https://zan.gov.kz/x")
        val pts = listOf(LatLon(50.1, 57.1), LatLon(50.1, 57.101), LatLon(50.1006, 57.101), LatLon(50.1006, 57.1))
        val items = listOf(
            NipdExport.Item("aaaaaaaaaaaaaaaa", true, m.id, pts, mapOf("name" to "Ақжар-ІІ", "type" to "archeo")),
            NipdExport.Item("bbbbbbbbbbbbbbbb", true, null, pts.reversed(), mapOf("name" to "Белгісіз нысан")),
        )
        val rows = NipdExport.build(items, mapOf(m.id to NipdExport.markAttrs(m)), schema, common, emptyMap(), Lang.RU)
        val r0 = rows[0]
        assertTrue(r0.errors.toString(), r0.ok)
        assertEquals("Могильник Акжар-ІІ", (r0.record["name"] as JsonPrimitive).content)
        assertEquals("Местного значения", (r0.record["category_level"] as JsonPrimitive).content)
        assertEquals("Археологический", (r0.record["type"] as JsonPrimitive).content)
        assertEquals("Могильник", (r0.record["monument_kind"] as JsonPrimitive).content)
        assertEquals("2020-08-18T00:00:00Z", (r0.record["inclusion_date"] as JsonPrimitive).content)
        // Белгісіз ескерткіш: санаты мен түрі жоқ → қате; түзету (override) арқылы monument_kind толтырылады
        assertTrue(!rows[1].ok)
        assertTrue(rows[1].badFields.contains("monument_kind"))
        val fixed = NipdExport.build(items, emptyMap(), schema, common, mapOf("bbbbbbbbbbbbbbbb" to mapOf("monument_kind" to "Курган")), Lang.RU)[1]
        assertEquals("Курган", (fixed.record["monument_kind"] as JsonPrimitive).content)
        val fc = NipdExport.collection(rows, "экспорт", schema)
        assertEquals(1, fc["features"]!!.jsonArray.size)
        assertEquals("urn:ogc:def:crs:EPSG::10941", fc["crs"]!!.jsonObject["properties"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(m.id, fc["features"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
    }

    @Test fun matchesPluginSdk() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val sources = listOf(
            mapOf("mark" to mapOf("name" to "Могильник Х", "category" to "rep", "type" to "sacred"), "zone" to mapOf("name" to "Х"),
                "common" to mapOf("inclusion_date" to "2021-01-02", "included_by_authority" to "A", "responsible_organization" to "B", "website_link" to "ftp://x"),
                "computed" to mapOf("monument_kind" to "Могильник")),
            mapOf("zone" to mapOf("name" to "", "type" to "arch"), "common" to mapOf("inclusion_date" to "bad", "website_link" to "https://ok")),
            mapOf("mark" to mapOf("name" to "  Курган  ", "category" to "zzz"), "override" to mapOf("monument_kind" to "Курган"),
                "common" to mapOf("inclusion_date" to "2020-08-18T10:20:30.000Z", "included_by_authority" to "A", "responsible_organization" to "B", "website_link" to "")),
        )
        val ring = listOf(doubleArrayOf(57.1, 50.1), doubleArrayOf(57.1, 50.1006), doubleArrayOf(57.101, 50.1006), doubleArrayOf(57.101, 50.1))
        val bow = listOf(doubleArrayOf(57.0, 50.0), doubleArrayOf(57.001, 50.001), doubleArrayOf(57.0, 50.001), doubleArrayOf(57.001, 50.0))
        val rings = listOf(ring, bow, null)
        val inp = buildJsonObject {
            put("items", buildJsonArray {
                sources.forEachIndexed { i, s -> add(buildJsonObject {
                    put("sources", buildJsonObject { s.forEach { (k, v) -> put(k, buildJsonObject { v.forEach { (a, b) -> put(a, b) } }) } })
                    rings[i]?.let { r -> put("ring", buildJsonArray { r.forEach { p -> add(buildJsonArray { add(p[0]); add(p[1]) }) } }) } ?: put("ring", JsonNull)
                }) }
            })
        }
        val f = TestUtil.tmp("nipd.json").apply { writeText(inp.toString()) }
        val out = Json.parseToJsonElement(TestUtil.desktop("nipd", f.path)).jsonArray
        sources.forEachIndexed { i, s ->
            val e = out[i].jsonObject
            val rec = NipdExport.map(s, schema)
            assertEquals("#$i record", e["record"]!!.jsonObject.toString(), kotlinx.serialization.json.JsonObject(rec).toString())
            val errs = NipdExport.validate(rec, schema).map { it.field + ": " + it.message }
            assertEquals("#$i errors", e["errors"]!!.jsonArray.map { it.jsonPrimitive.content }, errs)
            val r = rings[i] ?: return@forEachIndexed
            val oriented = NipdExport.ring(r.map { LatLon(it[1], it[0]) })!!
            val er = e["ring"]!!.jsonArray
            assertEquals(er.size, oriented.size)
            er.forEachIndexed { k, p -> assertEquals(p.jsonArray[0].jsonPrimitive.content.toDouble(), oriented[k][0], 0.0) }
            assertEquals("#$i geometry errors", e["gerr"]!!.jsonArray.map { it.jsonPrimitive.content }, NipdExport.validateRing(oriented))
        }
    }
}
