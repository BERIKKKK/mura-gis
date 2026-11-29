package io.github.berikkkk.muragis.core.gpkg

import io.github.berikkkk.muragis.core.db.SqlDb
import io.github.berikkkk.muragis.core.db.q
import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.io.FormatException
import io.github.berikkkk.muragis.core.io.ImportedMonument
import io.github.berikkkk.muragis.core.io.ImportedPlace
import io.github.berikkkk.muragis.core.io.PlaceGeoJson
import io.github.berikkkk.muragis.core.io.ImportedRoute
import io.github.berikkkk.muragis.core.io.MONUMENT_TEXT_FIELDS
import io.github.berikkkk.muragis.core.io.MonumentGeoJson
import io.github.berikkkk.muragis.core.io.RouteFormats
import io.github.berikkkk.muragis.core.model.Ids
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.model.Place
import io.github.berikkkk.muragis.core.model.Route
import io.github.berikkkk.muragis.core.plan.PlanData
import io.github.berikkkk.muragis.core.zones.ZoneRecord
import io.github.berikkkk.muragis.core.zones.ZoneRecords
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Mura GIS жобасы (.gpkg) — жұмыс үстеліндегі main/gpkg.js пішімі (OGC GeoPackage 1.4, WGS 84).
 * Android marks, places, routes және zones (қорғау аймақтары — планшет режимі; телефонда тек сақталып, қайта жазылады)
 * қабаттарын жазады/оқиды; imports кестесі жұмыс үстелі ашуы үшін бос құрылады.
 */
object MuraProject {
    private const val APP_ID = 0x47504B47
    private const val GPKG_VERSION = 10400
    const val FORMAT = "mura-gis-project/1"

    private class Layer(val title: String, val desc: String, val geom: String, val cols: List<String>)

    /** Бағандар — жұмыс үстеліндегі LAYERS-пен бірдей (рет те). */
    private val LAYERS = linkedMapOf(
        "marks" to Layer("Ескерткіштер", "Ескерткіш белгілері (Mura GIS)", "POINT",
            listOf("name", "period", "oblast", "district", "place", "type", "category", "status", "note", "created_at", "created_by", "updated_at", "updated_by")),
        "zones" to Layer("Қорғау аймақтары", "Ескерткіштердің қорғау аймақтарының шекаралары (Mura GIS)", "POLYGON",
            // Жұмыс үстеліндегі zones бағандары (рет те): fields.* (description → desc), mark_id — байланысқан белгі
            listOf("name", "name_ru", "gen", "gen_ru", "period", "period_ru", "oblast", "district", "place", "place_ru", "description", "description_ru",
                "type", "height", "d1", "d2", "d3", "mark_id", "created_at", "created_by", "updated_at", "updated_by")),
        "routes" to Layer("Маршруттар", "Далаға шығу маршруттары (Mura GIS)", "LINESTRING",
            listOf("name", "a_name", "b_name", "vehicle", "season", "checked", "note", "created_at", "created_by", "updated_at", "updated_by")),
        "imports" to Layer("Импортталған нүктелер", "KML, KMZ, GPX файлдарынан импортталған нүктелер (Mura GIS)", "POINT",
            listOf("name", "description", "file", "folder", "imported_at")),
        // «Жоспар» (жұмыс үстеліндегі main/gpkg.js бағандары, рет те)
        "plan_objects" to Layer("Жоспар нысандары / Объекты плана", "Ескерткіштің құрамындағы нысандар: қорғандар т.б. / Объекты в составе памятника: курганы и др. (Mura GIS)", "GEOMETRY",
            listOf("mark_id", "num", "kind", "shape", "name", "name_ru", "height", "diam", "ax_a", "ax_b", "ax_az", "note", "note_ru", "material", "subtype", "state", "created_at", "created_by", "updated_at", "updated_by")),
        "plans" to Layer("Жоспарлар / Планы", "Ескерткіш жоспарларының баптаулары және елді мекенге бағыттауыш / Параметры планов памятников и указатель на населённый пункт (Mura GIS)", "LINESTRING",
            listOf("mark_id", "lang", "scale_general", "scale_detail", "ptr_name", "ptr_name_ru", "ptr_from", "ptr_az", "ptr_dist", "ptr_az_man", "ptr_dist_man", "created_at", "created_by", "updated_at", "updated_by")),
        "plan_features" to Layer("Жоспардың жағдаяты / Ситуация плана", "Ескерткіш жоспарындағы жол, ЭБЖ, горизонталь, ағаш, жазу т.б. / Дороги, ЛЭП, горизонтали, деревья, надписи и др. на плане памятника (Mura GIS)", "GEOMETRY",
            listOf("mark_id", "kind", "name", "name_ru", "value", "rot", "src", "created_at", "created_by", "updated_at", "updated_by")),
        "places" to Layer("Өзге нысандар / Прочие объекты", "Елді мекен, қыстау, құдық т.б. / Населённые пункты, зимовки, колодцы и др. (Mura GIS)", "POINT",
            listOf("name", "name_ru", "kind", "created_at", "created_by", "updated_at", "updated_by")),
    )

