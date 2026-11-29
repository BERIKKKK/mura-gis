package io.github.berikkkk.muragis.mobile.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.berikkkk.muragis.core.model.Ids
import io.github.berikkkk.muragis.mobile.MuraApp
import io.github.berikkkk.muragis.mobile.R
import io.github.berikkkk.muragis.mobile.decree.DecreeEngine
import io.github.berikkkk.muragis.mobile.decree.DecreeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Жүктелген қаулы (тізім жолы). */
data class DecreeInfo(val id: String, val titleKk: String, val titleRu: String, val number: String, val date: String, val regNumber: String,
                      val edition: String, val rows: Int, val districts: Int, val loadedAt: String) {
    fun title(ru: Boolean) = (if (ru) titleRu.ifBlank { titleKk } else titleKk.ifBlank { titleRu }).ifBlank { "№ $number" }
}

/** Талдау нәтижесі — сақтау алдындағы тексеру терезесі. */
data class DecreeReview(
    val ready: List<JSONObject>,
    /** Оқылмаған файлдар мен жұпталмаған қаулылар (bridge.js кодтары). */
    val errors: List<JSONObject>,
    /** «Құжаттағы ескерткіш саны» өрістері: қаулы id → мән. */
    val expected: Map<String, String>,
    /** Сан сәйкес келмеген қаулылар (растау керек): (id, енгізілгені, оқылғаны). */
    val mismatch: List<Triple<String, Int, Int>> = emptyList(),
    val existing: Set<String> = emptySet(),
)

/** Сұраныс: белгі не қорғау аймағы терезесіндегі мәндер (mark.suggest / zone.suggest). */
data class DecreeQuery(val name: String = "", val nameRu: String = "", val district: String = "", val oblast: String = "", val lat: Double? = null, val lon: Double? = null)

/** Ұсыныс: ресми тізімнің жолы және толтырылатын өрістер (плагиндегідей: name, name_ru, period, period_ru, place, place_ru, type, category, district, oblast). */
data class DecreeSuggestion(val n: Int, val nameKk: String, val nameRu: String, val districtKk: String, val districtRu: String, val periodKk: String, val periodRu: String,
                            val number: String, val date: String, val d: Double?, val approx: Boolean, val village: String, val nameScore: Double,
                            val fields: Map<String, String>) {
    fun name(ru: Boolean) = if (ru) nameRu.ifBlank { nameKk } else nameKk.ifBlank { nameRu }
    fun district(ru: Boolean) = if (ru) districtRu.ifBlank { districtKk } else districtKk.ifBlank { districtRu }
    fun period(ru: Boolean) = if (ru) periodRu.ifBlank { periodKk } else periodKk.ifBlank { periodRu }
}

data class DecreeResult(val items: List<DecreeSuggestion>, val decrees: Int)

/**
 * Кіріктірілген «Атау сәйкестендіргіш» (decree-matcher плагинінің функционалы; тек планшет): қаулыны жүктеу, тексеру,
 * сақтау, өшіру және белгі / қорғау аймағы терезесіндегі ұсыныстар. Талдау — [DecreeEngine] (плагиннің өз JS коды).
 */
class DecreesViewModel(app: Application) : AndroidViewModel(app) {
    private val g = (app as MuraApp).graph
    private val store = DecreeStore(File(app.filesDir, "decrees"))
    private val engine by lazy { DecreeEngine(app) }
    /** Қозғалтқышқа жүктелген тізімнің нұсқасы (өзгерсе — қайта жүктеледі). */
    private var loadedVersion = -1
    private var version = 0
    private var placesAt = 0L

