package io.github.berikkkk.muragis.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.berikkkk.muragis.core.geo.Geo
import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.geo.MotionMode
import io.github.berikkkk.muragis.core.geo.Utm
import io.github.berikkkk.muragis.core.routing.RouteNetwork
import io.github.berikkkk.muragis.mobile.R
import io.github.berikkkk.muragis.mobile.data.TrackRec
import io.github.berikkkk.muragis.mobile.map.MapController
import io.github.berikkkk.muragis.mobile.map.MapEvents
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlin.math.abs
import org.maplibre.android.maps.MapView

/**
 * Негізгі экран — карта. Үстінде тек: zoom және «Белгі қою» батырмалары (бүйірде), координата жолағы және
 * бес батырмалы құралдар панелі (Мәзір · Дәлдеу · Жазу · Маршрут · Қабаттар). Қалғаны — мәзірде не төменгі парақта.
 */
@Composable
fun MainScreen(vm: MainViewModel, mapView: MapView, act: MainActivity) {
    val ctx = LocalContext.current
    val edit by vm.edit.collectAsState()
    val online by vm.online.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val busy by vm.busy.collectAsState()
    val base by vm.effectiveBase.collectAsState()
    val pick by vm.pick.collectAsState()
    val menu by vm.menu.collectAsState()
    val sheet by vm.sheet.collectAsState()
    val plan by vm.plan.collectAsState()
    val pin by vm.pin.collectAsState()
    val track by vm.track.collectAsState()
    val follow by vm.follow.collectAsState()
    val northLock by vm.northLock.collectAsState()
    // Тек «жүріп келе жатыр ма» керек — жылдамдық әр секунд өзгергенде бүкіл экран қайта құрылмауы үшін
    val motionState = vm.motion.collectAsState()
    val moving by remember { derivedStateOf { motionState.value.mode != MotionMode.STILL } }
    val followOffAt by vm.followOffAt.collectAsState()
    /** Картаның қазіргі бұрылу бұрышы (компас тілі осыған қарай бұрылады). */
    val bearingState = remember { mutableFloatStateOf(0f) }
    val snack = remember { SnackbarHostState() }
    // Планшет режимі: модульдер жолағы, бүйір панель, desktop модульдері (android/docs/TABLET.md). Телефонда — бұрынғыдай.
    val tablet = isTablet()
    val zvm = act.zones
    val zpage by zvm.page.collectAsState()
    val pvm = act.zhospar
    val ppage by pvm.page.collectAsState()
    val tabletState = rememberUpdatedState(tablet)

    /** Оқиғалар ішінен MapController-ге сілтеме (ол оқиғалармен бірге құрылады). */
    val ctrlRef = remember { arrayOfNulls<MapController>(1) }
    // Картаның оқиғалары → ViewModel
    val controller = remember {
        MapController(ctx, mapView, object : MapEvents {
            override fun onMapTap(lat: Double, lon: Double) {
                when {
                    planTaps() || ptrPick() -> pvm.mapTap(LatLon(lat, lon))
                    zoneTaps() -> if (zvm.tool.value == ZoneTool.POINTS) zvm.addPoint(lat, lon) else zvm.measureTap(ctrlRef[0]?.snap(lat, lon, zvm.snapCandidates()) ?: LatLon(lat, lon))
                    vm.edit.value != null -> vm.addPoint(lat, lon)
                    else -> { vm.select(null); vm.selectRoute(null); vm.selectPlace(null) }
                }
            }
            override fun onMapLongPress(lat: Double, lon: Double) {
                // Ұзақ басу — жаңа белгі: алдымен түрі сұралады (ескерткіш белгісі не өзге нысан)
                if (vm.edit.value == null && vm.pick.value == null) vm.newMarkAt(lat, lon)
            }
            override fun onMonumentTap(id: String) {
                if (ptrPick()) return
                if (vm.edit.value != null) vm.addMonumentToRoute(id) else { vm.selectRoute(null); vm.select(id) }
            }
            override fun onRouteTap(id: String) { vm.select(null); vm.selectRoute(id) }
            override fun onPlaceTap(id: String) = if (ptrPick()) pvm.ptrPickPlace(id) else vm.selectPlace(id)
            override fun onVertexTap(index: Int) = vm.selectVertex(index)
            override fun onVertexMoved(index: Int, lat: Double, lon: Double) = vm.moveVertex(index, lat, lon)
            override fun onCameraIdle(lat: Double, lon: Double, zoom: Double) = vm.rememberCamera(lat, lon, zoom)
            override fun isEditingRoute() = vm.edit.value != null
            override fun onUserGesture() = vm.setFollow(false)
            override fun onBearing(bearing: Double) { if (abs(bearing.toFloat() - bearingState.floatValue) > 0.5f || bearing == 0.0) bearingState.floatValue = bearing.toFloat() }
            override fun onPinTap() = vm.openSheet(Sheet.Pin)
            override fun capturesTaps() = zoneTaps() || planTaps()
            /** «Жоспар», бағыттауыш: елді мекенді картадан таңдау — өзге нысанды басса, сол алынады (сондықтан басу ұсталмайды). */
            private fun ptrPick() = tabletState.value && pvm.page.value == ZhosparPage.PTR && pvm.tap.value == ZhosparTap.PTR && vm.edit.value == null && vm.pick.value == null
            /** «Жоспар»: тірек нүктесін, еркін контурдың, жағдаят белгісінің не мұрттың төбесін қою режимі (планшет). */
            private fun planTaps() = tabletState.value && (pvm.page.value == ZhosparPage.EDIT || pvm.page.value == ZhosparPage.FEAT) && pvm.tap.value != ZhosparTap.NONE && vm.edit.value == null && vm.pick.value == null
            // Өлшеу кезінде нүктелер сүйретілмейді — басу оларға магниттеледі
            override fun canDragZoneVertices() = tabletState.value && zvm.page.value == ZonePage.EDIT && zvm.tool.value == ZoneTool.POINTS &&
                vm.edit.value == null && vm.pick.value == null
            override fun onZoneVertexMoved(index: Int, lat: Double, lon: Double) = zvm.movePoint(index, lat, lon)
            /** Қорғау аймағының нүктелерін қою режимі (планшет). */
            private fun zoneTaps() = tabletState.value && zvm.page.value == ZonePage.EDIT && (zvm.addMode.value || zvm.tool.value != ZoneTool.POINTS) &&
                vm.edit.value == null && vm.pick.value == null
        })
    }
    ctrlRef[0] = controller
    var mapReady by remember { mutableStateOf(false) }
    /** Zoom батырмасы соңғы басылған уақыт — масштаб сызғышы содан кейін біраз көрінеді. */
    var scaleAt by remember { mutableLongStateOf(0L) }
    DisposableEffect(Unit) {
        controller.attach {
            mapReady = true
            val p = vm.prefs.value
            controller.moveTo(p.lastLat, p.lastLon, p.lastZoom, animate = false)
        }
        onDispose { controller.release() }
    }

    // Деректер → карта
    val style by vm.styleJson.collectAsState()
    val monuments by vm.filteredMonuments.collectAsState()
    val allMonuments by vm.monuments.collectAsState()
    val filter by vm.filter.collectAsState()
    val routes by vm.routes.collectAsState()
    val selected by vm.selected.collectAsState()
    val selectedRoute by vm.selectedRoute.collectAsState()
    val loc by vm.location.location.collectAsState()
    LaunchedEffect(mapReady, style) { if (mapReady && style.isNotEmpty()) controller.applyStyle(style) }
    LaunchedEffect(mapReady, monuments, filter, allMonuments) {
        if (mapReady) controller.setMonuments(if (filter.active) monuments else allMonuments)
    }
    LaunchedEffect(mapReady, selected, allMonuments) { if (mapReady) controller.setSelected(vm.monument(selected)) }
    // Ескерткіш таңдалғанда: белгі карточканың (төменгі парақтың) үстінде көрінетіндей карта жылжиды
    LaunchedEffect(mapReady, selected) {
        val m = vm.monument(selected) ?: return@LaunchedEffect
        if (!mapReady) return@LaunchedEffect
        if (controller.zoom() < 13.0) controller.moveTo(m.lat, m.lon, 15.0, animate = false)
        controller.revealAbove(m.lat, m.lon)
    }
    // Өзге нысандар және таңдалғаны (карточка ашылғанда нысан оның үстінде көрінеді)
    val places by vm.places.collectAsState()
    val placeFilter by vm.placeFilter.collectAsState()
    val filteredPlaces by vm.filteredPlaces.collectAsState()
    val selectedPlace by vm.selectedPlace.collectAsState()
    LaunchedEffect(mapReady, places, placeFilter, filteredPlaces) { if (mapReady) controller.setPlaces(if (placeFilter.active) filteredPlaces else places) }
    LaunchedEffect(mapReady, selectedPlace, places) { if (mapReady) controller.setSelectedPlace(vm.place(selectedPlace)) }
    LaunchedEffect(mapReady, selectedPlace) {
        val p = vm.place(selectedPlace) ?: return@LaunchedEffect
        if (!mapReady) return@LaunchedEffect
        if (controller.zoom() < 13.0) controller.moveTo(p.lat, p.lon, 15.0, animate = false)
        controller.revealAbove(p.lat, p.lon)
    }
    // Маршруттар мен тректер картада тек пайдаланушы көрсеткенде («Картада көрсету») не карточкасы ашық тұрғанда көрінеді
    val shownRoutes by vm.shownRoutes.collectAsState()
    LaunchedEffect(mapReady, routes, selectedRoute, shownRoutes, edit?.base?.id) {
        if (mapReady) controller.setRoutes(routes.filter { it.id in shownRoutes || it.id == selectedRoute }, selectedRoute, edit?.base?.id?.ifEmpty { null })
    }
    LaunchedEffect(mapReady, edit) { if (mapReady) controller.setEditRoute(edit?.points ?: emptyList(), edit?.selected ?: -1) }
    // Орын белгісі қозғалыс режиміне қарай: тұрғанда — нүкте, жаяу — нүкте + бағыт трапециясы, көлікте — үшбұрыш.
    // Белгі көрсетілмесе де орын беріледі — камера соған ереді (белгі мен камера бір тегіс қозғалыспен жүреді).
    LaunchedEffect(mapReady) {
        if (!mapReady) return@LaunchedEffect
        combine(vm.location.location, vm.prefs, vm.motion) { l, p, mo -> Triple(l, p.showLocation, mo) }
            .collect { (l, show, mo) ->
                val dir = mo.course?.takeIf { mo.mode != MotionMode.STILL }
                controller.setLocation(l?.latitude, l?.longitude, l?.accuracy ?: 0f, mo.mode, dir, show)
            }
    }
    // GPS-ке еру және навигация көрінісі: орын не қозғалыс өзгерген сайын камера жаңарады
    LaunchedEffect(mapReady, follow) { if (mapReady) controller.setFollowFocus(follow) }
    // (Ағындар тікелей жиналады — жиі өзгерістер бүкіл экранды қайта құрмауы үшін)
    LaunchedEffect(mapReady) {
        if (!mapReady) return@LaunchedEffect
        // Жүріп келе жатқанда (жаяу не көлік) карта өздігінен қозғалыс бағытымен бұрылады — компас солтүстікті бекітпесе
        // және камера орынға еріп тұрса. Тоқтағанда карта соңғы бұрышында қалады.
        combine(vm.location.location, vm.follow, vm.motion, vm.northLock) { l, f, mo, lock ->
            val on = f && l != null
            Triple(on, on && !lock && mo.mode != MotionMode.STILL && mo.course != null, mo.course)
        }.collect { (f, nav, c) ->
            controller.follow(f)
            controller.setNavigation(nav, c?.toDouble())
        }
    }
    LaunchedEffect(mapReady, prefs.navCenter) { if (mapReady) controller.navCenter = prefs.navCenter }
    // Трек жазылып жатқанда: картаны саусақпен жылжытқаннан кейін 15 с ішінде қимыл болмаса, карта қайтадан орынға ереді
    LaunchedEffect(follow, track?.running, followOffAt) {
        if (follow || track?.running != true) return@LaunchedEffect
        delay(15_000)
        vm.setFollow(true)
    }
    LaunchedEffect(mapReady, plan) {
        if (!mapReady) return@LaunchedEffect
        val p = plan
        val r = p?.result as? RouteNetwork.Result.Ok
        controller.setPlan(
            r?.coords ?: emptyList(), listOfNotNull(r?.offStart?.let { listOf(it.from, it.to) }, r?.offEnd?.let { listOf(it.from, it.to) }),
            p?.a?.takeIf { !it.gps }?.let { LatLon(it.lat, it.lon) }, p?.b?.takeIf { !it.gps }?.let { LatLon(it.lat, it.lon) },
        )
        if (r != null) Geo.bounds(r.fullCoords)?.let { controller.fit(it, 64) }
    }
    LaunchedEffect(mapReady, track?.points) { if (mapReady) controller.setTrack(track?.points ?: emptyList()) }
    LaunchedEffect(mapReady, pin) { if (mapReady) controller.setPin(pin?.let { LatLon(it.lat, it.lon) }) }
    LaunchedEffect(Unit) {
        vm.messages.collect { m -> snack.showSnackbar(ctx.getString(m.res, *m.args.toTypedArray())) }
    }
    LaunchedEffect(mapReady) { if (mapReady) zvm.focus.collect { controller.fit(it, 96) } }
    LaunchedEffect(Unit) { zvm.marksChanged.collect { vm.reloadAll() } }
    // «Жоспар» картада: таңдалған ескерткіштің нысандары (контур не тірек нүктесі), өңделіп жатқаны — көк
    LaunchedEffect(mapReady) { if (mapReady) pvm.focus.collect { controller.fit(it, 96) } }
    LaunchedEffect(Unit) { pvm.messages.collect { m -> snack.showSnackbar(ctx.getString(m.res, *m.args.toTypedArray())) } }
    val pobjects by pvm.objects.collectAsState()
    val pdraft by pvm.draft.collectAsState()
    val pmus by pvm.mus.collectAsState()
    val pptr by pvm.ptr.collectAsState()
    val pplan by pvm.plan.collectAsState()
    val pmark by pvm.mark.collectAsState()
    LaunchedEffect(mapReady, tablet, ppage, pobjects, pdraft, pmus, pptr, pplan, pmark) {
        if (!mapReady) return@LaunchedEffect
        if (tablet && ppage != null && ppage != ZhosparPage.PICK) {
            val selId = pdraft?.let { io.github.berikkkk.muragis.core.plan.PlanData.s(it, "id") }
            val shown = pobjects.filter { io.github.berikkkk.muragis.core.plan.PlanData.s(it, "id") != selId } + listOfNotNull(pdraft)
            val rings = ArrayList<Pair<List<LatLon>, Boolean>>(); val pts = ArrayList<Pair<LatLon, Boolean>>(); val mus = ArrayList<Pair<List<LatLon>, Boolean>>()
            for (o in shown) {
                val sel = o === pdraft
                val c = runCatching { io.github.berikkkk.muragis.core.plan.PlanData.contour(o) }.getOrNull()
                if (c != null && c.size >= 3) rings += c.map { LatLon(it[0], it[1]) } to sel
                pvm.point(o)?.let { pts += it to sel }
                pvm.musLines(o).forEach { mus += it to sel }
            }
            val draftLine = if (pdraft != null && io.github.berikkkk.muragis.core.plan.PlanData.s(pdraft!!, "shape") == "free") pvm.contourPts() else emptyList()
            val dashed = ArrayList<List<LatLon>>()
            if (pmus.isNotEmpty()) { dashed += pmus; pmus.forEach { pts += it to true } }
            // Бағыттауыш: бастапқы нүктеден елді мекенге үзік сызық (өңделіп жатса — өңделгені)
            val pd = pptr
            val ptrPt = if (ppage == ZhosparPage.PTR) pd?.let { d -> if (d.lat != null && d.lon != null) LatLon(d.lat, d.lon) else null }
                else (pplan?.get("ptr") as? kotlinx.serialization.json.JsonObject)?.let { pvm.point(it) }
            val ptrFrom = if (ppage == ZhosparPage.PTR) pd?.from.orEmpty() else pplan?.let { io.github.berikkkk.muragis.core.plan.PlanData.s(it, "ptr_from") }.orEmpty()
            if (ptrPt != null) { pvm.ptrOrigin(ptrFrom)?.let { dashed += listOf(it, ptrPt) }; pts += ptrPt to (ppage == ZhosparPage.PTR) }
            controller.setPlanObjects(rings, pts, draftLine, mus, dashed)
        } else controller.setPlanObjects(emptyList(), emptyList(), emptyList())
    }
    // Жағдаят белгілері (өңделіп жатқаны — көк)
    val pfeatures by pvm.features.collectAsState()
    val pfdraft by pvm.fdraft.collectAsState()
    LaunchedEffect(mapReady, tablet, ppage, pfeatures, pfdraft) {
        if (!mapReady) return@LaunchedEffect
        if (tablet && ppage != null && ppage != ZhosparPage.PICK) {
            val PD = io.github.berikkkk.muragis.core.plan.PlanData
            val selId = pfdraft?.let { PD.s(it, "id") }
            val areas = ArrayList<Pair<List<LatLon>, Boolean>>(); val lines = ArrayList<Pair<List<LatLon>, Boolean>>(); val pts = ArrayList<Pair<LatLon, Boolean>>()
            for (f in pfeatures.filter { PD.s(it, "id") != selId } + listOfNotNull(pfdraft)) {
                val sel = f === pfdraft
                val ring = (f["pts"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { e -> (e as? kotlinx.serialization.json.JsonArray)?.let { a ->
                    val la = (a.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull(); val lo = (a.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
                    if (la != null && lo != null) LatLon(la, lo) else null } } ?: emptyList()
                when (pvm.featCat(PD.s(f, "kind"))) {
                    "area" -> if (ring.size >= 3) areas += ring to sel else if (ring.size == 2) lines += ring to sel
                    "line" -> lines += ring to sel
                    else -> pvm.point(f)?.let { pts += it to sel }
                }
                if (sel) ring.forEach { pts += it to true }
            }
            controller.setPlanFeatures(areas, lines, pts)
        } else controller.setPlanFeatures(emptyList(), emptyList(), emptyList())
    }
    // Өлшемдер картада (тек өңдеу беті ашық тұрғанда)
    val zmeasures by zvm.measures.collectAsState()
    val zpending by zvm.pending.collectAsState()
    LaunchedEffect(mapReady, tablet, zpage, zmeasures, zpending) {
        if (!mapReady) return@LaunchedEffect
        if (tablet && zpage == ZonePage.EDIT) {
            val lines = zmeasures.flatMap { m -> if (m.compass) listOf(io.github.berikkkk.muragis.core.zones.ZoneGeometry.circleRing(m.a, m.len).let { it + it.first() }, listOf(m.a, m.b)) else listOf(listOf(m.a, m.b)) }
            controller.setMeasures(lines, zmeasures.flatMap { listOf(it.a, it.b) } + listOfNotNull(zpending))
        } else controller.setMeasures(emptyList(), emptyList())
    }
    LaunchedEffect(Unit) { vm.zonesPatched.collect { zvm.onZonesPatched(it) } }
    LaunchedEffect(Unit) {
        act.decrees.messages.collect { m -> snack.showSnackbar(ctx.getString(m.res, *m.args.toTypedArray())) }
    }
    LaunchedEffect(Unit) {
        zvm.messages.collect { m -> snack.showSnackbar(ctx.getString(m.res, *m.args.toTypedArray())) }
    }
    // Қорғау аймағы картада: панель ашық тұрғанда — ағымдағы аймақ (шекара нүктелері және есептелген аймақтар)
    val zdraft by zvm.draft.collectAsState()
    val zresult by zvm.result.collectAsState()
    LaunchedEffect(mapReady, tablet, zpage, zdraft, zresult) {
        if (!mapReady) return@LaunchedEffect
        if (tablet && zpage == ZonePage.EDIT) {
            val rings = (zresult as? io.github.berikkkk.muragis.core.zones.ZoneGeometry.Outcome.Ok)?.r?.ccw ?: emptyList()
            controller.setZones(rings, ZONE_COLORS, zdraft.pts)
        } else controller.setZones(emptyList(), ZONE_COLORS, emptyList())
    }

    // «Артқа»: мәзір беті → мәзір → парақ → таңдау режимі → таңдалған нысан
    BackHandler(enabled = menu != null || sheet != null || pick != null || selected != null || selectedRoute != null || selectedPlace != null) {
        when {
            menu != null -> if (menu != MenuPage.ROOT) vm.openMenu(menu!!.parent) else vm.closeMenu()
            sheet != null -> if (sheet == Sheet.TrackStop) vm.resumeTrack() else vm.openSheet(null)
            pick != null -> when (pick) {
                Pick.EDITOR -> vm.cancelEditorPick()
                Pick.PLACE_EDITOR -> vm.cancelPlaceEditorPick()
                Pick.MONUMENT, Pick.MARK, Pick.PLACE -> vm.setPick(null)
                else -> { vm.setPick(null); vm.openSheet(Sheet.Plan) }
            }
            else -> { vm.select(null); vm.selectRoute(null); vm.selectPlace(null) }
        }
    }

    BackHandler(enabled = tablet && ppage != null && menu == null && sheet == null) {
        when {
            pvm.tap.value != ZhosparTap.NONE -> pvm.setTap(ZhosparTap.NONE)
            ppage == ZhosparPage.EDIT -> pvm.cancelEdit()
            ppage == ZhosparPage.FEAT -> pvm.cancelFeature()
            ppage == ZhosparPage.PTR || ppage == ZhosparPage.PLACES -> pvm.cancelPtr()
            else -> pvm.close()
        }
    }
    BackHandler(enabled = tablet && zpage != null && menu == null && sheet == null) {
        if (zvm.addMode.value) zvm.setAddMode(false) else zvm.close()
    }

    val locate: () -> Unit = {
        act.withLocation {
            vm.updatePrefs { it.copy(showLocation = true) }
            vm.location.setTracking(true)
            vm.setFollow(true)
            val l = vm.location.location.value
            // Масштаб — кемінде көше деңгейі ([LOCATE_ZOOM]); одан да жақын болса — өзгермейді
            if (l != null) controller.moveTo(l.latitude, l.longitude, maxOf(controller.zoom(), LOCATE_ZOOM))
            else { vm.toast(R.string.msg_gps_wait); vm.location.requestFix { f -> f?.let { controller.moveTo(it.latitude, it.longitude, maxOf(controller.zoom(), LOCATE_ZOOM)) } } }
        }
    }

    // Навигация не трек жазу кезінде экран өшпейді
    val view = androidx.compose.ui.platform.LocalView.current
    val keepOn = (follow && moving) || track?.running == true
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }
    /** «Дәлдеу» қосулы тұрғанда қайта басылды — GPS-ті өшіруді растау (кездейсоқ түртуден қорғау). */
    var askGpsOff by remember { mutableStateOf(false) }
    /** Жазу басталды, бірақ фонда жұмыс істеуге рұқсат толық емес — түсіндіру терезесі. */
    var askBackground by remember { mutableStateOf(false) }

    val outsideOffline by vm.outsideOffline.collectAsState()
    // Векторлық офлайн карталардағы жазулар интерфейс тілінде
    val ruUi = uiLang() == io.github.berikkkk.muragis.core.model.Lang.RU
    LaunchedEffect(ruUi) { vm.setUiLang(ruUi) }

    Scaffold { pad ->
      Row(Modifier.fillMaxSize().padding(pad)) {
        if (tablet) {
            // Бүйір панель: карта жанында көрініп тұрады (мәзір беттері не desktop модулі)
            if (ppage != null) ZhosparPanel(pvm, vm, controller, act, Modifier.fillMaxHeight().width(SIDE_PANEL_WIDTH))
            else if (zpage != null) ZonesPanel(zvm, vm, controller, act, Modifier.fillMaxHeight().width(SIDE_PANEL_WIDTH))
            else if (menu != null) Box(Modifier.fillMaxHeight().width(SIDE_PANEL_WIDTH)) { MenuScreen(vm, menu!!, controller, act) }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
            if (pick != null) Crosshair()
            if (busy) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth())
            // Жүктелген (офлайн) картаның шегінен шыққанда
            if (outsideOffline && edit == null && menu == null && sheet != Sheet.Layers) Text(
                stringResource(R.string.not_downloaded_here), color = Chrome.fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp, start = 16.dp, end = 16.dp)
                    .shadow(6.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Chrome.bg)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )

            val layersOpen = sheet == Sheet.Layers
            when {
                edit != null -> RoutesPane(vm, controller)
                pick != null -> PickBar(vm, pick!!, controller, act)
                !layersOpen -> {
                    SideButtons(
                        prefs.zoomLeft, bearing = { bearingState.floatValue }, northLock = northLock,
                        onZoom = { controller.zoomBy(it); scaleAt = android.os.SystemClock.elapsedRealtime() },
                        onCompass = { if (vm.toggleNorthLock()) controller.northUp() },
                        onMark = { vm.setPick(Pick.MARK) },
                    )
                    ScaleBar(controller, onLeft = !prefs.zoomLeft, shownAt = scaleAt)
                    Dock(
                        top = prefs.barTop, online = online, offlineTitle = base?.takeIf { it.isOffline }?.title, attribution = base?.attribution.orEmpty(),
                        loc = if (prefs.showLocation && act.hasLocation()) loc else null, gpsOn = prefs.showLocation && act.hasLocation(),
                        follow = follow, track = track, planActive = plan != null,
                        filters = buildList {
                            if (filter.active) add(MapFilterInfo(stringResource(R.string.map_filter_chip, monuments.size, allMonuments.size),
                                { vm.openMenu(MenuPage.MONUMENTS) }, { vm.setFilter(MonumentFilter()) }))
                            if (placeFilter.active) add(MapFilterInfo(stringResource(R.string.map_filter_chip_places, filteredPlaces.size, places.size),
                                { vm.openMenu(MenuPage.PLACES) }, { vm.setPlaceFilter(PlaceFilter()) }))
                        },
                        // Планшетте модульдер де осы жолақта (бөлек модульдер жолағы жоқ — функциялар қайталанбайды)
                        modules = if (tablet) TabletModules(zonesOn = zpage != null, planOn = ppage != null,
                            onZones = { vm.closeMenu(); pvm.close(); if (zpage != null) zvm.close() else zvm.open() },
                            onPlan = { vm.closeMenu(); zvm.close(); if (ppage != null) pvm.close() else pvm.open() }) else null,
                        menuOn = tablet && menu != null,
                        onMenu = { if (tablet) { zvm.close(); pvm.close(); if (menu != null) vm.closeMenu() else vm.openMenu() } else vm.openMenu() },
                        onLocate = {
                            when {
                                !(follow && prefs.showLocation && act.hasLocation()) -> locate()
                                track?.running == true -> vm.toast(R.string.msg_gps_needed_rec)
                                else -> askGpsOff = true
                            }
                        },
                        onRec = {
                            val t = track
                            when {
                                t == null -> act.withLocation {
                                    act.askNotifications()
                                    vm.updatePrefs { it.copy(showLocation = true) }
                                    vm.location.setTracking(true)
                                    vm.startTrack()
                                    if (!vm.bgAskOff && (!act.hasBackgroundLocation() || !act.ignoresBatteryOptimizations())) askBackground = true
                                }
                                t.running -> vm.askStopTrack()
                                else -> vm.openSheet(Sheet.TrackStop)
                            }
                        },
                        onRoute = { act.withLocation { vm.location.setTracking(true) }; vm.openPlan() },
                        onLayers = { vm.openSheet(Sheet.Layers) },
                        onStrip = {
                            val l = loc
                            if (l != null && prefs.showLocation) vm.openSheet(Sheet.Copy(l.latitude, l.longitude, ctx.getString(R.string.copy_title_gps)))
                            else locate()
                        },
                    )
                }
            }

            if (askGpsOff) ChromeTheme {
                ConfirmDialog(stringResource(R.string.confirm_gps_off), stringResource(R.string.gps_off), onConfirm = { vm.stopGps() }, onDismiss = { askGpsOff = false })
            }
            if (askBackground) ChromeTheme { BackgroundDialog(vm, act, onClose = { askBackground = false }, closeWhenGranted = true) }

            // Таңдалған ескерткіш / маршрут — төменгі парақ
            // Планшетте мәзір беті бүйір панельде — карточка картада көрінеді
            if (edit == null && pick == null && sheet == null && (menu == null || tablet)) {
                val m = vm.monument(selected)
                val r = routes.firstOrNull { it.id == selectedRoute }
                val pl = vm.place(selectedPlace)
                if (m != null) MapSheet(onDismiss = { vm.select(null) }, maxHeightFraction = 0.6f) { MonumentCardContent(vm, m, prefs.dataLang, prefs.coordFormatDms) }
                else if (pl != null) MapSheet(onDismiss = { vm.selectPlace(null) }, maxHeightFraction = 0.5f) { PlaceCardContent(vm, pl, prefs.dataLang, prefs.coordFormatDms) }
                else if (r != null) MapSheet(onDismiss = { vm.selectRoute(null) }, maxHeightFraction = 0.6f) { RouteCardContent(vm, r, controller) }
            }

            when (val s = sheet) {
                is Sheet.Copy -> MapSheet(onDismiss = { vm.openSheet(null) }) { CopySheet(vm, s) }
                Sheet.Layers -> MapsPane(vm, controller, act, onClose = { vm.openSheet(null) })
                Sheet.Plan -> MapSheet(onDismiss = { vm.openSheet(null) }, maxHeightFraction = 0.72f) { PlanSheet(vm, act) }
                Sheet.TrackStop -> track?.let { t -> MapSheet(onDismiss = { vm.resumeTrack() }) { TrackStopSheet(vm, t) } }
                Sheet.Pin -> pin?.let { p -> MapSheet(onDismiss = { vm.openSheet(null) }) { PinSheet(vm, p) } }
                null -> {}
            }

            if (menu != null && !tablet) MenuScreen(vm, menu!!, controller, act)

            SnackbarHost(snack, Modifier.align(if (prefs.barTop) Alignment.BottomCenter else Alignment.TopCenter).padding(top = 8.dp, bottom = 8.dp))
        }
      }
    }

    // Терезелер (бөлімге тәуелсіз)
    val editor by vm.editor.collectAsState()
    editor?.let { MonumentEditorDialog(vm, it, controller, act) }
    val placeEditor by vm.placeEditor.collectAsState()
    placeEditor?.let { PlaceEditorDialog(vm, it, controller, act) }
    val routeSaving by vm.routeSaving.collectAsState()
    if (routeSaving) edit?.let { e -> RouteSavePanel(vm, e) { vm.setRouteSaving(false) } }
    val markChoice by vm.markChoice.collectAsState()
    if (markChoice != null) MarkChoiceDialog(vm)
    val pending by vm.pending.collectAsState()
    pending?.let { PendingPointsDialog(vm, it) }
    val report by vm.mapImport.collectAsState()
    report?.let { MapImportReportDialog(vm, it, controller) }
    // Қаулылар — атау сәйкестендіру (планшет)
    val decreesOpen by act.decrees.open.collectAsState()
    if (tablet && decreesOpen) ChromeTheme { DecreesDialog(act.decrees) }
}

/** Картаның ортасындағы нысана (нүктені дәл қою үшін картаны жылжытады). */
@Composable
fun Crosshair() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(52.dp))
        Icon(Icons.Filled.Add, null, tint = Color(0xFF14130F), modifier = Modifier.size(46.dp))
    }
}

