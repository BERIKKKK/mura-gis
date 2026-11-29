package io.github.berikkkk.muragis.mobile.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.berikkkk.muragis.core.geo.Bounds
import io.github.berikkkk.muragis.core.geo.Geo
import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.plan.PlanData
import io.github.berikkkk.muragis.mobile.MuraApp
import io.github.berikkkk.muragis.mobile.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

/** Дайын парақ: басып шығаруға арналған HTML (desktop-тағы pdfHtml), беттер саны, сыйымды масштабпен шыққан беттер, қағаз өлшемі (мм). */
data class SheetResult(val html: String, val pages: Int, val adjusted: Int, val w: Double, val h: Double, val paper: String, val title: String)

/** «Жоспар» панелінің беттері (тек планшет): ескерткіш таңдау, нысандар тізімі, нысан редакторы. */
enum class ZhosparPage { PICK, LIST, EDIT, FEAT }

/** Картаны басқанда: тірек нүктесін қою не еркін контурдың төбесін қосу. */
enum class ZhosparTap { NONE, REF, CONTOUR, FEAT }

/**
 * «Жоспар» модулі (Android планшеті; телефонда көрсетілмейді): ескерткіштің құрамындағы нысандар (қорған, кесене,
 * құлпытас т.б.) — тіркеу, өлшемдер, контур, картада көрсету; жоспар баптаулары. Тексеріс пен пішім — core/plan/PlanData
 * (жұмыс үстеліндегі main/plans.js көшірмесі), сақтау — LocalStore (plan_objects, plans). Жағдаят белгілері (жол, ЭБЖ,
 * горизонталь…) әзірге тек сақталады және парақта шығады (desktop-та өңделеді).
 */
class ZhosparViewModel(app: Application) : AndroidViewModel(app) {
    private val g = (app as MuraApp).graph