    private val _list = MutableStateFlow<List<DecreeInfo>>(emptyList()); val list: StateFlow<List<DecreeInfo>> = _list
    private val _open = MutableStateFlow(false); val open: StateFlow<Boolean> = _open
    private val _busy = MutableStateFlow<String?>(null); val busy: StateFlow<String?> = _busy
    private val _review = MutableStateFlow<DecreeReview?>(null); val review: StateFlow<DecreeReview?> = _review
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8); val messages = _messages.asSharedFlow()

    private fun msg(@StringRes r: Int, vararg a: Any, error: Boolean = false) { _messages.tryEmit(UiMessage(r, a.toList(), error)) }

    init { reload() }

    private fun reload() = viewModelScope.launch(Dispatchers.IO) { _list.value = store.index().map(::info); version++ }

    private fun info(o: JSONObject) = DecreeInfo(o.optString("id"), o.optString("title_kk"), o.optString("title_ru"), o.optString("number"),
        o.optString("date"), o.optString("regNumber"), o.optString("edition"), o.optInt("rows"), o.optInt("districts"), o.optString("loadedAt"))

    fun openManager() { _open.value = true; reload() }
    fun closeManager() { if (_busy.value == null) { _open.value = false; _review.value = null } }

    private fun displayName(uri: Uri): String = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    /** Таңдалған файлдарды талдау (кемінде 2: бір қаулының қазақша және орысша мәтіні). */
    fun loadFiles(uris: List<Uri>) = viewModelScope.launch {
        if (uris.size < 2) { msg(R.string.dm_need_two, error = true); return@launch }
        _busy.value = getApplication<Application>().getString(R.string.dm_reading, uris.size)
        try {
            val files = withContext(Dispatchers.IO) {
                uris.map { u -> displayName(u) to (getApplication<Application>().contentResolver.openInputStream(u)?.use { it.readBytes() } ?: ByteArray(0)) }
            }
            if (files.any { it.second.size > 60 * 1024 * 1024 }) { msg(R.string.dm_too_big_file, error = true); return@launch }
            val r = engine.analyze(files)
            if (r.has("error")) { msg(R.string.zone_err_generic, r.optString("error"), error = true); return@launch }
            val ready = r.optJSONArray("ready").objects()
            val errors = r.optJSONArray("errors").objects()
            val existing = withContext(Dispatchers.IO) { store.index().map { it.optString("id") }.toSet() }
            _review.value = DecreeReview(ready, errors, ready.associate { it.optString("id") to (it.optInt("expected").takeIf { n -> n > 0 }?.toString() ?: "") },
                existing = existing)
        } catch (e: Exception) {
            msg(R.string.zone_err_generic, e.message ?: e.javaClass.simpleName, error = true)
        } finally { _busy.value = null }
    }

    fun setExpected(id: String, v: String) { _review.value = _review.value?.let { it.copy(expected = it.expected + (id to v), mismatch = emptyList()) } }
    fun cancelReview() { _review.value = null }

    /** Сақтау: енгізілген сан оқылғанмен сәйкес келмесе — алдымен растау сұралады ([force] — «Бәрібір сақтау»). */
    fun saveReview(force: Boolean = false) = viewModelScope.launch {
        val rv = _review.value ?: return@launch
        if (!force) {
            val bad = rv.ready.mapNotNull { d ->
                val exp = Math.round(rv.expected[d.optString("id")].orEmpty().replace(',', '.').toDoubleOrNull() ?: 0.0).toInt()
                val got = d.optInt("count")
                if (exp > 0 && exp != got) Triple(d.optString("id"), exp, got) else null
            }
            if (bad.isNotEmpty()) { _review.value = rv.copy(mismatch = bad); return@launch }
        }
        withContext(Dispatchers.IO) { val now = Ids.now(); rv.ready.forEach { store.save(it, now) } }
        _review.value = null
        _list.value = withContext(Dispatchers.IO) { store.index().map(::info) }
        version++
        msg(R.string.dm_saved, rv.ready.joinToString("; ") { "№ " + it.optJSONObject("meta")?.optString("number").orEmpty() + " — " + it.optInt("count") })
    }

    fun delete(id: String) = viewModelScope.launch(Dispatchers.IO) { store.delete(id); _list.value = store.index().map(::info); version++; msg(R.string.dm_deleted) }
    fun deleteAll() = viewModelScope.launch(Dispatchers.IO) { store.deleteAll(); _list.value = emptyList(); version++; msg(R.string.dm_deleted_all) }

    /** Ұсыныстар (белгі не қорғау аймағы терезесі): қаулы жоқ болса — бос, қозғалтқыш іске қосылмайды. */
    suspend fun suggest(q: DecreeQuery): DecreeResult {
        if (_list.value.isEmpty()) return DecreeResult(emptyList(), 0)
        return try {
            if (loadedVersion != version) {
                val recs = withContext(Dispatchers.IO) { store.records() }
                engine.load(recs); loadedVersion = version
            }
            if (System.currentTimeMillis() - placesAt > 60_000) {
                val ps = withContext(Dispatchers.IO) { g.store.places() }
                engine.setPlaces(JSONArray().apply { ps.forEach { p -> put(JSONObject().put("name", p.name.kk).put("name_ru", p.name.ru).put("lat", p.lat).put("lon", p.lon)) } })
                placesAt = System.currentTimeMillis()
            }
            val o = JSONObject().put("name", q.name).put("name_ru", q.nameRu).put("district", q.district).put("oblast", q.oblast)
            if (q.lat != null && q.lon != null) o.put("lat", q.lat).put("lon", q.lon)
            val r = engine.suggest(o)
            DecreeResult(r.optJSONArray("items").objects().map(::suggestion), r.optInt("decrees"))
        } catch (e: Exception) { DecreeResult(emptyList(), _list.value.size) }
    }

    /** main.js → suggest: толтырылатын өрістер. */
    private fun suggestion(x: JSONObject): DecreeSuggestion {
        val r = x.getJSONObject("row"); val m = x.optJSONObject("meta") ?: JSONObject()
        fun s(k: String) = r.optString(k).let { if (it == "null") "" else it }
        val fields = linkedMapOf("name" to s("name_kk"), "name_ru" to s("name_ru"), "period" to s("period_kk"), "period_ru" to s("period_ru"),
            "place" to s("place_kk"), "place_ru" to s("place_ru"))
        if (s("type").isNotEmpty()) fields["type"] = s("type")
        if (m.optString("category").isNotEmpty()) fields["category"] = m.optString("category")
        if (s("district_kk").isNotEmpty()) fields["district"] = s("district_kk")
        if (s("district_ru").isNotEmpty()) fields["district_ru"] = s("district_ru")
        if (m.optString("oblast").isNotEmpty()) fields["oblast"] = m.optString("oblast")
        return DecreeSuggestion(r.optInt("n"), s("name_kk"), s("name_ru"), s("district_kk"), s("district_ru"), s("period_kk"), s("period_ru"),
            m.optString("number"), m.optString("date"), x.optDouble("d").takeIf { !it.isNaN() && !x.isNull("d") }, x.optBoolean("approx"), x.optString("village"),
            x.optDouble("nameScore", 0.0), fields)
    }

    override fun onCleared() { runCatching { engine.release() } }

    companion object {
        fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
        /** «2020-08-18» → «18.08.2020». */
        fun fmtDate(s: String) = if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s)) s.substring(8, 10) + "." + s.substring(5, 7) + "." + s.substring(0, 4) else s
    }
}
