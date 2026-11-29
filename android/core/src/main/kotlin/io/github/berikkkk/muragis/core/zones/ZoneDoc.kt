package io.github.berikkkk.muragis.core.zones

import io.github.berikkkk.muragis.core.model.Lang
import io.github.berikkkk.muragis.core.model.Regions
import io.github.berikkkk.muragis.core.model.Sorting
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Қорғау аймағының DOCX құжаты — жұмыс үстеліндегі `src/qorgau/app.js` (genitive, genitiveRu, locative, infoFrom, docText,
 * docTextRu, run, para, tableXml, imageXml, appendixXml, sectionXml, coordTableXml, packDocx) **дәл көшірмесі**: мәтін мен
 * Word XML desktop кодымен таңбасына дейін салыстырылады (`ZoneDocCompatTest` ↔ `desktop-compat.mjs zone-doc`).
 * Сызба суреті (JPEG) — Android-та салынады (app: ZoneScheme), мұнда тек оның өлшемі мен байттары.
 */
object ZoneDoc {
    /* ======================= Қазақ тілінің жалғаулары ======================= */
    private const val VOWELS = "аәеоөұүыіэюяиё"
    private const val FRONT = "әеөүіэи"
    private val TAIL = Regex("[A-Za-zА-Яа-яЁёӘәҒғҚқҢңӨөҰұҮүҺһІі]+$")

    private fun lastVowelFront(w: String): Boolean {
        var lv: Char? = null
        for (c in w) if (c in VOWELS || c == 'у') lv = c
        return lv == null || lv in FRONT          // JS: FRONT.includes('') — дауысты жоқ сөз жіңішке саналады
    }
    private fun tailWord(s: String) = TAIL.find(s)?.value?.lowercase() ?: ""

    /** Ілік септік: «бейіті» → «бейітінің», «қорған» → «қорғанның», «мешіт» → «мешіттің». */
    fun genitive(s0: String): String {
        val s = s0.trim()
        val w = tailWord(s)
        if (w.isEmpty()) return s
        val last = w.last()
        val cons = if (last in VOWELS || last in "мнң") "н" else if (last in "жзлрйу") "д" else "т"
        return s + cons + if (lastVowelFront(w)) "ің" else "ың"
    }

    /** Жатыс септік: «Қарғалы ауданы» → «Қарғалы ауданында». */
    fun locative(s0: String): String {
        val s = s0.trim()
        val w = tailWord(s)
        if (w.isEmpty()) return s
        val last = w.last(); val front = lastVowelFront(w)
        if (last == 'ы' || last == 'і') return s + if (front) "нде" else "нда"
        if (last in "бвгдкқпстфхцчшщ") return s + if (front) "те" else "та"
        return s + if (front) "де" else "да"
    }

    /* ======================= Орыс тілінің родительный падежі ======================= */
    private val RU_FEM_SOFT = setOf("мечеть", "крепость", "церковь", "часть", "площадь", "постройка", "ступень", "роспись", "надпись")
    private val RU_IRREG = mapOf("церковь" to "церкви", "курганы" to "курганов", "могильники" to "могильников", "постройки" to "построек", "стоянки" to "стоянок", "ограды" to "оград")

    private fun ruNounGen(w: String): String {
        val lw = w.lowercase()
        RU_IRREG[lw]?.let { return it }
        val last = lw.last(); val prev = if (lw.length >= 2) lw[lw.length - 2] else ' '; val base = lw.dropLast(1)
        return when {
            last == 'а' -> base + if (prev in "гкхжчшщ") "и" else "ы"
            last == 'я' -> base + "и"
            last == 'ь' -> base + if (lw in RU_FEM_SOFT) "и" else "я"
            last == 'й' -> base + "я"
            last == 'о' -> base + "а"
            last == 'е' -> base + if (prev in "жшщчц") "а" else "я"
            last in "бвгджзклмнпрстфхцчшщ" -> lw + "а"
            else -> lw
        }
    }
    private fun ruAdjGen(w: String, fem: Boolean): String {
        val lw = w.lowercase()
        if (fem) return lw.replace(Regex("(ая|яя)$")) { if (it.value == "ая") "ой" else "ей" }
        return lw.replace(Regex("(ний)$"), "него").replace(Regex("(ый|ой|ий)$"), "ого").replace(Regex("(ое)$"), "ого").replace(Regex("(ее)$"), "его")
    }
    private val ADJ = Regex("^[А-Яа-яЁё-]+(ый|ий|ой|ая|яя|ое|ее)$")