    private const val WGS84_WKT = "GEOGCS[\"WGS 84\",DATUM[\"WGS_1984\",SPHEROID[\"WGS 84\",6378137,298.257223563,AUTHORITY[\"EPSG\",\"7030\"]],AUTHORITY[\"EPSG\",\"6326\"]]," +
        "PRIMEM[\"Greenwich\",0,AUTHORITY[\"EPSG\",\"8901\"]],UNIT[\"degree\",0.0174532925199433,AUTHORITY[\"EPSG\",\"9122\"]],AUTHORITY[\"EPSG\",\"4326\"]]"

    fun isGeoPackage(db: SqlDb) = db.tableExists("gpkg_contents")
    fun hasMuraLayers(db: SqlDb) = db.tableExists("marks") || db.tableExists("routes") || db.tableExists("places")

    /** GeoPackage-тің міндетті кестелері және Mura GIS қабаттары (жұмыс үстеліндегі ensure()). */
    fun ensure(db: SqlDb) = db.tx {
        db.exec("""CREATE TABLE IF NOT EXISTS gpkg_spatial_ref_sys (
            srs_name TEXT NOT NULL, srs_id INTEGER NOT NULL PRIMARY KEY, organization TEXT NOT NULL,
            organization_coordsys_id INTEGER NOT NULL, definition TEXT NOT NULL, description TEXT)""")
        db.exec("""CREATE TABLE IF NOT EXISTS gpkg_contents (
            table_name TEXT NOT NULL PRIMARY KEY, data_type TEXT NOT NULL, identifier TEXT UNIQUE, description TEXT DEFAULT '',
            last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
            min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE, srs_id INTEGER,
            CONSTRAINT fk_gc_r_srs_id FOREIGN KEY (srs_id) REFERENCES gpkg_spatial_ref_sys(srs_id))""")
        db.exec("""CREATE TABLE IF NOT EXISTS gpkg_geometry_columns (
            table_name TEXT NOT NULL, column_name TEXT NOT NULL, geometry_type_name TEXT NOT NULL, srs_id INTEGER NOT NULL,
            z TINYINT NOT NULL, m TINYINT NOT NULL,
            CONSTRAINT pk_geom_cols PRIMARY KEY (table_name, column_name),
            CONSTRAINT uk_gc_table_name UNIQUE (table_name),
            CONSTRAINT fk_gc_tn FOREIGN KEY (table_name) REFERENCES gpkg_contents(table_name),
            CONSTRAINT fk_gc_srs FOREIGN KEY (srs_id) REFERENCES gpkg_spatial_ref_sys (srs_id))""")
        val srs = "INSERT OR IGNORE INTO gpkg_spatial_ref_sys (srs_name, srs_id, organization, organization_coordsys_id, definition, description) VALUES (?, ?, ?, ?, ?, ?)"
        db.exec(srs, listOf("Undefined cartesian SRS", -1L, "NONE", -1L, "undefined", "undefined cartesian coordinate reference system"))
        db.exec(srs, listOf("Undefined geographic SRS", 0L, "NONE", 0L, "undefined", "undefined geographic coordinate reference system"))
        db.exec(srs, listOf("WGS 84 geodetic", 4326L, "EPSG", 4326L, WGS84_WKT, "longitude/latitude coordinates in decimal degrees on the WGS 84 spheroid"))
        for ((t, l) in LAYERS) {
            db.exec("CREATE TABLE IF NOT EXISTS ${q(t)} (fid INTEGER PRIMARY KEY AUTOINCREMENT, geom ${l.geom}, uid TEXT UNIQUE, " +
                l.cols.joinToString(", ") { q(it) + " TEXT" } + ", props TEXT)")
            val have = db.columnsOf(t).toSet()
            for (c in l.cols + listOf("uid", "props")) if (c !in have) db.exec("ALTER TABLE ${q(t)} ADD COLUMN ${q(c)} TEXT")
            db.exec("INSERT OR IGNORE INTO gpkg_contents (table_name, data_type, identifier, description, srs_id) VALUES (?, 'features', ?, ?, ?)", listOf(t, l.title, l.desc, 4326L))
            db.exec("INSERT OR IGNORE INTO gpkg_geometry_columns (table_name, column_name, geometry_type_name, srs_id, z, m) VALUES (?, 'geom', ?, ?, 0, 0)", listOf(t, l.geom, 4326L))
        }
        db.exec("CREATE TABLE IF NOT EXISTS mura_project (key TEXT PRIMARY KEY NOT NULL, value TEXT)")
        db.exec("INSERT OR IGNORE INTO gpkg_contents (table_name, data_type, identifier, description) VALUES ('mura_project', 'attributes', 'Жоба баптаулары', 'Mura GIS жобасының баптаулары')")
    }

