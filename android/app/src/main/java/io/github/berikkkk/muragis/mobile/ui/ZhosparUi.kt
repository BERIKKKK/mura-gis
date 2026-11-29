package io.github.berikkkk.muragis.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.berikkkk.muragis.core.geo.LatLon
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.plan.PlanData
import io.github.berikkkk.muragis.mobile.R
import io.github.berikkkk.muragis.mobile.map.MapController
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/** Жоспардың масштабтары (src/plan/geo.js SCALES); 0 — автоматты. */
val ZHOSPAR_SCALES = listOf(0, 20, 50, 100, 200, 250, 500, 1000, 2000, 2500, 5000, 10000, 25000, 50000)

private fun fmtPlanNum(v: Double?): String = if (v == null) "" else
    String.format(Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.').replace('.', ',')

/** Нысанның қысқаша өлшемі: «Ø 18,5 м», «10 × 6 м», «контур (12)», биіктігі. */
fun zhosparSize(o: JsonObject): String {
    val shape = PlanData.s(o, "shape")
    val sz = when (shape) {
        "circle" -> PlanData.n(o, "diam")?.let { "Ø " + fmtPlanNum(it) + " м" }
        "ellipse", "rect" -> listOf(PlanData.n(o, "ax_a"), PlanData.n(o, "ax_b")).takeIf { it.all { v -> v != null } }?.let { fmtPlanNum(it[0]) + " × " + fmtPlanNum(it[1]) + " м" }
        "free" -> "⬠ " + ((o["pts"] as? JsonArray)?.size ?: 0)
        else -> null
    }
    val h = PlanData.n(o, "height")?.let { "h " + fmtPlanNum(it) + " м" }
    return listOfNotNull(sz, h).joinToString(" · ")
}

/**
 * «Жоспар» бүйір панелі (планшет): ескерткішті таңдау → нысандар тізімі және жоспар баптаулары → нысан редакторы.
 * Тірек нүктесі мен еркін контурдың төбелері картаны басу арқылы қойылады; карта көрініп тұрады.
 */
@Composable
fun ZhosparPanel(pvm: ZhosparViewModel, vm: MainViewModel, controller: MapController, act: MainActivity, modifier: Modifier = Modifier) {
    val page by pvm.page.collectAsState()
    ChromeTheme {
        Surface(color = Chrome.bg, contentColor = Chrome.fg, modifier = modifier) {
            when (page) {
                ZhosparPage.PICK -> ZhosparPick(pvm, vm)
                ZhosparPage.LIST -> ZhosparList(pvm, vm, act)
                ZhosparPage.EDIT -> ZhosparEditor(pvm, vm, act)
                ZhosparPage.FEAT -> FeatEditor(pvm, vm)
                null -> {}
            }
        }
    }
}

@Composable
private fun Header(title: String, sub: String?, onBack: (() -> Unit)?, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        Column(Modifier.weight(1f).padding(start = if (onBack == null) 6.dp else 0.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
            if (!sub.isNullOrBlank()) Text(sub, color = Chrome.dim, fontSize = 13.sp, maxLines = 1)
        }
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
    }
}

@Composable
private fun ZhosparPick(pvm: ZhosparViewModel, vm: MainViewModel) {
    val monuments by vm.monuments.collectAsState()
    val counts by pvm.counts.collectAsState()
    val prefs by vm.prefs.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    val list = monuments.filter { q.isBlank() || it.name.matches(q) || it.district.matches(q) }
        .sortedWith(compareByDescending<io.github.berikkkk.muragis.core.model.Monument> { counts[it.id] ?: 0 }.thenComparator { a, b -> io.github.berikkkk.muragis.core.model.Sorting.compareNames(a.name.display(prefs.dataLang), b.name.display(prefs.dataLang)) })
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.zhospar_title), stringResource(R.string.plan_pick), null) { pvm.close() }
        ChromeSearch(q, { q = it }, stringResource(R.string.zone_search), Modifier.padding(horizontal = 14.dp))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list.take(300), key = { it.id }) { m ->
                OptionRow(m.name.display(prefs.dataLang).ifBlank { "—" }, listOf(m.district.display(prefs.dataLang), counts[m.id]?.let { stringResource(R.string.plan_n_objects, it) }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" · ")) { pvm.openFor(m) }
            }
        }
    }
}

