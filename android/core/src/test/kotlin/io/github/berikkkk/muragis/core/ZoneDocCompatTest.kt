package io.github.berikkkk.muragis.core

import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.zones.ZoneDoc
import io.github.berikkkk.muragis.core.zones.ZoneGeometry
import io.github.berikkkk.muragis.core.zones.ZoneRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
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
import java.util.zip.ZipInputStream

/** Қорғау аймағының DOCX құжаты: мәтін және Word XML жұмыс үстелінің өз кодымен (src/qorgau/app.js) таңбасына дейін бірдей. */
class ZoneDocCompatTest {
    private val measure = ZoneDoc.Measure { it.length * 7.5 }

    private data class Case(val fields: Map<String, String>, val pts: List<LatLon>, val lang: Lang, val img: ZoneDoc.Img, val idx: Int, val opt: ZoneDoc.SectionOpt)

    private val rect = listOf(LatLon(50.1, 57.1), LatLon(50.1, 57.101), LatLon(50.1006, 57.101), LatLon(50.1006, 57.1))
    private val penta = listOf(LatLon(49.9, 57.6), LatLon(49.9004, 57.6012), LatLon(49.9011, 57.6009), LatLon(49.9012, 57.5996), LatLon(49.9005, 57.5991))
    private val base = mapOf("d1" to "40", "d2" to "40", "d3" to "40", "type" to "archeo")

    private val cases = listOf(
        Case(base + mapOf("name" to "Ақжар-ІІ қорымы", "name_ru" to "Могильник Акжар-ІІ", "period" to "қола дәуірі", "period_ru" to "эпоха бронзы",
            "oblast" to "Ақтөбе облысы", "district" to "Қарғалы ауданы", "place" to "Бадамша ауылынан 5 км солтүстікте.", "place_ru" to "в 5 км к северу от села Бадамша",
            "desc" to "Қорым 5 обадан тұрады.\n\nОбалардың биіктігі 0,5 м.", "desc_ru" to "Могильник состоит из пяти курганов."), rect, Lang.KK, ZoneDoc.Img(2000, 1500), 1, ZoneDoc.SectionOpt()),
        Case(base + mapOf("name" to "Ақжар-ІІ қорымы", "name_ru" to "Курганный могильник Акжар-ІІ", "period_ru" to "эпоха бронзы", "oblast" to "Ақтөбе облысы", "district" to "Қарғалы ауданы",
            "place_ru" to "в 5 км к северу от села Бадамша"), rect, Lang.RU, ZoneDoc.Img(2000, 2400), 2, ZoneDoc.SectionOpt(first = false, appendix = 3 to 4, coordTable = true)),
        Case(base + mapOf("name" to "Сарытоғай мешіті", "oblast" to "Ақтөбе облысы", "d1" to "12,5", "d2" to "20", "d3" to "21"), penta, Lang.KK, ZoneDoc.Img(1800, 1800), 3,
            ZoneDoc.SectionOpt(first = false, appendix = 1 to 2, decree = "Облыс әкімдігінің\n2025 жылғы 1 наурыздағы\n№ 7 қаулысына", coordTable = true)),
        Case(base + mapOf("name_ru" to "Городище Сюткент", "oblast" to "Түркістан облысы", "district" to "Байдібек ауданы", "gen_ru" to "городища Сюткент (IX–XV вв.)"), penta, Lang.RU,
            ZoneDoc.Img(1200, 2000), 4, ZoneDoc.SectionOpt(appendix = 7 to 8, decree = "Приложение {N}\nк решению № 5")),
        Case(base + mapOf("name" to "Мавзолей Абат-Байтақ", "name_ru" to "Мавзолей Абат-Байтак", "district" to "Хромтау ауданы"), rect, Lang.RU, ZoneDoc.Img(2000, 900), 5, ZoneDoc.SectionOpt()),
        Case(base + mapOf("name" to "Қарабұтақ-ІІІ бейіті"), rect, Lang.KK, ZoneDoc.Img(2000, 900), 6, ZoneDoc.SectionOpt(coordTable = true)),
    )
    private val words = listOf("Қорған", "Айтпайка бейіті", "Мешіт", "Кесене", "Оба", "Курган Акбулаксай", "Некрополь Абат-Байтақ", "Курганный могильник Шогирли",
        "Мечеть", "Каменная ограда Х", "Стоянки Кос-Истек", "Святилище", "Абат-Байтақ")

    /** Ұзын XML: алғашқы айырманың маңайы. */
    private fun same(msg: String, exp: String, act: String) {
        if (exp == act) return
        val k = exp.indices.firstOrNull { it >= act.length || exp[it] != act[it] } ?: exp.length
        throw AssertionError("$msg: айырма $k-таңбада\n  desktop: …" + exp.substring(maxOf(0, k - 120), minOf(exp.length, k + 120)) +
            "\n  android: …" + act.substring(maxOf(0, k - 120), minOf(act.length, k + 120)))
    }