    /** Жаңа (бос) файлда жоба құру. */
    fun create(db: SqlDb, meta: Map<String, String>) {
        db.exec("PRAGMA application_id = $APP_ID")
        db.exec("PRAGMA user_version = $GPKG_VERSION")
        ensure(db)
        setMeta(db, mapOf("format" to FORMAT, "created_at" to Ids.now()) + meta)
    }

    fun meta(db: SqlDb): Map<String, String> =
        if (!db.tableExists("mura_project")) emptyMap()
        else db.query("SELECT key, value FROM mura_project") { (it.string("key") ?: "") to (it.string("value") ?: "") }.toMap()

    fun setMeta(db: SqlDb, m: Map<String, String>) = db.tx {
        for ((k, v) in m) db.exec("INSERT INTO mura_project (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", listOf(k, v))
    }

    private fun writeLayer(db: SqlDb, t: String, rows: List<Triple<ByteArray?, String, Map<String, String>>>, props: List<String>, envPts: List<DoubleArray>) {
        val l = LAYERS.getValue(t)
        val cols = listOf("geom", "uid") + l.cols + listOf("props")
        val sql = "INSERT INTO ${q(t)} (" + cols.joinToString(", ") { q(it) } + ") VALUES (" + cols.joinToString(", ") { "?" } + ")"
        db.tx {
            db.exec("DELETE FROM ${q(t)}")
            rows.forEachIndexed { i, (geom, uid, vals) ->
                db.exec(sql, listOf<Any?>(geom, uid) + l.cols.map { vals[it] ?: "" } + listOf(props[i]))
            }
            val e: List<Any?> = if (envPts.isEmpty()) listOf(null, null, null, null)
            else listOf(envPts.minOf { it[0] }, envPts.minOf { it[1] }, envPts.maxOf { it[0] }, envPts.maxOf { it[1] })
            db.exec("UPDATE gpkg_contents SET last_change = strftime('%Y-%m-%dT%H:%M:%fZ','now'), min_x = ?, min_y = ?, max_x = ?, max_y = ? WHERE table_name = ?", e + t)
        }
    }

    /** Ескерткіштерді marks қабатына жазу: бағандарда — [lang] тіліндегі мән (жұмыс үстелі көрсетеді), props-та — екі тіл. */
    fun writeMarks(db: SqlDb, list: List<Monument>, lang: Lang) {
        val rows = ArrayList<Triple<ByteArray, String, Map<String, String>>>()
        val props = ArrayList<String>()
        for (m in list) {
            val p = MonumentGeoJson.properties(m, lang)
            val vals = HashMap<String, String>()
            for ((k, f) in MONUMENT_TEXT_FIELDS) vals[k] = f(m).display(lang)
            vals["type"] = m.type.code; vals["category"] = m.category.code; vals["status"] = m.status.code
            vals["created_at"] = m.createdAt; vals["created_by"] = m.createdBy; vals["updated_at"] = m.updatedAt; vals["updated_by"] = m.updatedBy
            rows += Triple(GpkgGeometry.encode(Geom.Point(m.lon, m.lat)), m.id, vals)
            // Жұмыс үстеліндегі жазба пішімі: id, lat, lon + өрістер
            props += JsonObject(p + mapOf("updated_by" to JsonPrimitive(m.updatedBy), "created_by" to JsonPrimitive(m.createdBy)))
                .let { io.github.berikkkk.muragis.core.io.JSON.encodeToString(JsonElement.serializer(), it) }
        }
        writeLayer(db, "marks", rows, props, list.map { doubleArrayOf(it.lon, it.lat) })
    }

