package io.github.berikkkk.muragis.core.plan

import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.model.Place
import io.github.berikkkk.muragis.core.zones.ZoneDoc
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * «Жоспар» парағының кірісі (src/plan/sheet.js → renderPage(ctx, …)) — жұмыс үстеліндегі `src/plan/plan.js` → ctxFor:
 * `{ mark, objects, features, places, plan, lang, names: { title: [атауы, облыс, аудан], ptr } }`.
 * Ескерткіш пен «Өзге нысандар» — жұмыс үстеліндегі жазба пішімінде; облыс/аудан орысшада — ресми атауымен (regions.js → ru).
 */
object PlanSheetCtx {
    fun markRecord(m: Monument): JsonObject = buildJsonObject {
        put("id", m.id); put("lat", m.lat); put("lon", m.lon)
        put("name", m.name.kk); put("name_ru", m.name.ru); put("period", m.period.kk); put("period_ru", m.period.ru)
        put("oblast", m.oblast.kk.ifBlank { m.oblast.ru }); put("district", m.district.kk.ifBlank { m.district.ru })
        put("place", m.place.kk); put("place_ru", m.place.ru); put("note", m.note.kk); put("note_ru", m.note.ru)
        put("type", m.type.code); put("category", m.category.code); put("status", m.status.code)
    }

    fun placeRecord(p: Place): JsonObject = buildJsonObject {
        put("id", p.id); put("name", p.name.kk); put("name_ru", p.name.ru); put("kind", p.kind.code); put("lat", p.lat); put("lon", p.lon)
    }

    private fun field(o: JsonObject, k: String, l: Lang): String {
        val kk = PlanData.s(o, k).trim(); val ru = PlanData.s(o, k + "_ru").trim()
        return if (l == Lang.RU) ru.ifEmpty { kk } else kk.ifEmpty { ru }
    }

    fun build(m: Monument, objects: List<JsonObject>, features: List<JsonObject>, places: List<Place>, plan: JsonObject?, l: Lang): JsonObject {
        val mark = markRecord(m)
        val ob = PlanData.s(mark, "oblast"); val di = PlanData.s(mark, "district")
        val ru = l == Lang.RU
        val title = listOf(field(mark, "name", l), if (ru) ZoneDoc.ruName(ob, ob) else ob, if (ru) ZoneDoc.ruName(di, ob) else di).filter { it.isNotEmpty() }
        val ids = (plan?.get("places") as? JsonArray)?.map { (it as? JsonPrimitive)?.content.orEmpty() } ?: emptyList()
        val byId = places.associateBy { it.id }
        val ptr = plan?.let { p -> if (ru) PlanData.s(p, "ptr_name_ru").ifEmpty { PlanData.s(p, "ptr_name") } else PlanData.s(p, "ptr_name").ifEmpty { PlanData.s(p, "ptr_name_ru") } }.orEmpty()
        return buildJsonObject {
            put("mark", mark)
            put("objects", JsonArray(objects))
            put("features", JsonArray(features))
            put("places", buildJsonArray { ids.mapNotNull { byId[it] }.forEach { add(placeRecord(it)) } })
            put("plan", plan ?: JsonNull as JsonElement)
            put("lang", l.code)
            put("names", buildJsonObject { put("title", buildJsonArray { title.forEach { add(JsonPrimitive(it)) } }); put("ptr", ptr) })
        }
    }
}
