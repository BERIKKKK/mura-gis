package io.github.berikkkk.muragis.core.zones

import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Ids
import io.github.berikkkk.muragis.core.model.Lang
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * Қорғау аймақтарының GeoJSON экспорты және импорты — жұмыс үстеліндегі `src/qorgau/app.js` (geojson, parseZonesGeojson)
 * пішімі: әр аймақ — бөлек Feature (`zone`: monument / protection / regulation / landscape), `monument_id` — жазба id-і.
 */
object ZoneGeoJson {
    /** Аймақ кілттері және түстері (ZONES). */
    data class Zone(val key: String, val color: String, val kk: String, val ru: String)
    val ZONES = listOf(
        Zone("monument", "#1f9d3a", "Ескерткіштің шекарасы", "Граница памятника"),
        Zone("protection", "#f2d02b", "Қорғау аймағы", "Охранная зона"),
        Zone("regulation", "#2a3fb8", "Құрылыс салуды реттеу аймағы", "Зона регулирования застройки"),
        Zone("landscape", "#d6261f", "Қорғалатын табиғи ландшафт аймағы", "Зона охраняемого природного ландшафта"),
    )
    fun zoneName(i: Int, lang: Lang) = if (lang == Lang.RU) ZONES[i].ru else ZONES[i].kk

    private fun r7(v: Double) = Math.round(v * 1e7) / 1e7
    private fun ring(pts: List<LatLon>, cw: Boolean): JsonArray {
        val a = pts.map { doubleArrayOf(r7(it.lon), r7(it.lat)) }.let { if (cw) it.reversed() else it }
        return buildJsonArray {
            for (p in a + listOfNotNull(a.firstOrNull())) add(buildJsonArray { add(p[0]); add(p[1]) })
        }
    }

    /** Құжаттағы ескерткіш атауы (infoFrom: тілдегі мән, бос болса екіншісі, ол да бос — «Ескерткіш»). */
    fun monumentName(f: Map<String, String>, lang: Lang) = ZoneRecords.field(f, "name", lang).ifEmpty { if (lang == Lang.RU) "Памятник" else "Ескерткіш" }

    fun meta(lang: Lang, now: String = Ids.now()) = buildJsonObject {
        put("generator", if (lang == Lang.RU) "Mura GIS — Охранная зона" else "Mura GIS — Қорғау аймағы")
        put("rules", if (lang == Lang.RU) "Приказ Министра культуры и спорта РК от 14.04.2020 № 86, пункты 7–9" else "ҚР МСМ 14.04.2020 № 86 бұйрығы, 7–9-тармақтар")
        put("crs", "EPSG:4326 (WGS 84)")
        put("created", now)
    }

    /** Бір ескерткіштің 4 объектісі. [full] — аймақ толық полигон ретінде (әйтпесе сақина: ішкі шекарасы — тесік). */
    fun features(r: ZoneGeometry.Result, fields: Map<String, String>, id: String?, lang: Lang, full: Boolean): List<JsonObject> {
        val (parts, _) = ZoneGeometry.haValues(r)
        val name = monumentName(fields, lang)
        val period = ZoneRecords.field(fields, "period", lang)
        val district = fields["district"].orEmpty().trim()
        return ZONES.mapIndexed { i, z ->
            val rings = buildJsonArray {
                add(ring(r.ccw[i], false))
                if (i > 0 && !full) add(ring(r.ccw[i - 1], true))
            }
            buildJsonObject {
                put("type", "Feature")
                put("properties", buildJsonObject {
                    put("zone", z.key); put("zone_name", zoneName(i, lang))
                    if (id != null) put("monument_id", id) else put("monument_id", JsonNull)
                    put("monument", name)
                    if (period.isNotEmpty()) put("period", period) else put("period", JsonNull)
                    if (district.isNotEmpty()) put("district", district) else put("district", JsonNull)
                    put("distance_m", if (i == 0) 0.0 else r.dists[i])
                    put("area_ha", if (full) ZoneGeometry.roundHa(r.outer[i]) else parts[i])
                    put("zone_area_ha", parts[i])
                    put("outer_area_ha", ZoneGeometry.roundHa(r.outer[i]))
                    put("geometry_mode", if (i == 0) "polygon" else if (full) "full" else "ring")
                    put("stroke", z.color); put("stroke-width", 3); put("fill-opacity", 0)
                })
                put("geometry", buildJsonObject { put("type", "Polygon"); put("coordinates", rings) })
            }
        }
    }

