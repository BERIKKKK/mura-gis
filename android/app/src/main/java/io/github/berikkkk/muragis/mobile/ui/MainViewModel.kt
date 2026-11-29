package io.github.berikkkk.muragis.mobile.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.berikkkk.muragis.core.db.DownloadJob
import io.github.berikkkk.muragis.core.db.JobState
import io.github.berikkkk.muragis.core.db.LayerFormat
import io.github.berikkkk.muragis.core.db.LayerKind
import io.github.berikkkk.muragis.core.db.LayerRole
import io.github.berikkkk.muragis.core.db.LocalStore
import io.github.berikkkk.muragis.core.db.MapLayer
import io.github.berikkkk.muragis.core.geo.Bounds
import io.github.berikkkk.muragis.core.geo.Coords
import io.github.berikkkk.muragis.core.geo.Geo
import io.github.berikkkk.muragis.core.geo.Motion
import io.github.berikkkk.muragis.core.geo.MotionClassifier
import io.github.berikkkk.muragis.core.gpkg.MuraProject
import io.github.berikkkk.muragis.core.io.FormatException
import io.github.berikkkk.muragis.core.io.ImportedMonument
import io.github.berikkkk.muragis.core.io.ImportedPlace
import io.github.berikkkk.muragis.core.io.ImportedRoute
import io.github.berikkkk.muragis.core.io.PlaceGeoJson
import io.github.berikkkk.muragis.core.io.MonumentGeoJson
import io.github.berikkkk.muragis.core.io.PointFiles
import io.github.berikkkk.muragis.core.io.PointRecord
import io.github.berikkkk.muragis.core.io.RouteFormats
import io.github.berikkkk.muragis.core.model.Category
import io.github.berikkkk.muragis.core.model.Ids
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.model.Localized
import io.github.berikkkk.muragis.core.model.Monument
import io.github.berikkkk.muragis.core.model.Place
import io.github.berikkkk.muragis.core.model.PlaceKind
import io.github.berikkkk.muragis.core.model.Regions
import io.github.berikkkk.muragis.core.model.MonumentType
import io.github.berikkkk.muragis.core.model.Route
import io.github.berikkkk.muragis.core.model.RoutePoint
import io.github.berikkkk.muragis.core.model.Vehicle
import io.github.berikkkk.muragis.core.packages.Catalog
import io.github.berikkkk.muragis.core.packages.CatalogPackage
import io.github.berikkkk.muragis.core.packages.MapCategory
import io.github.berikkkk.muragis.core.packages.MapPackage
import io.github.berikkkk.muragis.core.routing.RouteNetwork
import io.github.berikkkk.muragis.core.model.Sorting
import io.github.berikkkk.muragis.core.model.Status
import io.github.berikkkk.muragis.core.model.ValidationException
import io.github.berikkkk.muragis.core.sources.SourcePolicy
import io.github.berikkkk.muragis.core.tiles.TileMath
import io.github.berikkkk.muragis.core.update.AppUpdate
import io.github.berikkkk.muragis.mobile.BuildConfig
import io.github.berikkkk.muragis.mobile.MuraApp
import io.github.berikkkk.muragis.mobile.R
import io.github.berikkkk.muragis.mobile.data.AndroidSqlDb
import io.github.berikkkk.muragis.mobile.data.Prefs
import io.github.berikkkk.muragis.mobile.data.TrackRec
import io.github.berikkkk.muragis.mobile.map.RasterSpec
import io.github.berikkkk.muragis.mobile.map.StyleBuilder
import io.github.berikkkk.muragis.mobile.util.Connectivity
import io.github.berikkkk.muragis.mobile.util.LocationTracker
import io.github.berikkkk.muragis.mobile.work.DownloadWorker
import io.github.berikkkk.muragis.mobile.work.ImportMapWorker
import io.github.berikkkk.muragis.mobile.work.PackageDownloadWorker
import io.github.berikkkk.muragis.mobile.work.TrackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Толық экранды мәзірдің беттері. */
enum class MenuPage {
    ROOT, MONUMENTS, PLACES, ROUTES, COORDS, SETTINGS, ABOUT,

    /** Баптаулар бөлімдері (Баптаулар → Көрініс / Тіл / Карта / Синхрондау / Сақтық көшірмелер). */
    SET_LOOK, SET_LANG, SET_MAP, SET_SYNC, SET_BACKUP;

    /** «Артқа» апаратын бет. */
    val parent get() = if (name.startsWith("SET_")) SETTINGS else ROOT
}

/** Жаңартуды тексеру күйі. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data object Error : UpdateState
    data class Available(val release: AppUpdate.Release) : UpdateState
}

/** Жаңарту APK-сын жүктеу күйі (жүйенің DownloadManager-і, браузерсіз): жүктелуде → дайын (хабарландыруды түрту) не қате. */
sealed interface ApkState {
    data object Idle : ApkState
    data class Downloading(val done: Long, val total: Long) : ApkState
    data class Ready(val version: String) : ApkState
    data object Failed : ApkState
}

/** Картаның үстіндегі төменгі парақтар (бір мезгілде біреуі). */
sealed interface Sheet {
    data class Copy(val lat: Double, val lon: Double, val title: String) : Sheet
    data object Layers : Sheet
    data object Plan : Sheet
    data object TrackStop : Sheet
    data object Pin : Sheet
}

/**
 * Картаның ортасындағы нысана арқылы нүкте таңдау: жаңа белгі ([MARK] — түрі кейін сұралады: ескерткіш не өзге нысан),
 * жаңа ескерткіш, жаңа өзге нысан, маршруттың А/Б нүктесі, өңдеу терезесінен орынды қайта таңдау.
 */
enum class Pick { MARK, MONUMENT, PLACE, PLAN_A, PLAN_B, EDITOR, PLACE_EDITOR }

/** Маршрут құрудың басы/соңы. [markId] — ескерткіш болса (желіде ескерткіш түйіні ретінде ізделеді). */
data class PlanPoint(val lat: Double, val lon: Double, val label: String, val markId: String? = null, val gps: Boolean = false)

/** Алдын ала есептелетін маршрут (А → Б). Жолды жазудан бөлек: ол нақты қозғалысты тіркейді. */
data class RoutePlan(
    val a: PlanPoint? = null,
    val b: PlanPoint? = null,
    val vehicle: Vehicle = Vehicle.OFFROAD,
    val wet: Boolean = false,
    /** true — OSM жол графы бойынша (жүктелген пакеттен), false — сақталған маршруттар мен тректер желісі бойынша. */
    val roads: Boolean = true,
    val result: RouteNetwork.Result? = null,
    val busy: Boolean = false,
)

/** Қолмен енгізілген (не іздеуден табылған) нүкте. */
data class InputPin(val lat: Double, val lon: Double)

/** Хабарлама: жол ресурсы + аргументтер (интерфейс тілінде көрсетіледі). */
data class UiMessage(@StringRes val res: Int, val args: List<Any> = emptyList(), val error: Boolean = false)

data class MonumentFilter(
    val query: String = "",
    val types: Set<MonumentType> = emptySet(),
    val categories: Set<Category> = emptySet(),
    val statuses: Set<Status> = emptySet(),
    /** Облыс / аудан — [placeKey] мәндері; "" — көрсетілмеген. */
    val oblasts: Set<String> = emptySet(),
    val districts: Set<String> = emptySet(),
    /** Жобалар — [Monument.projectId] мәндері; "" — жобасыз. Бос жиын — барлығы. */
    val projects: Set<String> = emptySet(),
) {
    val active get() = query.isNotBlank() || types.isNotEmpty() || categories.isNotEmpty() || statuses.isNotEmpty() || oblasts.isNotEmpty() || districts.isNotEmpty() || projects.isNotEmpty()
    fun matches(m: Monument): Boolean =
        (query.isBlank() || m.name.matches(query) || m.period.matches(query) || m.place.matches(query) || m.district.matches(query) || m.oblast.matches(query) || m.note.matches(query)) &&
            (types.isEmpty() || m.type in types) && (categories.isEmpty() || m.category in categories) && (statuses.isEmpty() || m.status in statuses) &&
            (oblasts.isEmpty() || placeKey(m.oblast) in oblasts) && (districts.isEmpty() || placeKey(m.district) in districts) &&
            (projects.isEmpty() || m.projectId in projects)

    companion object {
        /** Облыс/аудан атауының тілге тәуелсіз кілті (жұмыс үстеліндегідей — қазақша мәні негізгі). */
        fun placeKey(l: Localized): String = l.kk.trim().ifBlank { l.ru.trim() }
    }
}

/** Өзге нысандар сүзгісі: іздеу, түрі және жобасы ("" — жобасыз; бос жиын — барлығы) — тізім мен картаға ортақ. */
data class PlaceFilter(val query: String = "", val kind: PlaceKind? = null, val projects: Set<String> = emptySet()) {
    val active get() = query.isNotBlank() || kind != null || projects.isNotEmpty()
    fun matches(p: Place): Boolean = (kind == null || p.kind == kind) && (projects.isEmpty() || p.projectId in projects) &&
        (query.isBlank() || p.name.matches(query) || p.kind.label(Lang.KK).contains(query, true) || p.kind.label(Lang.RU).contains(query, true))
}