/** Zoom (+/−) және оның астында «Белгі қою»: картаның оң не сол жағында (баптаудан). */
@Composable
private fun BoxScope.SideButtons(left: Boolean, bearing: () -> Float, northLock: Boolean, onZoom: (Double) -> Unit, onCompass: () -> Unit, onMark: () -> Unit) {
    Column(
        Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.shadow(6.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Chrome.bg)) {
            ChromeIconButton(Icons.Filled.Add, stringResource(R.string.zoom_in)) { onZoom(1.0) }
            Box(Modifier.width(52.dp).height(1.dp).background(Color(0x17FFFFFF)))
            ChromeIconButton(Icons.Filled.Remove, stringResource(R.string.zoom_out)) { onZoom(-1.0) }
        }
        CompassButton(bearing, northLock, onCompass)
        Box(
            Modifier.size(width = 52.dp, height = 56.dp).shadow(6.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Chrome.accent)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.place_mark), onClick = onMark),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.AddLocationAlt, stringResource(R.string.place_mark), tint = Chrome.onAccent) }
    }
}

/**
 * Масштаб сызғышы (тік): zoom батырмасы басылғанда ғана көрінеді, ~2,5 с кейін сөнеді. Zoom батырмаларына қарама-қарсы
 * жақта — батырмалар оңда болса, сызғыш солда, және керісінше. Ұзындығы — 1, 2, 5 × 10ⁿ метрдің бірі (~110 dp-ге жуық).
 */