    fun collection(name: String, lang: Lang, features: List<JsonObject>) = buildJsonObject {
        put("type", "FeatureCollection"); put("name", name); put("metadata", meta(lang))
        put("features", JsonArray(features))
    }

    /** Экспорт файлының атауы: «Атауы_қорғау_аймағы» (fileBaseOf). */
    fun fileBase(name: String, lang: Lang): String {
        val b = name.replace(Regex("[\\\\/:*?\"<>|]+"), "").replace(Regex("\\s+"), "_").take(80).ifEmpty { if (lang == Lang.RU) "памятник" else "ескерткіш" }
        return b + if (lang == Lang.RU) "_охранная_зона" else "_қорғау_аймағы"
    }

    /* ---------- Импорт ---------- */

    /** Файлдан оқылған ескерткіш: атауы, шекарасы, өрістері (d1–d3 — Mura GIS экспортынан). */
    data class Parsed(val name: String, val pts: List<LatLon>, val fields: Map<String, String>)

    private val NAME_KEYS = listOf("monument", "name", "Name", "NAME", "title", "Title", "атауы", "Атауы", "label")
    private val ZONE_D = mapOf("protection" to "d1", "regulation" to "d2", "landscape" to "d3")

    private fun coords(e: JsonElement?): JsonArray? = e as? JsonArray
    private fun num(e: JsonElement?) = (e as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() } ?: Double.NaN

    private fun outerRings(g: JsonObject?): List<JsonArray> {
        val c = coords(g?.get("coordinates")) ?: return emptyList()
        return when ((g?.get("type") as? JsonPrimitive)?.content) {
            "Polygon" -> listOfNotNull(c.firstOrNull() as? JsonArray)
            "MultiPolygon" -> c.mapNotNull { p -> (p as? JsonArray)?.takeIf { it.isNotEmpty() }?.get(0) as? JsonArray }
            "LineString" -> listOf(c)
            "MultiLineString" -> c.mapNotNull { it as? JsonArray }
            else -> emptyList()
        }
    }

    private fun ringToPts(ring: JsonArray?): List<LatLon> {
        val pts = (ring ?: JsonArray(emptyList())).map { c -> val a = c as? JsonArray; LatLon(num(a?.getOrNull(1)), num(a?.getOrNull(0))) }
            .filter { it.lat.isFinite() && it.lon.isFinite() }.toMutableList()
        if (pts.size > 1 && pts.first() == pts.last()) pts.removeAt(pts.size - 1)
        return pts
    }

    private fun propStr(p: JsonObject?, keys: List<String>): String {
        for (k in keys) { val v = p?.get(k); if (v is JsonPrimitive && v !is JsonNull && v.content.isNotBlank()) return v.content.trim() }
        return ""
    }

    private class Group(var props: JsonObject = JsonObject(emptyMap()), val d: MutableMap<String, String> = HashMap(), var ring: JsonArray? = null, val part: Int = 0)