/** Өңделіп жатқан маршрут (жоба): тарих — «болдырмау» үшін. */
data class RouteEdit(val base: Route, val points: List<RoutePoint>, val selected: Int = -1, val history: List<List<RoutePoint>> = emptyList()) {
    val lengthMeters: Double get() = io.github.berikkkk.muragis.core.geo.Geo.length(points.map { io.github.berikkkk.muragis.core.geo.LatLon(it.lat, it.lon) })
}

/** Импорт алдында тексерілетін бөтен нүктелер (KML, KMZ, GPX, бөтен GeoJSON). */
data class PendingPoints(val file: String, val points: List<PointRecord>, val target: ImportTarget = ImportTarget.MONUMENTS)

/** Импортталған карта нәтижесі (тексеру есебі). */
data class MapImportReport(val layer: MapLayer?, val error: String?, val detail: String = "")

enum class ImportTarget { MONUMENTS, PLACES, ROUTES }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val g = (app as MuraApp).graph
    val connectivity = Connectivity(app)
    val location = LocationTracker(app)
    val prefs: StateFlow<Prefs> = g.settings.prefs
    val online: StateFlow<Boolean> = connectivity.online

    private val _menu = MutableStateFlow<MenuPage?>(null); val menu: StateFlow<MenuPage?> = _menu
    private val _sheet = MutableStateFlow<Sheet?>(null); val sheet: StateFlow<Sheet?> = _sheet
    private val _plan = MutableStateFlow<RoutePlan?>(null); val plan: StateFlow<RoutePlan?> = _plan
    private val _pin = MutableStateFlow<InputPin?>(null); val pin: StateFlow<InputPin?> = _pin
    /** «Дәлдеу»: камера GPS нүктесіне ереді; картаны саусақпен жылжытқанда өшеді. */
    private val _follow = MutableStateFlow(false); val follow: StateFlow<Boolean> = _follow
    /** Еру соңғы рет саусақпен өшірілген сәт (elapsedRealtime) — трек жазу кезінде біраз уақыттан кейін ерудің қайта қосылуы үшін. */
    private val _followOffAt = MutableStateFlow(0L); val followOffAt: StateFlow<Long> = _followOffAt
    /**
     * Қозғалыс режимі (тұр / жаяу / көлік) және бағыты — тек GPS нүктелерінен (интернетсіз). Навигация көрінісі осыған
     * қарай өздігінен қосылады; GPS ауытқуынан режим жиі ауыспайды ([MotionClassifier]).
     */
    private val motionClassifier = MotionClassifier()
    val motion: StateFlow<Motion> = location.location.map { l ->
        if (l == null) { motionClassifier.reset(); Motion() }
        else motionClassifier.update(
            l.elapsedRealtimeNanos / 1_000_000, l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else Float.MAX_VALUE,
            l.speed.takeIf { l.hasSpeed() }, l.bearing.takeIf { l.hasBearing() },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Motion())
    /** Компас батырмасымен солтүстік бекітілді: қозғалыста да карта бұрылмайды (компасты қайта басқанша). */
    private val _northLock = MutableStateFlow(false); val northLock: StateFlow<Boolean> = _northLock
    val track: StateFlow<TrackRec?> = g.recorder.state
    private val _monuments = MutableStateFlow<List<Monument>>(emptyList()); val monuments: StateFlow<List<Monument>> = _monuments
    private val _routes = MutableStateFlow<List<Route>>(emptyList()); val routes: StateFlow<List<Route>> = _routes
    private val _layers = MutableStateFlow<List<MapLayer>>(emptyList()); val layers: StateFlow<List<MapLayer>> = _layers
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList()); val jobs: StateFlow<List<DownloadJob>> = _jobs
    private val _filter = MutableStateFlow(MonumentFilter()); val filter: StateFlow<MonumentFilter> = _filter
    private val _selected = MutableStateFlow<String?>(null); val selected: StateFlow<String?> = _selected
    private val _selectedRoute = MutableStateFlow<String?>(null); val selectedRoute: StateFlow<String?> = _selectedRoute
    /** Пайдаланушы «Картада көрсету» қосқан маршруттар/тректер. Қалғандары картада тек таңдалғанда (карточкасы ашық) көрінеді. */
    private val _shownRoutes = MutableStateFlow(g.settings.shownRoutes); val shownRoutes: StateFlow<Set<String>> = _shownRoutes
    private val _edit = MutableStateFlow<RouteEdit?>(null); val edit: StateFlow<RouteEdit?> = _edit
    /** Маршрутты сақтау беті ашық па (сызу аяқталып, атауы мен қасиеттері енгізіліп жатыр). */
    private val _routeSaving = MutableStateFlow(false); val routeSaving: StateFlow<Boolean> = _routeSaving
    private val _places = MutableStateFlow<List<Place>>(emptyList()); val places: StateFlow<List<Place>> = _places
    private val _placeFilter = MutableStateFlow(PlaceFilter()); val placeFilter: StateFlow<PlaceFilter> = _placeFilter
    private val _selectedPlace = MutableStateFlow<String?>(null); val selectedPlace: StateFlow<String?> = _selectedPlace
    /** Өзге нысанды өңдеу терезесі: жаңа (id жоқ) не бар жазба. */
    private val _placeEditor = MutableStateFlow<Place?>(null); val placeEditor: StateFlow<Place?> = _placeEditor
    /** Жаңа белгінің орны таңдалды — енді түрі сұралады (ескерткіш белгісі не өзге нысан). */
    private val _markChoice = MutableStateFlow<io.github.berikkkk.muragis.core.geo.LatLon?>(null)
    val markChoice: StateFlow<io.github.berikkkk.muragis.core.geo.LatLon?> = _markChoice
    /** Ескерткіш өңдеу терезесі: жаңа (id жоқ) не бар жазба. */
    private val _editor = MutableStateFlow<Monument?>(null); val editor: StateFlow<Monument?> = _editor
    private val _pending = MutableStateFlow<PendingPoints?>(null); val pending: StateFlow<PendingPoints?> = _pending
    private val _mapImport = MutableStateFlow<MapImportReport?>(null); val mapImport: StateFlow<MapImportReport?> = _mapImport
    private val _busy = MutableStateFlow(false); val busy: StateFlow<Boolean> = _busy
    /** Нүкте таңдау режимі: картаның ортасындағы нысана арқылы дәл орналастыру. */
    private val _pick = MutableStateFlow<Pick?>(null); val pick: StateFlow<Pick?> = _pick
    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8); val messages = _messages.asSharedFlow()
    /** Белгі сақталғанда жаңарған қорғау аймақтары (ZonesViewModel ашық жұмысты жаңартады). */
    private val _zonesPatched = MutableSharedFlow<List<io.github.berikkkk.muragis.core.zones.ZoneRecord>>(extraBufferCapacity = 4); val zonesPatched = _zonesPatched.asSharedFlow()
    private val _backups = MutableStateFlow<List<File>>(emptyList()); val backups: StateFlow<List<File>> = _backups

    val filteredMonuments: StateFlow<List<Monument>> = combine(_monuments, _filter, prefs) { list, f, p ->
        Sorting.sortMonuments(list.filter { f.matches(it) }, p.dataLang)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Жоба id → атауы (синхрондау жобалары; сүзгідегі атаулар үшін). */
    val projectNames: StateFlow<Map<String, String>> = g.sync.ui.map { u -> (u.localOnly + u.projects).associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val filteredPlaces: StateFlow<List<Place>> = combine(_places, _placeFilter, prefs) { list, f, p ->
        Sorting.sortPlaces(list.filter { f.matches(it) }, p.dataLang)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Жүктелген пакеттердің ішінде офлайн жол графы бар ма («Маршрут құру» әдепкі режимі). */
    val hasRoads: StateFlow<Boolean> = _layers.map { ls -> g.roadGraphs(ls).isNotEmpty() }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Интернет жоқ кезде офлайн қабатқа автоматты ауысу ескерілген нақты негізгі карта. */
    val effectiveBase: StateFlow<MapLayer?> = combine(_layers, online, prefs) { ls, on, p -> pickBase(ls, on, p) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Интерфейс тілі орысша ма (векторлық карталардағы жазулар тілі осыған қарай). */
    private val _uiRu = MutableStateFlow(false)
    fun setUiLang(ru: Boolean) { _uiRu.value = ru }

    val styleJson: StateFlow<String> = combine(effectiveBase, _layers, online, prefs, _uiRu) { base, ls, on, p, ru -> buildStyle(base, ls, on, p, ru) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** Тегін офлайн карта пакеттерінің каталогы. */
    val catalog: Catalog get() = g.catalog

    /**
     * Карта ортасы көрсетіліп тұрған офлайн картаның (жүктелген пакет не импортталған файл) қамту аумағынан тыс па —
     * «Бұл аумақтың картасы жүктелмеген» хабары үшін.
     */
    val outsideOffline: StateFlow<Boolean> = combine(effectiveBase, prefs) { base, p ->
        val b = base?.takeIf { it.isOffline }?.bounds
        b != null && !b.contains(p.lastLat, p.lastLon)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val store: LocalStore get() = g.store

    /* ---------- Синхрондау (Баптаулар → Синхрондау; sync/SyncManager) ---------- */
    val sync get() = g.sync
    val syncUi = g.sync.ui

    /** Google арқылы кіру: рұқсат терезесі керек болса — MainActivity көрсетеді, нәтижесі [syncAuthResult]-қа келеді. */
    fun syncConnect(act: MainActivity) = viewModelScope.launch {
        try {
            when (val s = g.sync.connect { url -> act.runOnUiThread { act.openBrowser(url) } }) {
                is io.github.berikkkk.muragis.mobile.sync.GoogleAuth.Step.NeedsUser -> act.launchAuth(s.intent)
                is io.github.berikkkk.muragis.mobile.sync.GoogleAuth.Step.Granted -> msg(R.string.sync_connected)
            }
        } catch (e: Exception) { syncError(e) }
    }
    fun syncAuthResult(data: android.content.Intent?) = viewModelScope.launch {
        try { g.sync.finishConnect(data); msg(R.string.sync_connected) } catch (e: Exception) { syncError(e) }
    }
    private fun syncError(e: Exception) {
        val c = (e as? io.github.berikkkk.muragis.core.sync.SyncException)?.code
        if (c == "denied") msg(R.string.sync_err_denied, error = true)
        else if (c == "config") msg(R.string.sync_err_no_play, error = true)
        else if (c == "canceled") msg(R.string.sync_err_canceled, error = true)
        else if (c == "offline") msg(R.string.sync_err_offline_short, error = true)
        else msg(R.string.sync_err_connect, e.message ?: e.javaClass.simpleName, error = true)
    }
    fun syncDisconnect() = viewModelScope.launch { g.sync.disconnect() }
    fun syncNow() = viewModelScope.launch { g.sync.syncNow() }
    fun syncResolve(project: String, key: String, remote: Boolean) = viewModelScope.launch { g.sync.resolve(project, key, remote) }
    fun syncSetActive(id: String) = io { g.sync.active = id }
    fun syncCreateProject(name: String) = io { g.sync.createProject(name) }
    fun syncLinkProject(id: String) = io { g.sync.linkProject(id) }
    fun syncAssign() = io { val n = g.sync.assignUnassigned(); _monuments.value = store.monuments(); _routes.value = store.routes(); msg(R.string.sync_assigned, n) }

    init {
        reloadAll()
        restoreDraft()
        // Жазу жүріп тұрған кезде процесс жабылып қалған болса — жазу қызметін қайта қосамыз
        if (g.recorder.state.value?.running == true) runCatching { TrackService.start(app) }
        observeImports()
        // Басқа құрылғының өзгерістері жазылды — тізімдер мен картаны жаңарту
        viewModelScope.launch { g.sync.applied.collect { reloadAll() } }
        g.sync.publish()
        viewModelScope.launch {
            // Жүктеу күйін жаңартып тұру (WorkManager прогресі дерекқорға жазылады)
            WorkManager.getInstance(app).getWorkInfosByTagFlow("download").collect { refreshJobs() }
        }
    }

    private fun msg(@StringRes r: Int, vararg a: Any, error: Boolean = false) { _messages.tryEmit(UiMessage(r, a.toList(), error)) }
    fun toast(@StringRes r: Int, vararg a: Any) = msg(r, *a)
    private fun str(@StringRes r: Int, vararg a: Any): String = getApplication<Application>().getString(r, *a)

    private fun io(block: suspend () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        try { block() } catch (e: Exception) { msg(R.string.msg_error, e.message ?: e.javaClass.simpleName, error = true) }
    }

    fun reloadAll() = io {
        _monuments.value = store.monuments()
        _places.value = store.places()
        _routes.value = store.routes()
        _layers.value = g.layers.layers()
        _jobs.value = g.layers.jobs()
        _backups.value = g.backups.list()
    }

    private fun refreshJobs() = io { _jobs.value = g.layers.jobs(); _layers.value = g.layers.layers() }

    /* ======================= Жаңарту (GitHub релиздері) ======================= */
    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle); val update: StateFlow<UpdateState> = _update

    fun checkUpdate() {
        if (_update.value == UpdateState.Checking) return
        _update.value = UpdateState.Checking
        viewModelScope.launch(Dispatchers.IO) {
            _update.value = try {
                val c = URL(AppUpdate.RELEASES_API).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 15_000; c.readTimeout = 20_000
                    c.setRequestProperty("User-Agent", "MuraGIS-Android/${BuildConfig.VERSION_NAME}")
                    c.setRequestProperty("Accept", "application/vnd.github+json")
                    if (c.responseCode != 200) UpdateState.Error
                    else AppUpdate.newer(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }, BuildConfig.VERSION_CODE)
                        ?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
                } finally { c.disconnect() }
            } catch (e: Exception) { UpdateState.Error }
        }
    }

    private val _apk = MutableStateFlow<ApkState>(ApkState.Idle); val apk: StateFlow<ApkState> = _apk
    private var apkJob: kotlinx.coroutines.Job? = null

    /**
     * Жаңа нұсқаның APK-сын жүйенің DownloadManager-і арқылы фонда жүктеу. Қолданба орнату рұқсатын
     * (REQUEST_INSTALL_PACKAGES) сұрамайды және орнату терезесін өзі ашпайды — орнатуды жүйенің «Жүктеу аяқталды»
     * хабарландыруы бастайды (браузерден жүктегендей). Play Protect «APK жүктеп өзі орнатады» үлгісін зиянды деп
     * белгілейтіндіктен осылай (alpha.6-да ескерту шықты). Жүктеп болған соң өлшемі мен SHA-256 хэші GitHub-тағымен
     * салыстырылады: бүлінген файл жүктеулерден бірден өшіріледі (хабарландыруымен бірге).
     */
    fun downloadUpdate(r: AppUpdate.Release) {
        val url = r.apkUrl ?: return
        val app = getApplication<Application>()
        val dm = app.getSystemService(android.app.DownloadManager::class.java) ?: return
        if (_apk.value is ApkState.Downloading) return
        if ((_apk.value as? ApkState.Ready)?.version == r.version) { openDownloads(); return }
        val name = "MuraGIS-Android-" + r.version + ".apk"
        val req = android.app.DownloadManager.Request(Uri.parse(url))
            .setTitle("Mura GIS " + r.version)
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        // Android 10+ — ортақ «Жүктеулер» қалтасы (рұқсатсыз); 8–9 — қолданбаның өз қалтасы (сақтау рұқсатын сұрамау үшін)
        if (android.os.Build.VERSION.SDK_INT >= 29) req.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name)
        else req.setDestinationInExternalFilesDir(app, android.os.Environment.DIRECTORY_DOWNLOADS, name)
        val id = runCatching { dm.enqueue(req) }.getOrElse { _apk.value = ApkState.Failed; return }
        _apk.value = ApkState.Downloading(0, r.apkSize)
        apkJob = viewModelScope.launch(Dispatchers.IO) {
            val q = android.app.DownloadManager.Query().setFilterById(id)
            while (true) {
                val st = dm.query(q)?.use { c ->
                    if (!c.moveToFirst()) null
                    else Triple(c.getInt(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS)),
                        c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                        c.getLong(c.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
                }
                when (st?.first) {
                    android.app.DownloadManager.STATUS_SUCCESSFUL -> break
                    android.app.DownloadManager.STATUS_FAILED, null -> { _apk.value = ApkState.Failed; return@launch }
                    else -> _apk.value = ApkState.Downloading(st.second, st.third.takeIf { it > 0 } ?: r.apkSize)
                }
                kotlinx.coroutines.delay(700)
            }
            val ok = runCatching {
                dm.openDownloadedFile(id).use { pfd ->
                    val md = java.security.MessageDigest.getInstance("SHA-256"); var n = 0L
                    java.io.FileInputStream(pfd.fileDescriptor).use { inp ->
                        val buf = ByteArray(64 * 1024)
                        while (true) { val k = inp.read(buf); if (k < 0) break; md.update(buf, 0, k); n += k }
                    }
                    (r.apkSize <= 0 || n == r.apkSize) && (r.apkSha256 == null || md.digest().joinToString("") { "%02x".format(it) } == r.apkSha256)
                }
            }.getOrDefault(false)
            if (!ok) { dm.remove(id); _apk.value = ApkState.Failed; return@launch }
            _apk.value = ApkState.Ready(r.version)
        }
    }

    /** Жүйенің «Жүктеулер» тізімі: хабарландыру жабылып қалса, APK-ны сол жерден түртіп орнатуға болады. */
    fun openDownloads() {
        val app = getApplication<Application>()
        runCatching { app.startActivity(android.content.Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /* ======================= Навигация: мәзір және парақтар ======================= */
    fun openMenu(p: MenuPage = MenuPage.ROOT) { _menu.value = p; _sheet.value = null }
    fun closeMenu() { _menu.value = null }
    fun openSheet(s: Sheet?) { _sheet.value = s }
    fun setFollow(on: Boolean) {
        if (!on && _follow.value) _followOffAt.value = android.os.SystemClock.elapsedRealtime()
        _follow.value = on
    }

    /**
     * Компас батырмасы: картаны солтүстікке бағыттау (жүріп келе жатса да бұрылмайды). Солтүстік бекітулі тұрғанда
     * қайта басылса — карта қайтадан қозғалыс бағытымен бұрылады. true — солтүстік бекітілді.
     */
    fun toggleNorthLock(): Boolean {
        val on = !_northLock.value
        _northLock.value = on
        msg(if (on) R.string.msg_north_up else R.string.msg_heading_up)
        return on
    }

    /* ======================= Ескерткіштер ======================= */
    fun setFilter(f: MonumentFilter) { _filter.value = f }
    fun setPlaceFilter(f: PlaceFilter) { _placeFilter.value = f }
    fun select(id: String?) { _selected.value = id; if (id != null) _selectedPlace.value = null }
    fun monument(id: String?): Monument? = id?.let { i -> _monuments.value.firstOrNull { it.id == i } }

    fun openEditor(m: Monument?) { _editor.value = m; _pick.value = null }
    /** Жаңа ескерткіш: облыс — соңғы таңдалғаны (жұмыс үстеліндегідей, әдепкі — Ақтөбе облысы). */
    fun newMonumentAt(lat: Double, lon: Double) {
        val r = Regions.find(prefs.value.lastOblast) ?: Regions.find(Regions.DEFAULT)
        openEditor(Monument(id = "", lat = lat, lon = lon, oblast = r?.name ?: Localized.EMPTY))
    }

    fun rememberOblast(kk: String) { if (Regions.find(kk) != null && prefs.value.lastOblast != kk) g.settings.update { it.copy(lastOblast = kk) } }

    /** Өңдеу терезесінен «Картада белгілеу»: терезе уақытша жабылады, енгізілген мәліметтер сақталады. */
    private var parkedEditor: Monument? = null
    fun repickInEditor(current: Monument) { parkedEditor = current; _editor.value = null; _menu.value = null; _sheet.value = null; _pick.value = Pick.EDITOR }
    fun editorPicked(lat: Double, lon: Double) { val m = parkedEditor ?: return; parkedEditor = null; _pick.value = null; _editor.value = m.copy(lat = lat, lon = lon) }
    fun cancelEditorPick() { val m = parkedEditor; parkedEditor = null; _pick.value = null; _editor.value = m }
    fun closeEditor() { _editor.value = null }
    fun setPick(p: Pick?) { _pick.value = p; if (p != null) { _sheet.value = null; _menu.value = null } }

    fun saveMonument(m: Monument, done: (Boolean) -> Unit) = io {
        try {
            val saved = store.saveMonument(if (m.id.isEmpty()) m.copy(id = Ids.newId()) else m)
            // Қорғау аймағы ↔ белгі: байланысқан аймақтар жаңарады (syncFromMark; аймақтар телефонда да сақталады)
            runCatching { io.github.berikkkk.muragis.core.zones.ZoneMarkSync.fromMark(store, saved) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { _zonesPatched.tryEmit(it) }
            _monuments.value = store.monuments()
            _selected.value = saved.id
            withContext(Dispatchers.Main) { done(true); _editor.value = null }
            msg(R.string.msg_saved)
        } catch (e: ValidationException) {
            msg(if (e.code == "name") R.string.err_name_required else R.string.err_coords, error = true)
            withContext(Dispatchers.Main) { done(false) }
        }
    }

    fun deleteMonuments(ids: Collection<String>) = io {
        val n = store.deleteMonuments(ids)
        _monuments.value = store.monuments()
        if (_selected.value in ids) _selected.value = null
        msg(R.string.msg_deleted_n, n)
    }

    /** Құрылғының ағымдағы координатасы бойынша жаңа белгі: [kind] — MARK (түрі сұралады), MONUMENT не PLACE. */
    fun newMarkAtGps(kind: Pick = Pick.MONUMENT) {
        msg(R.string.msg_gps_wait)
        location.requestFix { loc ->
            if (loc == null) msg(R.string.err_no_gps, error = true)
            else when (kind) {
                Pick.MARK -> newMarkAt(loc.latitude, loc.longitude)
                Pick.PLACE -> newPlaceAt(loc.latitude, loc.longitude)
                else -> newMonumentAt(loc.latitude, loc.longitude)
            }
        }
    }
    fun newMonumentAtGps() = newMarkAtGps(Pick.MONUMENT)

    /* ======================= Белгі қою: түрін таңдау ======================= */
    /** Жаңа белгі — алдымен түрі сұралады: ескерткіш белгісі (өрістері өзгеріссіз) не өзге нысан. */
    fun newMarkAt(lat: Double, lon: Double) { _pick.value = null; _markChoice.value = io.github.berikkkk.muragis.core.geo.LatLon(lat, lon) }
    fun chooseMark(monument: Boolean) {
        val p = _markChoice.value ?: return
        _markChoice.value = null
        if (monument) newMonumentAt(p.lat, p.lon) else newPlaceAt(p.lat, p.lon)
    }
    fun dismissMarkChoice() { _markChoice.value = null }

    /* ======================= Өзге нысандар ======================= */
    fun selectPlace(id: String?) { _selectedPlace.value = id; if (id != null) { _selected.value = null; _selectedRoute.value = null } }
    fun place(id: String?): Place? = id?.let { i -> _places.value.firstOrNull { it.id == i } }
    fun openPlaceEditor(p: Place?) { _placeEditor.value = p; _pick.value = null }
    fun newPlaceAt(lat: Double, lon: Double) = openPlaceEditor(Place(id = "", lat = lat, lon = lon, kind = PlaceKind.SETTLEMENT))
    fun closePlaceEditor() { _placeEditor.value = null }

    private var parkedPlace: Place? = null
    fun repickInPlaceEditor(current: Place) { parkedPlace = current; _placeEditor.value = null; _menu.value = null; _sheet.value = null; _pick.value = Pick.PLACE_EDITOR }
    fun placeEditorPicked(lat: Double, lon: Double) { val p = parkedPlace ?: return; parkedPlace = null; _pick.value = null; _placeEditor.value = p.copy(lat = lat, lon = lon) }
    fun cancelPlaceEditorPick() { val p = parkedPlace; parkedPlace = null; _pick.value = null; _placeEditor.value = p }

    fun savePlace(p: Place, done: (Boolean) -> Unit) = io {
        try {
            val saved = store.savePlace(if (p.id.isEmpty()) p.copy(id = Ids.newId()) else p)
            _places.value = store.places()
            _selectedPlace.value = saved.id
            _selected.value = null
            withContext(Dispatchers.Main) { done(true); _placeEditor.value = null }
            msg(R.string.msg_saved)
        } catch (e: ValidationException) {
            msg(R.string.err_coords, error = true)
            withContext(Dispatchers.Main) { done(false) }
        }
    }

    fun deletePlaces(ids: Collection<String>) = io {
        val n = store.deletePlaces(ids)
        _places.value = store.places()
        if (_selectedPlace.value in ids) _selectedPlace.value = null
        msg(R.string.msg_deleted_n, n)
    }

    /* ======================= Маршруттар ======================= */
    fun selectRoute(id: String?) { _selectedRoute.value = id; if (id != null) _selectedPlace.value = null }

    fun setRouteShown(id: String, on: Boolean) {
        val s = if (on) _shownRoutes.value + id else _shownRoutes.value - id
        _shownRoutes.value = s
        g.settings.shownRoutes = s
    }

    fun startNewRoute() { _edit.value = RouteEdit(Route(id = ""), emptyList()); _selectedRoute.value = null; _menu.value = null; _sheet.value = null; saveDraft() }
    fun editRoute(id: String) { _routes.value.firstOrNull { it.id == id }?.let { _edit.value = RouteEdit(it, it.points); _menu.value = null; _sheet.value = null; saveDraft() } }

    private fun change(f: (RouteEdit) -> RouteEdit) {
        val e = _edit.value ?: return
        val n = f(e)
        _edit.value = if (n.points != e.points) n.copy(history = (e.history + listOf(e.points)).takeLast(100)) else n
        saveDraft()
    }

    /** Нүкте қосу: таңдалған нүктеден кейін, әйтпесе соңына. */
    fun addPoint(lat: Double, lon: Double, monumentId: String? = null) = change { e ->
        val p = RoutePoint(lat, lon, monumentId)
        val i = if (e.selected in e.points.indices) e.selected + 1 else e.points.size
        e.copy(points = e.points.toMutableList().apply { add(i, p) }, selected = if (e.selected >= 0) i else -1)
    }

    fun addMonumentToRoute(id: String) {
        val m = monument(id) ?: return
        if (_edit.value == null) startNewRoute()
        addPoint(m.lat, m.lon, m.id)
        msg(R.string.msg_added_to_route, m.name.display(prefs.value.dataLang))
    }

    fun selectVertex(i: Int) = change { it.copy(selected = if (it.selected == i) -1 else i) }
    fun moveVertex(i: Int, lat: Double, lon: Double) = change { e ->
        e.copy(points = e.points.toMutableList().apply { if (i in indices) this[i] = RoutePoint(lat, lon, null) }, selected = i)
    }
    fun deleteVertex(i: Int) = change { e -> e.copy(points = e.points.filterIndexed { k, _ -> k != i }, selected = -1) }
    fun moveVertexOrder(i: Int, delta: Int) = change { e ->
        val j = i + delta
        if (i !in e.points.indices || j !in e.points.indices) e
        else e.copy(points = e.points.toMutableList().apply { val t = this[i]; this[i] = this[j]; this[j] = t }, selected = j)
    }
    fun reverseRoute() = change { e -> e.copy(points = e.points.reversed(), selected = -1) }
    fun undo() {
        val e = _edit.value ?: return
        if (e.history.isEmpty()) return
        _edit.value = e.copy(points = e.history.last(), history = e.history.dropLast(1), selected = -1)
        saveDraft()
    }
    fun cancelEdit() { _edit.value = null; _routeSaving.value = false; g.settings.routeDraft = null }
    fun setRouteSaving(on: Boolean) { _routeSaving.value = on && _edit.value != null }

    fun saveRoute(meta: Route, done: (Boolean) -> Unit) = io {
        val e = _edit.value ?: return@io
        try {
            val r = store.saveRoute(meta.copy(id = e.base.id.ifEmpty { Ids.newId() }, points = e.points))
            _routes.value = store.routes()
            _edit.value = null
            _routeSaving.value = false
            g.settings.routeDraft = null
            _selectedRoute.value = r.id
            withContext(Dispatchers.Main) { done(true) }
            msg(R.string.msg_saved)
        } catch (ex: ValidationException) {
            msg(R.string.err_route_points, error = true)
            withContext(Dispatchers.Main) { done(false) }
        }
    }

    fun deleteRoute(id: String) = io {
        store.deleteRoute(id)
        _routes.value = store.routes()
        if (_selectedRoute.value == id) _selectedRoute.value = null
        if (id in _shownRoutes.value) withContext(Dispatchers.Main) { setRouteShown(id, false) }
        msg(R.string.msg_deleted_n, 1)
    }

    /** Жоба автоматты сақталады (қосымша кенет жабылса, келесі ашылғанда қалпына келеді). */
    private fun saveDraft() {
        val e = _edit.value ?: return
        val o = JSONObject().put("id", e.base.id).put("pts", org.json.JSONArray(e.points.map { p ->
            org.json.JSONArray(listOf(p.lat, p.lon, p.monumentId ?: ""))
        }))
        g.settings.routeDraft = o.toString()
    }

    private fun restoreDraft() = io {
        val s = g.settings.routeDraft ?: return@io
        runCatching {
            val o = JSONObject(s)
            val id = o.optString("id")
            val base = if (id.isNotEmpty()) store.route(id) ?: Route(id = "") else Route(id = "")
            val a = o.getJSONArray("pts")
            val pts = (0 until a.length()).map { i -> a.getJSONArray(i).let { RoutePoint(it.getDouble(0), it.getDouble(1), it.optString(2).ifEmpty { null }) } }
            _edit.value = RouteEdit(base, pts)
            msg(R.string.msg_draft_restored)
        }
    }

    /* ======================= Маршрут құру (А → Б, сақталған маршруттар желісі бойынша) ======================= */
    private var netCache: Triple<List<Route>, List<Monument>, RouteNetwork>? = null
    private fun network(): RouteNetwork {
        val rs = _routes.value; val ms = _monuments.value
        netCache?.let { (r, m, n) -> if (r === rs && m === ms) return n }
        return RouteNetwork.build(rs, ms).also { netCache = Triple(rs, ms, it) }
    }

    fun gpsPoint(): PlanPoint? = location.location.value?.let { PlanPoint(it.latitude, it.longitude, str(R.string.my_location), gps = true) }
    fun monumentPoint(id: String): PlanPoint? = monument(id)?.let { PlanPoint(it.lat, it.lon, it.name.display(prefs.value.dataLang), markId = it.id) }
    /** Өзге нысан — қарапайым нүкте ретінде (маршрут желісінде ескерткіш түйіні емес). */
    fun placePoint(id: String): PlanPoint? = place(id)?.let { PlanPoint(it.lat, it.lon, it.title(prefs.value.dataLang)) }
    fun pinPoint(): PlanPoint? = _pin.value?.let { PlanPoint(it.lat, it.lon, str(R.string.input_point)) }

    /** Маршрут құру парағын ашу. [to] берілсе — Б нүктесі (мыс. ескерткіш карточкасынан «Осы жерге маршрут»). */
    fun openPlan(to: PlanPoint? = null) {
        val cur = _plan.value
        val roads = cur?.roads ?: hasRoads.value
        _plan.value = if (to != null) RoutePlan(a = cur?.a ?: gpsPoint(), b = to, vehicle = cur?.vehicle ?: Vehicle.OFFROAD, wet = cur?.wet ?: false, roads = roads)
        else cur ?: RoutePlan(a = gpsPoint(), roads = roads)
        _selectedRoute.value = null
        _menu.value = null
        _sheet.value = Sheet.Plan
    }

    fun setPlanPoint(isA: Boolean, p: PlanPoint?) { _plan.value = (_plan.value ?: RoutePlan()).let { if (isA) it.copy(a = p, result = null) else it.copy(b = p, result = null) } }
    fun swapPlan() { _plan.value = _plan.value?.let { it.copy(a = it.b, b = it.a, result = null) } }
    fun setPlanOptions(vehicle: Vehicle, wet: Boolean) {
        val p = _plan.value ?: return
        _plan.value = p.copy(vehicle = vehicle, wet = wet, result = null)
        if (p.result != null) buildPlan()
    }

    /** Есептеу желісі: OSM жол графы не сақталған маршруттар. */
    fun setPlanRoads(roads: Boolean) {
        val p = _plan.value ?: return
        if (p.roads == roads) return
        _plan.value = p.copy(roads = roads, result = null)
        if (p.result != null) buildPlan()
    }

    /** Картадағы нысана арқылы таңдалған А/Б нүктесі. */
    fun pickPlanAt(lat: Double, lon: Double) {
        val isA = _pick.value == Pick.PLAN_A
        _pick.value = null
        setPlanPoint(isA, PlanPoint(lat, lon, str(R.string.map_point_label, Coords.decimal(lat, 5), Coords.decimal(lon, 5))))
        _sheet.value = Sheet.Plan
    }

    fun buildPlan() {
        val p = _plan.value ?: return
        val a = p.a ?: return; val b = p.b ?: return
        _plan.value = p.copy(busy = true, result = null)
        io {
            val r = runCatching {
                val from = RouteNetwork.End(a.lat, a.lon, a.markId); val to = RouteNetwork.End(b.lat, b.lon, b.markId)
                val opts = RouteNetwork.Options(p.vehicle, p.wet)
                if (p.roads) g.roadGraphs().firstOrNull { it.covers(a.lat, a.lon) && it.covers(b.lat, b.lon) }?.findPath(from, to, opts)
                    ?: RouteNetwork.Result.Failed(RouteNetwork.Result.Error.NO_GRAPH)
                else network().findPath(from, to, opts)
            }
            _plan.value = _plan.value?.copy(result = r.getOrNull(), busy = false)
            r.exceptionOrNull()?.let { throw it }
        }
    }

    fun clearPlan() { _plan.value = null; _sheet.value = null }

    /** Есептелген маршрутты сақтау: қалыпты маршрут ретінде (кейін өңдеуге болады). */
    fun savePlan() = io {
        val p = _plan.value ?: return@io
        val r = p.result as? RouteNetwork.Result.Ok ?: return@io
        val lang = prefs.value.dataLang
        val pts = Geo.simplify(r.fullCoords, 2.0)
        val route = Route(
            name = Localized.EMPTY.with(lang, (p.a?.label ?: "") + " → " + (p.b?.label ?: "")),
            aName = Localized.EMPTY.with(lang, p.a?.label ?: ""), bName = Localized.EMPTY.with(lang, p.b?.label ?: ""),
            vehicle = p.vehicle,
            points = pts.mapIndexed { i, q -> RoutePoint(q.lat, q.lon, if (i == 0) p.a?.markId else if (i == pts.size - 1) p.b?.markId else null) },
        )
        val saved = store.saveRoute(route)
        _routes.value = store.routes()
        _plan.value = null
        _sheet.value = null
        _selectedRoute.value = saved.id
        msg(R.string.msg_saved)
    }

    /* ======================= Жолды жазу (трек) ======================= */
    fun startTrack() {
        g.recorder.start()
        TrackService.start(getApplication())
        _follow.value = true
        msg(R.string.msg_rec_started)
    }

    /** GPS-ті толық өшіру («Дәлдеу» қайта басылып, растағанда): орын көрсетілмейді, навигация өшеді. */
    fun stopGps() {
        updatePrefs { it.copy(showLocation = false) }
        location.setTracking(false)
        _follow.value = false
        msg(R.string.msg_gps_off)
    }

    /** «Фонда жазу» терезесін қайта көрсетпеу. */
    var bgAskOff: Boolean
        get() = g.settings.bgAskOff
        set(v) { g.settings.bgAskOff = v }

    /** «Тоқтату»: жазу кідіртіледі, шешім парағы ашылады (сақтау / жалғастыру / жою). */
    fun askStopTrack() {
        g.recorder.pause()
        TrackService.stop(getApplication())
        _sheet.value = Sheet.TrackStop
    }

    fun resumeTrack() {
        g.recorder.resume()
        TrackService.start(getApplication())
        _sheet.value = null
    }

    fun discardTrack() {
        TrackService.stop(getApplication())
        g.recorder.clear()
        _sheet.value = null
        msg(R.string.msg_track_deleted)
    }

    /** Трек маршрут ретінде сақталады (жұмыс үстелімен үйлесімді); extra-дағы «mura_kind: track» — тек тізімде бөлек көрсету үшін. */
    fun saveTrack() = io {
        val t = g.recorder.state.value ?: return@io
        if (t.points.size < 2) { msg(R.string.err_track_short, error = true); return@io }
        val lang = prefs.value.dataLang
        val started = java.time.Instant.ofEpochMilli(t.startedAt).atZone(java.time.ZoneId.systemDefault())
        val title = str(R.string.track_name, started.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
        val extra = JSONObject().put(TRACK_KIND_KEY, TRACK_KIND).put("recorded_at", java.time.Instant.ofEpochMilli(t.startedAt).toString())
            .put("duration_s", t.elapsedMs() / 1000).toString()
        val saved = store.saveRoute(Route(name = Localized.EMPTY.with(lang, title), points = Geo.simplify(t.points, 3.0).map { RoutePoint(it.lat, it.lon) }, extra = extra))
        withContext(Dispatchers.Main) {
            TrackService.stop(getApplication())
            g.recorder.clear()
            _sheet.value = null
        }
        _routes.value = store.routes()
        _selectedRoute.value = saved.id
        msg(R.string.msg_track_saved)
    }

    /* ======================= Координата енгізу, енгізілген нүкте ======================= */
    fun showPin(lat: Double, lon: Double) { _pin.value = InputPin(lat, lon); _menu.value = null; _sheet.value = null; _follow.value = false }
    fun clearPin() { _pin.value = null; _sheet.value = null }

    /* ======================= Карта қабаттары ======================= */
    private fun pickBase(ls: List<MapLayer>, on: Boolean, p: Prefs): MapLayer? {
        val chosen = ls.firstOrNull { it.role == LayerRole.BASE && it.visible }
        if (on || chosen == null || chosen.isOffline) return chosen
        // Интернет жоқ: бұрын таңдалған офлайн карта, әйтпесе көрінетін аумақты қамтитын бірінші офлайн карта
        val offline = ls.filter { it.isOffline && it.role == LayerRole.BASE && File(it.path).isFile }
        return offline.firstOrNull { it.id == p.offlineBaseId }
            ?: offline.firstOrNull { it.bounds?.contains(p.lastLat, p.lastLon) == true }
            ?: offline.firstOrNull()
            ?: chosen
    }

    fun isAvailable(l: MapLayer, on: Boolean = online.value) = if (l.isOffline) File(l.path).isFile else on

    private fun spec(l: MapLayer): RasterSpec? =
        if (l.isOffline) StyleBuilder.offlineSpec(l, g.server.template(l.id))
        else g.sourceOf(l)?.let { StyleBuilder.onlineSpec(l, it) }

    private fun buildStyle(base: MapLayer?, ls: List<MapLayer>, on: Boolean, p: Prefs, ru: Boolean): String {
        val overlays = ls.filter { it.role == LayerRole.OVERLAY && it.visible && isAvailable(it, on) }.sortedBy { it.sort }.mapNotNull { spec(it) }
        // Векторлық офлайн пакет: стилі, қаріптері мен белгішелері пакеттің өзінен (жергілікті сервер арқылы)
        val vector = base?.takeIf { it.isOffline && it.format == LayerFormat.MBTILES && File(it.path).isFile }
            ?.let { b -> packageStyle(b.id)?.let { MapPackage.resolveStyle(it, g.server.baseUrl, b.id, ru) } }
        return StyleBuilder.build(base?.let { spec(it) }, overlays, p.cluster, vector)
    }

    private val styleCache = HashMap<String, String?>()
    private fun packageStyle(id: String): String? = synchronized(styleCache) { styleCache.getOrPut(id) { g.tiles.packageStyle(id) } }

    /** Қабаттың санаты («Карта қабаттары» панеліндегі топ). */
    fun categoryOf(l: MapLayer): MapCategory = MapCategory.of(l, g.catalog)

    /** Жүктелген пакеттің каталогтағы жазбасы (атауы екі тілде, дереккөзі, лицензиясы). */
    fun packageOf(l: MapLayer): CatalogPackage? = Catalog.packageIdOf(l.sourceId)?.let { g.catalog.pkg(it) }

    /** Құрылғыдағы бос орын (карта файлдары сақталатын жерде). */
    fun freeSpace(): Long = runCatching { android.os.StatFs(g.mapsDir.path).availableBytes }.getOrDefault(0L)

    /** Пакет жүктелген не жүктеліп жатыр ма. */
    fun packageState(p: CatalogPackage): Pair<MapLayer?, DownloadJob?> {
        val sid = Catalog.sourceIdOf(p)
        return _layers.value.firstOrNull { it.sourceId == sid && File(it.path).isFile } to
            _jobs.value.firstOrNull { it.sourceId == sid && it.state != JobState.COMPLETED && it.state != JobState.CANCELLED }
    }

    /** Каталогтағы пакетті жүктеуді бастау (алдын ала бос орын тексеріледі). */
    fun startPackageDownload(p: CatalogPackage, lang: Lang) = io {
        val (layer, job) = packageState(p)
        if (layer != null || job != null) return@io
        if (p.size > 0 && freeSpace() < p.size + 32L * 1024 * 1024) { msg(R.string.err_no_space, error = true); return@io }
        val j = DownloadJob(sourceId = Catalog.sourceIdOf(p), layerId = Ids.newId(), title = p.title.of(lang), bounds = p.bounds,
            minZoom = p.minZoom, maxZoom = p.maxZoom, total = p.size)
        g.layers.saveJob(j)
        PackageDownloadWorker.enqueue(getApplication(), j.id)
        _jobs.value = g.layers.jobs()
        msg(R.string.msg_download_started)
    }

    private fun isPackageJob(j: DownloadJob) = Catalog.packageIdOf(j.sourceId) != null
    private fun stopWorker(j: DownloadJob) = if (isPackageJob(j)) PackageDownloadWorker.stop(getApplication(), j.id) else DownloadWorker.stop(getApplication(), j.id)
    private fun startWorker(j: DownloadJob) = if (isPackageJob(j)) PackageDownloadWorker.enqueue(getApplication(), j.id) else DownloadWorker.enqueue(getApplication(), j.id)

    fun setBase(id: String) = io {
        for (l in g.layers.layers()) if (l.role == LayerRole.BASE && (l.visible != (l.id == id))) g.layers.save(l.copy(visible = l.id == id))
        val l = g.layers.layer(id)
        if (l?.isOffline == true) g.settings.update { it.copy(offlineBaseId = id) }
        _layers.value = g.layers.layers()
    }

    fun toggleOverlay(id: String, on: Boolean) = io {
        g.layers.layer(id)?.let { g.layers.save(it.copy(visible = on)) }
        _layers.value = g.layers.layers()
    }

    /** Мөлдірлік: дерекқорға жазылады (стиль қайта құрылмайды — оны MapController тікелей өзгертеді). */
    fun setOpacity(id: String, v: Double) = io {
        g.layers.layer(id)?.let { g.layers.save(it.copy(opacity = v)) }
    }

    fun commitOpacity() = io { _layers.value = g.layers.layers() }

    fun setRole(id: String, role: LayerRole) = io {
        g.layers.layer(id)?.let { g.layers.save(it.copy(role = role, visible = false)) }
        _layers.value = g.layers.layers()
    }

    fun toggleInvertY(id: String) = io {
        g.layers.layer(id)?.let { g.layers.save(it.copy(tms = !it.tms)); g.tiles.invalidate(id) }
        _layers.value = g.layers.layers()
        bumpStyle()
    }

    fun setPreferredOffline(id: String) = g.settings.update { it.copy(offlineBaseId = id) }

    /** Тайлдар өзгергенде стильді қайта жүктеу үшін (URL-ге белгі қосылмайды, бірақ MapLibre кэшін тазалау қажет емес — no-store). */
    private fun bumpStyle() { _layers.value = _layers.value.toList() }

    fun deleteLayer(id: String) = io {
        val l = g.layers.layer(id) ?: return@io
        if (l.kind == LayerKind.ONLINE && !l.id.startsWith("b-")) { g.layers.delete(id) }
        else if (l.isOffline) {
            g.layers.jobs().filter { it.layerId == id }.forEach { stopWorker(it); g.layers.deleteJob(it.id) }
            synchronized(styleCache) { styleCache.remove(id) }
            if (g.settings.prefs.value.offlineBaseId == id) g.settings.update { it.copy(offlineBaseId = "") }
            // Өшірілген негізгі карта таңдаулы болса — кіріктірілген онлайн картаға қайту
            if (l.visible && l.role == LayerRole.BASE) g.layers.layer("b-osm")?.let { g.layers.save(it.copy(visible = true)) }
            g.tiles.invalidate(id)
            File(l.path).delete()
            g.layers.delete(id)
        }
        _layers.value = g.layers.layers(); _jobs.value = g.layers.jobs()
        msg(R.string.msg_layer_deleted)
    }

    fun addCustomSource(title: String, url: String, attribution: String, license: String, maxZoom: Int, overlay: Boolean, offlineRight: Boolean) = io {
        val u = url.trim()
        val bad = !(u.startsWith("https://") || u.startsWith("http://")) || !u.contains("{z}") || !u.contains("{x}") || !(u.contains("{y}") || u.contains("{-y}"))
        if (bad) { msg(R.string.err_bad_url, error = true); return@io }
        g.layers.save(MapLayer(kind = LayerKind.ONLINE, format = LayerFormat.XYZ_URL, title = title.ifBlank { SourcePolicy.host(u) ?: "XYZ" }, url = u,
            attribution = attribution.trim(), license = license.trim(), maxZoom = maxZoom.coerceIn(1, 22),
            role = if (overlay) LayerRole.OVERLAY else LayerRole.BASE, offlineRight = offlineRight, sort = 500))
        _layers.value = g.layers.layers()
        val p = SourcePolicy.forCustom(u, offlineRight, maxZoom)
        if (offlineRight && !p.allowed) msg(R.string.msg_source_download_blocked, error = true) else msg(R.string.msg_saved)
    }

    fun policyOf(l: MapLayer) = g.policyOf(l)

    /** Жүктелетін тайлдар саны және шамамен көлемі (орташа растр тайлы ~ 20 КБ). */
    fun estimate(b: Bounds, minZ: Int, maxZ: Int): Pair<Long, Long> {
        val n = TileMath.count(b, minZ, maxZ)
        return n to n * 20_000L
    }

    fun startDownload(source: MapLayer, b: Bounds, minZ: Int, maxZ: Int, title: String) = io {
        val src = g.sourceOf(source)
        if (src == null || !src.policy.allowed) { msg(R.string.err_download_not_allowed, error = true); return@io }
        SourcePolicy.checkJob(src, b, minZ, maxZ)?.let { code ->
            msg(if (code == "too_many_tiles") R.string.err_too_many_tiles else R.string.err_bad_zoom, error = true); return@io
        }
        val layerId = Ids.newId()
        val file = File(g.mapsDir, "$layerId.mbtiles")
        g.layers.save(MapLayer(id = layerId, kind = LayerKind.DOWNLOADED, format = LayerFormat.MBTILES, title = title.ifBlank { src.title },
            path = file.path, sourceId = source.id, minZoom = minZ, maxZoom = maxZ, bounds = b, attribution = src.attribution,
            license = src.terms, role = source.role, sort = 900))
        val job = DownloadJob(sourceId = source.id, layerId = layerId, title = title.ifBlank { src.title }, bounds = b, minZoom = minZ, maxZoom = maxZ,
            total = TileMath.count(b, minZ, maxZ))
        g.layers.saveJob(job)
        DownloadWorker.enqueue(getApplication(), job.id)
        _layers.value = g.layers.layers(); _jobs.value = g.layers.jobs()
        msg(R.string.msg_download_started)
    }

    fun pauseDownload(id: String) = io {
        val j = g.layers.job(id) ?: return@io
        g.layers.saveJob(j.copy(state = JobState.PAUSED))
        stopWorker(j)
        _jobs.value = g.layers.jobs()
    }

    fun resumeDownload(id: String) = io {
        val j = g.layers.job(id) ?: return@io
        g.layers.saveJob(j.copy(state = JobState.QUEUED, error = ""))
        startWorker(j)
        _jobs.value = g.layers.jobs()
    }

    /** Болдырмау: жұмыс тоқтатылады, жартылай жүктелген файл мен қабат өшіріледі. */
    fun cancelDownload(id: String) = io {
        val j = g.layers.job(id) ?: return@io
        g.layers.saveJob(j.copy(state = JobState.CANCELLED))
        stopWorker(j)
        kotlinx.coroutines.delay(500)
        if (isPackageJob(j)) PackageDownloadWorker.partFile(g.mapsDir, j).delete()
        g.layers.layer(j.layerId)?.let { l -> g.tiles.invalidate(l.id); File(l.path).delete(); g.layers.delete(l.id) }
        g.layers.deleteJob(id)
        _jobs.value = g.layers.jobs(); _layers.value = g.layers.layers()
    }

    fun removeJobRecord(id: String) = io { g.layers.deleteJob(id); _jobs.value = g.layers.jobs() }

    fun importMap(uri: Uri, tree: Boolean, tms: Boolean, projection: String, role: LayerRole) {
        ImportMapWorker.enqueue(getApplication(), uri, tree, tms, projection, role)
        _busy.value = true
        msg(R.string.msg_import_started)
    }

    private val seenImports = HashSet<java.util.UUID>()
    private fun observeImports() = viewModelScope.launch {
        var first = true
        WorkManager.getInstance(getApplication()).getWorkInfosByTagFlow(ImportMapWorker.TAG).collect { infos ->
            _busy.value = infos.any { !it.state.isFinished }
            // Бұрынғы сессиялардан қалған (аяқталған) нәтижелер қайта көрсетілмейді
            if (first) { infos.filter { it.state.isFinished }.forEach { seenImports += it.id }; first = false }
            for (w in infos) {
                if (!w.state.isFinished || !seenImports.add(w.id)) continue
                if (w.state == WorkInfo.State.SUCCEEDED) {
                    val id = w.outputData.getString("layerId")
                    val l = withContext(Dispatchers.IO) { id?.let { g.layers.layer(it) } }
                    _layers.value = withContext(Dispatchers.IO) { g.layers.layers() }
                    if (l != null) _mapImport.value = MapImportReport(l, null)
                } else if (w.state == WorkInfo.State.FAILED) {
                    _mapImport.value = MapImportReport(null, w.outputData.getString("error") ?: "io", w.outputData.getString("detail") ?: "")
                }
            }
        }
    }

    fun dismissMapImport() { _mapImport.value = null }

    /* ======================= Импорт / экспорт ======================= */
    private fun displayName(uri: Uri): String = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: (uri.lastPathSegment ?: "file")

    private fun readBytes(uri: Uri): ByteArray =
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw FormatException("io")

    private fun copyToCache(uri: Uri, ext: String): File {
        val f = File(g.exportsDir, "in-" + System.nanoTime() + "." + ext)
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } } ?: throw FormatException("io")
        return f
    }

    private fun formatError(e: FormatException) = msg(when (e.code) {
        "xml" -> R.string.err_xml; "json", "geojson" -> R.string.err_json; "kmz", "kmz_no_kml" -> R.string.err_kmz
        "gpkg_not", "gpkg_no_layers" -> R.string.err_not_project; else -> R.string.err_unknown_format
    }, error = true)

    /**
     * Ескерткіштер/маршруттар файлын импорттау. [lang] — файлдағы бір тілді мәтіндердің тілі
     * (екі тілдік өрістері бар Mura файлдарында екі тіл де өз орнына түседі).
     */
    fun importData(uri: Uri, target: ImportTarget, lang: Lang) = io {
        _busy.value = true
        try {
            val name = displayName(uri)
            val ext = name.substringAfterLast('.', "").lowercase()
            when (ext) {
                "gpkg" -> {
                    val f = copyToCache(uri, "gpkg")
                    try {
                        AndroidSqlDb.openReadOnly(f).use { db ->
                            MuraProject.requireProject(db)
                            val a = store.importMonuments(MuraProject.readMarks(db, lang))
                            val b = store.importRoutes(MuraProject.readRoutes(db, lang))
                            val c = store.importPlaces(MuraProject.readPlaces(db, lang))
                            // Қорғау аймақтары: телефонда көрсетілмейді, бірақ сақталады (экспортта қайта жазылады — деректер жоғалмайды)
                            val z = store.importZones(MuraProject.readZones(db))
                            msg(R.string.msg_import_project, a.added, a.updated, b.added, b.updated, c.added, c.updated)
                            if (z.added + z.updated > 0) msg(R.string.msg_import_zones, z.added, z.updated)
                            // «Жоспар» деректері (нысандар, баптаулар, жағдаят): телефонда да сақталады — жоба файлында жоғалмайды
                            val pl = io.github.berikkkk.muragis.core.db.LocalStore.PLAN_TABLES.map { t -> store.importPlanData(t, MuraProject.readPlanLayer(db, t)) }
                            if (pl[0].added + pl[0].updated > 0) msg(R.string.msg_import_plan, pl[0].added, pl[0].updated)
                        }
                    } finally { f.delete() }
                }
                "geojson", "json" -> {
                    val text = readBytes(uri).toString(Charsets.UTF_8)
                    if (target == ImportTarget.ROUTES) reportRoutes(RouteFormats.parseGeoJson(text, lang))
                    else {
                        // Mura GIS-тің өз файлдары өз орнына түседі; бөтен нүктелер — қайда қосу керегі сұралады
                        val root = kotlinx.serialization.json.Json.parseToJsonElement(text)
                        if (MonumentGeoJson.isMura(root)) reportMonuments(MonumentGeoJson.parse(root, lang))
                        else if (PlaceGeoJson.isMura(root)) reportPlaces(PlaceGeoJson.parse(root, lang))
                        else _pending.value = PendingPoints(name, PointFiles.parseGeoJson(root, name), target)
                    }
                }
                "kml" -> {
                    val t = readBytes(uri).toString(Charsets.UTF_8)
                    if (target == ImportTarget.ROUTES) reportRoutes(RouteFormats.parseKml(t, lang)) else _pending.value = PendingPoints(name, PointFiles.parseKml(t, name), target)
                }
                "kmz" -> {
                    val b = readBytes(uri)
                    if (target == ImportTarget.ROUTES) reportRoutes(RouteFormats.parseKmz(b, lang)) else _pending.value = PendingPoints(name, PointFiles.parseKmz(b, name), target)
                }
                "gpx" -> {
                    val t = readBytes(uri).toString(Charsets.UTF_8)
                    if (target == ImportTarget.ROUTES) reportRoutes(RouteFormats.parseGpx(t, lang)) else _pending.value = PendingPoints(name, PointFiles.parseGpx(t, name), target)
                }
                else -> msg(R.string.err_unknown_format, error = true)
            }
            if (_pending.value?.points?.isEmpty() == true) { _pending.value = null; msg(R.string.msg_nothing_found, error = true) }
        } catch (e: FormatException) {
            formatError(e)
        } catch (e: kotlinx.serialization.SerializationException) {
            msg(R.string.err_json, error = true)
        } finally {
            _monuments.value = store.monuments(); _routes.value = store.routes(); _places.value = store.places()
            _busy.value = false
        }
    }

    private fun reportMonuments(list: List<ImportedMonument>) {
        val r = store.importMonuments(list)
        msg(R.string.msg_import_result, r.added, r.updated, r.skipped)
    }

    private fun reportPlaces(list: List<ImportedPlace>) {
        val r = store.importPlaces(list)
        msg(R.string.msg_import_result, r.added, r.updated, r.skipped)
    }

    private fun reportRoutes(list: List<ImportedRoute>) {
        if (list.isEmpty()) { msg(R.string.msg_nothing_found, error = true); return }
        val r = store.importRoutes(list)
        msg(R.string.msg_import_result, r.added, r.updated, r.skipped)
    }

    /** Бөтен нүктелерді ескерткішке айналдыру: атауы — [lang] тіліндегі өріске, сипаттамасы — ескертпеге. */
    fun importPending(indices: Set<Int>, lang: Lang, type: MonumentType, category: Category, status: Status) = io {
        val p = _pending.value ?: return@io
        val list = p.points.filterIndexed { i, _ -> i in indices }.map {
            ImportedMonument(Monument(lat = it.lat, lon = it.lon, name = Localized.of(lang, it.name.ifBlank { p.file }),
                note = Localized.of(lang, it.desc), type = type, category = category, status = status), setOf(lang), false)
        }
        _pending.value = null
        reportMonuments(list)
        _monuments.value = store.monuments()
    }

    /** Бөтен нүктелерді өзге нысан ретінде қосу: атауы — [lang] тіліндегі атау, түрі — [kind]. */
    fun importPendingAsPlaces(indices: Set<Int>, lang: Lang, kind: PlaceKind) = io {
        val p = _pending.value ?: return@io
        val list = p.points.filterIndexed { i, _ -> i in indices }.map {
            ImportedPlace(Place(lat = it.lat, lon = it.lon, name = Localized.of(lang, it.name), kind = kind), setOf(lang), false)
        }
        _pending.value = null
        reportPlaces(list)
        _places.value = store.places()
    }

    fun dismissPending() { _pending.value = null }

    enum class ExportFormat(val ext: String, val mime: String) {
        GEOJSON("geojson", "application/geo+json"), KML("kml", "application/vnd.google-earth.kml+xml"),
        GPX("gpx", "application/gpx+xml"), GPKG("gpkg", "application/geopackage+sqlite3")
    }

    /**
     * Экспорт: ескерткіштер (сүзгі бойынша не барлығы) / маршруттар → Storage Access Framework арқылы таңдалған файлға.
     * [ids] берілсе — тек тізімде белгіленген ескерткіштер не өзге нысандар ([target] бойынша); .gpkg-ке тек солар жазылады.
     */
    fun export(uri: Uri, target: ImportTarget, format: ExportFormat, lang: Lang, onlyFiltered: Boolean, routeId: String? = null, ids: Set<String>? = null) = io {
        _busy.value = true
        try {
            val cr = getApplication<Application>().contentResolver
            val mons = when {
                ids != null -> store.monuments().filter { it.id in ids }
                onlyFiltered -> filteredMonuments.value
                else -> store.monuments()
            }
            val plcs = if (ids != null) store.places().filter { it.id in ids } else store.places()
            val rts = store.routes().filter { routeId == null || it.id == routeId }
            val title = when (target) { ImportTarget.MONUMENTS -> "Mura GIS"; ImportTarget.PLACES -> "Mura GIS places"; ImportTarget.ROUTES -> "Mura GIS routes" }
            if (format == ExportFormat.GPKG) {
                val f = File(g.exportsDir, "export-" + System.nanoTime() + ".gpkg")
                AndroidSqlDb.create(f).use { db ->
                    if (ids != null) {
                        // Белгіленгендер: тек сол нысандар (маршруттарсыз)
                        if (target == ImportTarget.PLACES) MuraProject.export(db, emptyList(), emptyList(), lang, "Mura GIS Android", plcs)
                        else MuraProject.export(db, mons, emptyList(), lang, "Mura GIS Android")
                    } else MuraProject.export(db, if (target == ImportTarget.MONUMENTS) mons else store.monuments(), rts, lang, "Mura GIS Android", store.places(),
                        zones = if (target == ImportTarget.MONUMENTS && onlyFiltered) emptyList() else store.zones(),
                        plan = if (target == ImportTarget.MONUMENTS && onlyFiltered) emptyMap() else mapOf("plan_objects" to store.planObjects(), "plans" to store.plans(), "plan_features" to store.planFeatures()))
                }
                cr.openOutputStream(uri, "wt")?.use { o -> f.inputStream().use { it.copyTo(o) } }
                f.delete()
            } else {
                val text = when (target) {
                    ImportTarget.MONUMENTS -> when (format) {
                        ExportFormat.KML -> MonumentGeoJson.exportKml(mons, lang, title)
                        else -> MonumentGeoJson.export(mons, lang, title)
                    }
                    ImportTarget.PLACES -> when (format) {
                        ExportFormat.KML -> PlaceGeoJson.exportKml(plcs, lang, title)
                        else -> PlaceGeoJson.export(plcs, lang, title)
                    }
                    ImportTarget.ROUTES -> when (format) {
                        ExportFormat.GPX -> RouteFormats.toGpx(rts, lang, title, store.monuments().associateBy { it.id })
                        ExportFormat.KML -> RouteFormats.toKml(rts, lang, title)
                        else -> RouteFormats.toGeoJson(rts, lang, title)
                    }
                }
                cr.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
            msg(R.string.msg_exported)
        } finally { _busy.value = false }
    }

    /* ======================= Баптаулар ======================= */
    fun updatePrefs(f: (Prefs) -> Prefs) = g.settings.update(f)

    fun createBackup() = io { g.backups.create(g.db); g.settings.lastBackup = System.currentTimeMillis(); _backups.value = g.backups.list(); msg(R.string.msg_backup_done) }

    fun restoreBackup(f: File) = io {
        g.restoreBackup(f)
        reloadAll()
        msg(R.string.msg_backup_restored)
    }

    companion object {
        const val TRACK_KIND_KEY = "mura_kind"
        const val TRACK_KIND = "track"
        fun isTrack(r: Route): Boolean = r.extra.contains(TRACK_KIND) && runCatching { JSONObject(r.extra).optString(TRACK_KIND_KEY) == TRACK_KIND }.getOrDefault(false)
    }

    fun rememberCamera(lat: Double, lon: Double, zoom: Double) = g.settings.update { it.copy(lastLat = lat, lastLon = lon, lastZoom = zoom) }

    override fun onCleared() {
        location.setTracking(false)
        super.onCleared()
    }
}
