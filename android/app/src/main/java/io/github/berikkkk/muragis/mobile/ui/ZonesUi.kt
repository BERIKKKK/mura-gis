package io.github.berikkkk.muragis.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.berikkkk.muragis.core.geo.Coords
import io.github.berikkkk.muragis.core.geo.Geo
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.zones.NipdExport
import io.github.berikkkk.muragis.core.zones.ZoneGeoJson
import io.github.berikkkk.muragis.core.zones.ZoneGeometry
import io.github.berikkkk.muragis.core.zones.ZoneLegal
import io.github.berikkkk.muragis.core.zones.ZoneRecords
import io.github.berikkkk.muragis.mobile.R
import io.github.berikkkk.muragis.mobile.map.MapController

/** Аймақ түстері (desktop: ZONES). */
val ZONE_COLORS = ZoneGeoJson.ZONES.map { it.color }
private fun hex(c: String) = Color(android.graphics.Color.parseColor(c))

/** Ескерткіш түрінің атауы («Мәліметтер» → Түрі). */
@Composable
private fun typeLabel(t: String) = stringResource(when (t) {
    "archeo" -> R.string.zone_type_archeo; "ensemble" -> R.string.zone_type_ensemble; "arch" -> R.string.zone_type_arch
    "art" -> R.string.zone_type_art; "sacred" -> R.string.zone_type_sacred; else -> R.string.zone_type_custom
})

@Composable
fun zoneName(i: Int): String = ZoneGeoJson.zoneName(i, uiLang())

/**
 * «Қорғау аймағы» бүйір панелі (планшет). Тізім (сақталған аймақтар) не өңдеу беті; карта көрініп тұрады —
 * нүктелер картаны басу арқылы қойылады ([ZonesViewModel.addMode]).
 */
@Composable
fun ZonesPanel(zvm: ZonesViewModel, vm: MainViewModel, controller: MapController, act: MainActivity, modifier: Modifier = Modifier) {
    val page by zvm.page.collectAsState()
    ChromeTheme {
        Surface(color = Chrome.bg, contentColor = Chrome.fg, modifier = modifier) {
          Column {
            val working by zvm.working.collectAsState()
            working?.let { w ->
                Text(w, fontSize = 13.sp, color = Chrome.dim, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp))
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp))
            }
            when (page) {
                ZonePage.LIST -> ZoneList(zvm, vm, controller, act)
                ZonePage.EDIT -> ZoneEditor(zvm, vm, controller, act)
                null -> {}
            }
          }
        }
    }
    val nipd by zvm.nipd.collectAsState()
    nipd?.let { ChromeTheme { NipdDialog(zvm, it) } }
}

@Composable
private fun PanelHeader(title: String, onBack: (() -> Unit)?, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = if (onBack == null) 6.dp else 0.dp), maxLines = 2)
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
    }
}

/* ======================= Тізім ======================= */