@Composable
private fun ZhosparList(pvm: ZhosparViewModel, vm: MainViewModel, act: MainActivity) {
    val markId by pvm.markId.collectAsState()
    val objects by pvm.objects.collectAsState()
    val features by pvm.features.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val monuments by vm.monuments.collectAsState()
    val m = monuments.firstOrNull { it.id == markId }
    val ru = uiLang() == Lang.RU
    Column(Modifier.fillMaxSize()) {
        Header(m?.name?.display(prefs.dataLang)?.ifBlank { "—" } ?: "—", stringResource(R.string.zhospar_title), onBack = { pvm.pickMark() }) { pvm.close() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            BigButton(stringResource(R.string.plan_new), Modifier.fillMaxWidth(), primary = true, icon = { Icon(Icons.Filled.Add, null) }) {
                pvm.newObject(m?.let { LatLon(it.lat, it.lon) } ?: LatLon(prefs.lastLat, prefs.lastLon))
            }
            ChromeLabel(stringResource(R.string.plan_objects, objects.size))
            if (objects.isEmpty()) Text(stringResource(R.string.plan_empty), color = Chrome.dim, fontSize = 14.sp)
            objects.forEach { o ->
                OptionRow("№" + PlanData.s(o, "num") + " · " + PlanData.label(PlanData.KIND_LABELS, PlanData.s(o, "kind"), ru) +
                    PlanData.s(o, if (ru) "name_ru" else "name").let { if (it.isNotBlank()) " «$it»" else "" },
                    zhosparSize(o).ifBlank { stringResource(R.string.plan_only_point) }, Modifier.padding(bottom = 6.dp)) { pvm.edit(o) }
            }
            ChromeLabel(stringResource(R.string.plan_feats, features.size))
            var newKind by rememberSaveable { mutableStateOf("track") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Dropdown(stringResource(R.string.plan_feat_kind), newKind, PlanData.FEAT_LABELS.map { it.v }, { PlanData.label(PlanData.FEAT_LABELS, it, ru) }, { newKind = it }, Modifier.fillMaxWidth())
                }
                BigButton(stringResource(R.string.plan_feat_new), icon = { Icon(Icons.Filled.Add, null) }) { pvm.newFeature(newKind) }
            }
            features.forEach { f ->
                val v = PlanData.n(f, "value")
                OptionRow(PlanData.label(PlanData.FEAT_LABELS, PlanData.s(f, "kind"), ru),
                    listOfNotNull(PlanData.s(f, if (ru) "name_ru" else "name").ifBlank { PlanData.s(f, if (ru) "name" else "name_ru") }.ifBlank { null },
                        v?.let { fmtPlanNum(it) + " м" }, if (PlanData.s(f, "src").isNotEmpty()) stringResource(R.string.plan_feat_imported) else null).joinToString(" · "),
                    Modifier.padding(top = 6.dp)) { pvm.editFeature(f) }
            }
            ChromeLabel(stringResource(R.string.plan_sheet))
            SheetBlock(pvm, objects)
            ChromeLabel(stringResource(R.string.plan_settings))
            ZhosparSettings(pvm)
            Spacer(Modifier.size(16.dp))
        }
    }
}

