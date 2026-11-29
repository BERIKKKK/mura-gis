package io.github.berikkkk.muragis.core.zones

import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Ids
import io.github.berikkkk.muragis.core.model.Lang
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Сақталған қорғау аймағы — жұмыс үстеліндегі жазба пішімі (`main/store.js` → Store.record):
 * `{ id, name, name_ru, district, fields: {…}, pts: [{lat, lon}], custom?, mark_id?, created_at/by, updated_at/by }`.
 * [fields] — «Мәліметтер» өрістері (екі тілде: `name` / `name_ru` …), [markId] — байланысқан ескерткіш (16 hex не бос).
 * [projectId] — тек Android (синхрондау жобасы), [extra] — жұмыс үстелі жазбасындағы белгісіз кілттер (жоғалмауы үшін).
 */
data class ZoneRecord(
    val id: String = Ids.newId(),
    val fields: Map<String, String> = emptyMap(),
    val pts: List<LatLon> = emptyList(),
    val custom: ZoneGeometry.Custom? = null,
    val markId: String = "",
    val createdAt: String = "",
    val createdBy: String = "",
    val updatedAt: String = "",
    val updatedBy: String = "",
    val projectId: String = "",
    val extra: Map<String, JsonElement> = emptyMap(),
) {
    fun f(k: String) = fields[k].orEmpty()

    /** Атауы [lang] тілінде (бос болса — екінші тілдегісі). */
    fun name(lang: Lang) = ZoneRecords.field(fields, "name", lang)

    val dists: List<Double> get() = listOf("d1", "d2", "d3").map { ZoneLegal.parseNum(f(it)).takeIf { v -> v > 0 } ?: Double.NaN }
}

object ZoneRecords {
    /** Өрістер және ұзындық шегі — main/store.js → Store.clean (рет те сол). */
    val LIMITS = linkedMapOf(
        "name" to 200, "gen" to 220, "period" to 120, "oblast" to 80, "district" to 80, "place" to 1500, "desc" to 6000, "type" to 20,
        "height" to 12, "d1" to 12, "d2" to 12, "d3" to 12, "name_ru" to 200, "gen_ru" to 220, "period_ru" to 120, "place_ru" to 1500, "desc_ru" to 6000,
    )
    /** Екі тілде толтырылатын өрістер. */
    val BILINGUAL = listOf("name", "gen", "period", "place", "desc")
    const val MAX_PTS = 500
    private val KNOWN = setOf("id", "name", "name_ru", "district", "fields", "pts", "custom", "mark_id", "created_at", "created_by", "updated_at", "updated_by")

    /** Өрістің [lang] тіліндегі мәні; бос болса — екінші тілдегісі (жұмыс үстеліндегі I18N.field). Бір тілді өрістер — өзі. */
    fun field(f: Map<String, String>, k: String, lang: Lang): String {
        val kk = f[k].orEmpty().trim(); val ru = f[k + "_ru"].orEmpty().trim()
        return if (lang == Lang.RU) ru.ifEmpty { kk } else kk.ifEmpty { ru }
    }

    class Invalid(val code: Code) : IllegalArgumentException(code.name)
    enum class Code { BAD_DATA, BAD_POINT, FEW_POINTS, NO_NAME, NO_DISTANCES }

    private fun r8(v: Double) = Math.round(v * 1e8) / 1e8
    private fun cut(s: String, max: Int): String { val t = s.trim(); val n = t.codePointCount(0, t.length); return if (n <= max) t else t.substring(0, t.offsetByCodePoints(0, max)) }

    /** Store.clean: өрістерді қалыпқа келтіру және тексеру (қате болса — [Invalid]). */
    fun clean(fields: Map<String, String>, pts: List<LatLon>, custom: ZoneGeometry.Custom?): Triple<Map<String, String>, List<LatLon>, ZoneGeometry.Custom?> {
        val p = pts.map {
            if (!it.lat.isFinite() || !it.lon.isFinite() || kotlin.math.abs(it.lat) > 90 || kotlin.math.abs(it.lon) > 180) throw Invalid(Code.BAD_POINT)
            LatLon(r8(it.lat), r8(it.lon))
        }
        if (p.size < 4 || p.size > MAX_PTS) throw Invalid(Code.FEW_POINTS)
        val f = LinkedHashMap<String, String>()
        for ((k, max) in LIMITS) f[k] = cut(fields[k].orEmpty(), max)
        if (f["name"]!!.isEmpty() && f["name_ru"]!!.isEmpty()) throw Invalid(Code.NO_NAME)
        for (k in listOf("d1", "d2", "d3")) if (!(ZoneLegal.parseNum(f[k]) > 0)) throw Invalid(Code.NO_DISTANCES)
        return Triple(f, p, cleanCustom(custom))
    }

    /** Store.cleanCustom. */
    fun cleanCustom(c: ZoneGeometry.Custom?): ZoneGeometry.Custom? {
        if (c == null) return null
        val rings = (0..2).map { i ->
            val r = c.rings.getOrNull(i)
            if (r == null || r.size < 3 || r.size > 5000) null
            else if (r.any { !it.lat.isFinite() || !it.lon.isFinite() || kotlin.math.abs(it.lat) > 90 || kotlin.math.abs(it.lon) > 180 }) null
            else r.map { LatLon(r8(it.lat), r8(it.lon)) }
        }
        if (rings.all { it == null }) return null
        return ZoneGeometry.Custom(rings, cut(c.source, 300), c.accepted)
    }