@Composable
private fun BoxScope.ScaleBar(controller: MapController, onLeft: Boolean, shownAt: Long) {
    var visible by remember { mutableStateOf(false) }
    var mpd by remember { mutableStateOf(0.0) }
    LaunchedEffect(shownAt) {
        if (shownAt == 0L) return@LaunchedEffect
        visible = true
        while (android.os.SystemClock.elapsedRealtime() - shownAt < 2500) { mpd = controller.metersPerDp(); delay(40) }
        visible = false
    }
    val (meters, lenDp) = niceScale(mpd)
    AnimatedVisibility(visible && meters > 0, enter = fadeIn(), exit = fadeOut(),
        modifier = Modifier.align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 20.dp)) {
        val label = @Composable {
            Text(if (meters < 1000) "${meters.toInt()} м" else "${(meters / 1000).toInt()} км", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                style = TextStyle(shadow = Shadow(Color(0xCC000000), blurRadius = 6f)))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!onLeft) label()
            Box(Modifier.width(3.dp).height(lenDp.dp).shadow(2.dp, RoundedCornerShape(2.dp)).clip(RoundedCornerShape(2.dp)).background(Color.White))
            if (onLeft) label()
        }
    }
}

/** Сызғыштың «әдемі» ұзындығы: метр және оған сай dp (ең көбі ~110 dp). */
private fun niceScale(metersPerDp: Double): Pair<Double, Float> {
    if (metersPerDp <= 0 || metersPerDp.isNaN()) return 0.0 to 0f
    val max = metersPerDp * 110
    val p = Math.pow(10.0, Math.floor(Math.log10(max)))
    val m = listOf(5.0, 2.0, 1.0).map { it * p }.first { it <= max }
    return m to (m / metersPerDp).toFloat()
}

