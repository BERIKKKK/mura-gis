package io.github.berikkkk.muragis.core.zones

import io.github.berikkkk.muragis.core.db.LocalStore
import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Category
import io.github.berikkkk.muragis.core.model.Ids
import io.github.berikkkk.muragis.core.model.Localized
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.model.MonumentType
import io.github.berikkkk.muragis.core.model.Regions
import io.github.berikkkk.muragis.core.model.Status
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Қорғау аймағы ↔ ескерткіш белгісі (mark_id): ортақ өрістер — атауы, мерзімі, облыс, аудан, орналасқан жері (екі тілде)
 * және түрі — бір жерде өзгерсе, екіншісінде де жаңарады. Жұмыс үстеліндегі `src/qorgau/app.js` (syncDiff, ringCenter,
 * normName, syncAllMarks) көшірмесі; кросс-тест: `ZoneMarkSyncTest` ↔ `desktop-compat.mjs zone-sync`.
 * Толтырылған өріс бос мәнмен ешқашан өшірілмейді. Әр модуль өз жазбасын өз әдісімен сақтайды (LocalStore.saveMonument / saveZone).
 */
object ZoneMarkSync {
    val SYNC_KEYS = listOf("name", "name_ru", "period", "period_ru", "oblast", "district", "place", "place_ru")
    val MARK_TYPES = listOf("archeo", "arch", "ensemble", "sacred", "art")
    const val MATCH_M = 2000.0

    /** Белгі — жұмыс үстеліндегі жазба пішімінде (бір тілді облыс/аудан — қазақшасы). */
    fun markRecord(m: Monument): Map<String, String> = mapOf(
        "name" to m.name.kk, "name_ru" to m.name.ru, "period" to m.period.kk, "period_ru" to m.period.ru,
        "oblast" to m.oblast.kk.ifBlank { m.oblast.ru }, "district" to m.district.kk.ifBlank { m.district.ru },
        "place" to m.place.kk, "place_ru" to m.place.ru, "type" to m.type.code, "updated_at" to m.updatedAt,
    )

    /** [zp] — аймаққа, [mp] — белгіге жазылатын өрістер (жоқ болса — null). */
    data class Diff(val zp: Map<String, String>?, val mp: Map<String, String>?)

    /** syncDiff: [preferZone] — екеуі де толтырылып, мәні әртүрлі болса, аймақтікі қалады (әйтпесе белгінікі). */
    fun diff(f: Map<String, String>, m: Map<String, String>, preferZone: Boolean): Diff {
        val zp = LinkedHashMap<String, String>(); val mp = LinkedHashMap<String, String>()
        for (k in SYNC_KEYS) {
            val zv = f[k].orEmpty().trim(); val mv = m[k].orEmpty().trim()
            if (zv == mv) continue
            if (mv.isEmpty() || (zv.isNotEmpty() && preferZone)) mp[k] = zv else zp[k] = mv
        }
        val ft = f["type"].orEmpty(); val mt = m["type"].orEmpty()
        if (ft != mt) {
            val d = if (ft != "custom" && mt in MARK_TYPES) ZoneLegal.legalDistance(mt, f["height"].orEmpty()) else null
            if (ft in MARK_TYPES && preferZone) mp["type"] = ft
            else if (d != null && d != 0.0) { zp["type"] = mt; val s = ZoneGeoJson.fmtJs(d); zp["d1"] = s; zp["d2"] = s; zp["d3"] = s }
        }
        // Ілік септігі атаудан жасалған болса — жаңа атаудан қайта құрастырылады
        val gen = f["gen"].orEmpty().trim(); val genRu = f["gen_ru"].orEmpty().trim()
        if ("name" in zp && (gen.isEmpty() || gen == ZoneDoc.genitive(f["name"].orEmpty().trim()))) zp["gen"] = zp["name"]!!.let { if (it.isNotEmpty()) ZoneDoc.genitive(it) else "" }
        if ("name_ru" in zp && (genRu.isEmpty() || genRu == ZoneDoc.genitiveRu(f["name_ru"].orEmpty().trim()))) zp["gen_ru"] = zp["name_ru"]!!.let { if (it.isNotEmpty()) ZoneDoc.genitiveRu(it) else "" }
        return Diff(zp.takeIf { it.isNotEmpty() }, mp.takeIf { it.isNotEmpty() })
    }