    /** Өзге нысандар: бағандарда — қазақша және орысша атау (жұмыс үстеліндегідей), props-та — толық жазба. */
    fun writePlaces(db: SqlDb, list: List<Place>) {
        val rows = ArrayList<Triple<ByteArray, String, Map<String, String>>>()
        val props = ArrayList<String>()
        for (p in list) {
            val vals = mapOf("name" to p.name.kk, "name_ru" to p.name.ru, "kind" to p.kind.code,
                "created_at" to p.createdAt, "created_by" to p.createdBy, "updated_at" to p.updatedAt, "updated_by" to p.updatedBy)
            rows += Triple(GpkgGeometry.encode(Geom.Point(p.lon, p.lat)), p.id, vals)
            props += io.github.berikkkk.muragis.core.io.JSON.encodeToString(JsonElement.serializer(), PlaceGeoJson.properties(p))
        }
        writeLayer(db, "places", rows, props, list.map { doubleArrayOf(it.lon, it.lat) })
    }

    fun writeRoutes(db: SqlDb, list: List<Route>, lang: Lang) {
        val rows = ArrayList<Triple<ByteArray, String, Map<String, String>>>()
        val props = ArrayList<String>()
        for (r in list) {
            val vals = mapOf(
                "name" to r.name.display(lang), "a_name" to r.aName.display(lang), "b_name" to r.bName.display(lang),
                "vehicle" to r.vehicle.code, "season" to r.season.code, "checked" to r.checked, "note" to r.note.display(lang),
                "created_at" to r.createdAt, "created_by" to r.createdBy, "updated_at" to r.updatedAt, "updated_by" to r.updatedBy,
            )
            rows += Triple(GpkgGeometry.encode(Geom.Line(r.points.map { doubleArrayOf(it.lon, it.lat) })), r.id, vals)
            val p = buildJsonObject {
                RouteFormats.properties(r, lang).forEach { (k, v) -> put(k, v) }
                put("id", r.id)
                vals.forEach { (k, v) -> put(k, v) }
                put("pts", buildJsonArray { r.points.forEach { add(buildJsonArray { add(JsonPrimitive(it.lat)); add(JsonPrimitive(it.lon)) }) } })
            }
            props += io.github.berikkkk.muragis.core.io.JSON.encodeToString(JsonElement.serializer(), p)
        }
        writeLayer(db, "routes", rows, props, list.flatMap { r -> r.points.map { doubleArrayOf(it.lon, it.lat) } })
    }

    /** Толық экспорт: жаңа файлға (бос дерекқорға) жоба. */
    fun export(db: SqlDb, monuments: List<Monument>, routes: List<Route>, lang: Lang, projectName: String, places: List<Place> = emptyList(),
               zones: List<ZoneRecord> = emptyList(), plan: Map<String, List<JsonObject>> = emptyMap()) {
        create(db, mapOf("name" to projectName, "app" to "Mura GIS Android", "data_lang" to lang.code))
        writeMarks(db, monuments, lang)
        writeRoutes(db, routes, lang)
        writePlaces(db, places)
        if (zones.isNotEmpty()) writeZones(db, zones)
        for ((t, list) in plan) if (list.isNotEmpty()) writePlanLayer(db, t, list)
    }

    /* ---------- «Жоспар» қабаттары (props — толық жазба, бағандар — оқуға ыңғайлы көшірме) ---------- */
    private fun planCol(o: JsonObject, c: String): String = when (val v = o[c]) {
        null, is kotlinx.serialization.json.JsonNull -> ""
        is JsonPrimitive -> v.content
        else -> v.toString()
    }
    private fun lonLat(p: JsonElement) = (p as kotlinx.serialization.json.JsonArray).let { doubleArrayOf((it[1] as JsonPrimitive).content.toDouble(), (it[0] as JsonPrimitive).content.toDouble()) }