    /** parseZonesGeojson: бір не бірнеше ескерткіш. Қате болса — [IllegalArgumentException] (NOT_GEOJSON / NO_GEOMETRY). */
    fun parse(o: JsonElement, base: String = "Ескерткіш", lang: Lang = Lang.KK): List<Parsed> {
        val obj = o as? JsonObject ?: throw IllegalArgumentException("NOT_GEOJSON")
        val type = (obj["type"] as? JsonPrimitive)?.content
        val feats = when (type) {
            "FeatureCollection" -> (obj["features"] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
            "Feature" -> listOf(obj)
            else -> listOf(buildJsonObject { put("type", "Feature"); put("properties", JsonObject(emptyMap())); put("geometry", obj) })
        }.filter { it["geometry"] is JsonObject }
        fun propsOf(f: JsonObject) = f["properties"] as? JsonObject
        fun gtype(f: JsonObject) = ((f["geometry"] as JsonObject)["type"] as? JsonPrimitive)?.content.orEmpty()
        val keys = ZONES.map { it.key }
        val groups = ArrayList<Group>()
        val ours = feats.filter { propStr(propsOf(it), listOf("zone")) in keys }
        if (ours.any { propStr(propsOf(it), listOf("zone")) == "monument" }) {
            val byId = HashMap<String, Group>()
            var last: Group? = null
            for (f in ours) {
                val p = propsOf(f)!!
                val zone = propStr(p, listOf("zone"))
                val id = (p["monument_id"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
                var g = if (id.isNotEmpty()) byId[id] else if (zone == "monument") null else last
                if (g == null) { g = Group(); groups += g; if (id.isNotEmpty()) byId[id] = g }
                if (zone == "monument") { g.props = p; g.ring = outerRings(f["geometry"] as JsonObject).firstOrNull() }
                else { val dk = ZONE_D[zone]; val dm = num(p["distance_m"]); if (dk != null && dm > 0) g.d[dk] = fmtJs(dm) }
                last = g
            }
        } else {
            val polys = feats.filter { gtype(it).endsWith("Polygon") }
            val lines = if (polys.isNotEmpty()) emptyList() else feats.filter { gtype(it).endsWith("LineString") }
            for (f in polys.ifEmpty { lines }) {
                val rings = outerRings(f["geometry"] as JsonObject)
                rings.forEachIndexed { k, r -> groups += Group(propsOf(f) ?: JsonObject(emptyMap()), HashMap(), r, if (rings.size > 1) k + 1 else 0) }
            }
            if (groups.isEmpty()) {
                val pts = feats.filter { gtype(it) == "Point" }.mapNotNull { (it["geometry"] as JsonObject)["coordinates"] }
                if (pts.isNotEmpty()) groups += Group(ring = JsonArray(pts))
            }
        }
        val mons = groups.filter { it.ring != null }.map { it to ringToPts(it.ring) }.filter { it.second.isNotEmpty() }
        if (mons.isEmpty()) throw IllegalArgumentException("NO_GEOMETRY")
        return mons.mapIndexed { i, (g, pts) ->
            val p = g.props
            var name = propStr(p, NAME_KEYS).ifEmpty { if (mons.size > 1) "$base — ${i + 1}" else "" }
            if (name.isNotEmpty() && g.part > 0) name += if (lang == Lang.RU) " (часть ${g.part})" else " (${g.part}-бөлік)"
            Parsed(name, pts, mapOf(
                "name" to name, "period" to propStr(p, listOf("period", "кезеңі")), "district" to propStr(p, listOf("district", "ауданы")),
                "oblast" to propStr(p, listOf("oblast", "облысы")), "place" to propStr(p, listOf("place")),
                "d1" to g.d["d1"].orEmpty(), "d2" to g.d["d2"].orEmpty(), "d3" to g.d["d3"].orEmpty(),
            ))
        }
    }

    /** JavaScript String(number): 40 → «40», 12.5 → «12.5». */
    fun fmtJs(v: Double): String = if (!v.isFinite()) v.toString() else java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

    /** fmtM: бір ондық таңбаға дейін, үтірмен («12,5», «40»). */
    fun fmtM(v: Double): String = fmtJs(ZoneGeometry.toFixed(v, 1)).replace('.', ',')

    /** fmtLen: 2 ондық таңба, үтірмен («30,00»). */
    fun fmtLen(v: Double): String = java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',')

    /** fmtAz: 0–360°, бір ондық таңба («37,5°»). */
    fun fmtAz(a: Double): String { var v = ZoneGeometry.toFixed(((a % 360) + 360) % 360, 1); if (v >= 360) v = 0.0
        return java.math.BigDecimal(v).setScale(1, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',') + "°" }

    /** fmtHa: 4 ондық таңбаға дейін, үтірмен. */
    fun fmtHa(v: Double): String = fmtJs(ZoneGeometry.toFixed(v, 4)).replace('.', ',')
}