/** «Дәлдеу» басылғанда карта кемінде осы масштабқа жақындайды (~1 м/px: көшелер, үйлер, соқпақтар көрінеді). */
private const val LOCATE_ZOOM = 17.0

/**
 * Компас (zoom батырмаларының астында): тілі әрдайым солтүстікті көрсетеді (карта бұрылса — бірге бұрылады).
 * Басқанда — карта солтүстікке бағытталады және жүріп келе жатса да бұрылмайды (жиегі ерекшеленеді); қайта басқанда —
 * карта қайтадан қозғалыс бағытымен өздігінен бұрылады.
 */
@Composable
private fun CompassButton(bearing: () -> Float, northLock: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (northLock) R.string.compass_heading else R.string.compass_north)
    Box(
        Modifier.size(width = 52.dp, height = 56.dp).shadow(6.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Chrome.bg)
            .then(if (northLock) Modifier.border(2.dp, Chrome.accent, RoundedCornerShape(16.dp)) else Modifier)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(34.dp).graphicsLayer { rotationZ = -bearing() }) {
            val cx = size.width / 2f; val cy = size.height / 2f
            val hw = size.width * 0.16f; val hl = size.height * 0.40f
            val north = Path().apply { moveTo(cx, cy - hl); lineTo(cx + hw, cy); lineTo(cx - hw, cy); close() }
            val south = Path().apply { moveTo(cx, cy + hl); lineTo(cx + hw, cy); lineTo(cx - hw, cy); close() }
            drawPath(north, Chrome.rec)
            drawPath(south, Chrome.fg)
            drawCircle(Chrome.bg, radius = hw * 0.45f, center = Offset(cx, cy))
        }
    }
}

