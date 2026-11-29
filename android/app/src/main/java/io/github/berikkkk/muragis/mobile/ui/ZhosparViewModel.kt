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
enum class ZhosparPage { PICK, LIST, EDIT, FEAT, PTR, PLACES }

/** Картаны басқанда: тірек нүктесі, еркін контурдың төбесі, жағдаят белгісі, мұрттың төбесі, бағыттауыштың елді мекені. */
enum class ZhosparTap { NONE, REF, CONTOUR, FEAT, MUS, PTR }

/**
 * Бағыттауыштың өңделіп жатқан күйі (desktop-тағы openPtrDialog → collect): елді мекеннің нүктесі, «Өзге нысандардан»
 * таңдалса — оның id-і; жазуы екі тілде ([nameMan] — қолмен өзгертілді, елді мекен ауысса да сақталады); бастапқы нүкте
 * (бос — ескерткіштің негізгі координатасы); азимут пен қашықтық (км) қолмен — бос жол — автоматты.
 */
data class PtrDraft(val lat: Double?, val lon: Double?, val placeId: String, val name: String, val nameRu: String, val nameMan: Boolean,
                    val from: String, val az: String, val distKm: String, @StringRes val err: Int? = null, val errField: String = "")

/**
 * «Жоспар» модулі (Android планшеті; телефонда көрсетілмейді): ескерткіштің құрамындағы нысандар (қорған, кесене,
 * құлпытас т.б.) — тіркеу, өлшемдер, контур, картада көрсету; жоспар баптаулары. Тексеріс пен пішім — core/plan/PlanData
 * (жұмыс үстеліндегі main/plans.js көшірмесі), сақтау — LocalStore (plan_objects, plans). Жағдаят белгілері (жол, ЭБЖ,
 * горизонталь…), мұрттар, елді мекенге бағыттауыш, жоспардағы «Өзге нысандар» — desktop-тағыдай өңделеді.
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
    private val _mark = MutableStateFlow<Monument?>(null); val mark: StateFlow<Monument?> = _mark
    private val _places = MutableStateFlow<List<io.github.berikkkk.muragis.core.model.Place>>(emptyList()); val places: StateFlow<List<io.github.berikkkk.muragis.core.model.Place>> = _places
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8); val messages = _messages.asSharedFlow()
    private val _focus = MutableSharedFlow<Bounds>(extraBufferCapacity = 2); val focus = _focus.asSharedFlow()

    private fun msg(@StringRes r: Int, vararg a: Any, error: Boolean = false) { _messages.tryEmit(UiMessage(r, a.toList(), error)) }
    private fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        try { block() } catch (e: Exception) { msg(R.string.zone_err_generic, e.message ?: e.javaClass.simpleName, error = true) }
    }

    private fun reload() = io {
        val id = _markId.value
        _counts.value = g.store.planObjects().groupingBy { PlanData.s(it, "mark_id") }.eachCount()
        _places.value = g.store.places()
        if (id == null) { _objects.value = emptyList(); _plan.value = null; _features.value = emptyList(); _mark.value = null; return@io }
        _mark.value = g.store.monument(id)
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

    fun cancelEdit() { _mus.value = emptyList(); _draft.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE; _error.value = null }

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

    fun setTap(t: ZhosparTap) { if (t != ZhosparTap.MUS) _mus.value = emptyList(); _tap.value = t }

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
            ZhosparTap.MUS -> _mus.value = _mus.value + p
            ZhosparTap.PTR -> { ptrSetPoint(p.lat, p.lon, null); _tap.value = ZhosparTap.NONE }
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
        // Сызылып жатқан мұрт (≥ 2 төбе) — нысанмен бірге сақталады
        if (_tap.value == ZhosparTap.MUS && _mus.value.size >= 2) finishMus()
        val d = _draft.value ?: return@io
        try {
            val rec = g.store.savePlanObject(d)
            refreshPtrSnapshot(rec)
            _draft.value = null; _error.value = null; _tap.value = ZhosparTap.NONE; _mus.value = emptyList()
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

    /* ---------- Мұрттар (мұртты қорғанның тас жалдары; desktop: startMode mus → finishMus) ---------- */
    private val _mus = MutableStateFlow<List<LatLon>>(emptyList()); val mus: StateFlow<List<LatLon>> = _mus
    fun musLines(o: JsonObject): List<List<LatLon>> = (o["mus"] as? JsonArray)?.mapNotNull { ln ->
        (ln as? JsonArray)?.mapNotNull { e -> (e as? JsonArray)?.let { a -> val x = PlanData.n(JsonObject(mapOf("v" to a[0])), "v"); val y = PlanData.n(JsonObject(mapOf("v" to a[1])), "v"); if (x != null && y != null) LatLon(x, y) else null } }
    } ?: emptyList()
    fun undoMus() { _mus.value = _mus.value.dropLast(1) }
    /** Сызылған мұртты нысанға қосу (кемінде екі бөлек төбе). Нысанмен бірге «Сақтау» басылғанда сақталады. */
    fun finishMus() {
        val pts = _mus.value.filterIndexed { i, q -> i == 0 || q != _mus.value[i - 1] }
        if (pts.size < 2) { msg(R.string.plan_mus_min, error = true); return }
        val cur = (_draft.value?.get("mus") as? JsonArray) ?: JsonArray(emptyList())
        set("mus", JsonArray(cur + ptsJson(pts)))
        _mus.value = emptyList(); _tap.value = ZhosparTap.NONE
    }
    fun clearMus() { _mus.value = emptyList(); if (_tap.value == ZhosparTap.MUS) _tap.value = ZhosparTap.NONE; set("mus", JsonNull) }

    /* ---------- Елді мекенге бағыттауыш (desktop: openPtrDialog) ---------- */
    private val _ptr = MutableStateFlow<PtrDraft?>(null); val ptr: StateFlow<PtrDraft?> = _ptr

    /** Бастапқы нүкте: таңдалған нысанның тірек нүктесі, болмаса ескерткіштің негізгі координатасы (desktop: originOf). */
    fun ptrOrigin(from: String): LatLon? = _objects.value.firstOrNull { from.isNotEmpty() && PlanData.s(it, "id") == from }?.let { point(it) }
        ?: _mark.value?.let { LatLon(it.lat, it.lon) }
    fun ptrAuto(d: PtrDraft): io.github.berikkkk.muragis.core.plan.PlanGeo.Inv? {
        val o = ptrOrigin(d.from) ?: return null
        return if (d.lat != null && d.lon != null) io.github.berikkkk.muragis.core.plan.PlanGeo.inverse(o.lat, o.lon, d.lat, d.lon) else null
    }
    private fun numStr(v: Double?, k: Int) = v?.let { java.math.BigDecimal(it).setScale(k, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() }.orEmpty()
    fun openPtr() {
        val p = _plan.value
        val pt = p?.get("ptr") as? JsonObject
        _ptr.value = PtrDraft(pt?.let { PlanData.n(it, "lat") }, pt?.let { PlanData.n(it, "lon") }, pt?.let { PlanData.s(it, "place_id") }.orEmpty(),
            p?.let { PlanData.s(it, "ptr_name") }.orEmpty(), p?.let { PlanData.s(it, "ptr_name_ru") }.orEmpty(), (p?.get("ptr_name_man") as? JsonPrimitive)?.content == "true",
            p?.let { PlanData.s(it, "ptr_from") }.orEmpty(), numStr(p?.let { PlanData.n(it, "ptr_az_man") }, 3), numStr(p?.let { PlanData.n(it, "ptr_dist_man") }?.div(1000), 3))
        _page.value = ZhosparPage.PTR; _tap.value = ZhosparTap.NONE
    }
    fun cancelPtr() { _ptr.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE }
    fun ptrEdit(f: (PtrDraft) -> PtrDraft) { _ptr.value = _ptr.value?.let { f(it).copy(err = null, errField = "") } }
    /** Елді мекенді таңдау: «Өзге нысандардан» ([place]) не картадағы кез келген нүкте. Жазу қолмен өзгертілмесе — атауы алынады. */
    fun ptrSetPoint(lat: Double, lon: Double, place: io.github.berikkkk.muragis.core.model.Place?) = ptrEdit { d ->
        val nd = d.copy(lat = lat, lon = lon, placeId = place?.id.orEmpty())
        if (d.nameMan) nd else nd.copy(name = place?.name?.kk.orEmpty(), nameRu = place?.name?.ru.orEmpty())
    }
    fun ptrPickPlace(id: String) { _places.value.firstOrNull { it.id == id }?.let { ptrSetPoint(it.lat, it.lon, it) }; _tap.value = ZhosparTap.NONE }
    fun ptrResetAuto() = ptrEdit { d ->
        val pl = _places.value.firstOrNull { it.id == d.placeId && d.placeId.isNotEmpty() }
        d.copy(az = "", distKm = "", nameMan = false, name = pl?.name?.kk ?: d.name, nameRu = pl?.name?.ru ?: d.nameRu)
    }
    private fun parseNum(s: String): Double? = s.trim().replace(',', '.').replace(" ", "").let { if (it.isEmpty()) null else it.toDoubleOrNull() ?: Double.NaN }
    fun savePtr() = io {
        val d = _ptr.value ?: return@io
        val err = { r: Int, f: String -> _ptr.value = d.copy(err = r, errField = f) }
        if (d.lat == null || d.lon == null) return@io err(R.string.plan_ptr_err_place, "ptr")
        val az = parseNum(d.az); val dk = parseNum(d.distKm)
        if (az != null && az.isNaN()) return@io err(R.string.plan_ptr_err_az, "az")
        if (dk != null && (dk.isNaN() || dk < 0)) return@io err(R.string.plan_ptr_err_dist, "dist")
        if (d.name.isBlank() && d.nameRu.isBlank()) return@io err(R.string.plan_ptr_err_name, "name")
        val o = ptrOrigin(d.from) ?: return@io
        val r = io.github.berikkkk.muragis.core.plan.PlanGeo.inverse(o.lat, o.lon, d.lat, d.lon)
        val ch = mapOf(
            "ptr" to JsonObject(mapOf("lat" to PlanData.jnum(d.lat), "lon" to PlanData.jnum(d.lon), "place_id" to JsonPrimitive(d.placeId))),
            "ptr_name" to JsonPrimitive(d.name), "ptr_name_ru" to JsonPrimitive(d.nameRu), "ptr_name_man" to JsonPrimitive(d.nameMan), "ptr_from" to JsonPrimitive(d.from),
            "ptr_az_man" to (az?.let { PlanData.jnum(it) } ?: JsonNull), "ptr_dist_man" to (dk?.let { PlanData.jnum(it * 1000) } ?: JsonNull),
            "ptr_o_lat" to PlanData.jnum(o.lat), "ptr_o_lon" to PlanData.jnum(o.lon), "ptr_az" to PlanData.jnum(r.az), "ptr_dist" to PlanData.jnum(r.dist))
        if (writePlan(ch)) { _ptr.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE; msg(R.string.plan_ptr_saved) }
    }
    fun deletePtr() = io {
        val ch = mapOf("ptr" to JsonNull, "ptr_name" to JsonPrimitive(""), "ptr_name_ru" to JsonPrimitive(""), "ptr_name_man" to JsonPrimitive(false), "ptr_from" to JsonPrimitive(""),
            "ptr_az_man" to JsonNull, "ptr_dist_man" to JsonNull, "ptr_az" to JsonNull, "ptr_dist" to JsonNull)
        if (writePlan(ch)) { _ptr.value = null; _page.value = ZhosparPage.LIST; _tap.value = ZhosparTap.NONE; msg(R.string.plan_ptr_deleted) }
    }
    /** Нысан жылжығанда бағыттауыштың есептелген мәндері жаңарады; қолмен түзетілгендері өзгермейді (desktop: refreshPtrSnapshot). */
    private fun refreshPtrSnapshot(obj: JsonObject) {
        val markId = _markId.value ?: return
        val p = g.store.planFor(markId) ?: return
        val pt = p["ptr"] as? JsonObject ?: return
        if (PlanData.s(p, "ptr_from") != PlanData.s(obj, "id")) return
        val lat = PlanData.n(pt, "lat") ?: return; val lon = PlanData.n(pt, "lon") ?: return
        val o = point(obj) ?: return
        val r = io.github.berikkkk.muragis.core.plan.PlanGeo.inverse(o.lat, o.lon, lat, lon)
        if (kotlin.math.abs((PlanData.n(p, "ptr_dist") ?: -1.0) - r.dist) < 0.01 && kotlin.math.abs((PlanData.n(p, "ptr_az") ?: -1.0) - r.az) < 1e-6) return
        runCatching { _plan.value = g.store.savePlan(JsonObject(p + mapOf("ptr_o_lat" to PlanData.jnum(o.lat), "ptr_o_lon" to PlanData.jnum(o.lon), "ptr_az" to PlanData.jnum(r.az), "ptr_dist" to PlanData.jnum(r.dist)))) }
    }

    /* ---------- Жоспарға қосылған «Өзге нысандар» (plans.places — id-лер, көшірме емес) ---------- */
    fun planPlaceIds(): List<String> = (_plan.value?.get("places") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
    fun openPlaces() { _page.value = ZhosparPage.PLACES; _tap.value = ZhosparTap.NONE; reload() }
    fun savePlaces(ids: List<String>) = io {
        if (writePlan(mapOf("places" to JsonArray(ids.map { JsonPrimitive(it) })))) { _page.value = ZhosparPage.LIST; msg(R.string.plan_places_saved, ids.size) }
    }

    /** Жоспар баптауларын сақтау (ағымдағы жазбаға [changes] қосылады). Қате болса — хабар, false. */
    private fun writePlan(changes: Map<String, JsonElement>): Boolean {
        val id = _markId.value ?: return false
        val base = g.store.planFor(id) ?: JsonObject(mapOf("mark_id" to JsonPrimitive(id)))
        return try { _plan.value = g.store.savePlan(JsonObject(base + changes)); true }
        catch (e: PlanData.FieldError) { msg(R.string.zone_err_generic, if (io.github.berikkkk.muragis.core.model.Lang.of(java.util.Locale.getDefault().language) == io.github.berikkkk.muragis.core.model.Lang.RU) e.ru else e.kk, error = true); false }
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
