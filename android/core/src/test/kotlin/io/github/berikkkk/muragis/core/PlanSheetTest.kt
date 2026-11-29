package io.github.berikkkk.muragis.core

import io.github.berikkkk.muragis.core.gpkg.MuraProject
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.plan.PlanData
import io.github.berikkkk.muragis.core.plan.PlanSheetCtx
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** «Жоспар» парағы: assets/plan — desktop-тағы sheet.js, geo.js көшірмелері; Android ctx-імен desktop бірдей бет салады. */
class PlanSheetTest {
    @Test fun assetCopiesMatchDesktop() {
        for (f in listOf("sheet.js", "geo.js"))
            assertEquals("assets/plan/$f — src/plan/$f көшірмесі болуы керек (cp src/plan/$f android/app/src/main/assets/plan/)",
                File(TestUtil.repo, "src/plan/$f").readText(), File(TestUtil.repo, "android/app/src/main/assets/plan/$f").readText())
    }

    @Test fun androidContextRendersLikeDesktop() {
        if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }
        val src = TestUtil.tmp("sheet.gpkg")
        TestUtil.desktop("plan-gpkg", src.path, "write")
        val (marks, objs, plans, feats) = JdbcSqlDb(src.path).use { db ->
            listOf(MuraProject.readMarks(db, Lang.KK).map { it.monument }, MuraProject.readPlanLayer(db, "plan_objects"), MuraProject.readPlanLayer(db, "plans"), MuraProject.readPlanLayer(db, "plan_features"))
        }
        @Suppress("UNCHECKED_CAST") val m = (marks as List<io.github.berikkkk.muragis.core.model.Monument>).first { it.id == "0123456789abcdef" }
        @Suppress("UNCHECKED_CAST") val o = objs as List<kotlinx.serialization.json.JsonObject>
        @Suppress("UNCHECKED_CAST") val f = feats as List<kotlinx.serialization.json.JsonObject>
        @Suppress("UNCHECKED_CAST") val p = (plans as List<kotlinx.serialization.json.JsonObject>).firstOrNull()
        for (l in Lang.entries) {
            val ctx = PlanSheetCtx.build(m, o.filter { PlanData.s(it, "mark_id") == m.id }, f, emptyList(), p, l)
            val k2 = o.first { PlanData.s(it, "num") == "2" }
            val inp = buildJsonObject {
                put("ctx", ctx)
                put("calls", kotlinx.serialization.json.buildJsonArray {
                    add(buildJsonObject { put("kind", "general") })
                    add(buildJsonObject { put("kind", "detail"); put("obj", PlanData.s(k2, "id")) })
                    add(buildJsonObject { put("kind", "combined") })
                })
            }
            val file = TestUtil.tmp("plan-sheet.json").apply { writeText(inp.toString()) }
            val out = Json.parseToJsonElement(TestUtil.desktop("plan-sheet", file.path)).jsonArray
            out.forEachIndexed { i, e ->
                val r = e.jsonObject
                assertTrue("${l.code} #$i: көпір мен desktop бірдей бет беруі керек", r["same"]!!.jsonPrimitive.boolean)
                assertTrue("${l.code} #$i: атауы парақта", r["hasName"]!!.jsonPrimitive.boolean)
            }
            assertEquals("A3", out[0].jsonObject["page"]!!.jsonObject["name"]!!.jsonPrimitive.content)
            assertTrue("біріктірілген — кемінде 3 бет", out[2].jsonObject["pages"]!!.jsonPrimitive.int >= 3)
        }
    }
}