@Composable
private fun ZoneList(zvm: ZonesViewModel, vm: MainViewModel, controller: MapController, act: MainActivity) {
    val saved by zvm.saved.collectAsState()
    val prefs by vm.prefs.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) zvm.importFile(uri) }
    val saveGeo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri -> if (uri != null) zvm.exportGeoJson(uri, true, false) }
    val list = saved.filter { q.isBlank() || it.f("name").contains(q, true) || it.f("name_ru").contains(q, true) || it.f("district").contains(q, true) }
    var docOpen by remember { mutableStateOf(false) }
    if (docOpen) DocDialog(zvm, combined = true, onDismiss = { docOpen = false })
    val plan by zvm.syncPlan.collectAsState()
    plan?.let { p ->
        val lines = listOfNotNull(
            if (p.linked > 0) stringResource(R.string.zone_sync_l_linked, p.linked) else null,
            if (p.created.isNotEmpty()) stringResource(R.string.zone_sync_l_created, p.created.size) else null,
            if (p.markPatches.isNotEmpty()) stringResource(R.string.zone_sync_l_marks, p.markPatches.size) else null,
            if (p.zoneUpdates > 0) stringResource(R.string.zone_sync_l_zones, p.zoneUpdates) else null,
        )
        ConfirmDialog(stringResource(R.string.zone_sync_confirm, lines.joinToString("; ")), stringResource(R.string.zone_sync_all), onConfirm = { zvm.runSync() }, onDismiss = { zvm.cancelSync() })
    }
    Column(Modifier.fillMaxSize()) {
        PanelHeader(stringResource(R.string.zones_title), null) { zvm.close() }
        Column(Modifier.padding(horizontal = 14.dp)) {
            Text(stringResource(R.string.zones_sub), color = Chrome.dim, fontSize = 13.sp)
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(stringResource(R.string.zone_new), Modifier.weight(1f), primary = true, icon = { Icon(Icons.Filled.Add, null) }) { zvm.newZone() }
                BigButton(stringResource(R.string.import_data), Modifier.weight(1f)) { open.launch(arrayOf("application/geo+json", "application/json", "*/*")) }
            }
            TextButton(onClick = { act.decrees.openManager() }) { Text(stringResource(R.string.dm_title)) }
            ChromeSearch(q, { q = it }, stringResource(R.string.zone_search), Modifier.padding(top = 10.dp))
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { ChromeLabel(stringResource(R.string.zones_saved, saved.size)) }
            if (saved.isEmpty()) item { Text(stringResource(R.string.zones_empty), color = Chrome.dim, fontSize = 14.sp) }
            itemsIndexed(list, key = { _, z -> z.id }) { _, z ->
                OptionRow(z.name(prefs.dataLang).ifBlank { "—" }, listOf(z.f("district"), z.updatedAt.take(10)).filter { it.isNotBlank() }.joinToString(" · ")) {
                    zvm.edit(z)
                    Geo.bounds(z.pts)?.let { controller.fit(it, 96) }
                }
            }
            item { Spacer(Modifier.size(12.dp)) }
        }
        if (saved.isNotEmpty()) Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(stringResource(R.string.zone_export_geo_all), Modifier.weight(1f)) { saveGeo.launch(zvm.suggestedGeoName(true)) }
                BigButton(stringResource(R.string.nipd_export_all), Modifier.weight(1f)) { zvm.openNipd(true) }
            }
            BigButton(stringResource(R.string.zone_doc_combined), Modifier.fillMaxWidth(), primary = true) { docOpen = true }
            TextButton(onClick = { zvm.planSync() }) { Text(stringResource(R.string.zone_sync_all)) }
        }
    }
}

