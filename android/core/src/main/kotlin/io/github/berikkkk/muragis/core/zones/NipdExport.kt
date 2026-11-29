package io.github.berikkkk.muragis.core.zones

import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.model.Monument
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.sin

/**
 * НИПД GeoJSON экспорты — `plugin-sdk/examples/nipd-exporter` плагинінің функционалы, Android планшетінде кіріктірілген
 * (Android-та плагин жүйесі жоқ). Қорғау аймақтарынан **тек ескерткіш аумағының полигоны** алынып, схема
 * (`nipd-schema.json`, плагиндегі `config/` көшірмесі) бойынша атрибуттар құрылады және тексеріледі.
 * Атрибуттарды құру/тексеру — `plugin-sdk/lib/attrs.js` (map, validate), геометрия — `geo.js` (orient, validate) ережелері.
 */
object NipdExport {
    data class Field(
        val name: String, val type: String, val required: Boolean, val maxLength: Int?, val pattern: String?, val enum: List<String>?,
        val source: List<String>, val valueMap: Map<String, String>?, val value: JsonElement?, val default: JsonElement?,
        val common: Boolean, val editable: Boolean, val labelKk: String, val labelRu: String, val min: Double?, val max: Double?,
    ) { fun label(lang: Lang) = (if (lang == Lang.RU) labelRu.ifEmpty { labelKk } else labelKk.ifEmpty { labelRu }).ifEmpty { name } }

    data class Kind(val value: String, val match: List<String>)
    data class Schema(val name: String, val lang: String, val crs: String, val crsName: String?, val collectionName: String, val fields: List<Field>, val kinds: List<Kind>)

    private fun str(e: JsonElement?) = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private val TYPES = listOf("string", "number", "integer", "boolean", "date", "datetime")

    /** Схеманы оқу және тексеру (checkSchema). Қате болса — [IllegalArgumentException] (хабарлары — тізім). */
    fun parseSchema(text: String): Schema {
        val o = io.github.berikkkk.muragis.core.io.JSON.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonObject
            ?: throw IllegalArgumentException("Схемада fields тізімі жоқ.")
        val fa = o["fields"] as? JsonArray
        if (fa == null || fa.isEmpty()) throw IllegalArgumentException("Схемада fields тізімі жоқ.")
        val errs = ArrayList<String>(); val seen = HashSet<String>()
        val fields = fa.mapIndexedNotNull { i, e ->
            val f = e as? JsonObject
            val name = str(f?.get("name"))
            if (f == null || name.isNullOrEmpty()) { errs += "fields[$i]: name жоқ."; return@mapIndexedNotNull null }
            if (!seen.add(name)) errs += "fields[$i]: «$name» қайталанады."
            val type = str(f["type"]) ?: "string"
            if (type !in TYPES) errs += "fields[$i]: type — ${TYPES.joinToString(" | ")}."
            val pattern = str(f["pattern"])
            if (pattern != null && runCatching { Regex(pattern) }.isFailure) errs += "fields[$i]: pattern дұрыс емес."
            val src = when (val s = f["source"]) { is JsonArray -> s.mapNotNull { str(it) }; is JsonPrimitive -> listOfNotNull(str(s)); else -> emptyList() }
            val label = f["label"] as? JsonObject
            Field(name, type, (f["required"] as? JsonPrimitive)?.booleanOrNull == true, (f["maxLength"] as? JsonPrimitive)?.doubleOrNull?.toInt(), pattern,
                (f["enum"] as? JsonArray)?.mapNotNull { str(it) }, src,
                (f["valueMap"] as? JsonObject)?.mapNotNull { (k, v) -> str(v)?.let { k to it } }?.toMap(),
                f["value"], f["default"], (f["common"] as? JsonPrimitive)?.booleanOrNull == true, (f["editable"] as? JsonPrimitive)?.booleanOrNull == true,
                str(label?.get("kk")).orEmpty(), str(label?.get("ru")).orEmpty(),
                (f["min"] as? JsonPrimitive)?.doubleOrNull, (f["max"] as? JsonPrimitive)?.doubleOrNull)
        }
        if (errs.isNotEmpty()) throw IllegalArgumentException(errs.joinToString("\n"))
        val kinds = (o["kinds"] as? JsonArray)?.mapNotNull { k -> (k as? JsonObject)?.let { Kind(str(it["value"]).orEmpty(), (it["match"] as? JsonArray)?.mapNotNull { m -> str(m) } ?: emptyList()) } } ?: emptyList()
        return Schema(str(o["name"]).orEmpty(), str(o["lang"]) ?: "ru", str(o["crs"]) ?: "EPSG:4326", str(o["crsName"]), str(o["collectionName"]) ?: "Mura GIS", fields, kinds)
    }

