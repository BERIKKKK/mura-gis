package io.github.berikkkk.muragis.core.plan

import io.github.berikkkk.muragis.core.model.Ids
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.truncate

/**
 * «Жоспар» деректері — жұмыс үстеліндегі `main/plans.js` (cleanObject, cleanMus, cleanPlan, cleanExpl, cleanPaper) және
 * `main/plan-geom.js` (plane, ellipse, rect, ring) **дәл көшірмесі**. Жазбалар жұмыс үстеліндегі JSON пішімінде сақталады
 * (белгісіз кілттер жоғалмайды); кросс-тест: `PlanDataTest` ↔ `desktop-compat.mjs plan-clean`.
 *
 * Нысан (plan_objects): ескерткіштің құрамындағы қорған, кесене, құлпытас т.б. — `mark_id` арқылы ескерткішке байланады.
 * Жоспар (plans): бір ескерткішке бір жазба — тілі, масштабтары, қағазы, экспликация, елді мекенге бағыттауыш.
 * Жағдаят белгілері (plan_features): планшетте әзірге тек сақталады (desktop-та өңделеді).
 */
object PlanData {
    val KINDS = listOf("kurgan", "other", "kesene", "sagana", "korshau", "koitas", "kulpytas", "sandyktas", "ushtas", "bestas")
    val SHAPES = listOf("", "circle", "ellipse", "free", "rect")
    val MATERIALS = listOf("brick_fired", "brick_raw", "stone")
    val KTYPES = listOf("earth", "stone", "earth_stone", "krepida", "fenced", "ditch")
    val SUBTYPES = listOf("block", "classic", "fert", "anthropo", "unique")
    val STATES = listOf("good", "fair", "poor", "emergency")
    val SURFACES = listOf("stones", "pit")
    val EXPL_COLS = listOf("material", "size", "state", "note")
    /** Жағдаят белгілерінің түрлері → геометриясы (main/plans.js FEAT_KINDS): point, line, text, area. */
    val FEAT_KINDS = mapOf("tree" to "point", "trig" to "point", "tower" to "point", "point" to "point", "height" to "point", "road" to "line", "track" to "line",
        "power" to "line", "contour" to "line", "line" to "line", "text" to "text", "path" to "line", "fence" to "line", "ditch" to "line", "river" to "line",
        "ravine" to "line", "arable" to "area", "forest" to "area", "shrub" to "area", "swamp" to "area", "water" to "area", "sand" to "area", "area" to "area")
    /** Бағандардағы сандық өрістер (main/gpkg.js PLAN_NUM). */
    val PLAN_NUM = setOf("value", "rot", "height", "diam", "ax_a", "ax_b", "ax_az", "scale_general", "scale_detail", "ptr_az", "ptr_dist", "ptr_az_man", "ptr_dist_man")
    val PAPER_SIZES = listOf("A5", "A4", "A3", "A2", "A1", "A0")
    private val LIMITS = linkedMapOf("name" to 200, "name_ru" to 200, "note" to 3000, "note_ru" to 3000)
    const val MAX_PTS = 2000
    const val MAX_MUS = 8