    private val _page = MutableStateFlow<ZhosparPage?>(null); val page: StateFlow<ZhosparPage?> = _page
    private val _markId = MutableStateFlow<String?>(null); val markId: StateFlow<String?> = _markId
    private val _objects = MutableStateFlow<List<JsonObject>>(emptyList()); val objects: StateFlow<List<JsonObject>> = _objects
    private val _plan = MutableStateFlow<JsonObject?>(null); val plan: StateFlow<JsonObject?> = _plan
    private val _features = MutableStateFlow<List<JsonObject>>(emptyList()); val features: StateFlow<List<JsonObject>> = _features
    /** Барлық ескерткіштердің нысан саны (ескерткіш таңдау тізімі үшін). */
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap()); val counts: StateFlow<Map<String, Int>> = _counts
    /** Өңделіп жатқан нысан — жұмыс үстеліндегі жазба пішімінде (сақталғанда тексеріледі). */
    private val _draft = MutableStateFlow<JsonObject?>(null); val draft: StateFlow<JsonObject?> = _draft
    private val _tap = MutableStateFlow(ZhosparTap.NONE); val tap: StateFlow<ZhosparTap> = _tap
    /** Тексеріс қатесі: өріс және хабар (екі тілде). */
    private val _error = MutableStateFlow<PlanData.FieldError?>(null); val error: StateFlow<PlanData.FieldError?> = _error
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8); val messages = _messages.asSharedFlow()
    private val _focus = MutableSharedFlow<Bounds>(extraBufferCapacity = 2); val focus = _focus.asSharedFlow()

    private fun msg(@StringRes r: Int, vararg a: Any, error: Boolean = false) { _messages.tryEmit(UiMessage(r, a.toList(), error)) }
    private fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        try { block() } catch (e: Exception) { msg(R.string.zone_err_generic, e.message ?: e.javaClass.simpleName, error = true) }
    }

    private fun reload() = io {
        val id = _markId.value
        _counts.value = g.store.planObjects().groupingBy { PlanData.s(it, "mark_id") }.eachCount()
        if (id == null) { _objects.value = emptyList(); _plan.value = null; _features.value = emptyList(); return@io }
        _objects.value = g.store.planObjects(id).sortedWith(PlanData.byNum)
        _plan.value = g.store.planFor(id)
        _features.value = g.store.planFeatures(id)
    }

    /* ---------- Парақ және PDF (desktop-тағы sheet.js, WebView-да) ---------- */
    private val sheetEngine by lazy { io.github.berikkkk.muragis.mobile.plan.SheetEngine(app) }
    private val _sheet = MutableStateFlow<SheetResult?>(null); val sheet: StateFlow<SheetResult?> = _sheet
    private val _sheetBusy = MutableStateFlow(false); val sheetBusy: StateFlow<Boolean> = _sheetBusy

    /** Парақ жасау: [kind] — general | detail | combined; тілі — [lang]. Сыймаған бет сыйымды масштабпен шығады. */
    fun makeSheet(kind: String, objId: String?, lang: io.github.berikkkk.muragis.core.model.Lang) = viewModelScope.launch {
        val id = _markId.value ?: return@launch
        _sheetBusy.value = true
        try {
            val ctx = kotlinx.coroutines.withContext(Dispatchers.IO) {
                val m = g.store.monument(id) ?: return@withContext null
                io.github.berikkkk.muragis.core.plan.PlanSheetCtx.build(m, g.store.planObjects(id), g.store.planFeatures(id), g.store.places(), g.store.planFor(id), lang)
            } ?: return@launch
            val r = sheetEngine.pages(ctx.toString(), kind, objId)
            if (r.has("error")) { msg(if (r.optString("error") == "nocontour") R.string.plan_sheet_nocontour else R.string.zone_err_generic, r.optString("error"), error = true); return@launch }
            val pg = r.getJSONObject("page")
            val title = (ctx["names"] as? JsonObject)?.get("title")?.let { (it as? JsonArray)?.firstOrNull() as? JsonPrimitive }?.content ?: "plan"
            _sheet.value = SheetResult(r.getString("html"), r.optInt("pages"), r.optInt("adjusted"), pg.optDouble("w", 210.0), pg.optDouble("h", 297.0), pg.optString("name"), title)
        } catch (e: Exception) {
            msg(R.string.zone_err_generic, e.message ?: e.javaClass.simpleName, error = true)
        } finally { _sheetBusy.value = false }
    }
    fun closeSheet() { _sheet.value = null }
    override fun onCleared() { runCatching { sheetEngine.release() } }

    fun open() { _page.value = if (_markId.value != null) ZhosparPage.LIST else ZhosparPage.PICK; reload() }
    fun close() { _page.value = null; _tap.value = ZhosparTap.NONE }
    fun pickMark() { _page.value = ZhosparPage.PICK; _tap.value = ZhosparTap.NONE; reload() }

    /** Ескерткішті таңдау (ескерткіш карточкасынан не тізімнен). */
    fun openFor(m: Monument) {
        _markId.value = m.id
        _page.value = ZhosparPage.LIST
        _draft.value = null; _tap.value = ZhosparTap.NONE
        reload()
        viewModelScope.launch(Dispatchers.IO) {
            val pts = g.store.planObjects(m.id).flatMap { o -> PlanData.contour(o)?.map { LatLon(it[0], it[1]) } ?: listOfNotNull(point(o)) }
            _focus.tryEmit(Geo.bounds(pts + LatLon(m.lat, m.lon))?.let { b -> if (b.east - b.west < 0.0008) Bounds(b.west - 0.0008, b.south - 0.0006, b.east + 0.0008, b.north + 0.0006) else b }
                ?: Bounds(m.lon - 0.001, m.lat - 0.0007, m.lon + 0.001, m.lat + 0.0007))
        }
    }

    fun point(o: JsonObject): LatLon? { val a = PlanData.n(o, "lat"); val b = PlanData.n(o, "lon"); return if (a != null && b != null && a.isFinite() && b.isFinite()) LatLon(a, b) else null }

    /* ---------- Нысан редакторы ---------- */

    /** Жаңа нысан: нөмірі — келесі бос сан, түрі — соңғы нысандікі (қорған), тірек нүктесі — картаның ортасы не ескерткіштің өзі. */
    fun newObject(center: LatLon) {
        val id = _markId.value ?: return
        val nums = _objects.value.mapNotNull { PlanData.s(it, "num").toIntOrNull() }
        val last = _objects.value.lastOrNull()
        _draft.value = JsonObject(mapOf("mark_id" to JsonPrimitive(id), "num" to JsonPrimitive(((nums.maxOrNull() ?: 0) + 1).toString()),
            "kind" to JsonPrimitive(last?.let { PlanData.s(it, "kind") }?.ifEmpty { null } ?: "kurgan"), "shape" to JsonPrimitive(last?.let { PlanData.s(it, "shape") } ?: "circle"),
            "lat" to PlanData.jnum(center.lat), "lon" to PlanData.jnum(center.lon)))
        _error.value = null
        _page.value = ZhosparPage.EDIT
        _tap.value = ZhosparTap.REF
    }

    fun edit(o: JsonObject) {
        _draft.value = o; _error.value = null
        _page.value = ZhosparPage.EDIT; _tap.value = ZhosparTap.NONE
        (PlanData.contour(o)?.map { LatLon(it[0], it[1]) } ?: listOfNotNull(point(o))).let { Geo.bounds(it) }?.let { b ->
            _focus.tryEmit(Bounds(b.west - 0.0003, b.south - 0.0002, b.east + 0.0003, b.north + 0.0002))
        }
    }

    fun cancelEdit() { _draft.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE; _error.value = null }

    fun set(k: String, v: JsonElement) { _draft.value = _draft.value?.let { JsonObject(it + (k to v)) }; if (_error.value?.field == k) _error.value = null }
    fun setText(k: String, v: String) = set(k, JsonPrimitive(v))
    /** Сандық өріс: бос — null, әйтпесе мәтін күйінде (тексеріс үтірді де қабылдайды). */
    fun setNum(k: String, v: String) = set(k, if (v.isBlank()) JsonNull else JsonPrimitive(v))
    fun setFlag(k: String, on: Boolean) = set(k, if (on) JsonPrimitive(true) else JsonNull)
    fun toggleSurface(code: String, on: Boolean) {
        val cur = (_draft.value?.get("surface") as? JsonArray)?.map { PlanData.s(JsonObject(mapOf("x" to it)), "x") }?.toMutableSet() ?: mutableSetOf()
        if (on) cur += code else cur -= code
        set("surface", if (cur.isEmpty()) JsonNull else buildJsonArray { PlanData.SURFACES.filter { it in cur }.forEach { add(JsonPrimitive(it)) } })
    }

    fun setTap(t: ZhosparTap) { _tap.value = t }

    /** Картаны басу: тірек нүктесі не еркін контурдың төбесі. */
    fun mapTap(p: LatLon) {
        when (_tap.value) {
            ZhosparTap.REF -> { set("lat", PlanData.jnum(p.lat)); set("lon", PlanData.jnum(p.lon)); _tap.value = ZhosparTap.NONE }
            ZhosparTap.CONTOUR -> {
                val pts = contourPts() + p
                set("pts", ptsJson(pts))
                // Тірек нүктесі — контурдың бірінші төбесі (бұрын қойылмаса)
                if (pts.size == 1) { set("lat", PlanData.jnum(p.lat)); set("lon", PlanData.jnum(p.lon)) }
            }
            ZhosparTap.FEAT -> featTap(p)
            ZhosparTap.NONE -> {}
        }
    }

    fun contourPts(): List<LatLon> = (_draft.value?.get("pts") as? JsonArray)?.mapNotNull { e ->
        (e as? JsonArray)?.let { a -> val x = PlanData.n(JsonObject(mapOf("v" to a[0])), "v"); val y = PlanData.n(JsonObject(mapOf("v" to a[1])), "v"); if (x != null && y != null) LatLon(x, y) else null }
    } ?: emptyList()
    private fun ptsJson(p: List<LatLon>) = buildJsonArray { p.forEach { q -> add(buildJsonArray { add(PlanData.jnum(q.lat)); add(PlanData.jnum(q.lon)) }) } }
    fun undoContour() { val p = contourPts(); if (p.isNotEmpty()) set("pts", ptsJson(p.dropLast(1))) }
    fun clearContour() = set("pts", JsonNull)

    fun save() = io {
        val d = _draft.value ?: return@io
        try {
            val rec = g.store.savePlanObject(d)
            _draft.value = null; _error.value = null; _tap.value = ZhosparTap.NONE
            _page.value = ZhosparPage.LIST
            reload()
            msg(R.string.plan_saved, PlanData.s(rec, "num"))
        } catch (e: PlanData.FieldError) { _error.value = e }
    }

    fun delete(id: String) = io {
        g.store.deletePlanObject(id)
        _draft.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE
        reload()
        msg(R.string.plan_deleted)
    }

    /* ---------- Жағдаят белгілері (жол, ЭБЖ, горизонталь, егістік, ағаш, жазу…) ---------- */
    private val _fdraft = MutableStateFlow<JsonObject?>(null); val fdraft: StateFlow<JsonObject?> = _fdraft

    fun featCat(kind: String) = PlanData.FEAT_KINDS[kind] ?: "point"

    fun newFeature(kind: String) {
        val id = _markId.value ?: return
        _fdraft.value = JsonObject(mapOf("mark_id" to JsonPrimitive(id), "kind" to JsonPrimitive(kind)))
        _error.value = null; _page.value = ZhosparPage.FEAT; _tap.value = ZhosparTap.FEAT
    }
    fun editFeature(f: JsonObject) { _fdraft.value = f; _error.value = null; _page.value = ZhosparPage.FEAT; _tap.value = ZhosparTap.NONE }
    fun cancelFeature() { _fdraft.value = null; _error.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE }
    fun fset(k: String, v: JsonElement) { _fdraft.value = _fdraft.value?.let { JsonObject(it + (k to v)) }; if (_error.value?.field == k) _error.value = null }
    /** Түрін ауыстыру: геометрия түрі (нүкте/жазу ↔ сызық/аудан) өзгерсе — орны тазаланады. */
    fun setFeatKind(kind: String) {
        val d = _fdraft.value ?: return
        val multi = { c: String -> c == "line" || c == "area" }
        val same = multi(featCat(PlanData.s(d, "kind"))) == multi(featCat(kind))
        _fdraft.value = JsonObject(d + ("kind" to JsonPrimitive(kind)) + if (same) emptyMap() else mapOf("pts" to JsonNull, "lat" to JsonNull, "lon" to JsonNull))
    }
    fun featPts(): List<LatLon> = (_fdraft.value?.get("pts") as? JsonArray)?.mapNotNull { e ->
        (e as? JsonArray)?.let { a -> val x = PlanData.n(JsonObject(mapOf("v" to a[0])), "v"); val y = PlanData.n(JsonObject(mapOf("v" to a[1])), "v"); if (x != null && y != null) LatLon(x, y) else null }
    } ?: emptyList()
    fun undoFeat() { val p = featPts(); if (p.isNotEmpty()) fset("pts", ptsJson(p.dropLast(1))) }
    private fun featTap(p: LatLon) {
        val d = _fdraft.value ?: return
        when (featCat(PlanData.s(d, "kind"))) {
            "line", "area" -> fset("pts", ptsJson(featPts() + p))
            else -> { fset("lat", PlanData.jnum(p.lat)); fset("lon", PlanData.jnum(p.lon)); _tap.value = ZhosparTap.NONE }
        }
    }
    fun saveFeature() = io {
        val d = _fdraft.value ?: return@io
        try {
            g.store.savePlanFeature(d)
            _fdraft.value = null; _error.value = null; _tap.value = ZhosparTap.NONE; _page.value = ZhosparPage.LIST
            reload(); msg(R.string.plan_feat_saved)
        } catch (e: PlanData.FieldError) { _error.value = e }
    }
    fun deleteFeature(id: String) = io {
        g.store.deletePlanFeature(id)
        _fdraft.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE
        reload(); msg(R.string.plan_feat_deleted)
    }

    /* ---------- Жоспар баптаулары ---------- */

    /** Баптауды өзгерту (тілі, масштабтар, қағаз) — бірден сақталады (desktop-тағыдай). */
    fun setPlan(changes: Map<String, JsonElement>) = io {
        val id = _markId.value ?: return@io
        val base = _plan.value ?: JsonObject(mapOf("mark_id" to JsonPrimitive(id)))
        try { _plan.value = g.store.savePlan(JsonObject(base + changes)) }
        catch (e: PlanData.FieldError) { msg(R.string.zone_err_generic, if (io.github.berikkkk.muragis.core.model.Lang.of(java.util.Locale.getDefault().language) == io.github.berikkkk.muragis.core.model.Lang.RU) e.ru else e.kk, error = true) }
    }
}
