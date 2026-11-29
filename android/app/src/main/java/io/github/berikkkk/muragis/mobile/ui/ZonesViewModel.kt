package io.github.berikkkk.muragis.mobile.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.berikkkk.muragis.core.geo.Geo
import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Ids
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.zones.NipdExport
import io.github.berikkkk.muragis.core.zones.ZoneDoc
import io.github.berikkkk.muragis.core.zones.ZoneMarkSync
import io.github.berikkkk.muragis.mobile.map.ZoneScheme
import io.github.berikkkk.muragis.core.zones.ZoneGeoJson
import io.github.berikkkk.muragis.core.zones.ZoneGeometry
import io.github.berikkkk.muragis.core.zones.ZoneLegal
import io.github.berikkkk.muragis.core.zones.ZoneRecord
import io.github.berikkkk.muragis.core.zones.ZoneRecords
import io.github.berikkkk.muragis.mobile.MuraApp
import io.github.berikkkk.muragis.mobile.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Картаны басқанда не болады: шекара нүктесі, сызғыш (екі нүкте — ұзындығы, азимуты), циркуль (центр, радиус). */
enum class ZoneTool { POINTS, RULER, COMPASS }

/** Өлшем: [compass] — шеңбер ([a] — центр, [b] — радиус нүктесі), әйтпесе сызғыш [a] → [b]. */
data class ZoneMeasure(val id: Int, val compass: Boolean, val a: LatLon, val b: LatLon) {
    val len get() = ZoneGeometry.distM(a, b)
    val az get() = ZoneGeometry.bearing(a, b)
}

/** «Қорғау аймағы» бүйір панелінің беттері (тек планшет). */
enum class ZonePage { LIST, EDIT }

/**
 * Өңделіп жатқан аймақ (жұмыс үстеліндегі «ағымдағы жұмыс»): [id] — сақталған жазба (жаңа болса null),
 * [fields] — «Мәліметтер», [pts] — ескерткіш шекарасының нүктелері, [custom] — импортталған дайын аймақ полигондары.
 */
data class ZoneDraft(
    val id: String? = null,
    val fields: Map<String, String> = ZonesViewModel.DEFAULT_FIELDS,
    val pts: List<LatLon> = emptyList(),
    val custom: ZoneGeometry.Custom? = null,
    val markId: String = "",
) {
    fun f(k: String) = fields[k].orEmpty()
    val dists get() = listOf("d1", "d2", "d3").map { ZoneLegal.parseNum(f(it)).takeIf { v -> v > 0 } ?: Double.NaN }
    fun sig() = listOf(fields.filterValues { it.isNotBlank() }.toSortedMap(), pts, custom, markId).hashCode()
    fun toRecord(projectId: String = "") = ZoneRecord(id = id ?: Ids.newId(), fields = fields, pts = pts, custom = custom, markId = markId, projectId = projectId)

    companion object {
        fun of(r: ZoneRecord) = ZoneDraft(r.id, ZonesViewModel.DEFAULT_FIELDS + r.fields, r.pts, r.custom, r.markId)
    }
}

/** НИПД экспорты терезесінің күйі. */
data class NipdState(
    val all: Boolean,
    val common: Map<String, String>,
    val collection: String,
    val rows: List<NipdExport.Row>? = null,
    /** Тексеру терезесіндегі түзетулер: «жол № : өріс» → мән. */
    val fixes: Map<String, String> = emptyMap(),
)

/**
 * «Қорғау аймағы» модулі (Android планшеті; телефонда көрсетілмейді). Есептеу мен пішімдер — core/zones
 * (жұмыс үстелімен кросс-тестіленген), бұл жерде күй, сақтау, импорт/экспорт және кіріктірілген НИПД экспорты.
 */