    /** Белгінің өрістерін ауыстыру (тек [mp]-дағылар; облыс/аудан орысшасы — анықтамалықтан). */
    fun applyToMonument(m: Monument, mp: Map<String, String>): Monument {
        var x = m
        fun loc(cur: Localized, kk: String?, ru: String?) = Localized(kk ?: cur.kk, ru ?: cur.ru)
        if ("name" in mp || "name_ru" in mp) x = x.copy(name = loc(x.name, mp["name"], mp["name_ru"]))
        if ("period" in mp || "period_ru" in mp) x = x.copy(period = loc(x.period, mp["period"], mp["period_ru"]))
        if ("place" in mp || "place_ru" in mp) x = x.copy(place = loc(x.place, mp["place"], mp["place_ru"]))
        mp["oblast"]?.let { o -> x = x.copy(oblast = Regions.find(o)?.name ?: Localized(o, if (o.isEmpty()) "" else x.oblast.ru)) }
        mp["district"]?.let { d ->
            val u = Regions.findUnit(Regions.find(x.oblast.kk), d)
            x = x.copy(district = u?.name ?: Localized(d, if (d.isEmpty()) "" else x.district.ru))
        }
        mp["type"]?.let { t -> MonumentType.entries.firstOrNull { it.code == t }?.let { x = x.copy(type = it) } }
        return x
    }

    /** Шекараның ортасы (ауырлық центрі; жіңішке болса — нүктелердің ортасы). */
    fun ringCenter(pts: List<LatLon>): LatLon? {
        val p = pts.filter { it.lat.isFinite() && it.lon.isFinite() }
        if (p.isEmpty()) return null
        var a = 0.0; var x = 0.0; var y = 0.0
        var j = p.size - 1
        for (i in p.indices) {
            val c = p[j].lon * p[i].lat - p[i].lon * p[j].lat
            a += c; x += (p[j].lon + p[i].lon) * c; y += (p[j].lat + p[i].lat) * c
            j = i
        }
        if (abs(a) < 1e-14) return LatLon(p.sumOf { it.lat } / p.size, p.sumOf { it.lon } / p.size)
        return LatLon(Math.round(y / (3 * a) * 1e8) / 1e8, Math.round(x / (3 * a) * 1e8) / 1e8)
    }

    fun distLL(a: LatLon, b: LatLon): Double { val k = PI / 180; return hypot((b.lon - a.lon) * k * cos((a.lat + b.lat) / 2 * k), (b.lat - a.lat) * k) * 6371008.8 }

    fun normName(s: String?) = (s ?: "").lowercase(java.util.Locale("kk")).replace(Regex("[«»\"']"), "").replace(Regex("\\s+"), " ").trim()

    /* ---------- Сақтау кезіндегі синхрондау ---------- */

    /** Аймақ сақталғанда (pushToMark): байланысқан белгіге аймақтың мәліметтері жазылады. Белгі жаңарса — сол белгі. */
    fun pushToMark(store: LocalStore, z: ZoneRecord): Monument? {
        val m = z.markId.takeIf { it.isNotEmpty() }?.let { store.monument(it) } ?: return null
        val mp = diff(z.fields, markRecord(m), preferZone = true).mp ?: return null
        return store.saveMonument(applyToMonument(m, mp))
    }

    /** Белгі сақталғанда (syncFromMark): оған байланысқан аймақтар жаңарады. Жаңарған аймақтар. */
    fun fromMark(store: LocalStore, m: Monument): List<ZoneRecord> {
        val mr = markRecord(m)
        return store.zones().filter { it.markId == m.id }.mapNotNull { z ->
            val zp = diff(z.fields, mr, preferZone = false).zp ?: return@mapNotNull null
            runCatching { store.saveZone(z.copy(fields = z.fields + zp)) }.getOrNull()
        }
    }

    /* ---------- «Белгілермен синхрондау» (syncAllMarks) ---------- */