/* ======================= Өңдеу ======================= */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoneEditor(zvm: ZonesViewModel, vm: MainViewModel, controller: MapController, act: MainActivity) {
    val d by zvm.draft.collectAsState()
    val dirty by zvm.dirty.collectAsState()
    val addMode by zvm.addMode.collectAsState()
    val result by zvm.result.collectAsState()
    val legal by zvm.legal.collectAsState()
    val method by zvm.method.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val monuments by vm.monuments.collectAsState()
    val loc by vm.location.location.collectAsState()
    var askLeave by remember { mutableStateOf<(() -> Unit)?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    var askClear by remember { mutableStateOf(false) }
    var pickMark by remember { mutableStateOf(false) }
    var coordText by rememberSaveable { mutableStateOf("") }
    var coordErr by remember { mutableStateOf(false) }
    var full by rememberSaveable { mutableStateOf(false) }
    var docOpen by remember { mutableStateOf(false) }
    if (docOpen) DocDialog(zvm, combined = false, onDismiss = { docOpen = false })
    val saveGeo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri -> if (uri != null) zvm.exportGeoJson(uri, false, full) }
    val leave: (() -> Unit) -> Unit = { then -> if (dirty && d.pts.isNotEmpty()) askLeave = then else then() }
    val lang = prefs.dataLang
    val title = ZoneRecords.field(d.fields, "name", lang).ifBlank { stringResource(if (d.id == null) R.string.zone_new else R.string.zones_title) }

    Column(Modifier.fillMaxSize()) {
        PanelHeader(title + if (dirty) " •" else "", onBack = { leave { zvm.closeRecord() } }) { zvm.close() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            // ---------- Шекара нүктелері ----------
            ChromeLabel(stringResource(R.string.zone_points, d.pts.size))
            val tool by zvm.tool.collectAsState()
            Segmented(listOf(ZoneTool.POINTS to stringResource(R.string.zone_tool_points), ZoneTool.RULER to stringResource(R.string.zone_tool_ruler),
                ZoneTool.COMPASS to stringResource(R.string.zone_tool_compass)), tool, Modifier.padding(bottom = 8.dp)) { zvm.setTool(it) }
            if (tool != ZoneTool.POINTS) MeasureList(zvm, tool)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (addMode) Chrome.accent.copy(alpha = 0.18f) else Chrome.bg2)
                .clickable { zvm.setAddMode(!addMode) }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.TouchApp, null, tint = if (addMode) Chrome.accent else Chrome.dim)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(stringResource(R.string.zone_add_mode), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(stringResource(R.string.zone_add_mode_sub), color = Chrome.dim, fontSize = 13.sp)
                }
                Switch(addMode, { zvm.setAddMode(it) })
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(coordText, { coordText = it; coordErr = false }, label = { Text(stringResource(R.string.zone_coord_input)) }, singleLine = true,
                    isError = coordErr, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    when (val p = Coords.parseLine(coordText)) {
                        is Coords.Pair.Ok -> { zvm.addPoint(p.lat, p.lon); coordText = "" }
                        is Coords.Pair.Err -> coordErr = true
                    }
                }) { Icon(Icons.Filled.Add, stringResource(R.string.zone_add_point)) }
                IconButton(onClick = {
                    act.withLocation {
                        vm.location.setTracking(true)
                        val l = vm.location.location.value
                        if (l != null) zvm.addPoint(l.latitude, l.longitude) else vm.toast(R.string.msg_gps_wait)
                    }
                }) { Icon(Icons.Filled.MyLocation, stringResource(R.string.zone_add_gps), tint = if (loc != null) Chrome.accent else Chrome.dim) }
            }
            if (coordErr) Text(stringResource(R.string.err_coord_format), color = Chrome.rec, fontSize = 12.sp)
            d.pts.forEachIndexed { i, p ->
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}.", color = if (i == 0) Chrome.accent else Chrome.dim, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(36.dp))
                    Text(fmtCoord(p.lat, prefs.coordFormatDms, true) + "   " + fmtCoord(p.lon, prefs.coordFormatDms, false),
                        fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f).clickable { controller.moveTo(p.lat, p.lon) })
                    IconButton(onClick = { zvm.removePoint(i) }) { Icon(Icons.Filled.Close, stringResource(R.string.delete), tint = Chrome.dim) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { zvm.undo() }, enabled = d.pts.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.undo)) }
                TextButton(onClick = { askClear = true }, enabled = d.pts.isNotEmpty()) { Text(stringResource(R.string.zone_clear_points)) }
                if (d.custom != null) TextButton(onClick = { zvm.clearCustom() }) { Text(stringResource(R.string.zone_clear_custom)) }
            }

            RectTool(zvm, d, vm)

            // ---------- Нәтиже ----------
            ChromeLabel(stringResource(R.string.zone_result))
            ZoneResult(result, legal, d)
            Segmented(listOf(ZoneGeometry.Method.CENTER to stringResource(R.string.zone_method_center), ZoneGeometry.Method.EXACT to stringResource(R.string.zone_method_exact)),
                method, Modifier.padding(top = 8.dp)) { zvm.setMethod(it) }

            // ---------- Мәліметтер ----------
            ChromeLabel(stringResource(R.string.zone_details))
            ZoneFields(zvm, d, act.decrees)

            // ---------- Ескерткішпен байланыс ----------
            ChromeLabel(stringResource(R.string.zone_mark))
            val mark = monuments.firstOrNull { it.id == d.markId }
            OptionRow(mark?.name?.display(lang)?.ifBlank { "—" } ?: stringResource(R.string.zone_mark_none),
                if (mark != null) listOf(mark.district.display(lang), mark.type.label(uiLang())).filter { it.isNotBlank() }.joinToString(" · ") else stringResource(R.string.zone_mark_pick),
                trailing = { if (mark != null) IconButton(onClick = { zvm.setMark("") }) { Icon(Icons.Filled.Close, stringResource(R.string.zone_mark_unlink), tint = Chrome.dim) } },
            ) { pickMark = true }
            Spacer(Modifier.size(16.dp))
        }
        // ---------- Әрекеттер ----------
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(stringResource(R.string.save), Modifier.weight(1f), primary = true) { zvm.save() }
                if (d.id != null) BigButton(stringResource(R.string.zone_save_new), Modifier.weight(1f)) { zvm.save(asNew = true) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { full = false; saveGeo.launch(zvm.suggestedGeoName(false)) }, enabled = result is ZoneGeometry.Outcome.Ok) { Text(stringResource(R.string.zone_export_geo)) }
                TextButton(onClick = { full = true; saveGeo.launch(zvm.suggestedGeoName(false)) }, enabled = result is ZoneGeometry.Outcome.Ok) { Text(stringResource(R.string.zone_export_geo_full)) }
                TextButton(onClick = { zvm.openNipd(false) }, enabled = d.pts.size >= 3) { Text(stringResource(R.string.nipd_export)) }
                TextButton(onClick = { docOpen = true }, enabled = result is ZoneGeometry.Outcome.Ok) { Text(stringResource(R.string.zone_doc_single)) }
                if (d.id != null) TextButton(onClick = { askDelete = true }) { Icon(Icons.Filled.Delete, null, tint = Chrome.rec); Text(stringResource(R.string.delete), color = Chrome.rec) }
            }
        }
    }

    askLeave?.let { then -> ConfirmDialog(stringResource(R.string.zone_confirm_leave), stringResource(R.string.zone_leave), onConfirm = then, onDismiss = { askLeave = null }) }
    if (askDelete) ConfirmDialog(stringResource(R.string.zone_confirm_delete, title), stringResource(R.string.delete), onConfirm = { d.id?.let { zvm.delete(it) } }, onDismiss = { askDelete = false })
    if (askClear) ConfirmDialog(stringResource(R.string.zone_confirm_clear), stringResource(R.string.zone_clear_points), onConfirm = { zvm.clearPoints() }, onDismiss = { askClear = false })
    if (pickMark) MarkPickDialog(zvm, vm, lang, onPick = { id -> monuments.firstOrNull { it.id == id }?.let { zvm.linkMark(it) } ?: zvm.setMark(id) }, onDismiss = { pickMark = false })
}