@Composable
private fun ChromeIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(width = 52.dp, height = 56.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Chrome.fg)
    }
}

/**
 * Координата жолағы мен құралдар панелі бір блокта: панель төменде болса — жолақ оның дәл үстінде,
 * жоғарыда болса — дәл астында. Жазу жүріп жатса — жолақтың қасында жазу күйі.
 */
@Composable
private fun BoxScope.Dock(
    top: Boolean, online: Boolean, offlineTitle: String?, attribution: String,
    loc: android.location.Location?, gpsOn: Boolean, follow: Boolean, track: TrackRec?, planActive: Boolean,
    filters: List<MapFilterInfo>, modules: TabletModules?, menuOn: Boolean,
    onMenu: () -> Unit, onLocate: () -> Unit, onRec: () -> Unit, onRoute: () -> Unit, onLayers: () -> Unit, onStrip: () -> Unit,
) {
    val parts = buildList<@Composable () -> Unit> {
        if (!online) add { OfflineChip(offlineTitle) }
        filters.forEach { f -> add { FilterChipBar(f) } }
        if (track != null) add { RecRow(track, onRec) }
        add { CoordStrip(loc, gpsOn, onStrip) }
        add { ToolBar(follow, track, planActive, modules, menuOn, onMenu, onLocate, onRec, onRoute, onLayers) }
    }
    Column(
        Modifier.align(if (top) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (if (top) parts.reversed() else parts).forEach { it() }
    }
    // Негізгі картаның атрибуциясы (лицензия талабы) — әрқашан көрінеді
    if (attribution.isNotBlank()) Surface(
        color = Color(0xB3FFFFFF), shape = RoundedCornerShape(6.dp),
        modifier = Modifier.align(if (top) Alignment.BottomStart else Alignment.TopStart).padding(4.dp),
    ) { Text(attribution, fontSize = 9.sp, color = Color.DarkGray, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)) }
}