/** Жоспар баптаулары: құжат тілі, қағаз, масштабтар (жұмыс үстеліндегімен бірдей сақталады). */
@Composable
private fun ZhosparSettings(pvm: ZhosparViewModel) {
    val plan by pvm.plan.collectAsState()
    val p = plan
    val lang = p?.let { PlanData.s(it, "lang") }?.ifEmpty { null } ?: "kk"
    val paper = p?.get("paper") as? JsonObject
    val size = paper?.let { PlanData.s(it, "size") }?.ifEmpty { null } ?: "A4"
    val orient = paper?.let { PlanData.s(it, "orient") }?.ifEmpty { null } ?: "portrait"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Segmented(listOf("kk" to langName(Lang.KK), "ru" to langName(Lang.RU)), lang) { pvm.setPlan(mapOf("lang" to JsonPrimitive(it))) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                Dropdown(stringResource(R.string.plan_paper), size, PlanData.PAPER_SIZES + if (size == "custom") listOf("custom") else emptyList(), { it }, {
                    pvm.setPlan(mapOf("paper" to JsonObject(mapOf("size" to JsonPrimitive(it), "orient" to JsonPrimitive(orient))))) }, Modifier.fillMaxWidth())
            }
            Box(Modifier.weight(1f)) {
                val pl = stringResource(R.string.plan_portrait); val ls = stringResource(R.string.plan_landscape)
                Dropdown(stringResource(R.string.plan_orient), orient, listOf("portrait", "landscape"), { if (it == "landscape") ls else pl }, {
                    pvm.setPlan(mapOf("paper" to JsonObject((paper ?: JsonObject(mapOf("size" to JsonPrimitive(size)))) + ("orient" to JsonPrimitive(it))))) }, Modifier.fillMaxWidth())
            }
        }
        val auto = stringResource(R.string.plan_scale_auto)
        for ((k, label) in listOf("scale_general" to R.string.plan_scale_general, "scale_detail" to R.string.plan_scale_detail)) {
            val cur = p?.let { PlanData.n(it, k) }?.toInt() ?: 0
            Dropdown(stringResource(label), cur, ZHOSPAR_SCALES, { if (it == 0) auto else "1:$it" }, { pvm.setPlan(mapOf(k to JsonPrimitive(it))) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ZhosparEditor(pvm: ZhosparViewModel, vm: MainViewModel, act: MainActivity) {
    val d0 by pvm.draft.collectAsState()
    val d = d0 ?: return
    val err by pvm.error.collectAsState()
    val tap by pvm.tap.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val ru = uiLang() == Lang.RU
    var askDelete by remember { mutableStateOf(false) }
    val id = PlanData.s(d, "id")
    val kind = PlanData.s(d, "kind").ifEmpty { "kurgan" }
    val shape = PlanData.s(d, "shape")
    fun txt(k: String) = PlanData.s(d, k)
    @Composable
    fun field(k: String, label: Int, numeric: Boolean = false, multi: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(txt(k), { if (numeric) pvm.setNum(k, it) else pvm.setText(k, it) }, label = { Text(stringResource(label)) }, singleLine = !multi,
            minLines = if (multi) 2 else 1, isError = err?.field == k, modifier = modifier.bringIntoViewOnFocus())
    }
    Column(Modifier.fillMaxSize()) {
        Header(if (id.isEmpty()) stringResource(R.string.plan_new) else "№" + txt("num") + " · " + PlanData.label(PlanData.KIND_LABELS, kind, ru), null, onBack = { pvm.cancelEdit() }) { pvm.close() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            err?.let { Text(if (ru) it.ru else it.kk, color = Chrome.rec, fontSize = 14.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                field("num", R.string.plan_f_num, modifier = Modifier.weight(0.35f))
                Box(Modifier.weight(0.65f)) {
                    Dropdown(stringResource(R.string.plan_f_kind), kind, PlanData.KIND_LABELS.map { it.v }, { PlanData.label(PlanData.KIND_LABELS, it, ru) }, { pvm.setText("kind", it) }, Modifier.fillMaxWidth())
                }
            }
            // ---------- Орны: тірек нүктесі ----------
            ChromeLabel(stringResource(R.string.plan_ref))
            Text(fmtCoord(PlanData.n(d, "lat") ?: 0.0, prefs.coordFormatDms, true) + "   " + fmtCoord(PlanData.n(d, "lon") ?: 0.0, prefs.coordFormatDms, false),
                fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(stringResource(R.string.plan_ref_map), Modifier.weight(1f), primary = tap == ZhosparTap.REF, icon = { Icon(Icons.Filled.TouchApp, null) }) {
                    pvm.setTap(if (tap == ZhosparTap.REF) ZhosparTap.NONE else ZhosparTap.REF)
                }
                BigButton(stringResource(R.string.from_gps), Modifier.weight(1f), icon = { Icon(Icons.Filled.MyLocation, null) }) {
                    act.withLocation { vm.location.requestFix { l -> if (l != null) { pvm.set("lat", PlanData.jnum(l.latitude)); pvm.set("lon", PlanData.jnum(l.longitude)) } } }
                }
            }
            if (tap == ZhosparTap.REF) Text(stringResource(R.string.plan_ref_hint), color = Chrome.accent, fontSize = 13.sp)
            // ---------- Пішіні мен өлшемдері ----------
            ChromeLabel(stringResource(R.string.plan_shape))
            Dropdown(stringResource(R.string.plan_shape), shape, PlanData.SHAPE_LABELS.map { it.v }, { PlanData.label(PlanData.SHAPE_LABELS, it, ru) }, { pvm.setText("shape", it) }, Modifier.fillMaxWidth())
            when (shape) {
                "circle" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    field("diam", R.string.plan_f_diam, numeric = true, modifier = Modifier.weight(1f)); field("height", R.string.plan_f_height, numeric = true, modifier = Modifier.weight(1f))
                }
                "ellipse", "rect" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        field("ax_a", if (shape == "rect") R.string.plan_f_len else R.string.plan_f_axa, numeric = true, modifier = Modifier.weight(1f))
                        field("ax_b", if (shape == "rect") R.string.plan_f_wid else R.string.plan_f_axb, numeric = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        field("ax_az", R.string.plan_f_az, numeric = true, modifier = Modifier.weight(1f)); field("height", R.string.plan_f_height, numeric = true, modifier = Modifier.weight(1f))
                    }
                }
                "free" -> {
                    val pts = pvm.contourPts()
                    Text(stringResource(R.string.plan_contour_n, pts.size), fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        BigButton(stringResource(R.string.plan_contour_map), Modifier.weight(1f), primary = tap == ZhosparTap.CONTOUR, icon = { Icon(Icons.Filled.TouchApp, null) }) {
                            pvm.setTap(if (tap == ZhosparTap.CONTOUR) ZhosparTap.NONE else ZhosparTap.CONTOUR)
                        }
                        IconButton(onClick = { pvm.undoContour() }, enabled = pts.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                        IconButton(onClick = { pvm.clearContour() }, enabled = pts.isNotEmpty()) { Icon(Icons.Filled.Delete, stringResource(R.string.clear)) }
                    }
                    if (tap == ZhosparTap.CONTOUR) Text(stringResource(R.string.plan_contour_hint), color = Chrome.accent, fontSize = 13.sp)
                    field("height", R.string.plan_f_height, numeric = true)
                }
                else -> field("height", R.string.plan_f_height, numeric = true)
            }
            // ---------- Сипаттамасы ----------
            ChromeLabel(stringResource(R.string.zone_details))
            field("name", R.string.plan_f_name); field("name_ru", R.string.plan_f_name_ru)
            if (kind == "kurgan") {
                Dropdown(stringResource(R.string.plan_f_ktype), txt("ktype"), PlanData.KTYPE_LABELS.map { it.v }, { PlanData.label(PlanData.KTYPE_LABELS, it, ru) }, { pvm.setText("ktype", it) }, Modifier.fillMaxWidth())
                Check(stringResource(R.string.plan_f_dug), (d["dug"] as? JsonPrimitive)?.content == "true") { pvm.setFlag("dug", it) }
                val sf = (d["surface"] as? JsonArray)?.map { (it as? JsonPrimitive)?.content }.orEmpty()
                PlanData.SURFACE_LABELS.forEach { s -> Check(s.of(ru), s.v in sf) { on -> pvm.toggleSurface(s.v, on) } }
                if (d["mus"] is JsonArray) Text(stringResource(R.string.plan_mus_kept, (d["mus"] as JsonArray).size), color = Chrome.dim, fontSize = 12.sp)
            }
            if (kind == "kulpytas") Dropdown(stringResource(R.string.plan_f_subtype), txt("subtype"), PlanData.SUBTYPE_LABELS.map { it.v }, { PlanData.label(PlanData.SUBTYPE_LABELS, it, ru) }, { pvm.setText("subtype", it) }, Modifier.fillMaxWidth())
            Dropdown(stringResource(R.string.plan_f_material), txt("material"), PlanData.MATERIAL_LABELS.map { it.v }, { PlanData.label(PlanData.MATERIAL_LABELS, it, ru) }, { pvm.setText("material", it) }, Modifier.fillMaxWidth())
            Dropdown(stringResource(R.string.plan_f_state), txt("state"), PlanData.STATE_LABELS.map { it.v }, { PlanData.label(PlanData.STATE_LABELS, it, ru) }, { pvm.setText("state", it) }, Modifier.fillMaxWidth())
            field("note", R.string.plan_f_note, multi = true); field("note_ru", R.string.plan_f_note_ru, multi = true)
            Spacer(Modifier.size(12.dp))
        }
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton(stringResource(R.string.save), Modifier.weight(1f), primary = true) { pvm.save() }
            if (id.isNotEmpty()) BigButton(stringResource(R.string.delete), Modifier.weight(0.6f), danger = true) { askDelete = true }
        }
    }
    if (askDelete) ConfirmDialog(stringResource(R.string.plan_confirm_delete, txt("num")), stringResource(R.string.delete), onConfirm = { pvm.delete(id) }, onDismiss = { askDelete = false })
}

@Composable
private fun Check(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, onChange); Text(text, fontSize = 14.sp)
    }
}