class ZonesViewModel(app: Application) : AndroidViewModel(app) {
    private val g = (app as MuraApp).graph
    private val sp = app.getSharedPreferences("mura_zones", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _page = MutableStateFlow<ZonePage?>(null); val page: StateFlow<ZonePage?> = _page
    private val _draft = MutableStateFlow(loadDraft()); val draft: StateFlow<ZoneDraft> = _draft
    private val history = ArrayList<List<LatLon>>()
    /** Сақталған күйдің қолтаңбасы («сақталмаған өзгерістер бар ма»). */
    private val _cleanSig = MutableStateFlow(sp.getInt("clean_sig", ZoneDraft().sig()))
    val dirty: StateFlow<Boolean> = combine(_draft, _cleanSig) { d, c -> d.sig() != c }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** Картаны басқанда нүкте қосылады. */
    private val _addMode = MutableStateFlow(false); val addMode: StateFlow<Boolean> = _addMode
    private val _method = MutableStateFlow(ZoneGeometry.Method.of(sp.getString("method", "center"))); val method: StateFlow<ZoneGeometry.Method> = _method
    private val _saved = MutableStateFlow<List<ZoneRecord>>(emptyList()); val saved: StateFlow<List<ZoneRecord>> = _saved
    private val _nipd = MutableStateFlow<NipdState?>(null); val nipd: StateFlow<NipdState?> = _nipd
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8); val messages = _messages.asSharedFlow()
    /** Картаны осы аумаққа жылжыту (ескерткіштен ашқанда). */
    private val _focus = MutableSharedFlow<io.github.berikkkk.muragis.core.geo.Bounds>(extraBufferCapacity = 2); val focus = _focus.asSharedFlow()
    /** Белгілер өзгерді (аймақпен синхрондау) — ескерткіштер тізімін қайта оқу керек. */
    private val _marksChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 2); val marksChanged = _marksChanged.asSharedFlow()

    /** Аймақтардың есебі (нүктелер, қашықтықтар не тәсіл өзгерген сайын). */
    val result: StateFlow<ZoneGeometry.Outcome?> = combine(_draft, _method) { d, m ->
        val ds = d.dists
        if (d.pts.size < ZoneGeometry.MIN_POINTS) ZoneGeometry.Outcome.Fail(ZoneGeometry.Error.FEW)
        else if (ds.any { it.isNaN() } && d.custom == null) null
        else ZoneGeometry.compute(d.pts, ds.map { if (it.isNaN()) 0.0 else it }, d.custom, m)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Импортталған полигондардың заңнамаға сәйкестігі. */
    val legal: StateFlow<ZoneLegal.Check?> = combine(_draft, _method) { d, _ -> ZoneLegal.check(d.pts, d.custom, d.f("type"), d.f("height")) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun msg(@StringRes r: Int, vararg a: Any, error: Boolean = false) { _messages.tryEmit(UiMessage(r, a.toList(), error)) }
    private fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        try { block() } catch (e: Exception) { msg(R.string.zone_err_generic, e.message ?: e.javaClass.simpleName, error = true) }
    }
    private val lang get() = g.settings.prefs.value.dataLang

    init { reload() }

    fun reload() = io { _saved.value = g.store.zones() }

    /* ---------- Панель ---------- */

    fun open() { _page.value = if (_draft.value.id != null || _draft.value.pts.isNotEmpty()) ZonePage.EDIT else ZonePage.LIST; reload() }
    fun close() { _page.value = null; _addMode.value = false }
    fun showList() { _page.value = ZonePage.LIST; _addMode.value = false; reload() }
    fun setAddMode(on: Boolean) { _addMode.value = on; if (on) { _tool.value = ZoneTool.POINTS; _pending.value = null } }

    /* ---------- Өлшеу құралдары (сызғыш, циркуль) — сақталмайды ---------- */
    private val _tool = MutableStateFlow(ZoneTool.POINTS); val tool: StateFlow<ZoneTool> = _tool
    private val _measures = MutableStateFlow<List<ZoneMeasure>>(emptyList()); val measures: StateFlow<List<ZoneMeasure>> = _measures
    /** Бірінші нүктесі қойылған өлшем (сызғыштың басы / циркульдің центрі). */
    private val _pending = MutableStateFlow<LatLon?>(null); val pending: StateFlow<LatLon?> = _pending
    private var measureSeq = 0

    fun setTool(t: ZoneTool) { _tool.value = t; _pending.value = null; if (t != ZoneTool.POINTS) _addMode.value = false }
    fun measureTap(p: LatLon) {
        val a = _pending.value
        if (a == null) { _pending.value = p; return }
        if (ZoneGeometry.distM(a, p) < 0.005) return
        _measures.value = _measures.value + ZoneMeasure(++measureSeq, _tool.value == ZoneTool.COMPASS, a, p)
        _pending.value = null
    }
    fun removeMeasure(id: Int) { _measures.value = _measures.value.filter { it.id != id } }
    fun clearMeasures() { _measures.value = emptyList(); _pending.value = null }
    /** Магниттелетін нүктелер: шекара нүктелері және есептелген аймақтардың бұрыштары. */
    fun snapCandidates(): List<LatLon> = _draft.value.pts + ((result.value as? ZoneGeometry.Outcome.Ok)?.r?.num?.drop(1)?.flatten() ?: emptyList())

    private fun setDraft(d: ZoneDraft) {
        _draft.value = d
        runCatching { sp.edit().putString("draft", json.encodeToString(JsonElement.serializer(), ZoneRecords.toJson(d.toRecord()))).putString("draft_id", d.id ?: "").apply() }
    }
    private fun markClean(d: ZoneDraft) { _cleanSig.value = d.sig(); sp.edit().putInt("clean_sig", d.sig()).apply() }

    private fun loadDraft(): ZoneDraft = runCatching {
        val r = ZoneRecords.fromJson(json.parseToJsonElement(sp.getString("draft", null) ?: return ZoneDraft()).jsonObject)
        ZoneDraft.of(r).copy(id = sp.getString("draft_id", "")?.ifEmpty { null })
    }.getOrDefault(ZoneDraft())

    /** Жаңа аймақ; [m] берілсе — ескерткіштің мәліметтерімен (жұмыс үстеліндегі «Белгіден толтыру») және байланысымен. */
    fun newZone(m: Monument? = null) {
        history.clear()
        var f = DEFAULT_FIELDS
        if (m != null) {
            f = f + mapOf("name" to m.name.kk, "name_ru" to m.name.ru, "period" to m.period.kk, "period_ru" to m.period.ru,
                "oblast" to m.oblast.kk.ifBlank { m.oblast.ru }, "district" to m.district.kk.ifBlank { m.district.ru },
                "place" to m.place.kk, "place_ru" to m.place.ru, "type" to m.type.code)
            f = withRule(f, true)
        }
        val d = ZoneDraft(fields = f, markId = m?.id.orEmpty())
        setDraft(d); markClean(ZoneDraft())
        _page.value = ZonePage.EDIT
        _addMode.value = true
    }

    fun edit(z: ZoneRecord) {
        history.clear()
        val d = ZoneDraft.of(z)
        setDraft(d); markClean(d)
        _page.value = ZonePage.EDIT
        _addMode.value = false
    }

    /** Ескерткіштің сақталған аймағы (байланыс бойынша); болмаса — жаңа аймақ. */
    fun openForMonument(m: Monument) = io {
        val z = g.store.zones().firstOrNull { it.markId == m.id }
        viewModelScope.launch {
            if (z != null) edit(z) else newZone(m)
            _focus.tryEmit(z?.let { Geo.bounds(it.pts) } ?: io.github.berikkkk.muragis.core.geo.Bounds(m.lon - 0.002, m.lat - 0.0013, m.lon + 0.002, m.lat + 0.0013))
        }
    }

    fun zonesOf(markId: String) = _saved.value.filter { it.markId == markId }

    /* ---------- Нүктелер ---------- */

    private fun setPts(p: List<LatLon>) { history += _draft.value.pts; if (history.size > 100) history.removeAt(0); setDraft(_draft.value.copy(pts = p)) }

    fun addPoint(lat: Double, lon: Double) {
        if (_draft.value.pts.size >= ZoneRecords.MAX_PTS) { msg(R.string.zone_err_max_pts, ZoneRecords.MAX_PTS, error = true); return }
        setPts(_draft.value.pts + LatLon(lat, lon))
    }
    fun removePoint(i: Int) { setPts(_draft.value.pts.filterIndexed { k, _ -> k != i }) }
    fun movePoint(i: Int, lat: Double, lon: Double) { setPts(_draft.value.pts.mapIndexed { k, p -> if (k == i) LatLon(lat, lon) else p }) }
    fun undo() { if (history.isNotEmpty()) setDraft(_draft.value.copy(pts = history.removeAt(history.size - 1))) }
    fun clearPoints() = setPts(emptyList())

    /** Дәл өлшемді тіктөртбұрыш / шаршы (жұмыс үстеліндегі «Тіктөртбұрыш салу»): бар нүктелер ауыстырылады. */
    fun setRectangle(origin: LatLon, l: Double, w: Double, az: Double, fromP1: Boolean) {
        val p = ZoneGeometry.rectangle(origin, l, w, az, fromP1)
        setPts(p)
        Geo.bounds(p)?.let { _focus.tryEmit(it) }
        msg(if (l == w) R.string.zone_rect_done_sq else R.string.zone_rect_done, ZoneGeoJson.fmtLen(l), ZoneGeoJson.fmtLen(w), ZoneGeoJson.fmtAz(az))
    }
    fun clearCustom() = setDraft(_draft.value.copy(custom = null))

    /* ---------- Мәліметтер ---------- */

    fun setField(k: String, v: String) {
        var f = _draft.value.fields + (k to v)
        if (k == "type" || k == "height") f = withRule(f, k == "type")
        setDraft(_draft.value.copy(fields = f))
    }
    /** Ереже бойынша қашықтықтарды қою (applyRule(true)). */
    fun applyRule() = setDraft(_draft.value.copy(fields = withRule(_draft.value.fields, true)))
    private fun withRule(f: Map<String, String>, set: Boolean): Map<String, String> {
        val r = ZoneLegal.rule(f["type"].orEmpty(), f["height"].orEmpty())
        val d = r.d ?: return f
        if (!set) return f
        val s = ZoneGeoJson.fmtJs(d)
        return f + mapOf("d1" to s, "d2" to s, "d3" to s)
    }
    fun setMethod(m: ZoneGeometry.Method) { _method.value = m; sp.edit().putString("method", m.code).apply() }
    fun setMark(id: String) = setDraft(_draft.value.copy(markId = id))

    /** Аймақты белгіге байланыстыру (linkZoneToMark): айырмашылық болса — аймақтың өрістері белгіден толтырылады (белгінікі басым). */
    fun linkMark(m: Monument) {
        val d = _draft.value
        val zp = ZoneMarkSync.diff(d.fields, ZoneMarkSync.markRecord(m), preferZone = false).zp
        setDraft(d.copy(markId = m.id, fields = if (zp != null) d.fields + zp else d.fields))
        if (zp != null) msg(R.string.zone_sync_linked, zp.size)
    }

    /** Белгі сақталды (ескерткіш терезесі): оған байланысқан аймақтар жаңарды — тізім және ашық жұмыс (тек өзгерген өрістер). */
    fun onZonesPatched(patched: List<ZoneRecord>) {
        if (patched.isEmpty()) return
        reload()
        val d = _draft.value
        patched.firstOrNull { it.id == d.id }?.let { rec ->
            val f = d.fields.toMutableMap()
            for (k in ZoneMarkSync.SYNC_KEYS + listOf("gen", "gen_ru", "type", "d1", "d2", "d3")) rec.fields[k]?.let { if (it != d.fields[k]) f[k] = it }
            val nd = d.copy(fields = f)
            val wasClean = !dirty.value
            setDraft(nd); if (wasClean) markClean(nd)
        }
    }

    /** «Белгілермен синхрондау» (syncAllMarks): алдымен жоспар көрсетіледі. */
    private val _syncPlan = MutableStateFlow<ZoneMarkSync.Plan?>(null); val syncPlan: StateFlow<ZoneMarkSync.Plan?> = _syncPlan
    fun planSync() = io {
        val p = ZoneMarkSync.plan(g.store.zones(), g.store.monuments())
        if (p.isEmpty) msg(R.string.zone_sync_nothing) else _syncPlan.value = p
    }
    fun cancelSync() { _syncPlan.value = null }
    /** Растау терезесі жабылмай тұрып жоспар алынады (терезе onDismiss-те жоспарды тазалайды). */
    fun runSync() { val p = _syncPlan.value ?: return; _syncPlan.value = null; applySync(p) }
    private fun applySync(p: ZoneMarkSync.Plan) = io {
        val skipped = ZoneMarkSync.apply(g.store, p)
        _saved.value = g.store.zones()
        _marksChanged.tryEmit(Unit)
        _draft.value.id?.let { id -> g.store.zone(id)?.let { rec -> val nd = ZoneDraft.of(rec); if (!dirty.value) { setDraft(nd); markClean(nd) } } }
        msg(R.string.zone_sync_done, p.linked, p.created.size, p.markPatches.size, p.zoneUpdates, skipped)
    }

    /* ---------- Сақтау ---------- */

    fun save(asNew: Boolean = false) = io {
        val d = _draft.value
        val base = d.toRecord().copy(id = if (asNew || d.id == null) "" else d.id)
        val rec = try { g.store.saveZone(base) } catch (e: ZoneRecords.Invalid) {
            msg(when (e.code) {
                ZoneRecords.Code.FEW_POINTS -> R.string.zone_err_few; ZoneRecords.Code.NO_NAME -> R.string.zone_err_name
                ZoneRecords.Code.NO_DISTANCES -> R.string.zone_err_dists; else -> R.string.zone_err_point
            }, error = true)
            return@io
        }
        // Байланысқан белгіге аймақтың мәліметтері жазылады (pushToMark; толтырылған өріс бос мәнмен өшірілмейді)
        if (runCatching { ZoneMarkSync.pushToMark(g.store, rec) }.getOrNull() != null) { _marksChanged.tryEmit(Unit); msg(R.string.zone_sync_mark_updated) }
        val nd = ZoneDraft.of(rec)
        setDraft(nd); markClean(nd)
        _saved.value = g.store.zones()
        msg(R.string.zone_saved, rec.name(lang))
    }

    fun delete(id: String) = io {
        g.store.deleteZone(id)
        if (_draft.value.id == id) { val d = _draft.value.copy(id = null); setDraft(d) }
        _saved.value = g.store.zones()
        msg(R.string.zone_deleted)
    }

    /** Ағымдағы жұмысты жабу (жаңа бос аймақ) — тізімге оралу. */
    fun closeRecord() { history.clear(); val d = ZoneDraft(); setDraft(d); markClean(d); showList() }

    /* ---------- Импорт / экспорт ---------- */

    private fun displayName(uri: Uri): String = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    /**
     * GeoJSON / JSON импорты: жұмыс үстеліндегі «Сақталған аймақтар» тізімі (JSON) — бірден сақталады (id бірдей болса — жаңасы);
     * GeoJSON-да бір ескерткіш болса — ағымдағы жұмысқа ашылады, бірнеше болса — бәрі сақталады (қашықтығы жоқ болса — ереже бойынша).
     */
    fun importFile(uri: Uri) = io {
        val text = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@io
        val name = displayName(uri).substringBeforeLast('.')
        val list = runCatching { ZoneRecords.parseList(text) }.getOrDefault(emptyList())
        if (list.isNotEmpty()) {
            val r = g.store.importZones(list)
            _saved.value = g.store.zones()
            msg(R.string.zone_imported, r.added, r.updated, r.skipped)
            return@io
        }
        val parsed = try { ZoneGeoJson.parse(Json.parseToJsonElement(text.removePrefix("\uFEFF")), name.ifBlank { "Ескерткіш" }, lang) }
        catch (e: IllegalArgumentException) { msg(if (e.message == "NO_GEOMETRY") R.string.zone_err_no_geometry else R.string.err_json, error = true); return@io }
        catch (e: Exception) { msg(R.string.err_json, error = true); return@io }
        val pts = parsed.map { p -> p.copy(pts = p.pts.take(ZoneRecords.MAX_PTS)) }
        if (pts.size == 1) {
            val p = pts[0]
            history.clear()
            val f = withRule(DEFAULT_FIELDS + p.fields.filterValues { it.isNotBlank() }.let { if (it["name"].isNullOrBlank()) it + ("name" to name) else it }, p.fields["d1"].isNullOrBlank())
            viewModelScope.launch { setDraft(ZoneDraft(fields = f, pts = p.pts)); _page.value = ZonePage.EDIT }
            msg(R.string.zone_import_one, p.pts.size)
            return@io
        }
        var added = 0; var skipped = 0
        for (p in pts) {
            val f = withRule(DEFAULT_FIELDS + p.fields.filterValues { it.isNotBlank() }, p.fields["d1"].isNullOrBlank())
            try { g.store.saveZone(ZoneRecord(id = "", fields = f, pts = p.pts)); added++ } catch (e: Exception) { skipped++ }
        }
        _saved.value = g.store.zones()
        msg(R.string.zone_imported, added, 0, skipped)
    }

    /** GeoJSON экспорты: ағымдағы аймақ не барлық сақталғандар; [full] — аймақтар толық полигон (әйтпесе сақина). */
    fun exportGeoJson(uri: Uri, all: Boolean, full: Boolean) = io {
        val l = g.settings.prefs.value.exportLang
        val feats = ArrayList<JsonObject>()
        val title: String
        var skipped = 0
        if (all) {
            for (z in g.store.zones()) {
                val r = ZoneGeometry.compute(z.pts, z.dists.map { if (it.isNaN()) 0.0 else it }, z.custom, _method.value)
                if (r is ZoneGeometry.Outcome.Ok) feats += ZoneGeoJson.features(r.r, z.fields, z.id, l, full) else skipped++
            }
            title = if (l == Lang.RU) "Охранные_зоны" else "Қорғау_аймақтары"
        } else {
            val r = result.value as? ZoneGeometry.Outcome.Ok ?: run { msg(R.string.zone_err_not_computed, error = true); return@io }
            feats += ZoneGeoJson.features(r.r, _draft.value.fields, _draft.value.id, l, full)
            title = ZoneGeoJson.monumentName(_draft.value.fields, l)
        }
        if (feats.isEmpty()) { msg(R.string.zone_err_not_computed, error = true); return@io }
        val text = json.encodeToString(JsonElement.serializer(), ZoneGeoJson.collection(title, l, feats))
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
        msg(R.string.zone_exported, feats.size / 4, skipped)
    }

    fun suggestedGeoName(all: Boolean): String {
        val l = g.settings.prefs.value.exportLang
        return (if (all) (if (l == Lang.RU) "Охранные_зоны" else "Қорғау_аймақтары") else ZoneGeoJson.fileBase(ZoneGeoJson.monumentName(_draft.value.fields, l), l)) + ".geojson"
    }

    /* ---------- DOCX құжаты және сызба (жұмыс үстеліндегі «DOCX», «PNG», «Біріктірілген құжат») ---------- */

    /** Құжат баптаулары (соңғы таңдау есте қалады). [start] — бірінші қосымшаның нөмірі, [decree] — қосымша белгісінің мәтіні (бос — әдепкі). */
    data class DocOptions(val lang: Lang, val coordTable: Boolean = false, val sat: Boolean = true, val start: Int = 1, val decree: String = "")

    fun docOptions() = DocOptions(Lang.of(sp.getString("doc_lang", g.settings.prefs.value.exportLang.code)), sp.getBoolean("doc_coords", false),
        sp.getBoolean("doc_sat", true), sp.getInt("doc_start", 1), sp.getString("doc_decree_" + sp.getString("doc_lang", "kk"), "").orEmpty())
    fun decreeFor(l: Lang) = sp.getString("doc_decree_" + l.code, "").orEmpty()
    private fun keepDoc(o: DocOptions) {
        sp.edit().putString("doc_lang", o.lang.code).putBoolean("doc_coords", o.coordTable).putBoolean("doc_sat", o.sat).putInt("doc_start", o.start)
            .putString("doc_decree_" + o.lang.code, o.decree).apply()
    }

    private val _working = MutableStateFlow<String?>(null); val working: StateFlow<String?> = _working

    private fun satAttr() = getApplication<Application>().getString(R.string.zone_sat_attr)

    /** Құжат тілінде толтырылмаған мәліметтер (атауы, орны, сипаттамасы) — орнына екінші тілдегісі алынады (warnMissing). */
    private fun missing(f: Map<String, String>, l: Lang) = listOf("name", "place", "desc").any { k ->
        f[k + if (l == Lang.RU) "_ru" else ""].orEmpty().isBlank() && ZoneRecords.field(f, k, l).isNotBlank()
    }

    private fun write(uri: Uri, bytes: ByteArray) {
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("output")
    }

    fun suggestedDocName(l: Lang) = ZoneDoc.fileName(ZoneDoc.info(_draft.value.fields, l).name, l)
    fun suggestedSchemeName() = ZoneGeoJson.fileBase(ZoneDoc.info(_draft.value.fields, g.settings.prefs.value.exportLang).name, g.settings.prefs.value.exportLang) + ".png"
    fun suggestedCombinedName(l: Lang, start: Int, n: Int) =
        (if (l == Lang.RU) "Охранные_зоны_приложения_" else "Қорғау_аймақтары_") + start + "–" + (start + 2 * n - 1) + (if (l == Lang.RU) "" else "-қосымшалар") + ".docx"

    /** Ағымдағы аймақтың жеке DOCX-і (қосымша белгісінсіз). */
    fun exportDocx(uri: Uri, o: DocOptions) = io {
        keepDoc(o)
        val r = result.value as? ZoneGeometry.Outcome.Ok ?: run { msg(R.string.zone_err_not_computed, error = true); return@io }
        _working.value = getApplication<Application>().getString(R.string.zone_doc_making)
        try {
            val t = ZoneDoc.text(r.r, ZoneDoc.info(_draft.value.fields, o.lang))
            val img = ZoneScheme.render(r.r, o.sat, satAttr())
            val body = ZoneDoc.sectionXml(t, r.r, img.img, 1, ZoneDoc.SectionOpt(first = true, coordTable = o.coordTable), ZoneScheme.measure)
            write(uri, ZoneDoc.pack(body, listOf(img.jpeg()), t.title, o.lang, Ids.now()))
            img.bitmap.recycle()
            if (missing(_draft.value.fields, o.lang)) msg(if (o.lang == Lang.RU) R.string.zone_doc_missing_ru else R.string.zone_doc_missing_kk, 1, error = true)
            msg(if (img.tilesFailed) R.string.zone_doc_saved_nobg else R.string.zone_doc_saved)
        } finally { _working.value = null }
    }

    /** Сызба суреті (PNG). */
    fun exportScheme(uri: Uri, sat: Boolean) = io {
        val r = result.value as? ZoneGeometry.Outcome.Ok ?: run { msg(R.string.zone_err_not_computed, error = true); return@io }
        _working.value = getApplication<Application>().getString(R.string.zone_doc_making)
        try {
            val img = ZoneScheme.render(r.r, sat, satAttr())
            write(uri, img.png()); img.bitmap.recycle()
            msg(if (img.tilesFailed) R.string.zone_doc_saved_nobg else R.string.zone_scheme_saved)
        } finally { _working.value = null }
    }

    /**
     * Бірнеше сақталған аймақтан бір DOCX (buildCombined): әр ескерткішке екі қосымша — тақ нөмір мәтін беті, жұп нөмір
     * сызба беті; рет — аудан, содан кейін атау. Аймақтары есептелмеген жазбалар өткізіледі.
     */
    fun exportCombined(uri: Uri, ids: Set<String>, o: DocOptions) = io {
        keepDoc(o)
        val list = ZoneDoc.sortRecords(g.store.zones().filter { it.id in ids }, o.lang)
        val sb = StringBuilder(); val pics = ArrayList<ByteArray>(); var k = 0; var skipped = 0; var nobg = false
        try {
            for (rec in list) {
                _working.value = getApplication<Application>().getString(R.string.zone_doc_progress, k + skipped + 1, list.size, rec.name(o.lang))
                val rk = ZoneGeometry.compute(rec.pts, rec.dists.map { if (it.isNaN()) 0.0 else it }, rec.custom, _method.value)
                if (rk !is ZoneGeometry.Outcome.Ok || rec.dists.any { it.isNaN() }) { skipped++; continue }
                val t = ZoneDoc.text(rk.r, ZoneDoc.info(rec.fields, o.lang))
                val img = ZoneScheme.render(rk.r, o.sat, satAttr())
                nobg = nobg || img.tilesFailed
                pics += img.jpeg(); val im = img.img; img.bitmap.recycle()
                val n = o.start + 2 * k
                sb.append(ZoneDoc.sectionXml(t, rk.r, im, pics.size, ZoneDoc.SectionOpt(first = k == 0, appendix = n to n + 1, decree = o.decree.ifBlank { null }, coordTable = o.coordTable), ZoneScheme.measure))
                k++
            }
            if (k == 0) { msg(R.string.zone_err_not_computed, error = true); return@io }
            val title = if (o.lang == Lang.RU) "Охранные зоны, приложения ${o.start}–${o.start + 2 * k - 1}" else "Қорғау аймақтары, ${o.start}–${o.start + 2 * k - 1}-қосымшалар"
            write(uri, ZoneDoc.pack(sb.toString(), pics, title, o.lang, Ids.now()))
            val miss = list.count { missing(it.fields, o.lang) }
            if (miss > 0) msg(if (o.lang == Lang.RU) R.string.zone_doc_missing_ru else R.string.zone_doc_missing_kk, miss, error = true)
            msg(R.string.zone_doc_combined_saved, k, o.start + 2 * k - 1, skipped)
            if (nobg) msg(R.string.zone_doc_saved_nobg)
        } finally { _working.value = null }
    }

    /* ---------- НИПД GeoJSON экспорты (nipd-exporter плагинінің функционалы, кіріктірілген) ---------- */

    private val schema: NipdExport.Schema by lazy {
        NipdExport.parseSchema(getApplication<Application>().assets.open("nipd/nipd-schema.json").use { it.readBytes().toString(Charsets.UTF_8) })
    }
    private fun spMap(key: String): Map<String, JsonElement> = runCatching { json.parseToJsonElement(sp.getString(key, "{}")!!).jsonObject.toMap() }.getOrDefault(emptyMap())
    private fun strMap(e: JsonElement?): Map<String, String> = (e as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }?.toMap() ?: emptyMap()

    val nipdFields get() = schema.fields

    /** Терезені ашу: ортақ өрістер облыс бойынша есте сақталған мәндерімен. */
    fun openNipd(all: Boolean) {
        val oblast = if (all) _saved.value.firstOrNull()?.f("oblast").orEmpty() else _draft.value.f("oblast")
        val by = spMap("nipd_common")
        val store = strMap(by[oblast.ifEmpty { "-" }]).ifEmpty { strMap(by["__last"]) }
        val common = schema.fields.filter { it.common }.associate { f -> f.name to (store[f.name] ?: (f.default as? JsonPrimitive)?.content.orEmpty()) }
        _nipd.value = NipdState(all, common, store["__collection"] ?: schema.collectionName)
    }
    fun closeNipd() { _nipd.value = null }
    fun setNipdCommon(k: String, v: String) { _nipd.value = _nipd.value?.let { it.copy(common = it.common + (k to v), rows = null) } }
    fun setNipdCollection(v: String) { _nipd.value = _nipd.value?.copy(collection = v) }
    fun setNipdFix(key: String, v: String) { _nipd.value = _nipd.value?.let { it.copy(fixes = it.fixes + (key to v)) } }

    /** Тексеру: ортақ өрістерді есте сақтап, жазбаларды құрады (түзетулер — ескерткіш id-і бойынша есте қалады). */
    fun checkNipd() = io {
        val st = _nipd.value ?: return@io
        val d = _draft.value
        val oblast = if (st.all) _saved.value.firstOrNull()?.f("oblast").orEmpty() else d.f("oblast")
        val keep = st.common.mapValues { it.value.trim() } + ("__collection" to st.collection.trim())
        val by = spMap("nipd_common").toMutableMap()
        val keepJson = JsonObject(keep.mapValues { JsonPrimitive(it.value) })
        by[oblast.ifEmpty { "-" }] = keepJson; by["__last"] = keepJson
        // Түзетулер (тексеру терезесінде енгізілгені) — сақталады
        val ov = spMap("nipd_overrides").mapValues { strMap(it.value) }.toMutableMap()
        val items = if (st.all) g.store.zones().map { NipdExport.Item(it.id, true, it.markId.ifEmpty { null }, it.pts, NipdExport.zoneAttrs(it)) }
            else listOf(NipdExport.Item(d.id, d.id != null && !dirty.value, d.markId.ifEmpty { null }, d.pts, NipdExport.zoneAttrs(d.toRecord()).let { if (d.id == null) it - "id" else it }))
        st.fixes.forEach { (k, v) ->
            if (v.isBlank()) return@forEach
            val (i, f) = k.split(':', limit = 2).let { (it[0].toIntOrNull() ?: -1) to it.getOrElse(1) { "" } }
            val item = items.getOrNull(i) ?: return@forEach
            ov[item.key] = (ov[item.key] ?: emptyMap()) + (f to v.trim())
        }
        sp.edit().putString("nipd_common", JsonObject(by).toString())
            .putString("nipd_overrides", JsonObject(ov.mapValues { (_, m) -> JsonObject(m.mapValues { JsonPrimitive(it.value) }) }).toString()).apply()
        val marks = g.store.monuments().associate { it.id to NipdExport.markAttrs(it) }
        val common = schema.fields.filter { it.common }.associate { it.name to keep[it.name].orEmpty() }
        val rows = NipdExport.build(items, marks, schema, common, ov, nipdLang())
        _nipd.value = st.copy(rows = rows, fixes = emptyMap())
    }

    /** Деректер тілі: схеманың тілі (НИПД — орысша). */
    private fun nipdLang() = Lang.of(schema.lang)

    fun nipdFileName() = NipdExport.fileName(_nipd.value?.collection.orEmpty().ifBlank { schema.collectionName })

    fun exportNipd(uri: Uri) = io {
        val st = _nipd.value ?: return@io
        val rows = st.rows ?: return@io
        val fc = NipdExport.collection(rows, st.collection, schema)
        val n = rows.count { it.ok }
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(fc.toString().toByteArray()) }
        _nipd.value = null
        msg(R.string.nipd_saved, n)
    }

    /* ---------- Ескерткішпен байланыс ---------- */

    /** Аймаққа жақын ескерткіштер (шекараның ауырлық центрінен қашықтық бойынша; ішіндегілері — бірінші). */
    fun nearbyMonuments(all: List<Monument>, limit: Int = 30): List<Pair<Monument, Double>> {
        val p = _draft.value.pts
        if (p.isEmpty()) return emptyList()
        val c = LatLon(p.sumOf { it.lat } / p.size, p.sumOf { it.lon } / p.size)
        return all.map { it to Geo.distance(c.lat, c.lon, it.lat, it.lon) }.sortedBy { it.second }.take(limit)
    }

    companion object {
        /** Жаңа аймақтың әдепкі өрістері: археологиялық ескерткіш, 40 м (№ 86 бұйрық, 7-т. 3) т.). */
        val DEFAULT_FIELDS: Map<String, String> = ZoneRecords.LIMITS.keys.associateWith { "" } + mapOf("type" to "archeo", "d1" to "40", "d2" to "40", "d3" to "40")
    }
}