    /** Жұмыс үстеліндегі белгі жазбасының атрибуттары (желі көзі «mark.*»). */
    fun markAttrs(m: Monument): Map<String, String> = mapOf(
        "name" to m.name.kk, "name_ru" to m.name.ru, "period" to m.period.kk, "period_ru" to m.period.ru,
        "oblast" to m.oblast.kk, "district" to m.district.kk, "place" to m.place.kk, "place_ru" to m.place.ru,
        "type" to m.type.code, "category" to m.category.code, "status" to m.status.code, "note" to m.note.kk, "note_ru" to m.note.ru,
    )

    /** localized(): `key` — қазақша, `key_ru` — орысша; бос болса екінші тілдегісі. */
    fun localized(o: Map<String, String>?, lang: Lang): Map<String, String> {
        if (o == null) return emptyMap()
        val r = LinkedHashMap<String, String>()
        for (k in o.keys) {
            if (k.endsWith("_ru")) continue
            val kk = o[k].orEmpty(); val ru = o[k + "_ru"].orEmpty()
            r[k] = if (lang == Lang.RU) (if (ru.isBlank()) kk else ru) else (if (kk.isBlank()) ru else kk)
        }
        return r
    }

    /** Атаудан ескерткіш түрін анықтау (schema.kinds). */
    fun guessKind(schema: Schema, vararg names: String?): String {
        for (n in names) {
            val t = n.orEmpty().lowercase()
            if (t.isEmpty()) continue
            for (k in schema.kinds) if (k.match.any { t.contains(it.lowercase()) }) return k.value
        }
        return ""
    }

    private fun empty(v: JsonElement?) = v == null || v is JsonNull || (v is JsonPrimitive && v.isString && v.content.isBlank())