/** Парақ / PDF: жалпы жоспар, нысанның жеке жоспары не біріктірілген (desktop-тағы «PDF-ке шығару»). */
@Composable
private fun SheetBlock(pvm: ZhosparViewModel, objects: List<JsonObject>) {
    val plan by pvm.plan.collectAsState()
    val busy by pvm.sheetBusy.collectAsState()
    val ru = uiLang() == Lang.RU
    var kind by rememberSaveable { mutableStateOf("general") }
    val withContour = objects.filter { runCatching { PlanData.contour(it) }.getOrNull() != null }
    var obj by rememberSaveable { mutableStateOf<String?>(null) }
    var lang by remember(plan) { mutableStateOf(plan?.let { Lang.of(PlanData.s(it, "lang")) } ?: Lang.KK) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Segmented(listOf("general" to stringResource(R.string.plan_sheet_general), "detail" to stringResource(R.string.plan_sheet_detail), "combined" to stringResource(R.string.plan_sheet_combined)), kind) { kind = it }
        if (kind == "detail") {
            if (withContour.isEmpty()) Text(stringResource(R.string.plan_sheet_nocontour), color = Chrome.warn, fontSize = 13.sp)
            else {
                val cur = obj?.takeIf { id -> withContour.any { PlanData.s(it, "id") == id } } ?: PlanData.s(withContour[0], "id")
                Dropdown(stringResource(R.string.plan_sheet_object), cur, withContour.map { PlanData.s(it, "id") },
                    { id -> withContour.first { PlanData.s(it, "id") == id }.let { "№" + PlanData.s(it, "num") + " · " + PlanData.label(PlanData.KIND_LABELS, PlanData.s(it, "kind"), ru) } },
                    { obj = it }, Modifier.fillMaxWidth())
                obj = cur
            }
        }
        Segmented(listOf(Lang.KK to langName(Lang.KK), Lang.RU to langName(Lang.RU)), lang) { lang = it }
        BigButton(stringResource(if (busy) R.string.plan_sheet_making else R.string.plan_sheet_make), Modifier.fillMaxWidth(), enabled = !busy && objects.isNotEmpty() && (kind != "detail" || withContour.isNotEmpty())) {
            pvm.makeSheet(kind, if (kind == "detail") obj else null, lang)
        }
    }
    val sheet by pvm.sheet.collectAsState()
    sheet?.let { SheetPreview(pvm, it) }
}

