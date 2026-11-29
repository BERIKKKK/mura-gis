package io.github.berikkkk.muragis.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.mobile.R
import io.github.berikkkk.muragis.mobile.ui.DecreesViewModel.Companion.objects
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Locale

private val WARN = Color(0xFFB7791F)

@Composable
private fun shortOf(number: String, date: String, reg: String) =
    stringResource(R.string.dm_decree, number.ifBlank { "?" }, DecreesViewModel.fmtDate(date).ifBlank { "—" }) +
        if (reg.isNotBlank()) " (" + stringResource(R.string.dm_decree_reg, reg) + ")" else ""

@Composable
private fun langWord(l: String) = stringResource(if (l == "ru") R.string.dm_lang_ru else R.string.dm_lang_kk)

/** Талдау қатесінің мәтіні (bridge.js кодтары → интерфейс тілі). */
@Composable
private fun errorText(e: JSONObject): String = when (e.optString("code")) {
    "needTwo" -> stringResource(R.string.dm_need_two)
    "langUnknown" -> stringResource(R.string.dm_lang_unknown, e.optString("file"))
    "dupLang" -> stringResource(R.string.dm_dup_lang, e.optString("title"), langWord(e.optString("lang")), e.optString("files"))
    "noPair" -> stringResource(R.string.dm_no_pair, e.optString("title"), langWord(e.optString("lang")))
    else -> e.optString("file") + ": " + e.optString("message")
}

/**
 * «Қаулылар — атау сәйкестендіру» терезесі (планшет): жүктелген қаулылар, жүктеу (бір қаулының қазақша және орысша DOCX/PDF
 * файлдары), тексеру (оқылған тізім, құжаттағы сан, ескертулер) және өшіру. decree-matcher плагинінің панелімен бірдей ағын.
 */
