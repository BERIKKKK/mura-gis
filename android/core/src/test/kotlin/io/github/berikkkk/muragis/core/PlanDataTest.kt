package io.github.berikkkk.muragis.core

import io.github.berikkkk.muragis.core.gpkg.MuraProject
import io.github.berikkkk.muragis.core.plan.PlanData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** «Жоспар» деректері: тексеріс пен геометрия жұмыс үстелінің өз кодымен (main/plans.js, main/plan-geom.js) бірдей. */
class PlanDataTest {
    private val M = "0123456789abcdef"
    private val objects = """[
      {"mark_id":"$M","num":"1","kind":"kurgan","shape":"circle","lat":42.65123456789,"lon":68.1234,"diam":"18,5","height":"1,25","ktype":"stone","surface":["pit","x","stones"],"dug":"true","lbl":[3.14,-500],"dim_az":-30,"mus":[[[42.6,68.1],[42.6,68.1],[42.61,68.11]],[[1,2]]],"name":"  Үлкен  ","note":"т"},
      {"mark_id":"$M","num":" 2 ","kind":"kesene","shape":"free","lat":42.65,"lon":68.12,"material":"brick_raw","state":"poor","pts":[[42.65,68.12],[42.65,68.1202],[42.6501,68.1202],[42.6501,68.12],[42.65,68.12]],"dim":[0,"2.7"],"dimlbl":["1","x"]},
      {"mark_id":"$M","num":"3","kind":"zzz","shape":"ellipse","lat":42.6,"lon":68.1,"ax_a":10,"ax_b":6,"ax_az":-15},
      {"mark_id":"$M","num":"4","kind":"kulpytas","shape":"rect","lat":42.6,"lon":68.1,"ax_a":"2","ax_b":"0,6","subtype":"fert","ktype":"stone","dug":true,"surface":["pit"]},
      {"mark_id":"$M","num":"5","kind":"other","lat":"42,6","lon":68.1,"height":0,"diam":5},
      {"mark_id":"$M","num":"6","shape":"ellipse","lat":42.6,"lon":68.1,"ax_a":5,"ax_b":6},
      {"mark_id":"$M","num":"7","shape":"circle","lat":42.6,"lon":68.1},
      {"mark_id":"$M","num":"8","shape":"free","lat":42.6,"lon":68.1,"pts":[[42.6,68.1],[42.601,68.101],[42.6,68.101],[42.601,68.1]]},
      {"mark_id":"$M","num":"","lat":42.6,"lon":68.1},
      {"mark_id":"bad","num":"1","lat":42.6,"lon":68.1},
      {"mark_id":"$M","num":"9","lat":95,"lon":68.1},
      {"mark_id":"$M","num":"10","lat":42.6,"lon":68.1,"height":-1},
      {"mark_id":"$M","num":"11","lat":42.6,"lon":68.1,"height":600},
      {"mark_id":"$M","num":"12","shape":"circle","lat":42.6,"lon":68.1,"diam":200000},
      {"mark_id":"$M","num":"13","shape":"free","lat":42.6,"lon":68.1,"pts":[[42.6,68.1],[42.6,68.1],[42.601,68.1]]},
      {"mark_id":"$M","num":"1234567890123456","kind":"kurgan","lat":42.6,"lon":68.1,"mus":"x","surface":[]}
    ]"""
    private val plans = """[
      {"mark_id":"$M","lang":"ru","scale_general":"500","scale_detail":5,"paper":{"size":"A3","orient":"landscape"},"expl":{"cols":[{"key":"note","width":40},{"key":"x"},{"key":"size","show":false,"width":3}],"row_h":"6,55","font":9,"short":1,"subtype":false,"place":"separate","zone_h":120}},
      {"mark_id":"$M","ptr":{"lat":42.7,"lon":68.2,"place_id":"fedcba9876543210"},"ptr_name":"Ауыл","ptr_name_man":"x","ptr_from":"bad","ptr_o_lat":"42.6","ptr_o_lon":68.1,"ptr_az":-10,"ptr_dist":-5,"ptr_az_man":"370","ptr_dist_man":12,"places":["fedcba9876543210","fedcba9876543210","nope"],"place_lbl":{"fedcba9876543210":[1,2],"nope":[1,1]},"paper":{"size":"custom","w":"500","h":700.4}},
      {"mark_id":"$M","paper":{"size":"custom","w":50,"h":700}},
      {"mark_id":"$M","ptr":{"lat":"x","lon":1}},
      {"mark_id":"$M","ptr":{"lat":1,"lon":1},"ptr_dist_man":-1},
      {"mark_id":"zz"}
    ]"""
    private val features = """[
      {"mark_id":"$M","kind":"road","name":" жол ","pts":[[42.6,68.1],[42.6,68.1],[42.61,68.12],["x",1]],"lbl":[1,2]},
      {"mark_id":"$M","kind":"forest","pts":[[42.6,68.1],[42.6,68.2],[42.7,68.2],[42.6,68.1]]},
      {"mark_id":"$M","kind":"height","value":"312,456","lat":42.6,"lon":68.1,"src":"tin"},
      {"mark_id":"$M","kind":"text","name_ru":"Пашня","lat":42.6,"lon":68.1,"rot":"200"},
      {"mark_id":"$M","kind":"text","lat":42.6,"lon":68.1},
      {"mark_id":"$M","kind":"height","lat":42.6,"lon":68.1},
      {"mark_id":"$M","kind":"zzz","lat":42.6,"lon":68.1},
      {"mark_id":"$M","kind":"power","pts":[[42.6,68.1]]},
      {"mark_id":"$M","kind":"water","pts":[[42.6,68.1],[42.601,68.101],[42.6,68.101],[42.601,68.1]]},
      {"mark_id":"$M","kind":"tree","lat":"95","lon":68.1},
      {"mark_id":"$M","kind":"contour","value":120,"pts":[[42.6,68.1],[42.62,68.13]],"src":"import"}
    ]"""
    private val rings = """[
      {"shape":"circle","lat":42.6,"lon":68.1,"diam":18.5},{"shape":"ellipse","lat":42.6,"lon":68.1,"ax_a":10,"ax_b":6,"ax_az":30},
      {"shape":"rect","lat":42.6,"lon":68.1,"ax_a":4,"ax_b":2,"ax_az":45},{"shape":"free","pts":[[42.6,68.1],[42.6,68.2],[42.7,68.2]]},{"shape":"","lat":1,"lon":2}
    ]"""