    private fun planGeom(t: String, o: JsonObject): Geom? {
        fun d(k: String) = (o[k] as? JsonPrimitive)?.content?.toDoubleOrNull()
        return when (t) {
            "plan_objects" -> PlanData.ring(o)?.let { Geom.Polygon(listOf(it)) } ?: Geom.Point(d("lon") ?: 0.0, d("lat") ?: 0.0)
            "plans" -> {
                val ptr = o["ptr"] as? JsonObject
                val pl = (ptr?.get("lat") as? JsonPrimitive)?.content?.toDoubleOrNull(); val pn = (ptr?.get("lon") as? JsonPrimitive)?.content?.toDoubleOrNull()
                val ol = d("ptr_o_lat"); val on = d("ptr_o_lon")
                if (pl != null && pn != null && ol != null && on != null) Geom.Line(listOf(doubleArrayOf(on, ol), doubleArrayOf(pn, pl))) else null
            }
            else -> {
                val pts = (o["pts"] as? kotlinx.serialization.json.JsonArray)?.map(::lonLat)
                val kind = (o["kind"] as? JsonPrimitive)?.content
                when {
                    pts != null && pts.size >= 3 && PlanData.FEAT_KINDS[kind] == "area" -> Geom.Polygon(listOf(pts + listOf(pts[0])))
                    pts != null && pts.size >= 2 -> Geom.Line(pts)
                    d("lat") != null && d("lon") != null -> Geom.Point(d("lon")!!, d("lat")!!)
                    else -> null
                }
            }
        }
    }

    /** «Жоспар» қабаты: [t] — plan_objects, plans не plan_features; [list] — жұмыс үстеліндегі жазбалар. */
    fun writePlanLayer(db: SqlDb, t: String, list: List<JsonObject>) {
        val cols = LAYERS.getValue(t).cols
        val rows = ArrayList<Triple<ByteArray?, String, Map<String, String>>>()
        val props = ArrayList<String>()
        val env = ArrayList<DoubleArray>()
        for (o in list) {
            val g = planGeom(t, o)
            rows += Triple(g?.let { GpkgGeometry.encode(it) }, planCol(o, "id"), cols.associateWith { planCol(o, it) })
            props += o.toString()
            when (g) { is Geom.Point -> env += doubleArrayOf(g.x, g.y); is Geom.Line -> env += g.pts; is Geom.Polygon -> env += g.rings.flatten(); else -> {} }
        }
        writeLayer(db, t, rows, props, env)
    }

    /** «Жоспар» қабатын оқу (жұмыс үстеліндегі load): props + бағандар (сандық бағандар — сан не null) + геометрия. */
    fun readPlanLayer(db: SqlDb, t: String): List<JsonObject> {
        if (!db.tableExists(t)) return emptyList()
        val cols = LAYERS.getValue(t).cols
        val out = ArrayList<JsonObject>()
        db.forEach("SELECT * FROM ${q(t)} ORDER BY fid") { row ->
            val base = runCatching { io.github.berikkkk.muragis.core.io.JSON.parseToJsonElement(row.string("props") ?: "{}") as? JsonObject }.getOrNull()?.toMutableMap() ?: HashMap()
            val have = row.columns.toSet()
            for (c in cols) {
                if (c !in have || row.isNull(c)) continue
                val v = row.string(c) ?: continue
                base[c] = if (c in PlanData.PLAN_NUM) v.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let { PlanData.jnum(it) } ?: kotlinx.serialization.json.JsonNull else JsonPrimitive(v)
            }
            val g = runCatching { GpkgGeometry.decode(row.blob("geom")) }.getOrNull()
            fun r8(v: Double) = Math.round(v * 1e8) / 1e8.toDouble()
            fun ptsJson(p: List<DoubleArray>) = kotlinx.serialization.json.buildJsonArray { p.forEach { q -> add(kotlinx.serialization.json.buildJsonArray { add(PlanData.jnum(r8(q[1]))); add(PlanData.jnum(r8(q[0]))) }) } }
            fun openRing(r: List<DoubleArray>) = r.toMutableList().also { if (it.size > 1 && it.first()[0] == it.last()[0] && it.first()[1] == it.last()[1]) it.removeAt(it.size - 1) }
            when {
                g is Geom.Point && t != "plans" -> { base["lon"] = PlanData.jnum(r8(g.x)); base["lat"] = PlanData.jnum(r8(g.y)) }
                g is Geom.Polygon && t == "plan_objects" && (base["shape"] as? JsonPrimitive)?.content == "free" && g.rings.isNotEmpty() ->
                    openRing(g.rings[0]).takeIf { it.size >= 3 }?.let { base["pts"] = ptsJson(it) }
                g is Geom.Line && t == "plan_features" && g.pts.size >= 2 -> base["pts"] = ptsJson(g.pts)
                g is Geom.Polygon && t == "plan_features" && g.rings.isNotEmpty() -> openRing(g.rings[0]).takeIf { it.size >= 3 }?.let { base["pts"] = ptsJson(it) }
                else -> {}
            }
            base["id"] = JsonPrimitive(row.string("uid")?.ifEmpty { null } ?: (base["id"] as? JsonPrimitive)?.content ?: ("f" + row.string("fid")))
            out += JsonObject(base)
        }
        return out
    }