@Composable
fun DecreesDialog(dvm: DecreesViewModel) {
    val list by dvm.list.collectAsState()
    val busy by dvm.busy.collectAsState()
    val review by dvm.review.collectAsState()
    var askDel by remember { mutableStateOf<DecreeInfo?>(null) }
    var askAll by remember { mutableStateOf(false) }
    val ru = uiLang() == Lang.RU
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) dvm.loadFiles(uris) }
    AlertDialog(
        onDismissRequest = { dvm.closeManager() },
        title = { Text(stringResource(if (review != null) R.string.dm_check_title else R.string.dm_title)) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                busy?.let { Text(it, fontSize = 14.sp); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                val rv = review
                if (rv == null) {
                    Text(stringResource(R.string.dm_intro), fontSize = 14.sp)
                    if (list.isEmpty()) Text(stringResource(R.string.dm_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    list.forEach { d ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Description, null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(shortOf(d.number, d.date, d.regNumber), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(d.title(ru), fontSize = 13.sp, maxLines = 2)
                                Text(stringResource(R.string.dm_counts, d.rows, d.districts, DecreesViewModel.fmtDate(d.loadedAt.take(10))) +
                                    if (d.edition.isNotBlank()) " · " + d.edition else "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { askDel = d }, enabled = busy == null) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
                        }
                    }
                    Text(stringResource(R.string.dm_privacy), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                } else {
                    Text(stringResource(R.string.dm_check_intro), fontSize = 14.sp)
                    rv.ready.forEach { d ->
                        val m = d.optJSONObject("meta") ?: JSONObject()
                        val id = d.optString("id")
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp)) {
                            Text(shortOf(m.optString("number"), m.optString("date"), m.optString("regNumber")), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(if (ru) m.optString("title_ru").ifBlank { m.optString("title_kk") } else m.optString("title_kk").ifBlank { m.optString("title_ru") }, fontSize = 13.sp)
                            d.optJSONArray("files").objects().forEach { f ->
                                Text("• " + langWord(f.optString("lang")) + ": " + f.optString("name") + " (" + f.optString("kind").uppercase(Locale.ROOT) + ")", fontSize = 12.sp)
                            }
                            Text(stringResource(R.string.dm_counts_short, d.optInt("count"), d.optInt("districts")), fontSize = 13.sp)
                            if (id in rv.existing) Text(stringResource(R.string.dm_replace), color = WARN, fontSize = 12.sp)
                            OutlinedTextField(rv.expected[id].orEmpty(), { dvm.setExpected(id, it) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text(stringResource(R.string.dm_expected)) },
                                supportingText = if (d.optInt("expected") > 0) ({ Text(stringResource(R.string.dm_expected_doc, d.optInt("expected"))) }) else null,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                    }
                    val warns = rv.ready.flatMap { d ->
                        d.optJSONArray("warn").objects().map { w -> w to d.optJSONObject("meta")?.optString("number").orEmpty() }
                    }
                    if (rv.errors.isNotEmpty() || warns.isNotEmpty()) Text(stringResource(R.string.dm_warnings), color = WARN, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    rv.errors.forEach { Text("• " + errorText(it), color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                    warns.forEach { (w, no) ->
                        Text("• " + if (w.optString("code") == "pair") stringResource(R.string.dm_pair_warn, no.ifBlank { "?" }, w.optInt("kk"), w.optInt("ru"))
                            else langWord(w.optString("lang")) + ": " + w.optString("text"), color = WARN, fontSize = 12.sp)
                    }
                    if (rv.ready.isEmpty()) Text(stringResource(R.string.dm_nothing), color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                    if (rv.mismatch.isNotEmpty()) {
                        rv.mismatch.forEach { (id, exp, got) ->
                            val no = rv.ready.firstOrNull { it.optString("id") == id }?.optJSONObject("meta")?.optString("number").orEmpty()
                            Text("• " + stringResource(R.string.dm_count_mismatch, no.ifBlank { "?" }, exp, got), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        }
                        Text(stringResource(R.string.dm_count_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            val rv = review
            if (rv == null) Row {
                if (list.size > 1) TextButton(onClick = { askAll = true }, enabled = busy == null) { Text(stringResource(R.string.dm_delete_all)) }
                TextButton(onClick = {
                    pick.launch(arrayOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/pdf"))
                }, enabled = busy == null) { Text(stringResource(R.string.dm_load)) }
            } else if (rv.ready.isNotEmpty()) TextButton(onClick = { dvm.saveReview(force = rv.mismatch.isNotEmpty()) }) {
                Text(stringResource(if (rv.mismatch.isNotEmpty()) R.string.dm_save_anyway else R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = { if (review != null) dvm.cancelReview() else dvm.closeManager() }, enabled = busy == null) {
                Text(stringResource(if (review != null) R.string.cancel else R.string.close))
            }
        },
    )
    askDel?.let { d -> ConfirmDialog(stringResource(R.string.dm_confirm_del, shortOf(d.number, d.date, d.regNumber)), stringResource(R.string.delete),
        onConfirm = { dvm.delete(d.id) }, onDismiss = { askDel = null }) }
    if (askAll) ConfirmDialog(stringResource(R.string.dm_confirm_del_all, list.size), stringResource(R.string.dm_delete_all), onConfirm = { dvm.deleteAll() }, onDismiss = { askAll = false })
}

/** Қашықтық («~2,3 км», «~700 м») — плагиндегі fmtDist. */
private fun fmtDist(d: Double): String = if (d < 1000) "~" + (Math.round(d / 10) * 10) + " м"
    else "~" + String.format(Locale.ROOT, if (d < 10000) "%.1f" else "%.0f", d / 1000).replace('.', ',') + " км"

/**
 * «Ресми тізімнен» — белгі не қорғау аймағы терезесіндегі ұсыныстар (mark.suggest / zone.suggest). Атауы өзгергенде
 * (~0,35 с кейін) ізделеді; таңдалса — [onApply] өрістермен (атауы, мерзімі, орналасқан жері екі тілде, түрі, санаты, ауданы, облысы).
 * Қаулы жүктелмесе — тек «Қаулылар…» сілтемесі.
 */
@Composable
fun DecreeSuggestBox(dvm: DecreesViewModel, q: DecreeQuery, modifier: Modifier = Modifier, onApply: (Map<String, String>) -> Unit) {
    val list by dvm.list.collectAsState()
    val ru = uiLang() == Lang.RU
    if (list.isEmpty()) {
        TextButton(onClick = { dvm.openManager() }, modifier = modifier) { Text(stringResource(R.string.dm_link_load), fontSize = 13.sp) }
        return
    }
    var res by remember { mutableStateOf<DecreeResult?>(null) }
    LaunchedEffect(q, list) { delay(350); res = dvm.suggest(q) }
    val src = list.joinToString("; ") { "№ " + it.number.ifBlank { "?" } + " — " + it.rows }
    Column(modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dm_suggest_title), fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            TextButton(onClick = { dvm.openManager() }) { Text(stringResource(R.string.dm_link_manage), fontSize = 12.sp) }
        }
        val items = res?.items.orEmpty()
        if (res != null && items.isEmpty()) {
            val typed = q.name.ifBlank { q.nameRu }.trim()
            Text(if (typed.isEmpty()) stringResource(R.string.dm_hint_type, src) else stringResource(R.string.dm_hint_none, typed, src),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items.forEach { s ->
            val dist = s.d?.takeIf { it < 50_000 }?.let { fmtDist(it) + if (s.approx && s.village.isNotBlank()) " (" + stringResource(R.string.dm_from_village, s.village) + ")" else "" }
            val detail = listOfNotNull(s.district(ru).ifBlank { null }, s.period(ru).ifBlank { null }, dist,
                if (s.nameScore > 0 && s.nameScore < 0.999) stringResource(R.string.dm_similar, Math.round(s.nameScore * 100).toInt()) else null,
                stringResource(R.string.dm_decree, s.number.ifBlank { "?" }, DecreesViewModel.fmtDate(s.date).ifBlank { "—" })).joinToString(" · ")
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onApply(s.fields) }.padding(vertical = 6.dp, horizontal = 4.dp)) {
                Text("№" + s.n + " " + s.name(ru), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