    /** Жаңа не өзгерген жазба (Store.record): тексеріледі, уақыт/автор қойылады. */
    fun record(base: ZoneRecord, old: ZoneRecord?, now: String = Ids.now(), user: String = ""): ZoneRecord {
        val (f, p, c) = clean(base.fields, base.pts, base.custom)
        return base.copy(
            id = old?.id ?: base.id.takeIf { Ids.isValid(it) } ?: Ids.newId(),
            fields = f, pts = p, custom = c, markId = base.markId.takeIf { Ids.isValid(it) } ?: "",
            createdAt = old?.createdAt?.ifEmpty { null } ?: now, createdBy = old?.createdBy?.ifEmpty { null } ?: user,
            updatedAt = now, updatedBy = user,
        )
    }

    /* ---------- JSON (жұмыс үстеліндегі жазба) ---------- */

    private fun ptsJson(p: List<LatLon>) = buildJsonArray { p.forEach { add(buildJsonObject { put("lat", it.lat); put("lon", it.lon) }) } }

    fun toJson(r: ZoneRecord): JsonObject = buildJsonObject {
        r.extra.forEach { (k, v) -> if (k !in KNOWN) put(k, v) }
        put("id", r.id)
        put("name", r.f("name").ifEmpty { r.f("name_ru") })
        put("name_ru", r.f("name_ru"))
        put("district", r.f("district"))
        put("fields", buildJsonObject { r.fields.forEach { (k, v) -> put(k, v) } })
        put("pts", ptsJson(r.pts))
        r.custom?.let { c ->
            put("custom", buildJsonObject {
                put("rings", buildJsonArray { c.rings.forEach { ring -> add(if (ring == null) JsonNull else ptsJson(ring)) } })
                put("source", c.source)
                put("accepted", c.accepted)
            })
        }
        if (r.markId.isNotEmpty()) put("mark_id", r.markId)
        put("created_at", r.createdAt); put("created_by", r.createdBy)
        put("updated_at", r.updatedAt); put("updated_by", r.updatedBy)
    }

    private fun str(e: JsonElement?): String = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
    private fun num(e: JsonElement?): Double = (e as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() } ?: Double.NaN

    private fun ptsFrom(e: JsonElement?): List<LatLon> = (e as? JsonArray)?.mapNotNull { p ->
        when (p) {
            is JsonObject -> LatLon(num(p["lat"]), num(p["lon"]))
            is JsonArray -> if (p.size >= 2) LatLon(num(p[0]), num(p[1])) else null
            else -> null
        }
    } ?: emptyList()

    /** Жұмыс үстелі жазбасын оқу (тексерусіз — ескі жазбалар да ашылуы үшін). */
    fun fromJson(o: JsonObject, projectId: String = ""): ZoneRecord {
        val fo = o["fields"] as? JsonObject
        val fields = LinkedHashMap<String, String>()
        fo?.forEach { (k, v) -> if (v is JsonPrimitive && v !is JsonNull) fields[k] = v.content }
        // Ескі жазба: name/district тек жоғарғы деңгейде болуы мүмкін
        if (fields["name"].isNullOrEmpty() && str(o["name"]).isNotEmpty() && fields["name_ru"] != str(o["name"])) fields["name"] = str(o["name"])
        if (fields["district"].isNullOrEmpty() && str(o["district"]).isNotEmpty()) fields["district"] = str(o["district"])
        val co = o["custom"] as? JsonObject
        val custom = co?.let { c ->
            val rings = (c["rings"] as? JsonArray)?.map { r -> if (r is JsonArray) ptsFrom(r) else null } ?: emptyList()
            ZoneGeometry.Custom(rings, str(c["source"]), (c["accepted"] as? JsonPrimitive)?.booleanOrNull ?: false)
        }
        return ZoneRecord(
            id = str(o["id"]).ifEmpty { Ids.newId() }, fields = fields, pts = ptsFrom(o["pts"]),
            custom = custom?.takeIf { it.rings.any { r -> r != null && r.size >= 3 } },
            markId = str(o["mark_id"]).takeIf { Ids.isValid(it) } ?: "",
            createdAt = str(o["created_at"]), createdBy = str(o["created_by"]), updatedAt = str(o["updated_at"]), updatedBy = str(o["updated_by"]),
            projectId = projectId, extra = o.filterKeys { it !in KNOWN },
        )
    }

    fun parse(text: String): ZoneRecord? = runCatching { fromJson(io.github.berikkkk.muragis.core.io.JSON.parseToJsonElement(text).jsonObject) }.getOrNull()
    fun encode(r: ZoneRecord): String = io.github.berikkkk.muragis.core.io.JSON.encodeToString(JsonElement.serializer(), toJson(r))

    /** Жұмыс үстеліндегі «Сақталған аймақтар» JSON экспорты ({ items } не тізім) — импорт үшін. */
    fun parseList(text: String): List<ZoneRecord> {
        val j = io.github.berikkkk.muragis.core.io.JSON.parseToJsonElement(text.removePrefix("\uFEFF"))
        val arr = (j as? JsonArray) ?: ((j as? JsonObject)?.get("items") as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { (it as? JsonObject)?.takeIf { o -> o["id"] != null && o["pts"] is JsonArray }?.let(::fromJson) }
    }
}