/** Алдын ала қарау (сол HTML) және PDF: Android басып шығару терезесі — «PDF ретінде сақтау», «Нақты өлшем» (100%). */
@Composable
private fun SheetPreview(pvm: ZhosparViewModel, s: SheetResult) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val webRef = remember { arrayOfNulls<android.webkit.WebView>(1) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { pvm.closeSheet() }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Chrome.bg, contentColor = Chrome.fg, modifier = Modifier.fillMaxSize().padding(24.dp).clip(RoundedCornerShape(16.dp))) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1)
                        Text(stringResource(R.string.plan_sheet_info, s.pages, s.paper) + if (s.adjusted > 0) " · " + stringResource(R.string.plan_sheet_adjusted, s.adjusted) else "",
                            color = if (s.adjusted > 0) Chrome.warn else Chrome.dim, fontSize = 13.sp)
                    }
                    BigButton(stringResource(R.string.plan_sheet_print)) {
                        val w = webRef[0] ?: return@BigButton
                        val pm = ctx.getSystemService(android.content.Context.PRINT_SERVICE) as android.print.PrintManager
                        val media = android.print.PrintAttributes.MediaSize("mura_" + s.paper, s.paper, (s.w / 25.4 * 1000).toInt(), (s.h / 25.4 * 1000).toInt())
                        pm.print(s.title, w.createPrintDocumentAdapter(s.title), android.print.PrintAttributes.Builder().setMediaSize(media)
                            .setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS).build())
                    }
                    IconButton(onClick = { pvm.closeSheet() }) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                }
                Text(stringResource(R.string.plan_sheet_hint), color = Chrome.dim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp))
                androidx.compose.ui.viewinterop.AndroidView(factory = { c ->
                    android.webkit.WebView(c).apply {
                        settings.javaScriptEnabled = false
                        settings.loadWithOverviewMode = true; settings.useWideViewPort = true; settings.builtInZoomControls = true; settings.displayZoomControls = false
                        settings.allowFileAccess = false; settings.blockNetworkLoads = true
                        setBackgroundColor(android.graphics.Color.WHITE)
                        loadDataWithBaseURL(null, s.html, "text/html", "utf-8", null)
                        webRef[0] = this
                    }
                }, modifier = Modifier.fillMaxWidth().weight(1f).padding(12.dp))
            }
        }
    }
}