    /** Сандар — мәні бойынша, қалғаны — дәл. */
    private fun same(msg: String, a: JsonElement?, b: JsonElement?) {
        if (a is JsonPrimitive && b is JsonPrimitive && !a.isString && !b.isString && a.doubleOrNull != null && b.doubleOrNull != null) {
            assertEquals(msg, a.doubleOrNull!!, b.doubleOrNull!!, 1e-12); return
        }
        when {
            a is JsonObject && b is JsonObject -> { assertEquals("$msg: кілттер", a.keys, b.keys); a.keys.forEach { same("$msg.$it", a[it], b[it]) } }
            a is JsonArray && b is JsonArray -> { assertEquals("$msg: ұзындығы", a.size, b.size); a.indices.forEach { same("$msg[$it]", a[it], b[it]) } }
            else -> assertEquals(msg, a ?: JsonNull, b ?: JsonNull)
        }
    }

    @Test fun matchesDesktop() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val inp = """{"objects":$objects,"plans":$plans,"rings":$rings,"features":$features}"""
        val f = TestUtil.tmp("plan-clean.json").apply { writeText(inp) }
        val out = Json.parseToJsonElement(TestUtil.desktop("plan-clean", f.path)).jsonObject
        val objs = Json.parseToJsonElement(objects).jsonArray
        var errs = 0
        out["objects"]!!.jsonArray.forEachIndexed { i, e ->
            val d = objs[i].jsonObject
            val r = runCatching { PlanData.cleanObject(d) }
            val eo = e.jsonObject
            if (eo["error"] != null) {
                val ex = r.exceptionOrNull() as? PlanData.FieldError ?: fail("object #$i: desktop қате (${eo["error"]}), Android — ${r.getOrNull()}").let { return }
                assertEquals("object #$i field", eo["field"]!!.jsonPrimitive.content, ex.field)
                assertEquals("object #$i message", eo["error"]!!.jsonPrimitive.content, ex.kk)
                errs++
            } else same("object #$i", eo["ok"], r.getOrThrow())
        }
        assertTrue("қате жағдайлар тексерілмеді", errs >= 8)
        val pls = Json.parseToJsonElement(plans).jsonArray
        out["plans"]!!.jsonArray.forEachIndexed { i, e ->
            val r = runCatching { PlanData.cleanPlan(pls[i].jsonObject) }
            val eo = e.jsonObject
            if (eo["error"] != null) assertEquals("plan #$i field", eo["field"]!!.jsonPrimitive.content, (r.exceptionOrNull() as PlanData.FieldError).field)
            else same("plan #$i", eo["ok"], r.getOrThrow())
        }
        val fs = Json.parseToJsonElement(features).jsonArray
        var ferr = 0
        out["features"]!!.jsonArray.forEachIndexed { i, e ->
            val r = runCatching { PlanData.cleanFeature(fs[i].jsonObject) }
            val eo = e.jsonObject
            if (eo["error"] != null) { assertEquals("feature #$i field", eo["field"]!!.jsonPrimitive.content, (r.exceptionOrNull() as PlanData.FieldError).field); assertEquals(eo["error"]!!.jsonPrimitive.content, (r.exceptionOrNull() as PlanData.FieldError).kk); ferr++ }
            else same("feature #$i", eo["ok"], r.getOrThrow())
        }
        assertTrue(ferr >= 5)
        val rs = Json.parseToJsonElement(rings).jsonArray
        out["rings"]!!.jsonArray.forEachIndexed { i, e ->
            val ring = PlanData.ring(rs[i].jsonObject)
            if (e is JsonNull) { assertEquals("ring #$i", null, ring); return@forEachIndexed }
            assertEquals("ring #$i", e.jsonArray.size, ring!!.size)
            e.jsonArray.forEachIndexed { k, p -> assertEquals("ring #$i[$k]", p.jsonArray[0].jsonPrimitive.doubleOrNull!!, ring[k][0], 1e-11); assertEquals(p.jsonArray[1].jsonPrimitive.doubleOrNull!!, ring[k][1], 1e-11) }
        }
    }
}

