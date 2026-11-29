package io.github.berikkkk.muragis.mobile.decree

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Жүктелген қаулылардың тізімдері — плагиндегі mura.storage пішімі: `index.json` ([{ id, title_kk, title_ru, number, date, regNumber,
 * regDate, edition, category, oblast, rows, districts, files, loadedAt }]) және әр қаулыға `d_<id>.json` ({ id, meta, rows }).
 * Файлдың өзі сақталмайды — тек тізім. Жобадан бөлек (қолданбаның ішкі қалтасында), «Өшіру» толық жояды.
 */
class DecreeStore(private val dir: File) {
    init { dir.mkdirs() }

    private fun safe(id: String) = id.replace(Regex("[^\\w.-]"), "_").take(60)
    private fun recFile(id: String) = File(dir, "d_" + safe(id) + ".json")
    private val indexFile get() = File(dir, "index.json")

    /** .tmp → rename (алдыңғы күйі бүлінбейді). */
    private fun write(f: File, text: String) {
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun index(): List<JSONObject> = runCatching {
        val a = JSONArray(indexFile.readText())
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }.getOrDefault(emptyList())

    /** Іздеуге: барлық сақталған жазба. */
    fun records(): JSONArray = JSONArray().apply {
        for (d in index()) runCatching { put(JSONObject(recFile(d.getString("id")).readText())) }
    }

    /** analyze() нәтижесіндегі бір қаулыны сақтау (бар болса — ауыстырылады). */
    fun save(ready: JSONObject, now: String) {
        val id = ready.getString("id")
        write(recFile(id), ready.getJSONObject("rec").toString())
        val entry = JSONObject(ready.getJSONObject("index").toString()).put("loadedAt", now)
        val list = index().filter { it.optString("id") != id } + entry
        write(indexFile, JSONArray(list).toString())
    }

    fun delete(id: String) {
        recFile(id).delete()
        write(indexFile, JSONArray(index().filter { it.optString("id") != id }).toString())
    }

    fun deleteAll() {
        for (d in index()) recFile(d.optString("id")).delete()
        write(indexFile, "[]")
    }
}