    /** «Курган Акбулаксай» → «кургана Акбулаксай», «Курганный могильник Шогирли» → «курганного могильника Шогирли». */
    fun genitiveRu(s0: String): String {
        val s = s0.trim()
        if (s.isEmpty()) return s
        val words = Regex("\\s+|\\S+").findAll(s).map { it.value }.toList()
        val out = words.toMutableList()
        var i = 0
        while (i < words.size && (words[i].isBlank() || ADJ.matches(words[i]))) {
            if (words[i].isNotBlank()) { val fem = Regex("(ая|яя)$", RegexOption.IGNORE_CASE).containsMatchIn(words[i]); out[i] = ruAdjGen(words[i], fem) }
            i++
        }
        while (i < words.size && words[i].isBlank()) i++
        if (i < words.size && Regex("^[А-Яа-яЁё]+$").matches(words[i]) && (i == 0 || Regex("^[а-яё]").containsMatchIn(words[i]))) out[i] = ruNounGen(words[i])
        else if (i == 0) return s.substring(0, 1).lowercase() + s.substring(1)
        return out.joinToString("")
    }

    /* ======================= Облыс/аудан атауларының орысшасы (regions.js: ru, ruCase) ======================= */
    /** Қазақша атау → ресми орысша атау; белгісіз атау өзгеріссіз. */
    fun ruName(name0: String, region: String): String {
        val name = name0.trim()
        if (name.isEmpty()) return name
        Regions.list.firstOrNull { it.kk == name }?.let { return it.ru }
        val r = Regions.list.firstOrNull { it.kk == region }
        val u = r?.units?.firstOrNull { it.kk == name } ?: Regions.list.asSequence().flatMap { it.units.asSequence() }.firstOrNull { it.kk == name }
        return u?.ru ?: name
    }
    /** Орысша септік: [loc] — предложный («Каргалинском районе»), әйтпесе родительный («Актюбинской области»). */
    fun ruCase(name: String, loc: Boolean, region: String): String {
        val s = ruName(name, region)
        Regex("^(.*)ая область$").find(s)?.let { return it.groupValues[1] + "ой области" }
        Regex("^область (.+)$").find(s)?.let { return "области " + it.groupValues[1] }
        Regex("^город (.+)$").find(s)?.let { return (if (loc) "городе " else "города ") + it.groupValues[1] }
        Regex("^район (.+)$").find(s)?.let { return (if (loc) "районе " else "района ") + it.groupValues[1] }
        Regex("^(.*)ний район$").find(s)?.let { return it.groupValues[1] + if (loc) "нем районе" else "него района" }
        Regex("^(.*)ий район$").find(s)?.let { return it.groupValues[1] + if (loc) "ом районе" else "ого района" }
        return s
    }

    /* ======================= Сандар ======================= */
    private fun fixed(v: Double, n: Int) = BigDecimal(v).setScale(n, RoundingMode.HALF_UP).toPlainString()
    private fun comma(s: String) = s.replaceFirst('.', ',')
    fun fmtHa(v: Double) = ZoneGeoJson.fmtHa(v)
    fun fmtM(v: Double) = ZoneGeoJson.fmtM(v)

    /** Орталық үлгісіндегі координата: 50°06'08,8704" (секунд — 4 ондық таңба). */
    fun dmsDoc(v: Double): String {
        val a = abs(v)
        var d = floor(a).toInt(); val mf = (a - d) * 60; var m = floor(mf).toInt()
        var s = ZoneGeometry.toFixed((mf - m) * 60, 4)
        if (s >= 60) { s = 0.0; m++ }
        if (m >= 60) { m = 0; d++ }
        return (if (v < 0) "-" else "") + d + "°" + m.toString().padStart(2, '0') + "'" + comma(fixed(s, 4).padStart(7, '0')) + "\""
    }

