package io.github.berikkkk.muragis.mobile.map

import io.github.berikkkk.muragis.core.db.MapLayer
import io.github.berikkkk.muragis.core.sources.TileSource
import org.json.JSONArray
import org.json.JSONObject

/** Картаға берілетін растр қабаты: онлайн дереккөз не жергілікті сервердегі офлайн файл. */
data class RasterSpec(val layer: MapLayer, val tiles: List<String>, val tms: Boolean, val minZoom: Int, val maxZoom: Int, val attribution: String, val opacity: Double)

/**
 * MapLibre стилі (JSON). Карта негізі (растр) мен деректер қабаттары (ескерткіштер, маршруттар, GPS) бір-бірінен тәуелсіз:
 * негізгі картаны ауыстырғанда деректер қабаттары сол күйі қалады. Растр негізде шрифт (glyphs) қажет емес — жазулар суретте;
 * векторлық офлайн пакетте қаріптер мен белгішелер пакеттің өзінен (жергілікті серверден) оқылады.
 */
object StyleBuilder {
    const val SRC_MON = "monuments"
    const val SRC_SEL = "selected"
    const val SRC_ROUTES = "routes"
    const val SRC_EDIT = "edit"
    const val SRC_EDIT_PTS = "edit-pts"
    const val SRC_LOC = "location"
    const val SRC_PLAN = "plan"
    const val SRC_PLAN_PTS = "plan-pts"
    const val SRC_TRACK = "track"
    const val SRC_PIN = "pin"
    const val SRC_PLACES = "places"
    const val SRC_PLACE_SEL = "place-selected"
    /** Қорғау аймағы (тек планшет): шекаралар (`color`, `k` = 0 ескерткіш … 3 ландшафт) және ескерткіш шекарасының нүктелері. */
    const val SRC_ZONES = "zones"
    const val SRC_ZONE_PTS = "zone-pts"
    /** Өлшеу құралдары (сызғыш, циркуль): сызықтар (`k` = 1 — уақытша) және нүктелер. */
    /** «Жоспар» нысандары (тек планшет): контурлар (`sel` = 1 — таңдалғаны) және тірек нүктелері; еркін контурдың жобасы. */
    const val SRC_PJ = "pj"
    const val SRC_PJ_PTS = "pj-pts"
    /** «Жоспар» жағдаят белгілері (жол, ЭБЖ, горизонталь, егістік, ағаш, жазу…): сызықтар/аудандар және нүктелер. */
    const val SRC_PJF = "pjf"
    const val SRC_PJF_PTS = "pjf-pts"
    const val SRC_MEASURE = "measure"
    const val SRC_MEASURE_PTS = "measure-pts"
    const val LYR_PLACES = "place-point"
    const val LYR_PIN = "pin-dot"
    const val LYR_CLUSTER = "mon-cluster"
    const val LYR_MON = "mon-point"
    const val LYR_ROUTES = "routes-line"
    const val LYR_EDIT_PTS = "edit-vertex"

    private val EMPTY = JSONObject().put("type", "FeatureCollection").put("features", JSONArray())

    private fun geo(cluster: Boolean = false) = JSONObject().put("type", "geojson").put("data", EMPTY).apply {
        if (cluster) put("cluster", true).put("clusterRadius", 48).put("clusterMaxZoom", 13)
    }

    private fun raster(r: RasterSpec) = JSONObject().put("type", "raster").put("tileSize", 256)
        .put("tiles", JSONArray(r.tiles)).put("minzoom", r.minZoom).put("maxzoom", r.maxZoom)
        .put("attribution", r.attribution).apply {
            if (r.tms) put("scheme", "tms")
            r.layer.bounds?.let { b -> if (r.layer.isOffline) put("bounds", JSONArray(listOf(b.west, b.south, b.east, b.north))) }
        }

    private fun arr(vararg v: Any): JSONArray = JSONArray(v.toList())