/** «Жоспар» қабаттары .gpkg арқылы: desktop → Android → өңдеу → Android экспорты → desktop (жоғалмайды, desktop тексерісінен өтеді). */
class PlanGpkgTest {
    @Test fun roundTripWithDesktop() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val src = TestUtil.tmp("plan-desktop.gpkg")
        TestUtil.desktop("plan-gpkg", src.path, "write")
        val (objs, plans, feats) = JdbcSqlDb(src.path).use { db -> Triple(MuraProject.readPlanLayer(db, "plan_objects"), MuraProject.readPlanLayer(db, "plans"), MuraProject.readPlanLayer(db, "plan_features")) }
        assertEquals(3, objs.size); assertEquals(1, plans.size); assertEquals(2, feats.size)
        val k1 = objs.first { PlanData.s(it, "num") == "1" }
        assertEquals(18.5, PlanData.n(k1, "diam")!!, 0.0)
        assertTrue(k1["mus"] is kotlinx.serialization.json.JsonArray)
        assertEquals("true", (k1["dug"] as JsonPrimitive).content)
        val k2 = objs.first { PlanData.s(it, "num") == "2" }
        assertEquals(4, (k2["pts"] as kotlinx.serialization.json.JsonArray).size)
        // Құрылғы дерекқоры: импорт, өңдеу, жаңа нысан, нөмір бірегейлігі
        val s = io.github.berikkkk.muragis.core.db.LocalStore(JdbcSqlDb(TestUtil.tmp("plan.db").path))
        assertEquals(3, s.importPlanData("plan_objects", objs).added)
        s.importPlanData("plans", plans); s.importPlanData("plan_features", feats)
        assertEquals(0, s.importPlanData("plan_objects", objs).updated)
        val edited = s.savePlanObject(JsonObject(k1 + mapOf("height" to JsonPrimitive("2,4"), "note" to JsonPrimitive("планшетте өлшенді"))))
        assertEquals(2.4, PlanData.n(edited, "height")!!, 0.0)
        assertEquals(PlanData.s(k1, "created_at"), PlanData.s(edited, "created_at"))
        val markId = PlanData.s(k1, "mark_id")
        val nw = s.savePlanObject(Json.parseToJsonElement("""{"mark_id":"$markId","num":"4","kind":"koitas","shape":"rect","lat":42.651,"lon":68.123,"ax_a":1.8,"ax_b":0.5,"ax_az":90}""").jsonObject)
        val dup = runCatching { s.savePlanObject(Json.parseToJsonElement("""{"mark_id":"$markId","num":"4","lat":42.6,"lon":68.1}""").jsonObject) }.exceptionOrNull()
        assertEquals("num", (dup as PlanData.FieldError).field)
        s.savePlan(JsonObject(plans[0] + ("scale_detail" to JsonPrimitive(200))))
        // Android экспорты → desktop
        val out = TestUtil.tmp("plan-android.gpkg")
        JdbcSqlDb(out.path).use { MuraProject.export(it, emptyList(), emptyList(), io.github.berikkkk.muragis.core.model.Lang.KK, "Тест",
            plan = mapOf("plan_objects" to s.planObjects(), "plans" to s.plans(), "plan_features" to s.planFeatures())) }
        val d = Json.parseToJsonElement(TestUtil.desktop("plan-gpkg", out.path)).jsonObject
        assertEquals(listOf(true, true, true, true), d["valid"]!!.jsonArray.map { it.jsonPrimitive.content.toBoolean() })
        assertEquals(listOf(true), d["plansValid"]!!.jsonArray.map { it.jsonPrimitive.content.toBoolean() })
        assertEquals(listOf(true, true), d["featuresValid"]!!.jsonArray.map { it.jsonPrimitive.content.toBoolean() })
        val dobjs = d["objects"]!!.jsonArray.map { it.jsonObject }
        val d1 = dobjs.first { it["num"]!!.jsonPrimitive.content == "1" }
        assertEquals("планшетте өлшенді", d1["note"]!!.jsonPrimitive.content)
        assertEquals(2.4, d1["height"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertTrue(d1["mus"] is kotlinx.serialization.json.JsonArray)
        assertEquals(listOf("pit"), d1["surface"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(PlanData.s(nw, "id"), dobjs.first { it["num"]!!.jsonPrimitive.content == "4" }["id"]!!.jsonPrimitive.content)
        assertEquals(200.0, d["plans"]!!.jsonArray[0].jsonObject["scale_detail"]!!.jsonPrimitive.content.toDouble(), 0.0)
        val road = d["features"]!!.jsonArray.map { it.jsonObject }.first { it["kind"]!!.jsonPrimitive.content == "road" }
        assertEquals(2, road["pts"]!!.jsonArray.size)
        // Өшіру
        s.deletePlanObject(PlanData.s(nw, "id"))
        assertEquals(3, s.planObjects(markId).size)
    }
}