    private fun isInt(v: Double) = v == floor(v) && v.isFinite()
    private fun ruPlural(v: Double, one: String, few: String, many: String): String {
        if (!isInt(v)) return few
        val n = (abs(v) % 100).toInt(); val n1 = n % 10
        if (n in 11..19) return many
        if (n1 == 1) return one
        if (n1 in 2..4) return few
        return many
    }
    private fun ruHa(v: Double) = fmtHa(v) + " " + ruPlural(v, "гектар", "гектара", "гектаров")
    private fun ruM(v: Double) = fmtM(v) + " " + ruPlural(ZoneGeometry.toFixed(v, 1), "метр", "метра", "метров")

    /* ======================= Құжат мәтіні ======================= */
    data class Info(val lang: Lang, val name: String, val gen: String, val period: String, val oblast: String, val district: String, val place: String, val desc: String)

    /** Өрістер → құжатқа керек деректер (infoFrom). */
    fun info(f: Map<String, String>, l: Lang): Info {
        fun s(k: String) = ZoneRecords.field(f, k, l)
        fun own(k: String) = f[k + if (l == Lang.RU) "_ru" else ""].orEmpty().trim()
        val name = s("name").ifEmpty { if (l == Lang.RU) "Памятник" else "Ескерткіш" }
        val gen = own("gen").ifEmpty { if (l == Lang.RU) genitiveRu(name) else genitive(name) }
        return Info(l, name, gen, s("period"), f["oblast"].orEmpty().trim(), f["district"].orEmpty().trim(),
            s("place").replace(Regex("[.;,\\s]+$"), ""), s("desc"))
    }

    data class Text(val info: Info, val parts: List<Double>, val total: Double, val body: List<String>, val title: String, val period: String, val schemeTitle: List<String>)