    /** Жұмыс үстеліндегі zones.get(r, c): fields.* (description → desc), *_at/_by/mark_id — жазбаның өзінен. */
    private fun zoneCol(z: ZoneRecord, c: String): String = when (c) {
        "mark_id" -> z.markId
        "created_at" -> z.createdAt; "created_by" -> z.createdBy; "updated_at" -> z.updatedAt; "updated_by" -> z.updatedBy
        "name" -> z.f("name").ifEmpty { z.f("name_ru") }
        else -> z.f(c.replace(Regex("^description"), "desc"))
    }

    /** Қорғау аймақтары: геометрия — ескерткіш аумағының шекарасы (тұйық Polygon), props — жұмыс үстеліндегі толық жазба. */
    fun writeZones(db: SqlDb, list: List<ZoneRecord>) {
        val cols = LAYERS.getValue("zones").cols
        val rows = ArrayList<Triple<ByteArray, String, Map<String, String>>>()
        val props = ArrayList<String>()
        for (z in list) {
            val ring = z.pts.map { doubleArrayOf(it.lon, it.lat) }.let { if (it.isNotEmpty()) it + listOf(it[0]) else it }
            rows += Triple(GpkgGeometry.encode(Geom.Polygon(listOf(ring))), z.id, cols.associateWith { zoneCol(z, it) })
            props += ZoneRecords.encode(z)
        }
        writeLayer(db, "zones", rows, props, list.flatMap { z -> z.pts.map { doubleArrayOf(it.lon, it.lat) } })
    }