    /* ---------- Анықтамалықтардың атаулары (src/plan/sheet.js-тегідей; кодтар — жоғарыда) ---------- */
    data class Label(val v: String, val kk: String, val ru: String) { fun of(ru: Boolean) = if (ru) this.ru else kk }
    val KIND_LABELS = listOf(Label("kurgan", "Қорған", "Курган"), Label("kesene", "Кесене", "Мавзолей"), Label("sagana", "Сағана там", "Саганатам"),
        Label("korshau", "Қоршау", "Ограда"), Label("kulpytas", "Құлпытас", "Кулпытас"), Label("koitas", "Қойтас", "Койтас"), Label("sandyktas", "Сандықтас", "Сандыктас"),
        Label("ushtas", "Үштас", "Уштас"), Label("bestas", "Бестас", "Бестас"), Label("other", "Басқа нысан", "Иной объект"))
    val MATERIAL_LABELS = listOf(Label("", "—", "—"), Label("brick_fired", "Күйдірілген кірпіш", "Жжёный кирпич"), Label("brick_raw", "Шикі кірпіш", "Сырцовый кирпич"), Label("stone", "Табиғи тас", "Природный камень"))
    val KTYPE_LABELS = listOf(Label("", "—", "—"), Label("earth", "Жер (топырақ) қорған", "Земляной курган"), Label("stone", "Тас қорған", "Каменный курган"),
        Label("earth_stone", "Топырақ-тасты (аралас) қорған", "Земляно-каменный курган"), Label("krepida", "Етегі тас белдеулі қорған", "Курган с каменной обкладкой (крепидой)"),
        Label("fenced", "Қоршаулы қорған", "Курган с оградой"), Label("ditch", "Орлы (ровикті) қорған", "Курган с ровиком"))
    val SUBTYPE_LABELS = listOf(Label("", "—", "—"), Label("block", "аз өңделген блок", "слабообработанный блок"), Label("classic", "классикалық", "классический"),
        Label("fert", "стелоферт", "стелоферт"), Label("anthropo", "антропоморфты", "антропоморфный"), Label("unique", "бірегей", "уникум"))
    val STATE_LABELS = listOf(Label("", "—", "—"), Label("good", "жақсы", "хорошее"), Label("fair", "қанағаттанарлық", "удовлетворительное"),
        Label("poor", "қанағаттанарлықсыз", "неудовлетворительное"), Label("emergency", "авариялық", "аварийное"))
    val SURFACE_LABELS = listOf(Label("stones", "Тас үйінді", "Каменная наброска"), Label("pit", "Ойық (тонау шұңқыры)", "Западина (грабительская воронка)"))
    val FEAT_LABELS = listOf(Label("tree", "Жеке ағаш", "Отдельное дерево"), Label("trig", "Геодезиялық пункт", "Пункт геодезической сети"),
        Label("tower", "Мұнара (байланыс)", "Вышка (связи)"), Label("point", "Басқа бағдар", "Иной ориентир"), Label("height", "Биіктік белгісі", "Отметка высоты"),
        Label("road", "Асфальт жол", "Автодорога с покрытием"), Label("track", "Дала жолы", "Грунтовая дорога"), Label("power", "Электр беру желісі (ЭБЖ)", "Линия электропередачи (ЛЭП)"),
        Label("contour", "Горизонталь", "Горизонталь"), Label("line", "Басқа сызық", "Иная линия"), Label("text", "Жазу", "Надпись"),
        Label("path", "Соқпақ", "Тропа"), Label("fence", "Қоршау, шарбақ", "Ограждение"), Label("ditch", "Арық, канал", "Канава, канал"), Label("river", "Өзен, жылға", "Река, ручей"),
        Label("ravine", "Жыра", "Овраг"), Label("arable", "Егістік", "Пашня"), Label("forest", "Орман, тоғай", "Лес, роща"), Label("shrub", "Бұта", "Кустарник"),
        Label("swamp", "Батпақ", "Болото"), Label("water", "Су айдыны", "Водоём"), Label("sand", "Құм", "Пески"), Label("area", "Басқа аудан", "Иной участок"))
    val SHAPE_LABELS = listOf(Label("", "Тек нүкте", "Только точка"), Label("circle", "Шеңбер", "Круг"), Label("ellipse", "Эллипс", "Эллипс"),
        Label("rect", "Тіктөртбұрыш", "Прямоугольник"), Label("free", "Еркін контур", "Свободный контур"))
    fun label(list: List<Label>, v: String, ru: Boolean) = (list.firstOrNull { it.v == v } ?: list.first()).of(ru)

    /** Нөмір бойынша рет (cmpNum: сандар сан ретінде). */
    val byNum: Comparator<JsonObject> = Comparator { a, b -> io.github.berikkkk.muragis.core.model.Sorting.compareText(s(a, "num"), s(b, "num")) }

    /** Өріс қатесі: [field] — қате өріс, [kk] / [ru] — хабар (жұмыс үстеліндегімен бірдей). */
    class FieldError(val field: String, val kk: String, val ru: String) : IllegalArgumentException(kk)