    /**
     * [vectorBase] — офлайн векторлық пакеттің дайын стилі (сілтемелері жергілікті серверге ауыстырылған): оның көздері мен
     * қабаттары «pk-» белгісімен ең астына қойылады, қаріптер (glyphs) мен белгішелер (sprite) пакеттен оқылады.
     */
    fun build(base: RasterSpec?, overlays: List<RasterSpec>, cluster: Boolean, vectorBase: String? = null): String {
        val sources = JSONObject()
        val layers = JSONArray()
        val root = JSONObject().put("version", 8).put("name", "Mura GIS")
        val vb = vectorBase?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (vb != null) {
            vb.optString("glyphs").takeIf { it.isNotBlank() }?.let { root.put("glyphs", it) }
            vb.optString("sprite").takeIf { it.isNotBlank() }?.let { root.put("sprite", it) }
            val src = vb.optJSONObject("sources") ?: JSONObject()
            for (k in src.keys()) sources.put("pk-$k", src.getJSONObject(k))
            val ls = vb.optJSONArray("layers") ?: JSONArray()
            for (i in 0 until ls.length()) {
                val l = JSONObject(ls.getJSONObject(i).toString())
                l.put("id", "pk-" + l.getString("id"))
                l.optString("source").takeIf { it.isNotBlank() }?.let { l.put("source", "pk-$it") }
                layers.put(l)
            }
        } else layers.put(JSONObject().put("id", "bg").put("type", "background").put("paint", JSONObject().put("background-color", "#EFEBE3")))
        fun addRaster(id: String, r: RasterSpec) {
            sources.put(id, raster(r))
            layers.put(JSONObject().put("id", id).put("type", "raster").put("source", id)
                .put("paint", JSONObject().put("raster-opacity", r.opacity).put("raster-fade-duration", if (r.layer.isOffline) 0 else 150)))
        }
        if (vb == null) base?.let { addRaster("base", it) }
        overlays.forEach { addRaster("ov-" + it.layer.id, it) }

        sources.put(SRC_ROUTES, geo()).put(SRC_EDIT, geo()).put(SRC_EDIT_PTS, geo()).put(SRC_MON, geo(cluster)).put(SRC_SEL, geo()).put(SRC_LOC, geo())
            .put(SRC_PLAN, geo()).put(SRC_PLAN_PTS, geo()).put(SRC_TRACK, geo()).put(SRC_PIN, geo())
            .put(SRC_PLACES, geo()).put(SRC_PLACE_SEL, geo()).put(SRC_ZONES, geo()).put(SRC_ZONE_PTS, geo()).put(SRC_MEASURE, geo()).put(SRC_MEASURE_PTS, geo()).put(SRC_PJ, geo()).put(SRC_PJ_PTS, geo()).put(SRC_PJF, geo()).put(SRC_PJF_PTS, geo())

        // Қорғау аймақтары: ескерткіш аумағы — жартылай мөлдір жасыл, аймақтар — түсті шекара (desktop-тағы түстер)
        layers.put(JSONObject().put("id", "zones-fill").put("type", "fill").put("source", SRC_ZONES).put("filter", arr("==", arr("get", "k"), 0))
            .put("paint", JSONObject().put("fill-color", "#1f9d3a").put("fill-opacity", 0.22)))
        layers.put(JSONObject().put("id", "zones-casing").put("type", "line").put("source", SRC_ZONES)
            .put("paint", JSONObject().put("line-color", "#FFFFFF").put("line-width", 4.5).put("line-opacity", 0.7)))
        layers.put(JSONObject().put("id", "zones-line").put("type", "line").put("source", SRC_ZONES)
            .put("paint", JSONObject().put("line-color", arr("get", "color")).put("line-width", 2.5)))
        // «Жоспар» нысандары: қоңыр контур (desktop сызбасындағыдай), таңдалғаны — қалың көк; жоба (еркін контур) — үзік
        // Жағдаят: аудан — жеңіл сұр, сызық — қою сұр, таңдалғаны — көк (нысандардың астында)
        layers.put(JSONObject().put("id", "pjf-fill").put("type", "fill").put("source", SRC_PJF).put("filter", arr("==", arr("geometry-type"), "Polygon"))
            .put("paint", JSONObject().put("fill-color", arr("case", arr("==", arr("get", "sel"), 1), "#1971C2", "#5C5F66")).put("fill-opacity", 0.14)))
        layers.put(JSONObject().put("id", "pjf-line").put("type", "line").put("source", SRC_PJF)
            .put("paint", JSONObject().put("line-color", arr("case", arr("==", arr("get", "sel"), 1), "#1971C2", "#3B3D42"))
                .put("line-width", arr("case", arr("==", arr("get", "sel"), 1), 3, 1.6))))
        layers.put(JSONObject().put("id", "pjf-pts").put("type", "circle").put("source", SRC_PJF_PTS)
            .put("paint", JSONObject().put("circle-radius", arr("case", arr("==", arr("get", "sel"), 1), 6, 3.5)).put("circle-color", arr("case", arr("==", arr("get", "sel"), 1), "#1971C2", "#3B3D42"))
                .put("circle-stroke-color", "#FFFFFF").put("circle-stroke-width", 1.2)))
        layers.put(JSONObject().put("id", "pj-fill").put("type", "fill").put("source", SRC_PJ).put("filter", arr("==", arr("geometry-type"), "Polygon"))
            .put("paint", JSONObject().put("fill-color", arr("case", arr("==", arr("get", "sel"), 1), "#1971C2", "#8B5A2B")).put("fill-opacity", 0.18)))
        layers.put(JSONObject().put("id", "pj-line").put("type", "line").put("source", SRC_PJ).put("filter", arr("!=", arr("get", "draft"), 1))
            .put("paint", JSONObject().put("line-color", arr("case", arr("==", arr("get", "sel"), 1), "#1971C2", "#6B3E1A"))
                .put("line-width", arr("case", arr("==", arr("get", "sel"), 1), 3.5, 2))))
        layers.put(JSONObject().put("id", "pj-draft").put("type", "line").put("source", SRC_PJ).put("filter", arr("==", arr("get", "draft"), 1))
            .put("paint", JSONObject().put("line-color", "#1971C2").put("line-width", 3).put("line-dasharray", arr(2, 1.5))))
        layers.put(JSONObject().put("id", "pj-pts").put("type", "circle").put("source", SRC_PJ_PTS)
            .put("paint", JSONObject().put("circle-radius", arr("case", arr("==", arr("get", "sel"), 1), 6, 4)).put("circle-color", arr("case", arr("==", arr("get", "sel"), 1), "#1971C2", "#6B3E1A"))
                .put("circle-stroke-color", "#FFFFFF").put("circle-stroke-width", 1.5)))
        // Өлшемдер: қара астар + ақ үзік сызық (desktop-тағыдай), нүктелер — ақ дөңгелек
        layers.put(JSONObject().put("id", "measure-casing").put("type", "line").put("source", SRC_MEASURE)
            .put("paint", JSONObject().put("line-color", "#000000").put("line-width", 5).put("line-opacity", 0.6)))
        layers.put(JSONObject().put("id", "measure-line").put("type", "line").put("source", SRC_MEASURE)
            .put("paint", JSONObject().put("line-color", "#FFFFFF").put("line-width", 2.5).put("line-dasharray", arr(3, 2))))
        layers.put(JSONObject().put("id", "measure-pts").put("type", "circle").put("source", SRC_MEASURE_PTS)
            .put("paint", JSONObject().put("circle-radius", 5).put("circle-color", "#FFFFFF").put("circle-stroke-color", "#111111").put("circle-stroke-width", 2)))
        // Шекара нүктелері — нөмірлі белгілер (тізімдегі нөмірмен бірдей; сүйреп жылжытуға болады)
        layers.put(JSONObject().put("id", "zone-pts").put("type", "symbol").put("source", SRC_ZONE_PTS)
            .put("layout", JSONObject().put("icon-image", arr("get", "icon")).put("icon-allow-overlap", true).put("icon-ignore-placement", true)))

        // Маршруттар: түсі — көлік түрі бойынша; таңдалғаны қалыңырақ
        layers.put(JSONObject().put("id", "routes-casing").put("type", "line").put("source", SRC_ROUTES)
            .put("layout", JSONObject().put("line-join", "round").put("line-cap", "round"))
            .put("paint", JSONObject().put("line-color", "#FFFFFF").put("line-width", arr("case", arr("==", arr("get", "sel"), 1), 9, 6))))
        layers.put(JSONObject().put("id", LYR_ROUTES).put("type", "line").put("source", SRC_ROUTES)
            .put("layout", JSONObject().put("line-join", "round").put("line-cap", "round"))
            .put("paint", JSONObject()
                .put("line-color", arr("match", arr("get", "v"), "car", "#1E6FD9", "foot", "#2E8B3E", "#C2410C"))
                .put("line-width", arr("case", arr("==", arr("get", "sel"), 1), 6, 3.5))))
        // Өңделіп жатқан маршрут
        layers.put(JSONObject().put("id", "edit-line").put("type", "line").put("source", SRC_EDIT)
            .put("layout", JSONObject().put("line-join", "round").put("line-cap", "round"))
            .put("paint", JSONObject().put("line-color", "#D9480F").put("line-width", 4).put("line-dasharray", arr(2, 1))))
        layers.put(JSONObject().put("id", LYR_EDIT_PTS).put("type", "symbol").put("source", SRC_EDIT_PTS)
            .put("layout", JSONObject().put("icon-image", arr("get", "icon")).put("icon-allow-overlap", true).put("icon-ignore-placement", true)))

        // Есептелген маршрут (А → Б): желі бойынша — тұтас, желіден тыс бөліктер (off = 1) — үзік сызық
        val round = JSONObject().put("line-join", "round").put("line-cap", "round")
        layers.put(JSONObject().put("id", "plan-casing").put("type", "line").put("source", SRC_PLAN).put("layout", round)
            .put("paint", JSONObject().put("line-color", "#FFFFFF").put("line-width", 10)))
        layers.put(JSONObject().put("id", "plan-line").put("type", "line").put("source", SRC_PLAN).put("filter", arr("==", arr("get", "off"), 0)).put("layout", round)
            .put("paint", JSONObject().put("line-color", "#2251C9").put("line-width", 6)))
        layers.put(JSONObject().put("id", "plan-off").put("type", "line").put("source", SRC_PLAN).put("filter", arr("==", arr("get", "off"), 1))
            .put("paint", JSONObject().put("line-color", "#2251C9").put("line-width", 4).put("line-dasharray", arr(1.5, 1.2))))
        // Жазылып жатқан трек (нақты жүрілген жол)
        layers.put(JSONObject().put("id", "track-casing").put("type", "line").put("source", SRC_TRACK).put("layout", round)
            .put("paint", JSONObject().put("line-color", "#FFFFFF").put("line-width", 8)))
        layers.put(JSONObject().put("id", "track-line").put("type", "line").put("source", SRC_TRACK).put("layout", round)
            .put("paint", JSONObject().put("line-color", "#E2553B").put("line-width", 4.5)))

        // Өзге нысандар (елді мекен, қыстау, құдық…) — ескерткіштердің астында, кластерсіз
        layers.put(JSONObject().put("id", "place-sel-halo").put("type", "circle").put("source", SRC_PLACE_SEL)
            .put("paint", JSONObject().put("circle-radius", 20).put("circle-color", "#FFD43B").put("circle-opacity", 0.55)))
        layers.put(JSONObject().put("id", LYR_PLACES).put("type", "symbol").put("source", SRC_PLACES)
            .put("layout", JSONObject().put("icon-image", arr("get", "icon")).put("icon-allow-overlap", true).put("icon-ignore-placement", true)))

        // Ескерткіштер: кластерлер және жеке белгілер
        layers.put(JSONObject().put("id", LYR_CLUSTER).put("type", "symbol").put("source", SRC_MON).put("filter", arr("has", "point_count"))
            .put("layout", JSONObject().put("icon-allow-overlap", true).put("icon-ignore-placement", true)
                .put("icon-image", arr("case",
                    arr(">=", arr("get", "point_count"), 1000), "cl-1k",
                    arr(">=", arr("get", "point_count"), 100), "cl-100",
                    arr("concat", "cl-", arr("to-string", arr("get", "point_count")))))))
        layers.put(JSONObject().put("id", "mon-sel-halo").put("type", "circle").put("source", SRC_SEL)
            .put("paint", JSONObject().put("circle-radius", 22).put("circle-color", "#FFD43B").put("circle-opacity", 0.55)
                .put("circle-translate", arr(0, -18))))
        layers.put(JSONObject().put("id", LYR_MON).put("type", "symbol").put("source", SRC_MON).put("filter", arr("!", arr("has", "point_count")))
            .put("layout", JSONObject().put("icon-image", arr("get", "icon")).put("icon-anchor", "bottom")
                .put("icon-allow-overlap", true).put("icon-ignore-placement", true))
            .put("paint", JSONObject().put("icon-opacity", arr("case", arr("==", arr("get", "x"), 1), 0.55, 1.0))))

        // Қолмен енгізілген нүкте және маршруттың А/Б нүктелері
        layers.put(JSONObject().put("id", "pin-halo").put("type", "circle").put("source", SRC_PIN)
            .put("paint", JSONObject().put("circle-radius", 18).put("circle-color", "#D2AD74").put("circle-opacity", 0.35)))
        layers.put(JSONObject().put("id", LYR_PIN).put("type", "circle").put("source", SRC_PIN)
            .put("paint", JSONObject().put("circle-radius", 8).put("circle-color", "#23241F").put("circle-stroke-color", "#D2AD74").put("circle-stroke-width", 3.5)))
        layers.put(JSONObject().put("id", "plan-ends").put("type", "symbol").put("source", SRC_PLAN_PTS)
            .put("layout", JSONObject().put("icon-image", arr("get", "icon")).put("icon-allow-overlap", true).put("icon-ignore-placement", true)))

        // GPS: дәлдік шеңбері (метр → пиксель масштабқа қарай) және нүкте
        layers.put(JSONObject().put("id", "loc-acc").put("type", "circle").put("source", SRC_LOC)
            .put("paint", JSONObject()
                .put("circle-radius", arr("interpolate", arr("exponential", 2), arr("zoom"), 0, arr("*", arr("get", "r0"), 1), 24, arr("*", arr("get", "r0"), 16777216)))
                .put("circle-color", "#1E6FD9").put("circle-opacity", 0.15).put("circle-stroke-color", "#1E6FD9").put("circle-stroke-width", 1).put("circle-stroke-opacity", 0.4)))
        // Қозғалыс режимі ("m": 0 — тұр, 1 — жаяу, 2 — көлік): тұрғанда — нүкте; жаяу — нүкте және жүру бағытына қарай
        // кеңейетін жартылай мөлдір трапеция; көлікте — бағытқа бұрылған үшбұрыш. Бағыт белгісіз болса — тек нүкте.
        val driving = arr("all", arr("==", arr("get", "m"), 2), arr("has", "brg"))
        layers.put(JSONObject().put("id", "loc-cone").put("type", "symbol").put("source", SRC_LOC)
            .put("filter", arr("all", arr("==", arr("get", "m"), 1), arr("has", "brg")))
            .put("layout", JSONObject().put("icon-image", "loc-cone").put("icon-rotate", arr("get", "brg")).put("icon-rotation-alignment", "map")
                .put("icon-allow-overlap", true).put("icon-ignore-placement", true)))
        layers.put(JSONObject().put("id", "loc-dot").put("type", "circle").put("source", SRC_LOC).put("filter", arr("!", driving))
            .put("paint", JSONObject().put("circle-radius", 7).put("circle-color", "#1E6FD9").put("circle-stroke-color", "#FFFFFF").put("circle-stroke-width", 2.5)))
        layers.put(JSONObject().put("id", "loc-arrow").put("type", "symbol").put("source", SRC_LOC).put("filter", driving)
            .put("layout", JSONObject().put("icon-image", "loc-arrow").put("icon-rotate", arr("get", "brg")).put("icon-rotation-alignment", "map")
                .put("icon-allow-overlap", true).put("icon-ignore-placement", true)))

        return root.put("sources", sources).put("layers", layers).toString()
    }

    fun onlineSpec(layer: MapLayer, src: TileSource) = RasterSpec(layer, src.templates(), src.isTmsTemplate, src.minZoom, src.maxZoom, src.attribution, layer.opacity)

    fun offlineSpec(layer: MapLayer, template: String) = RasterSpec(layer, listOf(template), false, layer.minZoom, layer.maxZoom, layer.attribution, layer.opacity)
}