    private fun descLines(d: String) = d.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }

    fun text(r: ZoneGeometry.Result, i: Info): Text {
        val (parts, total) = ZoneGeometry.haValues(r)
        val d = r.dists
        if (i.lang == Lang.RU) {
            fun c(n: String, loc: Boolean) = ruCase(n, loc, i.oblast)
            var where = if (i.district.isNotEmpty()) "в " + c(i.district, true) + (if (i.oblast.isNotEmpty() && i.oblast != i.district) " " + c(i.oblast, false) else "")
                else if (i.oblast.isNotEmpty()) "в " + c(i.oblast, true) else ""
            if (i.place.isNotEmpty()) where = if (where.isNotEmpty()) "$where, ${i.place}" else i.place
            val body = listOf("Охранная зона памятника проходит по границам ландшафта, являющегося функционально неотъемлемой частью " + i.gen + (if (where.isNotEmpty()) ", расположенного $where" else "") + ".") +
                descLines(i.desc) + listOf(
                "Общая площадь территории комплекса с зонами охраны составила – " + ruHa(total) + ". Из них:",
                "площадь памятника – " + ruHa(parts[0]) + ";",
                "граница охранной зоны отступает от границы территории памятника на " + ruM(d[1]) + " и площадь составляет " + ruHa(parts[1]) + ";",
                "зона регулирования застройки занимает территорию, прилегающую к охранной зоне памятника, с отступом " + ruM(d[2]) + " от края границы охранной зоны и составляет " + ruHa(parts[2]) + ";",
                "зона охраняемого природного ландшафта занимает территорию, прилегающую к границам зоны регулирования застройки памятника, с отступом от линии границы регулирования застройки " + ruM(d[3]) + " и составляет " + ruHa(parts[3]) + ". В нее входит важное для истории и памятника природное окружение, имеющее высокое научное значение и высокие эстетические качества.",
            )
            return Text(i, parts, total, body,
                "Границы охранной зоны, зоны регулирования застройки и зоны охраняемого природного ландшафта " + i.gen + (if (i.period.isNotEmpty()) " (${i.period})" else ""), "",
                listOf(i.name, listOf(ruName(i.oblast, i.oblast), ruName(i.district, i.oblast)).filter { it.isNotEmpty() }.joinToString(", "),
                    "границы охранной зоны, зоны регулирования застройки и зоны охраняемого природного ландшафта").filter { it.isNotEmpty() })
        }
        var where = if (i.district.isNotEmpty()) (if (i.oblast.isNotEmpty()) genitive(i.oblast) + " " else "") + locative(i.district) else if (i.oblast.isNotEmpty()) locative(i.oblast) else ""
        if (i.place.isNotEmpty()) where = if (where.isNotEmpty()) "$where, ${i.place}" else i.place
        val body = listOf("Ескерткіштің қорғау аймағы " + (if (where.isNotEmpty()) "$where " else "") + "орналасқан " + i.gen + " бөлінбес функционалдық бөлігі болып табылатын ландшафттың шекаралары бойынша өтеді.") +
            descLines(i.desc) + listOf(
            "Қорғау аймақтары кіретін кешен аумағының жалпы ауданы – " + fmtHa(total) + " гектарды құрайды. Оның ішінде:",
            "ескерткіштің ауданы – " + fmtHa(parts[0]) + " гектар;",
            "қорғау аймағының шекарасы ескерткіш аумағының шекарасынан " + fmtM(d[1]) + " метрге шегінеді және ауданы – " + fmtHa(parts[1]) + " гектарды құрайды;",
            "құрылыс салуды реттеу аймағы қорғау аймағы шекарасының шетінен " + fmtM(d[2]) + " метр шегіне отырып, ескерткіштің қорғау аймағына іргелес жатқан аумақты алып жатыр және " + fmtHa(parts[2]) + " гектарды құрайды;",
            "қорғалатын табиғи ландшафт аймағы құрылыс салуды реттеу шекарасының сызығынан " + fmtM(d[3]) + " метр шегіне отырып, ескерткіштің құрылыс салуды реттеу аймағының шекараларына іргелес аумақты алып жатыр және ауданы " + fmtHa(parts[3]) + " гектарды құрайды. Оған тарих және ескерткіш үшін маңызды, жоғары ғылыми құндылыққа және жоғары эстетикалық сапаға ие табиғи орта енеді.",
        )
        return Text(i, parts, total, body, i.gen + " қорғау аймағының, құрылыс салуды реттеу аймағының және қорғалатын табиғи ландшафт аймағының шекаралары", i.period,
            listOf(i.name, listOf(i.oblast, i.district).filter { it.isNotEmpty() }.joinToString(", "),
                "қорғау аймағы, құрылыс салуды реттеу аймағы мен қорғалатын табиғи ландшафт аймағының шекаралары").filter { it.isNotEmpty() })
    }

    /* ======================= Word XML ======================= */
    private data class Z(val docColor: String, val borderKk: String, val borderRu: String, val areaKk: String, val areaRu: String)
    private val ZONES = listOf(
        Z("1F9D3A", "ескерткіштің шекарасы", "граница памятника", "ескерткіштің ауданы", "площадь памятника"),
        Z("E0B800", "қорғау аймағының шекарасы", "граница охранной зоны", "қорғау аймағының ауданы", "площадь охранной зоны"),
        Z("2A3FB8", "құрылыс салуды реттеу аймағының шекарасы", "граница зоны регулирования застройки", "құрылыс салуды реттеу аймағының ауданы", "площадь зоны регулирования застройки"),
        Z("D6261F", "қорғалатын табиғи ландшафт аймағының шекарасы", "граница зоны охраняемого природного ландшафта", "қорғалатын табиғи ландшафт аймағының ауданы", "площадь зоны охраняемого природного ландшафта"),
    )
    private fun dl(l: Lang, kk: String, ru: String) = if (l == Lang.RU) ru else kk

    fun xml(s: String) = s.replace(Regex("[&<>\"]")) { when (it.value) { "&" -> "&amp;"; "<" -> "&lt;"; ">" -> "&gt;"; else -> "&quot;" } }

    fun run(text: String, b: Boolean = false, color: String? = null, sz: Int? = null): String {
        val pr = (if (b) "<w:b/><w:bCs/>" else "") + (if (color != null) "<w:color w:val=\"$color\"/>" else "") + (if (sz != null) "<w:sz w:val=\"$sz\"/><w:szCs w:val=\"$sz\"/>" else "")
        return text.split("\n").mapIndexed { i, t -> (if (i > 0) "<w:r><w:br/></w:r>" else "") + "<w:r>" + (if (pr.isNotEmpty()) "<w:rPr>$pr</w:rPr>" else "") + "<w:t xml:space=\"preserve\">" + xml(t) + "</w:t></w:r>" }.joinToString("")
    }

    fun para(runs: String, align: String = "both", after: Int = 0, indent: Boolean = false, hang: Int = 0, keepNext: Boolean = false, pageBreak: Boolean = false): String =
        "<w:p><w:pPr>" + (if (keepNext) "<w:keepNext/>" else "") + (if (pageBreak) "<w:pageBreakBefore/>" else "") +
            "<w:spacing w:before=\"0\" w:after=\"$after\" w:line=\"240\" w:lineRule=\"auto\"/>" +
            (if (indent) "<w:ind w:firstLine=\"709\"/>" else if (hang != 0) "<w:ind w:left=\"$hang\" w:hanging=\"$hang\"/>" else "") + "<w:jc w:val=\"$align\"/></w:pPr>" + runs + "</w:p>"

    const val CONTENT_W = 9354

    class Cell(val xml: String, val span: Int = 0, val shade: String? = null)

    fun tableXml(cols: List<Int>, rows: List<List<Cell>>, borders: Boolean): String {
        val bd = if (borders) "<w:tblBorders>" + listOf("top", "left", "bottom", "right", "insideH", "insideV").joinToString("") { "<w:$it w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"000000\"/>" } + "</w:tblBorders>" else ""
        fun cell(c: Cell, w: Int) = "<w:tc><w:tcPr><w:tcW w:w=\"$w\" w:type=\"dxa\"/>" + (if (c.span > 0) "<w:gridSpan w:val=\"${c.span}\"/>" else "") +
            (if (c.shade != null) "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"${c.shade}\"/>" else "") + "</w:tcPr>" + c.xml + "</w:tc>"
        return "<w:tbl><w:tblPr><w:tblW w:w=\"$CONTENT_W\" w:type=\"dxa\"/>" + bd + "<w:tblLayout w:type=\"fixed\"/><w:tblCellMar><w:left w:w=\"80\" w:type=\"dxa\"/><w:right w:w=\"80\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr>" +
            "<w:tblGrid>" + cols.joinToString("") { "<w:gridCol w:w=\"$it\"/>" } + "</w:tblGrid>" +
            rows.joinToString("") { r ->
                var ci = 0
                "<w:tr><w:trPr><w:cantSplit/></w:trPr>" + r.joinToString("") { c -> val span = if (c.span > 0) c.span else 1; val w = cols.subList(ci, min(cols.size, ci + span)).sum(); ci += span; cell(c, w) } + "</w:tr>"
            } + "</w:tbl>"
    }

    fun imageXml(cx: Long, cy: Long, idx: Int = 1): String =
        "<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:effectExtent l=\"0\" t=\"0\" r=\"0\" b=\"0\"/>" +
            "<wp:docPr id=\"$idx\" name=\"Сызба $idx\"/><wp:cNvGraphicFramePr><a:graphicFrameLocks xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>" +
            "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:nvPicPr><pic:cNvPr id=\"$idx\" name=\"scheme$idx.jpg\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"rIdImg$idx\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
            "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>"

    /** Қосымша белгісінің әдепкі мәтіні (Ақтөбе облысы әкімдігінің 2024 ж. № 66 қаулысы). */
    val DECREE_KK = "Ақтөбе облысы әкімдігінің\n2024 жылғы 19 наурыздағы\n№ 66 қаулысына"
    val DECREE_RU = "Приложение {N} к постановлению\nакимата Актюбинской области\nот 19 марта 2024 года № 66"
    fun decreeDefault(l: Lang) = if (l == Lang.RU) DECREE_RU else DECREE_KK

    /** Мәтін жолдарының Times New Roman 14 pt-тегі ені (CSS px) — Android-та Paint, тестте — бірдей өлшегіш. */
    fun interface Measure { fun px(line: String): Double }

    private fun jsRound(x: Double) = floor(x + 0.5).toLong()

    fun appendixXml(n: Int, decree: String?, pageBreak: Boolean, l: Lang, measure: Measure): String {
        val d = (decree?.takeIf { it.isNotBlank() } ?: decreeDefault(l)).trim().replace("\r", "")
        val text = if ("{N}" in d) d.split("{N}").joinToString(n.toString()) else if (l == Lang.RU) "Приложение $n $d" else "$d $n-қосымша"
        val lines = text.split("\n").map { it.trim() }
        val twips = ceil(lines.maxOf { measure.px(it) } * 15).toLong()
        val w = jsRound(twips * 1.04) + 60
        val left = max(0L, min((CONTENT_W - 1500).toLong(), CONTENT_W - w))
        return "<w:p><w:pPr>" + (if (pageBreak) "<w:pageBreakBefore/>" else "") + "<w:spacing w:before=\"0\" w:after=\"360\" w:line=\"240\" w:lineRule=\"auto\"/>" +
            "<w:ind w:left=\"$left\" w:right=\"0\"/><w:jc w:val=\"center\"/></w:pPr>" + run(lines.joinToString("\n")) + "</w:p>"
    }

    data class Img(val w: Int, val h: Int)
    data class SectionOpt(val first: Boolean = true, val appendix: Pair<Int, Int>? = null, val decree: String? = null, val coordTable: Boolean = false)

    /** Бір ескерткіштің бөлімі: мәтін беті + сызба беті (+ координаттар кестесі). */
    fun sectionXml(t: Text, r: ZoneGeometry.Result, img: Img, idx: Int, o: SectionOpt, measure: Measure): String {
        val l = t.info.lang
        val sb = StringBuilder()
        val ap = o.appendix
        if (ap != null) sb.append(appendixXml(ap.first, o.decree, !o.first, l, measure))
        sb.append(para(run(t.title, b = true), align = "center", pageBreak = ap == null && !o.first))
        sb.append(para(""))
        if (t.period.isNotEmpty()) { sb.append(para(run("(" + t.period + ")", b = true), align = "center")); sb.append(para("")) }
        for (x in t.body) sb.append(para(run(x), indent = true))
        if (ap != null) sb.append(appendixXml(ap.second, o.decree, true, l, measure))
        sb.append(para(run(t.schemeTitle.joinToString("\n"), b = true), align = "center", pageBreak = ap == null, after = 160, keepNext = true))
        val emuCm = 360000.0
        var wcm = 16.5; var hcm = wcm * img.h / img.w
        val hMax = if (ap != null) 15.5 else 17.5
        if (hcm > hMax) { hcm = hMax; wcm = hcm * img.w / img.h }
        sb.append(para(imageXml(jsRound(wcm * emuCm), jsRound(hcm * emuCm), idx), align = "center", after = 160, keepNext = true))
        val sz = 24
        val left = para(run(dl(l, "шартты белгілері:", "условные обозначения:"), b = true, sz = sz), align = "left", after = 60) +
            ZONES.joinToString("") { z -> para(run("━━━━━", b = true, color = z.docColor, sz = sz) + "<w:r><w:tab/></w:r>" + run(dl(l, z.borderKk, z.borderRu), sz = sz), align = "left", hang = 1500) }
        val right = para(run(dl(l, "ауданы:", "площадь:"), b = true, sz = sz), align = "left", after = 60) +
            ZONES.mapIndexed { i, z -> para(run(dl(l, z.areaKk, z.areaRu) + " – " + fmtHa(t.parts[i]) + " га", sz = sz), align = "left") }.joinToString("")
        sb.append(tableXml(listOf(4950, CONTENT_W - 4950), listOf(listOf(Cell(left), Cell(right))), false))
        if (o.coordTable) sb.append(coordTableXml(r, l))
        return sb.toString()
    }

    private val COORD_HEADS_KK = listOf("Ескерткіштің аумағы", "Қорғау аймағы", "Құрылыс салуды реттеу аймағы", "Қорғалатын табиғи ландшафт аймағы")
    private val COORD_HEADS_RU = listOf("Территория памятника", "Охранная зона", "Зона регулирования застройки", "Зона охраняемого природного ландшафта")

    /** Бұрыштық нүктелердің географиялық координаттары: әр шекараға жеке кесте (WGS 84, ° ' "). */
    fun coordTableXml(r: ZoneGeometry.Result, l: Lang): String {
        val sb = StringBuilder(para(run(dl(l, "Қорғау аймақтарының бұрыштық нүктелерінің географиялық координаттары", "Географические координаты угловых точек охранных зон"), b = true), align = "center", pageBreak = true, after = 240))
        val cols = listOf(2943, 3229, 3182)
        fun c(t: String, bold: Boolean = false) = Cell(para(run(t, b = bold), align = "center"))
        val heads = if (l == Lang.RU) COORD_HEADS_RU else COORD_HEADS_KK
        for (i in 0 until 4) {
            sb.append(para(run(heads[i], b = true), align = "center", keepNext = true, after = 60))
            val rows = mutableListOf(listOf(c(dl(l, "Нүкте", "Точка"), true), c(dl(l, "Солтүстік ендік", "Северной широты"), true), c(dl(l, "Шығыс бойлық", "Восточной долготы"), true)))
            r.num[i].forEachIndexed { k, p -> rows += listOf(c((k + 1).toString()), c(dmsDoc(p.lat)), c(dmsDoc(p.lon))) }
            sb.append(tableXml(cols, rows, true) + para("", after = 120))
        }
        return sb.toString()
    }

    /* ======================= DOCX буу (packDocx) ======================= */
    private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
    private const val NS = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\""

    fun documentXml(body: String) = HEAD + "<w:document $NS><w:body>" + body +
        "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1134\" w:right=\"851\" w:bottom=\"1134\" w:left=\"1701\" w:header=\"709\" w:footer=\"709\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>"

    /** [pics] — JPEG байттары, реті rIdImg1…N. */
    fun pack(body: String, pics: List<ByteArray>, title: String, l: Lang, now: String): ByteArray {
        val styles = HEAD + "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
            "<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:eastAsia=\"Times New Roman\" w:cs=\"Times New Roman\"/><w:sz w:val=\"28\"/><w:szCs w:val=\"28\"/><w:lang w:val=\"" + dl(l, "kk-KZ", "ru-RU") + "\" w:eastAsia=\"ru-RU\" w:bidi=\"ar-SA\"/></w:rPr></w:rPrDefault>" +
            "<w:pPrDefault><w:pPr><w:spacing w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
            "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" +
            "<w:style w:type=\"table\" w:default=\"1\" w:styleId=\"TableNormal\"><w:name w:val=\"Normal Table\"/><w:tblPr><w:tblInd w:w=\"0\" w:type=\"dxa\"/><w:tblCellMar><w:top w:w=\"0\" w:type=\"dxa\"/><w:left w:w=\"108\" w:type=\"dxa\"/><w:bottom w:w=\"0\" w:type=\"dxa\"/><w:right w:w=\"108\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr></w:style>" +
            "</w:styles>"
        val ct = HEAD + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
            "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/></Types>"
        val rels = HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/></Relationships>"
        val docRels = HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
            pics.indices.joinToString("") { "<Relationship Id=\"rIdImg${it + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/scheme${it + 1}.jpg\"/>" } +
            "</Relationships>"
        val stamp = now.replace(Regex("\\.\\d+Z$"), "Z")
        val core = HEAD + "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
            "<dc:title>" + xml(title) + "</dc:title><dc:language>" + dl(l, "kk-KZ", "ru-RU") + "</dc:language>" +
            "<dcterms:created xsi:type=\"dcterms:W3CDTF\">$stamp</dcterms:created><dcterms:modified xsi:type=\"dcterms:W3CDTF\">$stamp</dcterms:modified></cp:coreProperties>"
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            fun put(name: String, data: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
            put("[Content_Types].xml", ct.toByteArray()); put("_rels/.rels", rels.toByteArray()); put("docProps/core.xml", core.toByteArray())
            put("word/document.xml", documentXml(body).toByteArray()); put("word/styles.xml", styles.toByteArray()); put("word/_rels/document.xml.rels", docRels.toByteArray())
            pics.forEachIndexed { i, p -> put("word/media/scheme${i + 1}.jpg", p) }
        }
        return bos.toByteArray()
    }

    /** Құжаттағы рет (sortRecords): аудан, содан кейін атау; ауданы жоқтар соңында. */
    fun sortRecords(list: List<ZoneRecord>, l: Lang): List<ZoneRecord> {
        fun ds(r: ZoneRecord) = r.f("district").let { if (l == Lang.RU && it.isNotEmpty()) ruName(it, r.f("oblast")) else it }
        return list.sortedWith { a, b ->
            val da = ds(a); val db = ds(b)
            if (da.isEmpty() != db.isEmpty()) (if (da.isNotEmpty()) -1 else 1)
            else Sorting.compareText(da, db).takeIf { it != 0 } ?: Sorting.compareNames(a.name(l), b.name(l))
        }
    }

    /** Файл атауы: «Атауы_қорғау_аймағы.docx». */
    fun fileName(name: String, l: Lang) = ZoneGeoJson.fileBase(name, l) + ".docx"
}
