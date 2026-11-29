package io.github.berikkkk.muragis.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Планшеттегі кіріктірілген «Атау сәйкестендіргіш»: app/src/main/assets/decree — плагиннің (plugin-sdk/examples/decree-matcher)
 * талдағыштарының өзгертілмеген көшірмесі + bridge.js. Көпір плагиннің өзімен (SDK тестілеу құралы) бірдей жазба сақтайды және
 * бірдей ұсыныс береді — WebView-дағыдай ортада (node:vm), DecompressionStream бар және жоқ (Android Inflater алмастырғышы) кезде.
 */
class DecreeCompatTest {
    @Test fun assetCopiesMatchPlugin() {
        for (f in listOf("files.js", "decree.js", "match.js")) {
            val src = File(TestUtil.repo, "plugin-sdk/examples/decree-matcher/lib/$f").readText()
            val copy = File(TestUtil.repo, "android/app/src/main/assets/decree/$f").readText()
            assertEquals("assets/decree/$f — плагиннің lib/$f көшірмесі болуы керек (cp plugin-sdk/examples/decree-matcher/lib/*.js android/app/src/main/assets/decree/)", src, copy)
        }
    }

    private fun check(mode: String?) {
        val out = Json.parseToJsonElement(if (mode == null) TestUtil.desktop("decree") else TestUtil.desktop("decree", mode)).jsonObject
        val b = out["bridge"]!!.jsonObject
        assertTrue("талдау қатесі: ${b["errors"]}", b["errors"]!!.jsonArray.isEmpty())
        val ready = b["ready"]!!.jsonArray.single().jsonObject
        val plugin = out["plugin"]!!.jsonObject
        assertEquals("сақталатын жазба (d:<id>)", plugin["rec"].toString(), ready["rec"].toString())
        assertEquals("тізім жолы (index)", plugin["index"]!!.jsonArray.single().toString(), ready["index"].toString())
        assertEquals(2, ready["expected"]!!.jsonPrimitive.content.toInt())
        assertEquals("needTwo", out["one"]!!.jsonObject["errors"]!!.jsonArray.single().jsonObject["code"]!!.jsonPrimitive.content)
        // Ұсыныстар: бірдей жолдар, бірдей ретпен
        val sb = out["sugBridge"]!!.jsonArray; val sp = out["sugPlugin"]!!.jsonArray
        assertEquals(sp.size, sb.size)
        sb.forEachIndexed { i, s ->
            val got = s.jsonObject["items"]!!.jsonArray.map { x -> val r = (x as JsonObject)["row"]!!.jsonObject
                "№" + r["n"]!!.jsonPrimitive.content + " " + r["name_kk"]!!.jsonPrimitive.content.ifEmpty { r["name_ru"]!!.jsonPrimitive.content } }
            val exp = sp[i].jsonArray.map { it.jsonObject["title"]!!.jsonPrimitive.content }
            assertEquals("ұсыныс #$i", exp, got)
        }
        assertTrue("кемінде бір ұсыныс тексерілуі керек", sp.any { it.jsonArray.isNotEmpty() })
        if (mode == "polyfill") assertTrue("алмастырғыш шақырылмады", out["inflates"]!!.jsonArray.isNotEmpty())
    }

    @Test fun bridgeMatchesPlugin() { if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }; check(null) }
    @Test fun bridgeMatchesPluginWithoutDecompressionStream() { if (!TestUtil.nodeAvailable) { println("SKIP: node жоқ"); return }; check("polyfill") }
}