/** Картада сүзгі қолданылып тұр (ескерткіштер не өзге нысандар): мәтіні, түрткенде — тізім, ✕ — сүзгіні тазалау. */
private class MapFilterInfo(val text: String, val onOpen: () -> Unit, val onClear: () -> Unit)

@Composable
private fun FilterChipBar(f: MapFilterInfo) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xF023241F)).clickable(onClick = f.onOpen).padding(start = 12.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Filled.FilterList, null, tint = Chrome.accent, modifier = Modifier.size(16.dp))
        Text(f.text, color = Chrome.fg, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = f.onClear, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Close, stringResource(R.string.reset), tint = Chrome.dim, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun OfflineChip(title: String?) {
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xF023241F)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Filled.WifiOff, null, tint = Chrome.fg, modifier = Modifier.size(16.dp))
        Text(if (title != null) stringResource(R.string.offline_using, title) else stringResource(R.string.offline_no_map),
            color = Chrome.fg, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RecRow(t: TrackRec, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(t.running) { while (t.running) { now = android.os.SystemClock.elapsedRealtime(); delay(1000) } }
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xF023241F)).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (t.running) Chrome.rec else Chrome.dim))
        Text(
            (if (t.running) "" else stringResource(R.string.rec_paused) + " · ") + fmtDuration(t.elapsedMs(now)) + " · " + fmtLength(t.distance),
            color = Chrome.fg, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1,
        )
        Box(Modifier.height(34.dp).clip(RoundedCornerShape(9.dp)).background(Chrome.bg3).clickable(onClick = onStop).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(if (t.running) R.string.rec_stop else R.string.rec_decide), color = Chrome.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Координата жолағы: тек ондық градус және GPS дәлдігі. Түрткенде бірден көшірмейді — пішім таңдау парағы ашылады. */
@Composable
private fun CoordStrip(loc: android.location.Location?, gpsOn: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).shadow(4.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Color(0xF023241F))
            .clickable(role = Role.Button, onClick = onClick).padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Place, null, tint = Chrome.accent, modifier = Modifier.size(18.dp))
        if (loc != null) {
            Text(Utm.formatDd(loc.latitude, loc.longitude), color = Chrome.fg, fontFamily = FontFamily.Monospace, fontSize = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val acc = loc.accuracy.toInt()
            Box(Modifier.size(8.dp).clip(CircleShape).background(when { acc <= 10 -> Chrome.ok; acc <= 30 -> Chrome.warn; else -> Chrome.rec }))
            Text(stringResource(R.string.accuracy_m, acc), color = Chrome.dim, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        } else {
            Text(stringResource(if (gpsOn) R.string.gps_searching else R.string.gps_tap_enable), color = Chrome.dim, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Chrome.dim, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ToolBar(follow: Boolean, track: TrackRec?, planActive: Boolean, modules: TabletModules?, menuOn: Boolean,
                    onMenu: () -> Unit, onLocate: () -> Unit, onRec: () -> Unit, onRoute: () -> Unit, onLayers: () -> Unit) {
    Row(Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(Chrome.bg).padding(6.dp)) {
        ToolButton(Icons.Filled.Menu, stringResource(R.string.tb_menu), if (menuOn) Chrome.accent else Chrome.fg, onMenu)
        ToolButton(if (follow) Icons.Filled.MyLocation else Icons.Outlined.LocationSearching, stringResource(R.string.tb_locate), if (follow) Chrome.accent else Chrome.fg, onLocate)
        ToolButton(Icons.Filled.FiberManualRecord, stringResource(if (track?.running == true) R.string.tb_recording else R.string.tb_record),
            if (track != null) Chrome.rec else Chrome.fg, onRec)
        ToolButton(Icons.Filled.Route, stringResource(R.string.tb_route), if (planActive) Chrome.accent else Chrome.fg, onRoute)
        if (modules != null) {
            ToolButton(Icons.Filled.Shield, stringResource(R.string.rail_zones), if (modules.zonesOn) Chrome.accent else Chrome.fg, modules.onZones)
            ToolButton(Icons.Filled.Architecture, stringResource(R.string.rail_plan), if (modules.planOn) Chrome.accent else Chrome.fg, modules.onPlan)
        }
        ToolButton(Icons.Filled.Layers, stringResource(R.string.tb_layers), Chrome.fg, onLayers)
    }
}

/** Планшеттегі desktop модульдері (астыңғы құралдар жолағында): Қорғау аймағы, Жоспар. Телефонда — жоқ. */
private class TabletModules(val zonesOn: Boolean, val planOn: Boolean, val onZones: () -> Unit, val onPlan: () -> Unit)

@Composable
private fun androidx.compose.foundation.layout.RowScope.ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = tint, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Нысана режимі: жаңа ескерткіш не маршруттың А/Б нүктесі. */
@Composable
private fun BoxScope.PickBar(vm: MainViewModel, pick: Pick, controller: MapController, act: MainActivity) {
    val loc by vm.location.location.collectAsState()
    ChromeTheme {
        Surface(color = Chrome.bg, contentColor = Chrome.fg, shape = RoundedCornerShape(20.dp), shadowElevation = 8.dp,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(when (pick) {
                    Pick.MARK, Pick.MONUMENT -> R.string.pick_mark_hint; Pick.EDITOR -> R.string.pick_editor_hint
                    Pick.PLACE -> R.string.pick_place_hint; Pick.PLACE_EDITOR -> R.string.pick_place_editor_hint
                    Pick.PLAN_A -> R.string.pick_a_hint; Pick.PLAN_B -> R.string.pick_b_hint
                }), color = Chrome.dim, fontSize = 14.sp)
                if (pick != Pick.PLAN_A && pick != Pick.PLAN_B) BigButton(
                    if (loc != null) stringResource(R.string.pick_my_location_acc, loc!!.accuracy.toInt()) else stringResource(R.string.my_location),
                    Modifier.fillMaxWidth(), icon = { Icon(Icons.Filled.MyLocation, null, Modifier.size(20.dp)) },
                ) {
                    if (pick == Pick.MONUMENT || pick == Pick.MARK || pick == Pick.PLACE) { vm.setPick(null); act.withLocation { vm.newMarkAtGps(pick) } }
                    else act.withLocation {
                        vm.toast(R.string.msg_gps_wait)
                        vm.location.requestFix { l ->
                            if (l == null) vm.toast(R.string.err_no_gps)
                            else if (pick == Pick.PLACE_EDITOR) vm.placeEditorPicked(l.latitude, l.longitude) else vm.editorPicked(l.latitude, l.longitude)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigButton(stringResource(R.string.cancel), Modifier.weight(1f)) {
                        when (pick) {
                            Pick.EDITOR -> vm.cancelEditorPick(); Pick.PLACE_EDITOR -> vm.cancelPlaceEditorPick()
                            Pick.MONUMENT, Pick.MARK, Pick.PLACE -> vm.setPick(null)
                            else -> { vm.setPick(null); vm.openSheet(Sheet.Plan) }
                        }
                    }
                    BigButton(stringResource(R.string.this_point), Modifier.weight(1f), primary = true) {
                        controller.center()?.let { (la, lo) ->
                            when (pick) {
                                Pick.MARK -> vm.newMarkAt(la, lo); Pick.MONUMENT -> vm.newMonumentAt(la, lo); Pick.PLACE -> vm.newPlaceAt(la, lo)
                                Pick.EDITOR -> vm.editorPicked(la, lo); Pick.PLACE_EDITOR -> vm.placeEditorPicked(la, lo)
                                else -> vm.pickPlanAt(la, lo)
                            }
                        }
                    }
                }
            }
        }
    }
}

fun fmtDuration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(java.util.Locale.ROOT, "%02d:%02d", s / 60, s % 60)
}