    private fun coerce(v: JsonElement?, t: String): JsonElement {
        if (empty(v)) return JsonNull
        val p = v as? JsonPrimitive ?: return JsonPrimitive(v.toString())
        return when (t) {
            "number", "integer" -> (p.doubleOrNull ?: p.content.replace(',', '.').replace(Regex("\\s+"), "").toDoubleOrNull())?.takeIf { it.isFinite() }
                ?.let { if (it == Math.floor(it) && abs(it) < 1e15) JsonPrimitive(it.toLong()) else JsonPrimitive(it) } ?: p
            "boolean" -> p.booleanOrNull?.let { JsonPrimitive(it) } ?: when (p.content.lowercase()) {
                "true", "1", "иә", "да" -> JsonPrimitive(true); "false", "0", "жоқ", "нет" -> JsonPrimitive(false); else -> p }
            "date" -> Regex("^(\\d{4}-\\d{2}-\\d{2})").find(p.content.trim())?.let { JsonPrimitive(it.groupValues[1]) } ?: p
            "datetime" -> {
                val s = p.content.trim()
                when {
                    Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s) -> JsonPrimitive(s + "T00:00:00Z")
                    else -> runCatching { JsonPrimitive(java.time.Instant.parse(s).toString().replace(Regex("\\.\\d{3}Z$"), "Z")) }.getOrElse { p }
                }
            }
            else -> if (p.isString) JsonPrimitive(p.content.trim()) else JsonPrimitive(p.content)
        }
    }

    /** attrs.js → map: дереккөздерден ([sources]: «mark», «zone», «common», «override», «computed») жаңа жазба. */
    fun map(sources: Map<String, Map<String, String>>, schema: Schema): LinkedHashMap<String, JsonElement> {
        val out = LinkedHashMap<String, JsonElement>()
        for (f in schema.fields) {
            var v: JsonElement? = null
            if (f.value != null) v = f.value
            else for (path in f.source) {
                if (!empty(v)) break
                val parts = path.split('.', limit = 2)
                v = if (parts.size == 2) sources[parts[0]]?.get(parts[1])?.let { JsonPrimitive(it) } else null
            }
            if (empty(v) && f.default != null) v = f.default
            val pv = v as? JsonPrimitive
            if (f.valueMap != null && pv != null && pv !is JsonNull && f.valueMap.containsKey(pv.content)) v = JsonPrimitive(f.valueMap.getValue(pv.content))
            out[f.name] = coerce(v, f.type)
        }
        return out
    }

    data class FieldError(val field: String, val message: String)

    /** attrs.js → validate (strict). */
    fun validate(rec: Map<String, JsonElement>, schema: Schema): List<FieldError> {
        val errs = ArrayList<FieldError>()
        val names = schema.fields.map { it.name }.toSet()
        for (f in schema.fields) {
            val v = rec[f.name]
            if (empty(v)) { if (f.required) errs += FieldError(f.name, "міндетті өріс толтырылмаған"); continue }
            val p = v as JsonPrimitive
            val isNum = !p.isString && p.doubleOrNull != null
            val isBool = !p.isString && p.booleanOrNull != null
            when (f.type) {
                "string" -> if (!p.isString) errs += FieldError(f.name, "жол (string) болуы керек")
                "number", "integer" -> if (!isNum) errs += FieldError(f.name, "сан болуы керек")
                    else if (f.type == "integer" && p.doubleOrNull!! != Math.floor(p.doubleOrNull!!)) errs += FieldError(f.name, "бүтін сан болуы керек")
                "boolean" -> if (!isBool) errs += FieldError(f.name, "true / false болуы керек")
                "date" -> if (!p.isString || !Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(p.content)) errs += FieldError(f.name, "күн ЖЖЖЖ-АА-КК пішімінде болуы керек")
                "datetime" -> if (!p.isString || !Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z$").matches(p.content)) errs += FieldError(f.name, "уақыт ЖЖЖЖ-АА-ККTСС:ММ:ССZ пішімінде болуы керек")
            }
            if (p.isString && f.maxLength != null && p.content.codePointCount(0, p.content.length) > f.maxLength) errs += FieldError(f.name, "ұзындығы ${f.maxLength} таңбадан аспауы керек")
            if (isNum && f.min != null && p.doubleOrNull!! < f.min) errs += FieldError(f.name, "${f.min}-ден кем болмауы керек")
            if (isNum && f.max != null && p.doubleOrNull!! > f.max) errs += FieldError(f.name, "${f.max}-ден аспауы керек")
            if (f.enum != null && p.content !in f.enum) errs += FieldError(f.name, "рұқсат етілген мәндердің бірі болуы керек: ${f.enum.joinToString(", ")}")
            if (f.pattern != null && p.isString && !Regex(f.pattern).containsMatchIn(p.content)) errs += FieldError(f.name, "пішімі сәйкес емес")
        }
        for (k in rec.keys) if (k !in names) errs += FieldError(k, "схемада жоқ өріс")
        return errs
    }

    /* ---------- Геометрия (geo.js) ---------- */
    private const val A = 6378137.0
    private const val D2R = Math.PI / 180

    /** Сфералық аудан, м²: оң — сағат тілімен (CW), теріс — CCW. */
    fun ringArea(r: List<DoubleArray>): Double {
        var s = 0.0
        for (i in 0 until r.size - 1) { val p = r[i]; val q = r[i + 1]; s += (q[0] - p[0]) * D2R * (2 + sin(p[1] * D2R) + sin(q[1] * D2R)) }
        return s * A * A / 2
    }

    /** Аймақ шекарасы → тұйық, CCW сақина [бойлық, ендік] (layers.cjs polygon + geo.js orient). */
    fun ring(pts: List<LatLon>): List<DoubleArray>? {
        fun r8(v: Double) = Math.round(v * 1e8) / 1e8
        val r = pts.map { doubleArrayOf(r8(it.lon), r8(it.lat)) }.filter { it.all(Double::isFinite) }.toMutableList()
        if (r.size < 3) return null
        if (r.first()[0] != r.last()[0] || r.first()[1] != r.last()[1]) r += r.first().copyOf()
        if (ringArea(r) >= 0) r.reverse()
        return r
    }

    private fun segX(a: DoubleArray, b: DoubleArray, c: DoubleArray, d: DoubleArray): Boolean {
        fun o(p: DoubleArray, q: DoubleArray, r: DoubleArray): Int { val v = (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0]); return if (v > 1e-15) 1 else if (v < -1e-15) -1 else 0 }
        val o1 = o(a, b, c); val o2 = o(a, b, d); val o3 = o(c, d, a); val o4 = o(c, d, b)
        return o1 != o2 && o3 != o4 && o1 != 0 && o2 != 0 && o3 != 0 && o4 != 0
    }

    /** geo.js → validate (Polygon, EPSG:4326). */
    fun validateRing(r: List<DoubleArray>): List<String> {
        val errs = ArrayList<String>()
        if (r.any { it.size < 2 || !it[0].isFinite() || !it[1].isFinite() || abs(it[0]) > 180 || abs(it[1]) > 90 })
            errs += "Координата дұрыс емес не WGS 84 шегінен тыс (бойлық ±180, ендік ±90)."
        val where = "Сыртқы шекара"
        if (r.size < 4) { errs += "$where: сақинада кемінде 4 позиция керек (тұйық: бірінші = соңғы)."; return errs }
        if (r.first()[0] != r.last()[0] || r.first()[1] != r.last()[1]) errs += "$where: сақина тұйықталмаған (бірінші және соңғы нүкте бірдей болуы керек)."
        val n = r.size - 1
        if (n <= 1500) for (i in 0 until n) for (j in i + 2 until n) {
            if (i == 0 && j == n - 1) continue
            // checkRing: бірінші қиылыстан кейін тексеру тоқтайды (аудан тексерілмейді)
            if (segX(r[i], r[i + 1], r[j], r[j + 1])) { errs += "$where: шекара өзін-өзі қиып өтеді (${i + 1}–${i + 2} және ${j + 1}–${j + 2} қабырғалары)."; return errs }
        }
        if (abs(ringArea(r)) < 1e-6) errs += "$where: ауданы нөлге тең."
        return errs
    }

    /* ---------- Экспорт ---------- */

    /** Экспортталатын аймақ: [key] — түзетулерді есте сақтау кілті (ескерткіш id-і, болмаса аймақ id-і). */
    data class Item(val id: String?, val saved: Boolean, val markId: String?, val pts: List<LatLon>, val zone: Map<String, String>) {
        val key get() = markId?.takeIf { it.isNotEmpty() } ?: id ?: "current"
    }

    enum class Note { NO_MARK, UNSAVED }

    data class Row(val item: Item, val record: Map<String, JsonElement>, val ring: List<DoubleArray>?, val errors: List<String>, val badFields: List<String>, val notes: List<Note>) {
        val ok get() = errors.isEmpty()
        fun label() = (record["name"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: item.zone["name"]?.ifEmpty { null } ?: item.id ?: "—"
    }

    /** Аймақтың атрибуттары (layers.cjs → zones.attrs: fields + id, name, mark_id). */
    fun zoneAttrs(r: ZoneRecord): Map<String, String> = r.fields + mapOf("id" to r.id, "name" to r.f("name").ifEmpty { r.f("name_ru") }, "mark_id" to r.markId)

    fun build(items: List<Item>, marks: Map<String, Map<String, String>>, schema: Schema, common: Map<String, String>,
              overrides: Map<String, Map<String, String>>, dataLang: Lang): List<Row> = items.map { it ->
        val errors = ArrayList<String>(); val notes = ArrayList<Note>()
        val raw = it.markId?.let { id -> marks[id] }
        if (raw == null) notes += Note.NO_MARK
        if (!it.saved) notes += Note.UNSAVED
        val mark = localized(raw, dataLang); val zone = localized(it.zone, dataLang)
        var ring = ring(it.pts)
        val gErr = if (ring == null) listOf("Геометрия жоқ.") else validateRing(ring)
        if (gErr.isNotEmpty()) { errors += gErr.map { e -> "geometry: $e" }; ring = null }
        val ov = overrides[it.key] ?: emptyMap()
        val computed = mapOf("monument_kind" to guessKind(schema, mark["name"], raw?.get("name"), raw?.get("name_ru"), zone["name"]))
        val record = map(mapOf("mark" to mark, "zone" to zone, "common" to common, "override" to ov, "computed" to computed), schema)
        val av = validate(record, schema)
        errors += av.map { e -> e.field + ": " + e.message }
        Row(it, record, ring, errors, av.map { e -> e.field }, notes)
    }

    /** Тек қатесіз жолдар → FeatureCollection (crs белгісімен; координаттар WGS 84 градустарымен). */
    fun collection(rows: List<Row>, name: String, schema: Schema, featureId: Boolean = true): JsonObject = buildJsonObject {
        put("type", "FeatureCollection")
        put("name", name.ifBlank { schema.collectionName.ifBlank { "Mura GIS" } })
        put("crs", buildJsonObject { put("type", "name"); put("properties", buildJsonObject { put("name", schema.crsName ?: ("urn:ogc:def:crs:" + schema.crs.replace(":", "::"))) }) })
        put("features", buildJsonArray {
            for (r in rows) {
                if (!r.ok || r.ring == null) continue
                add(buildJsonObject {
                    put("type", "Feature")
                    val fid = r.item.markId?.takeIf { it.isNotEmpty() } ?: r.item.id
                    if (featureId && fid != null) put("id", fid)
                    put("properties", JsonObject(r.record))
                    put("geometry", buildJsonObject {
                        put("type", "Polygon")
                        put("coordinates", buildJsonArray { add(buildJsonArray { r.ring.forEach { p -> add(buildJsonArray { add(p[0]); add(p[1]) }) } }) })
                    })
                })
            }
        })
    }

    /** Файл атауы. */
    fun fileName(collection: String) = (collection.replace(Regex("[\\\\/:*?\"<>|]+"), " ").trim().take(80).ifEmpty { "nipd" }) + ".geojson"
}