    data class Plan(
        /** Аймақтарға: id → (өрістер, жаңа mark_id не null). */
        val zones: List<Triple<String, Map<String, String>?, String?>>,
        val markPatches: Map<String, Map<String, String>>,
        val created: List<Monument>,
        val linked: Int,
    ) {
        val zoneUpdates get() = zones.count { it.second != null }
        val isEmpty get() = zones.isEmpty() && markPatches.isEmpty() && created.isEmpty()
    }

    /**
     * Байланыспаған аймақ атауы бірдей, [MATCH_M] ішіндегі белгімен байланысады (табылмаса — шекараның ортасына жаңа белгі);
     * айырмашылықта бос өріс толтырылады, екеуі де толтырылған болса — соңғы өзгертілген жазбаның мәні алынады.
     */
    fun plan(zones: List<ZoneRecord>, marks: List<Monument>): Plan {
        val byId = marks.associateBy { it.id }
        val byName = HashMap<String, MutableList<Monument>>()
        for (m in marks) for (n in setOf(normName(m.name.kk), normName(m.name.ru))) if (n.isNotEmpty()) byName.getOrPut(n) { ArrayList() } += m
        val used = zones.map { it.markId }.filter { it in byId }.toMutableSet()
        val zoneP = ArrayList<Triple<String, Map<String, String>?, String?>>()
        val markP = LinkedHashMap<String, Map<String, String>>()
        val created = ArrayList<Monument>()
        var linked = 0
        for (r in zones) {
            val f = r.fields
            var m = byId[r.markId]
            var link = false
            var isNew = false
            if (m == null) {
                val c = ringCenter(r.pts) ?: continue
                val names = listOf(normName(f["name"].orEmpty().ifEmpty { r.name(io.github.berikkkk.muragis.core.model.Lang.KK) }), normName(f["name_ru"])).filter { it.isNotEmpty() }
                val cands = names.flatMap { byName[it].orEmpty() }.distinct().filter { it.id !in used }
                    .map { it to distLL(c, LatLon(it.lat, it.lon)) }.filter { it.second <= MATCH_M }.sortedBy { it.second }
                if (cands.isNotEmpty()) { m = cands[0].first; linked++ }
                else {
                    val t = MonumentType.entries.firstOrNull { it.code == f["type"] } ?: MonumentType.ARCHEO
                    val oblast = f["oblast"].orEmpty().trim(); val district = f["district"].orEmpty().trim()
                    m = Monument(id = Ids.newId(), lat = c.lat, lon = c.lon,
                        name = Localized(f["name"].orEmpty().trim().ifEmpty { if (f["name_ru"].isNullOrBlank()) r.name(io.github.berikkkk.muragis.core.model.Lang.KK) else "" }, f["name_ru"].orEmpty().trim()),
                        period = Localized(f["period"].orEmpty().trim(), f["period_ru"].orEmpty().trim()),
                        oblast = Regions.find(oblast)?.name ?: Localized(oblast, ""),
                        district = Regions.findUnit(Regions.find(oblast), district)?.name ?: Localized(district, ""),
                        place = Localized(f["place"].orEmpty().trim(), f["place_ru"].orEmpty().trim()),
                        type = t, category = Category.NONE, status = Status.STATE)
                    created += m; isNew = true
                }
                used += m.id; link = true
            }
            val d = if (isNew) Diff(null, null) else diff(f, markRecord(m), preferZone = r.updatedAt >= m.updatedAt)
            if (d.zp != null || link) zoneP += Triple(r.id, d.zp, if (link) m.id else null)
            d.mp?.let { mp -> markP[m.id] = (markP[m.id] ?: emptyMap()) + mp }
        }
        return Plan(zoneP, markP, created, linked)
    }

    /** Жоспарды орындау: жаңа белгілер, белгілердің өзгерістері, аймақтардың өзгерістері мен байланыстары. Өткізілген аймақтар саны. */
    fun apply(store: LocalStore, p: Plan): Int {
        for (m in p.created) store.saveMonument(m)
        for ((id, mp) in p.markPatches) store.monument(id)?.let { store.saveMonument(applyToMonument(it, mp)) }
        var skipped = 0
        for ((id, zp, mark) in p.zones) {
            val z = store.zone(id) ?: continue
            try { store.saveZone(z.copy(fields = if (zp != null) z.fields + zp else z.fields, markId = mark ?: z.markId)) } catch (e: Exception) { skipped++ }
        }
        return skipped
    }
}