    /** Қорғау аймақтары (жобада zones қабаты болмаса — бос тізім). Бағандағы мән (QGIS-те өңделуі мүмкін) props-тан басым. */
    fun readZones(db: SqlDb): List<ZoneRecord> {
        if (!db.tableExists("zones")) return emptyList()
        val cols = LAYERS.getValue("zones").cols
        val out = ArrayList<ZoneRecord>()
        db.forEach("SELECT * FROM zones ORDER BY fid") { row ->
            val base = runCatching { io.github.berikkkk.muragis.core.io.JSON.parseToJsonElement(row.string("props") ?: "{}") as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
            var z = ZoneRecords.fromJson(base)
            val have = row.columns.toSet()
            val fields = LinkedHashMap(z.fields)
            for (c in cols) {
                if (c !in have || row.isNull(c)) continue
                val v = row.string(c) ?: continue
                z = when (c) {
                    "mark_id" -> z.copy(markId = v.takeIf { Ids.isValid(it) } ?: "")
                    "created_at" -> z.copy(createdAt = v); "created_by" -> z.copy(createdBy = v)
                    "updated_at" -> z.copy(updatedAt = v); "updated_by" -> z.copy(updatedBy = v)
                    else -> { fields[c.replace(Regex("^description"), "desc")] = v; z }
                }
            }
            val g = GpkgGeometry.decode(row.blob("geom")) as? Geom.Polygon
            val ring = g?.rings?.firstOrNull()?.toMutableList()
            if (ring != null && ring.size > 1 && ring.first()[0] == ring.last()[0] && ring.first()[1] == ring.last()[1]) ring.removeAt(ring.size - 1)
            z = z.copy(id = row.string("uid")?.ifEmpty { null } ?: z.id, fields = fields,
                pts = ring?.map { LatLon(Math.round(it[1] * 1e8) / 1e8, Math.round(it[0] * 1e8) / 1e8) } ?: z.pts)
            out += z
        }
        return out
    }

    /**
     * Жолды оқу: props (JSON) + бағандар (жұмыс үстеліндегі load()). Бағандағы мән props-тағы [data_lang] тіліндегі
     * мәннен өзгеше болса (мыс. QGIS-те өңделсе) — сол тілдің мәні ретінде алынады.
     */
    private fun rowProps(row: io.github.berikkkk.muragis.core.db.Row, cols: List<String>): MutableMap<String, JsonElement> {
        val raw = row.string("props")
        val base: MutableMap<String, JsonElement> = runCatching { io.github.berikkkk.muragis.core.io.JSON.parseToJsonElement(raw ?: "{}").jsonObject.toMutableMap() }
            .getOrElse { HashMap() }
        val dataLang = (base["data_lang"] as? JsonPrimitive)?.content?.let { Lang.of(it) }
        val have = row.columns.toSet()
        for (c in cols) {
            if (c !in have || row.isNull(c)) continue
            val v = row.string(c) ?: continue
            val old = (base[c] as? JsonPrimitive)?.content
            base[c] = JsonPrimitive(v)
            if (dataLang != null && old != null && old != v) {
                val key = when (c) { "a_name" -> "from"; "b_name" -> "to"; else -> c } + "_" + dataLang.code
                if (base.containsKey(key)) base[key] = JsonPrimitive(v)
            }
        }
        return base
    }

    fun readMarks(db: SqlDb, importLang: Lang): List<ImportedMonument> {
        if (!db.tableExists("marks")) return emptyList()
        val cols = LAYERS.getValue("marks").cols
        val out = ArrayList<ImportedMonument>()
        db.forEach("SELECT * FROM marks ORDER BY fid") { row ->
            val g = GpkgGeometry.decode(row.blob("geom")) as? Geom.Point ?: return@forEach
            val p = rowProps(row, cols)
            row.string("uid")?.let { p["id"] = JsonPrimitive(it) }
            out += MonumentGeoJson.fromProperties(JsonObject(p), g.y, g.x, importLang)
        }
        return out
    }

    /** Өзге нысандар (жобада places қабаты болмаса — бос тізім: ескі жобалар да ашылады). */
    fun readPlaces(db: SqlDb, importLang: Lang): List<ImportedPlace> {
        if (!db.tableExists("places")) return emptyList()
        val cols = LAYERS.getValue("places").cols
        val out = ArrayList<ImportedPlace>()
        db.forEach("SELECT * FROM places ORDER BY fid") { row ->
            val g = GpkgGeometry.decode(row.blob("geom")) as? Geom.Point ?: return@forEach
            val p = rowProps(row, cols)
            row.string("uid")?.let { p["id"] = JsonPrimitive(it) }
            // Бағандағы атау (QGIS-те өңделуі мүмкін) — қазақшасы; props-тағы name_kk-ны соған теңестіреміз
            if (p.containsKey("name_kk")) p["name_kk"] = p["name"] ?: JsonPrimitive("")
            out += PlaceGeoJson.fromProperties(JsonObject(p), g.y, g.x, importLang)
        }
        return out
    }

    fun readRoutes(db: SqlDb, importLang: Lang): List<ImportedRoute> {
        if (!db.tableExists("routes")) return emptyList()
        val cols = LAYERS.getValue("routes").cols
        val out = ArrayList<ImportedRoute>()
        db.forEach("SELECT * FROM routes ORDER BY fid") { row ->
            val g = GpkgGeometry.decode(row.blob("geom")) as? Geom.Line ?: return@forEach
            if (g.pts.size < 2) return@forEach
            val p = rowProps(row, cols)
            p["mura_id"] = JsonPrimitive(row.string("uid") ?: (p["id"] as? JsonPrimitive)?.content ?: "")
            p.remove("pts")
            out += RouteFormats.fromProperties(JsonObject(p), g.pts.map { LatLon(it[1], it[0]) }, importLang)
        }
        return out
    }

    fun requireProject(db: SqlDb) {
        if (!isGeoPackage(db)) throw FormatException("gpkg_not", "Not a GeoPackage")
        if (!hasMuraLayers(db)) throw FormatException("gpkg_no_layers", "No marks/routes/places layers")
    }
}