/** Жағдаят белгісінің редакторы: түрі, орны (нүкте — бір басу; сызық, аудан — төбелер картадан), жазуы, мәні, бұрышы. */
@Composable
private fun FeatEditor(pvm: ZhosparViewModel, vm: MainViewModel) {
    val d0 by pvm.fdraft.collectAsState()
    val d = d0 ?: return
    val err by pvm.error.collectAsState()
    val tap by pvm.tap.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val ru = uiLang() == Lang.RU
    var askDelete by remember { mutableStateOf(false) }
    val id = PlanData.s(d, "id")
    val kind = PlanData.s(d, "kind")
    val cat = pvm.featCat(kind)
    @Composable
    fun field(k: String, label: Int, numeric: Boolean = false) {
        OutlinedTextField(PlanData.s(d, k), { pvm.fset(k, if (numeric && it.isBlank()) kotlinx.serialization.json.JsonNull else JsonPrimitive(it)) },
            label = { Text(stringResource(label)) }, singleLine = true, isError = err?.field == k, modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus())
    }
    Column(Modifier.fillMaxSize()) {
        Header(PlanData.label(PlanData.FEAT_LABELS, kind, ru), stringResource(R.string.plan_feats_title), onBack = { pvm.cancelFeature() }) { pvm.close() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            err?.let { Text(if (ru) it.ru else it.kk, color = Chrome.rec, fontSize = 14.sp) }
            Dropdown(stringResource(R.string.plan_feat_kind), kind, PlanData.FEAT_LABELS.map { it.v }, { PlanData.label(PlanData.FEAT_LABELS, it, ru) }, { pvm.setFeatKind(it) }, Modifier.fillMaxWidth())
            if (cat == "line" || cat == "area") {
                val pts = pvm.featPts()
                Text(stringResource(if (cat == "area") R.string.plan_feat_area_n else R.string.plan_feat_line_n, pts.size), fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BigButton(stringResource(R.string.plan_contour_map), Modifier.weight(1f), primary = tap == ZhosparTap.FEAT, icon = { Icon(Icons.Filled.TouchApp, null) }) {
                        pvm.setTap(if (tap == ZhosparTap.FEAT) ZhosparTap.NONE else ZhosparTap.FEAT)
                    }
                    IconButton(onClick = { pvm.undoFeat() }, enabled = pts.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                    IconButton(onClick = { pvm.fset("pts", kotlinx.serialization.json.JsonNull) }, enabled = pts.isNotEmpty()) { Icon(Icons.Filled.Delete, stringResource(R.string.clear)) }
                }
                if (tap == ZhosparTap.FEAT) Text(stringResource(R.string.plan_contour_hint), color = Chrome.accent, fontSize = 13.sp)
            } else {
                Text(PlanData.n(d, "lat")?.let { fmtCoord(it, prefs.coordFormatDms, true) + "   " + fmtCoord(PlanData.n(d, "lon") ?: 0.0, prefs.coordFormatDms, false) } ?: stringResource(R.string.plan_feat_noplace),
                    fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                BigButton(stringResource(R.string.plan_ref_map), Modifier.fillMaxWidth(), primary = tap == ZhosparTap.FEAT, icon = { Icon(Icons.Filled.TouchApp, null) }) {
                    pvm.setTap(if (tap == ZhosparTap.FEAT) ZhosparTap.NONE else ZhosparTap.FEAT)
                }
                if (tap == ZhosparTap.FEAT) Text(stringResource(R.string.plan_ref_hint), color = Chrome.accent, fontSize = 13.sp)
            }
            field("name", if (kind == "text") R.string.plan_feat_text else R.string.plan_f_name); field("name_ru", if (kind == "text") R.string.plan_feat_text_ru else R.string.plan_f_name_ru)
            if (kind == "height" || kind == "contour") field("value", R.string.plan_feat_value, numeric = true)
            if (cat == "text") field("rot", R.string.plan_feat_rot, numeric = true)
            Spacer(Modifier.size(12.dp))
        }
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton(stringResource(R.string.save), Modifier.weight(1f), primary = true) { pvm.saveFeature() }
            if (id.isNotEmpty()) BigButton(stringResource(R.string.delete), Modifier.weight(0.6f), danger = true) { askDelete = true }
        }
    }
    if (askDelete) ConfirmDialog(stringResource(R.string.plan_feat_confirm_delete), stringResource(R.string.delete), onConfirm = { pvm.deleteFeature(id) }, onDismiss = { askDelete = false })
}