    @Test fun matchesDesktop() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val inp = buildJsonObject {
            put("cases", buildJsonArray {
                for (c in cases) add(buildJsonObject {
                    put("pts", buildJsonArray { c.pts.forEach { add(buildJsonObject { put("lat", it.lat); put("lon", it.lon) }) } })
                    val ds = listOf("d1", "d2", "d3").map { c.fields[it]!!.replace(',', '.').toDouble() }
                    put("dists", buildJsonArray { ds.forEach { add(it) } })
                    put("fields", buildJsonObject { c.fields.forEach { (k, v) -> put(k, v) } })
                    put("lang", c.lang.code)
                    put("img", buildJsonObject { put("w", c.img.w); put("h", c.img.h) })
                    put("idx", c.idx)
                    put("opt", buildJsonObject {
                        put("first", c.opt.first); put("coordTable", c.opt.coordTable)
                        val ap = c.opt.appendix
                        if (ap != null) put("appendix", buildJsonArray { add(ap.first); add(ap.second) }) else put("appendix", JsonNull)
                        c.opt.decree?.let { put("decree", it) }
                    })
                })
            })
            put("words", buildJsonArray { words.forEach { add(it) } })
        }
        val f = TestUtil.tmp("zone-doc.json").apply { writeText(inp.toString()) }
        val out = Json.parseToJsonElement(TestUtil.desktop("zone-doc", f.path)).jsonObject
        out["cases"]!!.jsonArray.forEachIndexed { i, e ->
            val c = cases[i]; val o = e.jsonObject
            val r = (ZoneGeometry.compute(c.pts, listOf("d1", "d2", "d3").map { c.fields[it]!!.replace(',', '.').toDouble() }) as ZoneGeometry.Outcome.Ok).r
            val t = ZoneDoc.text(r, ZoneDoc.info(c.fields, c.lang))
            assertEquals("#$i gen", o["gen"]!!.jsonPrimitive.content, t.info.gen)
            assertEquals("#$i title", o["title"]!!.jsonPrimitive.content, t.title)
            assertEquals("#$i period", o["period"]!!.jsonPrimitive.content, t.period)
            assertEquals("#$i body", o["body"]!!.jsonArray.map { it.jsonPrimitive.content }, t.body)
            assertEquals("#$i schemeTitle", o["schemeTitle"]!!.jsonArray.map { it.jsonPrimitive.content }, t.schemeTitle)
            same("#$i sectionXml", o["section"]!!.jsonPrimitive.content, ZoneDoc.sectionXml(t, r, c.img, c.idx, c.opt, measure))
            same("#$i coordTableXml", o["coords"]!!.jsonPrimitive.content, ZoneDoc.coordTableXml(r, c.lang))
        }
        out["words"]!!.jsonArray.forEachIndexed { i, e ->
            assertEquals("genitive(${words[i]})", e.jsonObject["kk"]!!.jsonPrimitive.content, ZoneDoc.genitive(words[i]))
            assertEquals("genitiveRu(${words[i]})", e.jsonObject["ru"]!!.jsonPrimitive.content, ZoneDoc.genitiveRu(words[i]))
        }
    }

    @Test fun packsValidDocx() {
        val c = cases[0]
        val r = (ZoneGeometry.compute(c.pts, listOf(40.0, 40.0, 40.0)) as ZoneGeometry.Outcome.Ok).r
        val t = ZoneDoc.text(r, ZoneDoc.info(c.fields, c.lang))
        val bytes = ZoneDoc.pack(ZoneDoc.sectionXml(t, r, c.img, 1, c.opt, measure), listOf(byteArrayOf(-1, -40, -1, -39)), t.title, Lang.KK, "2026-01-01T00:00:00.000Z")
        val names = ArrayList<String>()
        var doc = ""
        ZipInputStream(bytes.inputStream()).use { z -> generateSequence { z.nextEntry }.forEach { en -> names += en.name; val b = z.readBytes(); if (en.name == "word/document.xml") doc = b.toString(Charsets.UTF_8) } }
        assertEquals(listOf("[Content_Types].xml", "_rels/.rels", "docProps/core.xml", "word/document.xml", "word/styles.xml", "word/_rels/document.xml.rels", "word/media/scheme1.jpg"), names)
        assertTrue(doc.startsWith("<?xml") && doc.contains("rIdImg1") && doc.contains(ZoneDoc.xml(t.title)))
        // XML дұрыс құрылған (оқылады)
        javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(doc.byteInputStream())
        // Құжаттағы рет: аудан, содан кейін атау
        val recs = listOf(ZoneRecord(fields = mapOf("name" to "Б", "district" to "Қарғалы ауданы")), ZoneRecord(fields = mapOf("name" to "А")),
            ZoneRecord(fields = mapOf("name" to "В", "district" to "Әйтеке би ауданы")), ZoneRecord(fields = mapOf("name" to "А-2", "district" to "Қарғалы ауданы")))
        assertEquals(listOf("В", "А-2", "Б", "А"), ZoneDoc.sortRecords(recs, Lang.KK).map { it.f("name") })
    }
}