    /* ---------- JavaScript мәндерімен бірдей әрекет ---------- */
    private fun str(e: JsonElement?): String = when (e) { null, is JsonNull -> ""; is JsonPrimitive -> e.content; else -> e.toString() }
    private fun cut(e: JsonElement?, n: Int): String { val t = str(e).trim(); return if (t.codePointCount(0, t.length) <= n) t else t.substring(0, t.offsetByCodePoints(0, n)) }
    /** num(): бос — null; әйтпесе Number(...) (NaN болуы мүмкін). */
    internal fun num(e: JsonElement?): Double? {
        if (e == null || e is JsonNull) return null
        if (e is JsonPrimitive && !e.isString) return e.doubleOrNull ?: Double.NaN      // Number(String(true)) — NaN
        val s = str(e)
        if (s.trim().isEmpty()) return null
        return s.replaceFirst(',', '.').trim().let { t -> if (t.isEmpty()) 0.0 else t.toDoubleOrNull() ?: Double.NaN }
    }
    /** JS унарлы `+x`: жол — үтірсіз Number (бос — 0), null — 0, true/false — 1/0, массив/нысан — NaN. */
    private fun plus(e: JsonElement?): Double = when (e) {
        null, is JsonNull -> 0.0
        is JsonPrimitive -> if (e.isString) e.content.trim().let { if (it.isEmpty()) 0.0 else it.toDoubleOrNull() ?: Double.NaN }
            else e.doubleOrNull ?: e.booleanOrNull?.let { if (it) 1.0 else 0.0 } ?: Double.NaN
        else -> Double.NaN
    }
    /** JS шындық мәні (!!v). */
    private fun truthy(e: JsonElement?): Boolean = when (e) {
        null, is JsonNull -> false
        is JsonPrimitive -> if (e.isString) e.content.isNotEmpty() else e.booleanOrNull ?: (e.doubleOrNull?.let { it != 0.0 && !it.isNaN() } ?: true)
        else -> true
    }
    private fun jsRound(x: Double) = kotlin.math.floor(x + 0.5)
    private fun r8(v: Double) = jsRound(v * 1e8) / 1e8
    private fun r3(v: Double) = jsRound(v * 1000) / 1000
    private fun normAz(v: Double) = ((v % 360) + 360) % 360
    /** JS саны → JSON (бүтін болса — бүтін, «40», әйтпесе «12.5»). */
    fun jnum(v: Double): JsonPrimitive = if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 9e15) JsonPrimitive(v.toLong()) else JsonPrimitive(v)
    private fun jnumOrNull(v: Double?): JsonElement = if (v == null) JsonNull else jnum(v)
    private fun oneOf(list: List<String>, e: JsonElement?) = str(e).let { if (it in list) it else "" }
    private val ID = Regex("^[0-9a-f]{16}$")
    private fun pair(e: JsonElement?, lim: Double = 300.0): JsonElement {
        val a = e as? JsonArray ?: return JsonNull
        if (a.size != 2) return JsonNull
        val v = a.map(::plus)
        if (v.any { !it.isFinite() }) return JsonNull
        return buildJsonArray { v.forEach { x -> add(jnum(max(-lim, min(lim, jsRound(x * 10) / 10)))) } }
    }

    /* ======================= Геометрия (plan-geom.js) ======================= */
    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private val E2 = F * (2 - F)
    private const val DEG = PI / 180
    const val SEG = 72

    /** Орталық маңындағы метрлік жазықтық: x — шығысқа, y — солтүстікке, метр (WGS 84 эллипсоидының қисықтық радиустары). */
    class Plane(private val lat0: Double, private val lon0: Double) {
        private val kx: Double; private val ky: Double
        init {
            val s = sin(lat0 * DEG); val w = 1 - E2 * s * s
            val m = A * (1 - E2) / w.pow(1.5); val n = A / sqrt(w)
            kx = n * cos(lat0 * DEG) * DEG; ky = m * DEG
        }
        fun fwd(lat: Double, lon: Double) = doubleArrayOf((lon - lon0) * kx, (lat - lat0) * ky)
        fun inv(x: Double, y: Double) = doubleArrayOf(lat0 + y / ky, lon0 + x / kx)
    }

    /** Эллипс төбелері [[lat, lon]…]: a, b — толық осьтер, az — үлкен осьтің азимуты. */
    fun ellipse(lat: Double, lon: Double, a: Double, b: Double, az: Double = 0.0, n: Int = SEG): List<DoubleArray> {
        val p = Plane(lat, lon); val t = az * DEG
        return (0 until n).map { i ->
            val q = 2 * PI * i / n; val u = a / 2 * cos(q); val v = b / 2 * sin(q)
            p.inv(u * sin(t) + v * cos(t), u * cos(t) - v * sin(t))
        }
    }

    /** Тіктөртбұрыш төбелері: L — ұзындығы (az бағытында), W — ені, орталығы (lat, lon). */
    fun rect(lat: Double, lon: Double, l: Double, w: Double, az: Double = 0.0): List<DoubleArray> {
        val p = Plane(lat, lon); val t = az * DEG
        val u = doubleArrayOf(sin(t), cos(t)); val v = doubleArrayOf(cos(t), -sin(t))
        return listOf(1 to 1, 1 to -1, -1 to -1, -1 to 1).map { (a, b) -> p.inv(a * l / 2 * u[0] + b * w / 2 * v[0], a * l / 2 * u[1] + b * w / 2 * v[1]) }
    }

    private fun d(o: JsonObject, k: String) = num(o[k])

    /** Нысанның контуры [[lat, lon]…] (тұйықталмаған); контуры жоқ болса — null. */
    fun contour(o: JsonObject): List<DoubleArray>? {
        val lat = d(o, "lat") ?: Double.NaN; val lon = d(o, "lon") ?: Double.NaN
        val shape = str(o["shape"])
        val diam = d(o, "diam") ?: 0.0; val a = d(o, "ax_a") ?: 0.0; val b = d(o, "ax_b") ?: 0.0; val az = d(o, "ax_az") ?: 0.0
        return when {
            shape == "circle" && diam > 0 && lat.isFinite() -> ellipse(lat, lon, diam, diam)
            shape == "ellipse" && a > 0 && b > 0 && lat.isFinite() -> ellipse(lat, lon, a, b, if (az.isFinite()) az else 0.0)
            shape == "rect" && a > 0 && b > 0 && lat.isFinite() -> rect(lat, lon, a, b, if (az.isFinite()) az else 0.0)
            shape == "free" -> (o["pts"] as? JsonArray)?.takeIf { it.size >= 3 }?.map { p -> val q = p as JsonArray; doubleArrayOf(num(q[0]) ?: 0.0, num(q[1]) ?: 0.0) }
            else -> null
        }
    }

    /** GeoPackage сақинасы [[lon, lat]…, бірінші нүкте] (plan-geom.js → ring). */
    fun ring(o: JsonObject): List<DoubleArray>? = contour(o)?.map { doubleArrayOf(it[1], it[0]) }?.let { it + listOf(it[0]) }

    /** Тұйық сынық сызықтың өзімен қиылысуы. */
    fun selfIntersects(p: List<DoubleArray>): Boolean {
        val n = p.size
        fun cross(a: DoubleArray, b: DoubleArray, c: DoubleArray) = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
        fun hit(a: DoubleArray, b: DoubleArray, c: DoubleArray, dd: DoubleArray): Boolean {
            val d1 = cross(c, dd, a); val d2 = cross(c, dd, b); val d3 = cross(a, b, c); val d4 = cross(a, b, dd)
            return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
        }
        for (i in 0 until n) for (j in i + 1 until n) {
            if (j == i + 1 || (i == 0 && j == n - 1)) continue
            if (hit(p[i], p[(i + 1) % n], p[j], p[(j + 1) % n])) return true
        }
        return false
    }

    /* ======================= Нысан (cleanObject) ======================= */
    private fun ptsOf(e: JsonElement?): List<DoubleArray> = (e as? JsonArray ?: JsonArray(emptyList())).mapNotNull { p ->
        val a = p as? JsonArray
        val x = a?.getOrNull(0)?.let(::num); val y = a?.getOrNull(1)?.let(::num)
        if (x != null && y != null && x.isFinite() && y.isFinite() && kotlin.math.abs(x) <= 90 && kotlin.math.abs(y) <= 180) doubleArrayOf(r8(x), r8(y)) else null
    }
    private fun uniqOf(pts: List<DoubleArray>) = pts.filterIndexed { i, p -> i == 0 || p[0] != pts[i - 1][0] || p[1] != pts[i - 1][1] }.toMutableList()
    private fun ptsJson(p: List<DoubleArray>) = buildJsonArray { p.forEach { q -> add(buildJsonArray { add(jnum(q[0])); add(jnum(q[1])) }) } }

    fun cleanMus(e: JsonElement?): JsonElement {
        val raw = e as? JsonArray ?: return JsonNull
        if (raw.size > MAX_MUS) throw FieldError("mus", "Мұрт тым көп ($MAX_MUS-ден аспауы керек).", "Слишком много «усов» (не более $MAX_MUS).")
        val out = ArrayList<List<DoubleArray>>()
        for (ln in raw) {
            if (ln !is JsonArray) continue
            if (ln.size > MAX_PTS) throw FieldError("mus", "Мұрттың төбесі тым көп.", "Слишком много вершин «уса».")
            val u = uniqOf(ptsOf(ln))
            if (u.size >= 2) out += u
        }
        return if (out.isEmpty()) JsonNull else buildJsonArray { out.forEach { add(ptsJson(it)) } }
    }

    /** Нысанды тексеріп, қалыпқа келтіру (main/plans.js → cleanObject). Нәтиже — жұмыс үстеліндегі өрістер (id мен уақытсыз). */
    fun cleanObject(dd: JsonObject): JsonObject {
        val markId = str(dd["mark_id"])
        if (!ID.matches(markId)) throw FieldError("mark_id", "Ескерткіш таңдалмаған.", "Памятник не выбран.")
        val n = cut(dd["num"], 12)
        if (n.isEmpty()) throw FieldError("num", "Нысанның нөмірін енгізіңіз.", "Введите номер объекта.")
        val lat = num(dd["lat"]); val lon = num(dd["lon"])
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() || kotlin.math.abs(lat) > 90 || kotlin.math.abs(lon) > 180)
            throw FieldError("lat", "Тірек нүктесінің координатасы дұрыс емес.", "Неверная координата опорной точки.")
        val shape = str(dd["shape"]).let { if (it in SHAPES) it else "" }
        val kind = str(dd["kind"]).let { if (it in KINDS) it else "kurgan" }
        val f = LinkedHashMap<String, JsonElement>()
        f["mark_id"] = JsonPrimitive(markId); f["num"] = JsonPrimitive(n); f["kind"] = JsonPrimitive(kind); f["shape"] = JsonPrimitive(shape)
        f["lat"] = jnum(r8(lat)); f["lon"] = jnum(r8(lon))
        for ((k, max) in LIMITS) f[k] = JsonPrimitive(cut(dd[k], max))

        val height = num(dd["height"])
        if (height != null && (!height.isFinite() || height < 0)) throw FieldError("height", "Биіктік теріс болмауы керек.", "Высота не может быть отрицательной.")
        if (height != null && height > 500) throw FieldError("height", "Биіктік тым үлкен (500 м-ден аспауы керек).", "Слишком большая высота (не более 500 м).")
        f["height"] = jnumOrNull(height?.let(::r3))

        fun pos(k: String, kk: String, ru: String, req: Boolean): Double? {
            val v = num(dd[k])
            if (v == null) { if (req) throw FieldError(k, kk, ru); return null }
            if (!v.isFinite() || v <= 0) throw FieldError(k, kk, ru)
            if (v > 100000) throw FieldError(k, "Өлшем тым үлкен.", "Слишком большой размер.")
            return r3(v)
        }
        f["diam"] = jnumOrNull(pos("diam", "Диаметр нөлден үлкен болуы керек.", "Диаметр должен быть больше нуля.", shape == "circle"))
        val axial = shape == "ellipse" || shape == "rect"
        val axA = if (!axial) null else if (shape == "rect") pos("ax_a", "Ұзындығы нөлден үлкен болуы керек.", "Длина должна быть больше нуля.", true)
            else pos("ax_a", "Үлкен осьтің ұзындығы нөлден үлкен болуы керек.", "Длина большой оси должна быть больше нуля.", true)
        val axB = if (!axial) null else if (shape == "rect") pos("ax_b", "Ені нөлден үлкен болуы керек.", "Ширина должна быть больше нуля.", true)
            else pos("ax_b", "Кіші осьтің ұзындығы нөлден үлкен болуы керек.", "Длина малой оси должна быть больше нуля.", true)
        f["ax_a"] = jnumOrNull(axA); f["ax_b"] = jnumOrNull(axB)
        if (shape == "ellipse" && axB!! > axA!!) throw FieldError("ax_b", "Кіші ось үлкен осьтен ұзын болмауы керек.", "Малая ось не может быть длиннее большой.")
        val az = num(dd["ax_az"])
        if (axial && az != null && !az.isFinite()) throw FieldError("ax_az", "Азимут дұрыс емес.", "Неверный азимут.")
        f["ax_az"] = if (axial) jnum(r3(normAz(if (az == null || az == 0.0 || az.isNaN()) 0.0 else az))) else JsonNull

        f["pts"] = JsonNull; f["dim"] = JsonNull
        if (shape == "free") {
            val raw = dd["pts"] as? JsonArray ?: JsonArray(emptyList())
            if (raw.size > MAX_PTS) throw FieldError("pts", "Контурдың төбесі тым көп.", "Слишком много вершин контура.")
            val uniq = uniqOf(ptsOf(raw))
            if (uniq.size > 1 && uniq[0][0] == uniq.last()[0] && uniq[0][1] == uniq.last()[1]) uniq.removeAt(uniq.size - 1)
            if (uniq.map { it[0].toString() + "," + it[1] }.toSet().size < 3) throw FieldError("pts", "Еркін контурда кемінде үш бөлек төбе болуы керек.", "В свободном контуре должно быть не менее трёх различных вершин.")
            val p = Plane(uniq[0][0], uniq[0][1])
            if (selfIntersects(uniq.map { p.fwd(it[0], it[1]) })) throw FieldError("pts", "Контур өзімен қиылысады.", "Контур самопересекается.")
            f["pts"] = ptsJson(uniq)
            val dm = (dd["dim"] as? JsonArray)?.map { plus(it).let { x -> if (!x.isFinite()) -1 else truncate(x).toInt() } }
            if (dm != null && dm.size == 2 && dm.all { it >= 0 && it < uniq.size } && dm[0] != dm[1]) f["dim"] = buildJsonArray { dm.forEach { add(JsonPrimitive(it)) } }
        }
        val da = num(dd["dim_az"])
        f["dim_az"] = if (shape == "circle" && da != null && da.isFinite()) jnum(r3(normAz(da))) else JsonNull
        f["material"] = JsonPrimitive(oneOf(MATERIALS, dd["material"]))
        f["subtype"] = JsonPrimitive(if (kind == "kulpytas") oneOf(SUBTYPES, dd["subtype"]) else "")
        f["ktype"] = JsonPrimitive(if (kind == "kurgan") oneOf(KTYPES, dd["ktype"]) else "")
        f["state"] = JsonPrimitive(oneOf(STATES, dd["state"]))
        f["lbl"] = pair(dd["lbl"]); f["dimlbl"] = pair(dd["dimlbl"])
        val sf = if (kind == "kurgan" && dd["surface"] is JsonArray) (dd["surface"] as JsonArray).map { str(it) }.let { s -> SURFACES.filter { it in s } } else emptyList()
        f["surface"] = if (sf.isEmpty()) JsonNull else buildJsonArray { sf.forEach { add(JsonPrimitive(it)) } }
        f["mus"] = if (kind == "kurgan") cleanMus(dd["mus"]) else JsonNull
        val dug = dd["dug"]
        f["dug"] = if (kind == "kurgan" && (dug is JsonPrimitive && !dug.isString && (dug.booleanOrNull == true || dug.doubleOrNull == 1.0) || (dug is JsonPrimitive && dug.isString && dug.content == "true"))) JsonPrimitive(true) else JsonNull
        return JsonObject(f)
    }

    /* ======================= Жоспар (cleanPlan) ======================= */
    fun cleanExpl(e0: JsonElement?): JsonObject {
        val e = e0 as? JsonObject ?: JsonObject(emptyMap())
        fun lim(v: JsonElement?, a: Double, b: Double, def: Double): Double { val x = num(v); return if (x != null && x.isFinite() && x >= a && x <= b) jsRound(x * 10) / 10 else def }
        val seen = HashSet<String>()
        val cols = ArrayList<JsonObject>()
        for (c in (e["cols"] as? JsonArray) ?: JsonArray(emptyList())) {
            val co = c as? JsonObject
            val key = str(co?.get("key"))
            if (key !in EXPL_COLS || !seen.add(key)) continue
            val w = num(co!!["width"])
            val show = !(co["show"] is JsonPrimitive && (co["show"] as JsonPrimitive).booleanOrNull == false)
            cols += buildJsonObject { put("key", key); put("show", show); put("width", jnum(if (w != null && w.isFinite() && w >= 5 && w <= 180) jsRound(w * 10) / 10 else 0.0)) }
        }
        for (key in EXPL_COLS) if (key !in seen) cols += buildJsonObject { put("key", key); put("show", key != "state"); put("width", 0) }
        val row = num(e["row_h"])
        return buildJsonObject {
            put("cols", JsonArray(cols))
            put("row_h", jnum(if (row != null && row.isFinite() && row >= 4 && row <= 12) jsRound(row * 10) / 10 else 0.0))
            put("font", jnum(lim(e["font"], 2.5, 4.0, 2.8)))
            put("short", truthy(e["short"]))
            put("subtype", !(e["subtype"] is JsonPrimitive && (e["subtype"] as JsonPrimitive).booleanOrNull == false))
            put("place", if (str(e["place"]) == "separate") "separate" else "sheet")
            put("zone_h", jnum(lim(e["zone_h"], 40.0, 400.0, 70.0)))
        }
    }

    fun cleanPaper(p0: JsonElement?): JsonObject {
        val pp = p0 as? JsonObject ?: JsonObject(emptyMap())
        val orient = if (str(pp["orient"]) == "landscape") "landscape" else "portrait"
        if (str(pp["size"]) == "custom") {
            val w = num(pp["w"]); val h = num(pp["h"])
            fun ok(v: Double?) = v != null && v.isFinite() && v >= 100 && v <= 3000
            if (!ok(w) || !ok(h)) throw FieldError("paper", "Қағаздың ені мен биіктігі 100–3000 мм аралығында болуы керек.", "Ширина и высота листа должны быть от 100 до 3000 мм.")
            return buildJsonObject { put("size", "custom"); put("orient", orient); put("w", jnum(jsRound(w!!))); put("h", jnum(jsRound(h!!))) }
        }
        return buildJsonObject { put("size", str(pp["size"]).let { if (it in PAPER_SIZES) it else "A4" }); put("orient", orient) }
    }

    fun cleanPlan(dd: JsonObject): JsonObject {
        val markId = str(dd["mark_id"])
        if (!ID.matches(markId)) throw FieldError("mark_id", "Ескерткіш таңдалмаған.", "Памятник не выбран.")
        fun scale(v: JsonElement?): Double { val s = jsRound(num(v)?.takeIf { !it.isNaN() } ?: 0.0); return if (s >= 10 && s <= 100000) s else 0.0 }
        val f = LinkedHashMap<String, JsonElement>()
        f["mark_id"] = JsonPrimitive(markId); f["lang"] = JsonPrimitive(if (str(dd["lang"]) == "ru") "ru" else "kk")
        f["scale_general"] = jnum(scale(dd["scale_general"])); f["scale_detail"] = jnum(scale(dd["scale_detail"]))
        val ptr = dd["ptr"] as? JsonObject
        val plat = ptr?.let { num(it["lat"]) }; val plon = ptr?.let { num(it["lon"]) }
        if (ptr != null && (plat == null || plon == null || !plat.isFinite() || !plon.isFinite() || kotlin.math.abs(plat) > 90 || kotlin.math.abs(plon) > 180))
            throw FieldError("ptr", "Елді мекеннің координатасы дұрыс емес.", "Неверная координата населённого пункта.")
        f["ptr"] = if (ptr != null) buildJsonObject { put("lat", jnum(r8(plat!!))); put("lon", jnum(r8(plon!!))); put("place_id", str(ptr["place_id"]).let { if (ID.matches(it)) it else "" }) } else JsonNull
        f["ptr_name"] = JsonPrimitive(if (ptr != null) cut(dd["ptr_name"], 200) else "")
        f["ptr_name_ru"] = JsonPrimitive(if (ptr != null) cut(dd["ptr_name_ru"], 200) else "")
        f["ptr_name_man"] = JsonPrimitive(ptr != null && truthy(dd["ptr_name_man"]))
        f["ptr_from"] = JsonPrimitive(if (ptr != null && ID.matches(str(dd["ptr_from"]))) str(dd["ptr_from"]) else "")
        fun fin(v: JsonElement?): Double? = num(v)?.takeIf { it.isFinite() }
        f["ptr_o_lat"] = jnumOrNull(if (ptr != null) fin(dd["ptr_o_lat"]) else null)
        f["ptr_o_lon"] = jnumOrNull(if (ptr != null) fin(dd["ptr_o_lon"]) else null)
        f["ptr_az"] = jnumOrNull(if (ptr != null) fin(dd["ptr_az"])?.let { r8(normAz(it)) } else null)
        f["ptr_dist"] = jnumOrNull(if (ptr != null) fin(dd["ptr_dist"])?.takeIf { it >= 0 } else null)
        val azm = if (ptr != null) num(dd["ptr_az_man"]) else null
        if (azm != null && !azm.isFinite()) throw FieldError("ptr_az_man", "Азимут дұрыс емес.", "Неверный азимут.")
        f["ptr_az_man"] = jnumOrNull(azm?.let { r3(normAz(it)) })
        val dm = if (ptr != null) num(dd["ptr_dist_man"]) else null
        if (dm != null && (!dm.isFinite() || dm < 0)) throw FieldError("ptr_dist_man", "Қашықтық теріс болмауы керек.", "Расстояние не может быть отрицательным.")
        f["ptr_dist_man"] = jnumOrNull(dm)
        f["expl"] = cleanExpl(dd["expl"])
        f["paper"] = cleanPaper(dd["paper"])
        val places = ((dd["places"] as? JsonArray) ?: JsonArray(emptyList())).map { str(it) }.filter { ID.matches(it) }.distinct().take(500)
        f["places"] = buildJsonArray { places.forEach { add(JsonPrimitive(it)) } }
        val pl = dd["place_lbl"] as? JsonObject ?: JsonObject(emptyMap())
        f["place_lbl"] = buildJsonObject { for (id in places) { val v = pair(pl[id]); if (v !is JsonNull) put(id, v) } }
        return JsonObject(f)
    }

    /* ======================= Жағдаят белгісі (cleanFeature) ======================= */
    fun cleanFeature(dd: JsonObject): JsonObject {
        val markId = str(dd["mark_id"])
        if (!ID.matches(markId)) throw FieldError("mark_id", "Ескерткіш таңдалмаған.", "Памятник не выбран.")
        val kind = str(dd["kind"])
        val cat = FEAT_KINDS[kind] ?: throw FieldError("kind", "Белгінің түрі белгісіз.", "Неизвестный тип знака.")
        val f = LinkedHashMap<String, JsonElement>()
        f["mark_id"] = JsonPrimitive(markId); f["kind"] = JsonPrimitive(kind); f["name"] = JsonPrimitive(cut(dd["name"], 200)); f["name_ru"] = JsonPrimitive(cut(dd["name_ru"], 200))
        val value = num(dd["value"])
        if (value != null && (!value.isFinite() || kotlin.math.abs(value) > 100000)) throw FieldError("value", "Мәні дұрыс емес.", "Неверное значение.")
        if (kind == "height" && value == null) throw FieldError("value", "Биіктік белгісінің мәнін енгізіңіз.", "Введите значение отметки высоты.")
        f["value"] = jnumOrNull(value?.let(::r3))
        if (kind == "text" && str(f["name"]).isEmpty() && str(f["name_ru"]).isEmpty()) throw FieldError("name", "Жазудың мәтінін енгізіңіз.", "Введите текст надписи.")
        f["lat"] = JsonNull; f["lon"] = JsonNull; f["pts"] = JsonNull
        if (cat == "line" || cat == "area") {
            val raw = dd["pts"] as? JsonArray ?: JsonArray(emptyList())
            if (raw.size > MAX_PTS) throw FieldError("pts", "Төбелері тым көп.", "Слишком много вершин.")
            val uniq = uniqOf(ptsOf(raw))
            if (cat == "line") {
                if (uniq.size < 2) throw FieldError("pts", "Сызықта кемінде екі бөлек төбе болуы керек.", "В линии должно быть не менее двух различных вершин.")
            } else {
                if (uniq.size > 1 && uniq[0][0] == uniq.last()[0] && uniq[0][1] == uniq.last()[1]) uniq.removeAt(uniq.size - 1)
                if (uniq.map { it[0].toString() + "," + it[1] }.toSet().size < 3) throw FieldError("pts", "Ауданда кемінде үш бөлек төбе болуы керек.", "В участке должно быть не менее трёх различных вершин.")
                val p = Plane(uniq[0][0], uniq[0][1])
                if (selfIntersects(uniq.map { p.fwd(it[0], it[1]) })) throw FieldError("pts", "Аудан контуры өзімен қиылысады.", "Контур участка самопересекается.")
            }
            f["pts"] = ptsJson(uniq)
        } else {
            val lat = num(dd["lat"]); val lon = num(dd["lon"])
            if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite() || kotlin.math.abs(lat) > 90 || kotlin.math.abs(lon) > 180)
                throw FieldError("lat", "Белгінің координатасы дұрыс емес.", "Неверная координата знака.")
            f["lat"] = jnum(r8(lat)); f["lon"] = jnum(r8(lon))
        }
        val rot = num(dd["rot"])
        if (cat == "text" && rot != null && !rot.isFinite()) throw FieldError("rot", "Бұрыш дұрыс емес.", "Неверный угол.")
        f["rot"] = if (cat == "text") jnum(r3((((((rot?.takeIf { it != 0.0 } ?: 0.0) + 180) % 360) + 360) % 360) - 180)) else JsonNull
        f["lbl"] = pair(dd["lbl"])
        f["src"] = JsonPrimitive(str(dd["src"]).let { if (it == "import" || it == "tin") it else "" })
        return JsonObject(f)
    }

    /* ======================= Жазба (id, уақыт) ======================= */
    /** Сақталатын жазба: [clean] нәтижесі + id, created_at/by, updated_at/by ([old] — бұрынғы жазба). */
    fun record(clean: JsonObject, id: String?, old: JsonObject?, now: String = Ids.now(), user: String = ""): JsonObject = buildJsonObject {
        put("id", id?.takeIf { ID.matches(it) && old != null } ?: Ids.newId())
        clean.forEach { (k, v) -> put(k, v) }
        put("created_at", str(old?.get("created_at")).ifEmpty { now }); put("created_by", str(old?.get("created_by")).ifEmpty { user })
        put("updated_at", now); put("updated_by", user)
    }

    fun s(o: JsonObject, k: String) = str(o[k])
    fun n(o: JsonObject, k: String) = num(o[k])
}