/** Дәл өлшемді тіктөртбұрыш / шаршы: ұзындығы, ені, бағыты (азимут) және орны (нүктелердің ортасы, 1-нүкте не карта ортасы). */
@Composable
private fun RectTool(zvm: ZonesViewModel, d: ZoneDraft, vm: MainViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    var l by rememberSaveable { mutableStateOf("") }
    var w by rememberSaveable { mutableStateOf("") }
    var az by rememberSaveable { mutableStateOf("") }
    var sq by rememberSaveable { mutableStateOf(true) }
    var at by rememberSaveable { mutableStateOf("center") }
    var err by remember { mutableStateOf<Int?>(null) }
    var ask by remember { mutableStateOf<(() -> Unit)?>(null) }
    TextButton(onClick = { open = !open }) { Text(stringResource(R.string.zone_rect_title) + if (open) " ▴" else " ▾") }
    if (!open) return
    fun num(s: String) = s.replace(Regex("\\s+"), "").replace(',', '.').toDoubleOrNull()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Chrome.bg2).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(l, { l = it; if (sq) w = it; err = null }, label = { Text(stringResource(R.string.zone_rect_l)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(if (sq) l else w, { w = it; err = null }, enabled = !sq, label = { Text(stringResource(R.string.zone_rect_w)) }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(sq, { sq = it; if (it) w = l })
            Text(stringResource(R.string.zone_rect_sq), modifier = Modifier.padding(start = 8.dp).weight(1f), fontSize = 14.sp)
            OutlinedTextField(az, { az = it; err = null }, label = { Text(stringResource(R.string.zone_rect_az)) }, singleLine = true, modifier = Modifier.width(140.dp))
        }
        Segmented(listOf("center" to stringResource(R.string.zone_rect_at_center), "p1" to stringResource(R.string.zone_rect_at_p1), "map" to stringResource(R.string.zone_rect_at_map)), at) { at = it }
        err?.let { Text(stringResource(it), color = Chrome.rec, fontSize = 13.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (d.pts.size >= 3) BigButton(stringResource(R.string.zone_rect_from), Modifier.weight(1f)) {
                val s = ZoneGeometry.sides(d.pts)
                l = ZoneGeoJson.fmtLen(s[0].len); w = ZoneGeoJson.fmtLen(s[1].len); az = ZoneGeoJson.fmtLen(s[0].az); sq = false
            }
            BigButton(stringResource(R.string.zone_rect_run), Modifier.weight(1f), primary = true) {
                val lv = num(l); val wv = if (sq) lv else num(w)
                val av = if (az.isBlank()) 0.0 else num(az)
                when {
                    lv == null || lv <= 0 -> err = R.string.zone_rect_err_l
                    wv == null || wv <= 0 -> err = R.string.zone_rect_err_w
                    av == null || av < 0 || av > 360 -> err = R.string.zone_rect_err_az
                    else -> {
                        val p = d.pts
                        val (origin, fromP1) = when {
                            at == "p1" && p.isNotEmpty() -> p[0] to true
                            at != "map" && p.isNotEmpty() -> io.github.berikkkk.muragis.core.geo.LatLon(p.sumOf { it.lat } / p.size, p.sumOf { it.lon } / p.size) to false
                            else -> vm.prefs.value.let { io.github.berikkkk.muragis.core.geo.LatLon(it.lastLat, it.lastLon) } to false
                        }
                        val run = { zvm.setRectangle(origin, lv, wv, av % 360, fromP1) }
                        if (p.isNotEmpty()) ask = run else run()
                    }
                }
            }
        }
    }
    ask?.let { run -> ConfirmDialog(stringResource(R.string.zone_rect_confirm, d.pts.size), stringResource(R.string.zone_rect_replace), onConfirm = run, onDismiss = { ask = null }) }
}

@Composable
private fun ZoneResult(result: ZoneGeometry.Outcome?, legal: ZoneLegal.Check?, d: ZoneDraft) {
    when (val r = result) {
        null -> Text(stringResource(R.string.zone_err_dists), color = Chrome.warn, fontSize = 14.sp)
        is ZoneGeometry.Outcome.Fail -> Text(stringResource(when (r.error) {
            ZoneGeometry.Error.FEW -> R.string.zone_err_few; ZoneGeometry.Error.SELF -> R.string.zone_err_self; ZoneGeometry.Error.FLAT -> R.string.zone_err_flat
        }, ZoneGeometry.MIN_POINTS), color = Chrome.warn, fontSize = 14.sp)
        is ZoneGeometry.Outcome.Ok -> {
            val (parts, total) = ZoneGeometry.haValues(r.r)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Chrome.bg2).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                parts.forEachIndexed { i, ha ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(hex(ZONE_COLORS[i])))
                        Text(zoneName(i) + if (i > 0) " (${ZoneGeoJson.fmtM(r.r.dists[i])} м)" else "", fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
                        Text(ZoneGeoJson.fmtHa(ha) + " га", fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                    }
                }
                Row { Text(stringResource(R.string.zone_total), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Text(ZoneGeoJson.fmtHa(total) + " га", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold) }
            }
            r.r.notes.forEach { n ->
                Text(when (n) {
                    is ZoneGeometry.Note.CustomInvalid -> zoneName(n.zone) + ": " + stringResource(R.string.zone_note_custom_invalid)
                    is ZoneGeometry.Note.CenterFallback -> zoneName(n.zone) + ": " + stringResource(R.string.zone_note_center, ZoneGeoJson.fmtM(n.d))
                    is ZoneGeometry.Note.Hull -> zoneName(n.zone) + ": " + stringResource(R.string.zone_note_hull)
                    is ZoneGeometry.Note.CustomUsed -> stringResource(R.string.zone_note_custom_used, n.source.ifBlank { "—" })
                }, color = Chrome.warn, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
    legal?.let { lg ->
        Text(stringResource(if (lg.ok) R.string.zone_legal_ok else R.string.zone_legal_bad), color = if (lg.ok) Chrome.ok else Chrome.rec,
            fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        lg.items.forEach { x ->
            Text(zoneName(x.zone) + ": " + when (x.status) {
                ZoneLegal.Status.OUTSIDE -> stringResource(R.string.zone_legal_outside)
                ZoneLegal.Status.NARROW -> stringResource(R.string.zone_legal_narrow, ZoneGeoJson.fmtM(x.min), ZoneGeoJson.fmtM(x.req ?: 0.0))
                ZoneLegal.Status.WIDE -> stringResource(R.string.zone_legal_wide, ZoneGeoJson.fmtM(x.med), ZoneGeoJson.fmtM(x.req ?: 0.0))
                ZoneLegal.Status.OK -> x.req.let { req -> if (req == null) stringResource(R.string.zone_legal_norule, ZoneGeoJson.fmtM(x.med))
                    else stringResource(R.string.zone_legal_match, ZoneGeoJson.fmtM(x.med), ZoneGeoJson.fmtM(req)) }
            }, fontSize = 13.sp, color = Chrome.dim)
        }
    }
    if (d.custom != null && legal == null) Text(stringResource(R.string.zone_note_custom_used, d.custom.source.ifBlank { "—" }), color = Chrome.dim, fontSize = 13.sp)
}

@Composable
private fun ZoneFields(zvm: ZonesViewModel, d: ZoneDraft, dvm: DecreesViewModel) {
    @Composable
    fun field(k: String, label: Int, multi: Boolean = false) {
        OutlinedTextField(d.f(k), { zvm.setField(k, it) }, label = { Text(stringResource(label)) }, singleLine = !multi, minLines = if (multi) 3 else 1,
            modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus())
    }
    @Composable
    fun pair(k: String, label: Int, multi: Boolean = false) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            field(k, label, multi)
            OutlinedTextField(d.f(k + "_ru"), { zvm.setField(k + "_ru", it) }, label = { Text(stringResource(label) + " — " + stringResource(R.string.lang_ru_short)) },
                singleLine = !multi, minLines = if (multi) 3 else 1, modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus())
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pair("name", R.string.zone_f_name)
        // Ресми тізімнен (кіріктірілген атау сәйкестендіргіш, zone.suggest): шекараның ортасы бойынша да
        val c = d.pts.takeIf { it.size >= 3 }?.let { p -> p.sumOf { it.lat } / p.size to p.sumOf { it.lon } / p.size }
        DecreeSuggestBox(dvm, DecreeQuery(d.f("name"), d.f("name_ru"), d.f("district"), d.f("oblast"), c?.first, c?.second)) { f ->
            for (k in listOf("name", "name_ru", "period", "period_ru", "place", "place_ru", "district", "oblast", "type")) f[k]?.takeIf { it.isNotBlank() }?.let { zvm.setField(k, it) }
        }
        pair("gen", R.string.zone_f_gen)
        pair("period", R.string.zone_f_period)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { field("oblast", R.string.zone_f_oblast) }
            Box(Modifier.weight(1f)) { field("district", R.string.zone_f_district) }
        }
        pair("place", R.string.zone_f_place, multi = true)
        pair("desc", R.string.zone_f_desc, multi = true)
        val typeLabels = ZoneLegal.TYPES.associateWith { typeLabel(it) }
        Dropdown(stringResource(R.string.zone_f_type), d.f("type").ifEmpty { "archeo" }, ZoneLegal.TYPES, { typeLabels[it].orEmpty() }, { zvm.setField("type", it) }, Modifier.fillMaxWidth())
        if (ZoneLegal.needsHeight(d.f("type"))) field("height", R.string.zone_f_height)
        val rule = ZoneLegal.rule(d.f("type"), d.f("height"))
        Text(when (rule.clause) {
            ZoneLegal.Clause.ARCHEO -> stringResource(R.string.zone_rule_archeo)
            ZoneLegal.Clause.ENSEMBLE -> stringResource(R.string.zone_rule_ensemble)
            ZoneLegal.Clause.CUSTOM -> stringResource(R.string.zone_rule_custom)
            ZoneLegal.Clause.NO_HEIGHT -> stringResource(R.string.zone_rule_no_height)
            ZoneLegal.Clause.LOW -> stringResource(R.string.zone_rule_low, ZoneGeoJson.fmtM(rule.h), ZoneGeoJson.fmtM(rule.h * 2))
            ZoneLegal.Clause.HIGH -> stringResource(R.string.zone_rule_high, ZoneGeoJson.fmtM(rule.h))
        }, color = Chrome.dim, fontSize = 13.sp, lineHeight = 17.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for ((i, k) in listOf("d1", "d2", "d3").withIndex()) {
                OutlinedTextField(d.f(k), { zvm.setField(k, it) }, label = { Text(stringResource(R.string.zone_f_d, i + 1)) }, singleLine = true,
                    modifier = Modifier.weight(1f).bringIntoViewOnFocus())
            }
        }
        rule.d?.let { rd -> TextButton(onClick = { zvm.applyRule() }) { Text(stringResource(R.string.zone_apply_rule, ZoneGeoJson.fmtM(rd))) } }
    }
}

@Composable
private fun MarkPickDialog(zvm: ZonesViewModel, vm: MainViewModel, lang: Lang, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val monuments by vm.monuments.collectAsState()
    var q by remember { mutableStateOf("") }
    val near = remember(monuments) { zvm.nearbyMonuments(monuments, 200) }
    val list = (if (near.isNotEmpty()) near else monuments.map { it to Double.NaN })
        .filter { q.isBlank() || it.first.name.matches(q) || it.first.district.matches(q) }.take(60)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.zone_mark_pick)) },
        text = {
            Column {
                ChromeSearch(q, { q = it }, stringResource(R.string.zone_search))
                LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(list, key = { _, p -> p.first.id }) { _, (m, dist) ->
                        OptionRow(m.name.display(lang).ifBlank { "—" }, listOf(m.district.display(lang), if (dist.isNaN()) "" else fmtLength(dist)).filter { it.isNotBlank() }.joinToString(" · ")) {
                            onPick(m.id); onDismiss()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/* ======================= НИПД GeoJSON экспорты (кіріктірілген nipd-exporter) ======================= */

@Composable
private fun NipdDialog(zvm: ZonesViewModel, st: NipdState) {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri -> if (uri != null) zvm.exportNipd(uri) }
    val ui = uiLang()
    val rows = st.rows
    AlertDialog(
        onDismissRequest = { zvm.closeNipd() },
        title = { Text(stringResource(R.string.nipd_title)) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (st.all) R.string.nipd_scope_all else R.string.nipd_scope_current), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.nipd_only), color = Chrome.dim, fontSize = 13.sp)
                if (rows == null) {
                    ChromeLabel(stringResource(R.string.nipd_common))
                    zvm.nipdFields.filter { it.common }.forEach { f ->
                        OutlinedTextField(st.common[f.name].orEmpty(), { zvm.setNipdCommon(f.name, it) }, singleLine = true,
                            label = { Text(f.label(ui) + " — " + f.name + if (f.required) " *" else "") }, modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedTextField(st.collection, { zvm.setNipdCollection(it) }, singleLine = true, label = { Text(stringResource(R.string.nipd_collection)) }, modifier = Modifier.fillMaxWidth())
                } else {
                    val good = rows.count { it.ok }; val bad = rows.size - good
                    Text(stringResource(R.string.nipd_summary, rows.size, good, bad), fontSize = 14.sp)
                    if (bad == 0) Text(stringResource(R.string.nipd_all_ok), color = Chrome.ok, fontSize = 14.sp)
                    rows.withIndex().filter { !it.value.ok }.take(200).forEach { (i, r) ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Chrome.bg2).padding(10.dp)) {
                            Text(r.label(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            r.errors.forEach { Text(it, color = Chrome.rec, fontSize = 12.sp) }
                            r.notes.forEach { n -> Text(stringResource(if (n == NipdExport.Note.NO_MARK) R.string.nipd_note_no_mark else R.string.nipd_note_unsaved), color = Chrome.dim, fontSize = 12.sp) }
                            zvm.nipdFields.filter { it.editable && it.name in r.badFields }.forEach { f ->
                                OutlinedTextField(st.fixes["$i:${f.name}"].orEmpty(), { zvm.setNipdFix("$i:${f.name}", it) }, singleLine = true,
                                    label = { Text(f.label(ui)) }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (rows == null) TextButton(onClick = { zvm.checkNipd() }) { Text(stringResource(R.string.nipd_check)) }
            else Row {
                if (st.fixes.values.any { it.isNotBlank() }) TextButton(onClick = { zvm.checkNipd() }) { Text(stringResource(R.string.nipd_recheck)) }
                if (rows.any { it.ok }) TextButton(onClick = { save.launch(zvm.nipdFileName()) }) {
                    Text(if (rows.all { it.ok }) stringResource(R.string.nipd_save_all) else stringResource(R.string.nipd_save_valid, rows.count { it.ok }))
                }
            }
        },
        dismissButton = { TextButton(onClick = { zvm.closeNipd() }) { Text(stringResource(R.string.cancel)) } },
    )
}

/* ======================= DOCX құжаты және сызба ======================= */

/**
 * Құжат терезесі: [combined] — бірнеше сақталған аймақтан бір DOCX (әр ескерткішке екі қосымша, қаулы белгісімен),
 * әйтпесе ағымдағы аймақтың DOCX-і не PNG сызбасы. Тілі, координаттар кестесі, сызба фоны (спутник / OSM — онлайн).
 */
@Composable
private fun DocDialog(zvm: ZonesViewModel, combined: Boolean, onDismiss: () -> Unit) {
    val init = remember { zvm.docOptions() }
    val saved by zvm.saved.collectAsState()
    var lang by remember { mutableStateOf(init.lang) }
    var coords by remember { mutableStateOf(init.coordTable) }
    var sat by remember { mutableStateOf(init.sat) }
    var start by remember { mutableStateOf(init.start.toString()) }
    var decree by remember(lang) { mutableStateOf(zvm.decreeFor(lang).ifBlank { io.github.berikkkk.muragis.core.zones.ZoneDoc.decreeDefault(lang) }) }
    var sel by remember { mutableStateOf(saved.map { it.id }.toSet()) }
    fun opts() = ZonesViewModel.DocOptions(lang, coords, sat, start.toIntOrNull()?.coerceAtLeast(1) ?: 1,
        decree.trim().takeIf { it != io.github.berikkkk.muragis.core.zones.ZoneDoc.decreeDefault(lang) }.orEmpty())
    val docx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) { uri ->
        if (uri != null) { if (combined) zvm.exportCombined(uri, sel, opts()) else zvm.exportDocx(uri, opts()); onDismiss() }
    }
    val png = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> if (uri != null) { zvm.exportScheme(uri, sat); onDismiss() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (combined) R.string.zone_doc_combined else R.string.zone_doc_single)) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.zone_doc_lang), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Segmented(listOf(Lang.KK to langName(Lang.KK), Lang.RU to langName(Lang.RU)), lang) { lang = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(coords, { coords = it }); Text(stringResource(R.string.zone_doc_coords), fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                }
                Text(stringResource(R.string.zone_doc_bg), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Segmented(listOf(true to stringResource(R.string.zone_doc_bg_sat), false to stringResource(R.string.zone_doc_bg_osm)), sat) { sat = it }
                Text(stringResource(R.string.zone_doc_bg_note), color = Chrome.dim, fontSize = 12.sp)
                if (combined) {
                    OutlinedTextField(start, { start = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text(stringResource(R.string.zone_doc_start)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(decree, { decree = it }, minLines = 3, label = { Text(stringResource(R.string.zone_doc_decree)) }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.zone_doc_decree_note), color = Chrome.dim, fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.zone_doc_selected, sel.size, saved.size), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { sel = if (sel.size == saved.size) emptySet() else saved.map { it.id }.toSet() }) {
                            Text(stringResource(if (sel.size == saved.size) R.string.zone_doc_none else R.string.zone_doc_all))
                        }
                    }
                    saved.forEach { z ->
                        Row(Modifier.fillMaxWidth().clickable { sel = if (z.id in sel) sel - z.id else sel + z.id }, verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(z.id in sel, { on -> sel = if (on) sel + z.id else sel - z.id })
                            Text(z.name(lang).ifBlank { "—" } + if (z.f("district").isNotBlank()) " · " + z.f("district") else "", fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (!combined) TextButton(onClick = { png.launch(zvm.suggestedSchemeName()) }) { Text(stringResource(R.string.zone_doc_png)) }
                TextButton(enabled = !combined || sel.isNotEmpty(), onClick = {
                    docx.launch(if (combined) zvm.suggestedCombinedName(lang, start.toIntOrNull() ?: 1, sel.size) else zvm.suggestedDocName(lang))
                }) { Text(stringResource(R.string.zone_doc_save)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Сызғыш пен циркульдің өлшемдері: ұзындығы мен азимуты / радиусы мен диаметрі; нүктелерге магниттеледі. */
@Composable
private fun MeasureList(zvm: ZonesViewModel, tool: ZoneTool) {
    val list by zvm.measures.collectAsState()
    val pending by zvm.pending.collectAsState()
    Text(stringResource(when {
        tool == ZoneTool.RULER && pending == null -> R.string.zone_ruler_hint_a
        tool == ZoneTool.RULER -> R.string.zone_ruler_hint_b
        pending == null -> R.string.zone_compass_hint_c
        else -> R.string.zone_compass_hint_r
    }), color = Chrome.dim, fontSize = 13.sp)
    list.forEachIndexed { k, m ->
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (m.compass) "○" else "") + (k + 1) + ".", color = Chrome.accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(40.dp))
            Text(if (m.compass) "R " + ZoneGeoJson.fmtLen(m.len) + " м · D " + ZoneGeoJson.fmtLen(2 * m.len) + " м"
                else ZoneGeoJson.fmtLen(m.len) + " м · " + stringResource(R.string.zone_azimuth) + " " + ZoneGeoJson.fmtAz(m.az), fontSize = 14.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { zvm.removeMeasure(m.id) }) { Icon(Icons.Filled.Close, stringResource(R.string.delete), tint = Chrome.dim) }
        }
    }
    if (list.isNotEmpty() || pending != null) TextButton(onClick = { zvm.clearMeasures() }) { Text(stringResource(R.string.zone_measure_clear)) }
}
