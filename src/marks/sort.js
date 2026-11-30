/* Ескерткіш белгілерін сұрыптау: аудан, содан кейін атау — атаудағы рим цифрлары санға айналдырылады.
   Мысалы «Қабантау-V қорғаны» → «Қабантау-5 қорғаны», сондықтан ол «Қабантау-IV қорғанынан» кейін түседі.
   Рим цифрлары латын әрпімен де, кириллицаның ұқсас әріптерімен де танылады:
     І (U+0406) → I,  Ү (U+04AE), Y (латын) және Ѵ → V,  Х → X,  С → C,  М → M,  У → V (тек I/V/X-пен бірге, мыс. «ІУ»),
     Ⅰ…Ⅿ (U+2160…) — дайын рим цифры таңбалары.
   Мысалы: ІҮ, IV, ІV, IY, ІY, Ⅳ → 4;  Ү, Y, V → 5;  ХІХ → 19.
   Рим цифры бас әріппен жазылады және кемінде бір I / V / X таңбасы болады — «Су», «С», «М.» т.б. сөз ретінде қалады.
   Таза модуль (DOM-сыз) — Node-та да тексеруге болады. */

// «Күшті» таңбалар (I, V, X және олардың кириллдегі баламалары)
// V-ның орнына жиі қате терілетін Y (латын) пен Ү (кирилл) де V болып есептеледі.
const STRONG = { I: 'I', 'І': 'I', 'Ӏ': 'I', V: 'V', Y: 'V', 'Ү': 'V', 'Ѵ': 'V', X: 'X', 'Х': 'X' };
// «Әлсіз» таңбалар — өздері жеке сөз не бас әріп болуы мүмкін, сондықтан тек күшті таңбамен бірге есептеледі
// (мыс. «ХС» → 90, «ХL» → 40, «ІУ» → 4)
const WEAK = { L: 'L', C: 'C', D: 'D', M: 'M', 'С': 'C', 'М': 'M', 'У': 'V' };
// Юникодтағы дайын рим цифрлары: Ⅰ Ⅱ … Ⅻ Ⅼ Ⅽ Ⅾ Ⅿ (және кіші әріптері)
const UNI = ['I', 'II', 'III', 'IV', 'V', 'VI', 'VII', 'VIII', 'IX', 'X', 'XI', 'XII', 'L', 'C', 'D', 'M'];
function uniRoman(ch) {
  const c = ch.codePointAt(0);
  if (c >= 0x2160 && c <= 0x216F) return UNI[c - 0x2160];
  if (c >= 0x2170 && c <= 0x217F) return UNI[c - 0x2170];
  return null;
}

/* Мыңдаған белгіні сұрыптағанда әр салыстыруда атауды қайта талдамау үшін — жолдың нәтижесі есте сақталады (таза функциялар). */
function memo(fn, max = 60000) {
  const cache = new Map();
  return s => {
    const k = String(s ?? '');
    let v = cache.get(k);
    if (v === undefined) { if (cache.size >= max) cache.clear(); v = fn(k); cache.set(k, v); }
    return v;
  };
}

const VALID =/^M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})$/;
const VAL = { I: 1, V: 5, X: 10, L: 50, C: 100, D: 500, M: 1000 };
function romanValue(r) {
  let n = 0;
  for (let k = 0; k < r.length; k++) {
    const v = VAL[r[k]], nx = VAL[r[k + 1]] || 0;
    n += v < nx ? -v : v;
  }
  return n;
}

/**
 * Бір сөз (әріптер тізбегі) рим цифры болса — оның мәні, әйтпесе null.
 * afterDash — сөздің алдында «-», «–», «—» тұр (мыс. «Қабантау-V»).
 * beforeDot — сөзден кейін нүкте (мыс. «Х. Досмұхамедұлы» — аты-жөннің бас әрпі, рим цифры емес).
 */
export function romanToken(word, afterDash = false, beforeDot = false) {
  if (!word) return null;
  let latin = '', strong = false;
  for (const ch of word) {
    const u = uniRoman(ch);
    if (u) { latin += u; strong = true; continue; }
    if (ch !== ch.toUpperCase()) return null;       // кіші әріп — қарапайым сөз («Су», «Mix»)
    if (STRONG[ch]) { latin += STRONG[ch]; strong = true; continue; }
    if (WEAK[ch]) { latin += WEAK[ch]; continue; }
    return null;                                     // рим цифрына жатпайтын әріп бар
  }
  if (!strong) return null;                          // «С», «М», «СМ» т.б. — сөз не бас әріп
  if (!afterDash && beforeDot && [...word].length === 1) return null;   // «І.», «Х.» — аты-жөннің бас әрпі
  if (!VALID.test(latin)) return null;
  const n = romanValue(latin);
  return n > 0 && n < 4000 ? n : null;
}

const WORD_RE = /[\p{L}Ⅰ-ⅿ]+/gu;
const DASHES = '-‐‑‒–—―';

/** Атаудағы рим цифрларын араб цифрларына айналдыру: «Қабантау-ІҮ қорғаны» → «Қабантау-4 қорғаны». */
export const arabizeRoman = memo(str => {
  return str.replace(WORD_RE, (w, off) => {
    const prev = str[off - 1] || '', next = str[off + w.length] || '';
    if (/[\p{N}]/u.test(prev) || /[\p{N}]/u.test(next)) return w;   // «12ХI» сияқты аралас жазу — өзгертпейміз
    const n = romanToken(w, prev !== '' && DASHES.includes(prev), next === '.');
    return n == null ? w : String(n);
  });
});

/** Іздеу: сұраныс мәтінде бар ма — рим цифрлары қай әліппен жазылса да (ІV = IV = IY = 4). */
export function matchesText(text, query) {
  const q = String(query ?? '').trim().toLocaleLowerCase('kk');
  if (!q) return true;
  const t = String(text ?? '');
  const hay = (t + ' ' + arabizeRoman(t)).toLocaleLowerCase('kk');
  const raw = String(query).trim();
  // кіші әріппен терілген «iv», «іү» де рим цифры ретінде ізделеді
  return [q, arabizeRoman(raw), arabizeRoman(raw.toLocaleUpperCase('kk'))].some(v => hay.includes(v.toLocaleLowerCase('kk')));
}

/** Атау бойынша сұрыптау кілті: рим цифрлары → сан, сызықшалар → бос орын, тырнақшалар алынады. */
export const nameKey = memo(s => arabizeRoman(s).replace(/[‐‑‒–—―-]+/g, ' ').replace(/[«»"“”„'’]/g, '').replace(/\s+/g, ' ').trim());

/* Қазақ әліпбиі бойынша салыстыру. Electron-ның ICU-ында «kk» ережесі жоқ (ru/root ережесінде І, Ү т.б. басқа орында),
   сондықтан ретті өзіміз береміз: А Ә Б В Г Ғ Д Е Ё Ж З И Й К Қ Л М Н Ң О Ө П Р С Т У Ұ Ү Ф Х Һ Ц Ч Ш Щ Ъ Ы І Ь Э Ю Я.
   Сандар — мәнімен (2 < 10), бос орын мен тыныс белгілері — әріптерден бұрын, латын әріптері — кириллден кейін. */
const KK = 'аәбвгғдеёжзийкқлмнңоөпрстуұүфхһцчшщъыіьэюя';
const RANK = new Map([...KK].map((c, i) => [c, i]));
const tokens = memo(s => s.toLocaleLowerCase('kk').normalize('NFC').match(/\d+|[\s\S]/gu) || []);
function rank(ch) {
  if (RANK.has(ch)) return 1000 + RANK.get(ch);
  if (/\s/.test(ch)) return 0;
  if (/[\p{P}\p{S}]/u.test(ch)) return 10 + (ch.codePointAt(0) % 900);
  return 2000 + ch.codePointAt(0);                  // латын және басқа әріптер
}
function kkCompare(a, b) {
  const A = tokens(a), B = tokens(b);
  for (let i = 0; i < Math.min(A.length, B.length); i++) {
    const x = A[i], y = B[i];
    if (x === y) continue;
    const dx = /^\d/.test(x), dy = /^\d/.test(y);
    if (dx && dy) { const d = Number(x) - Number(y); if (d) return d; if (x.length !== y.length) return x.length - y.length; continue; }
    if (dx !== dy) return dx ? -1 : 1;               // сан — әріптен бұрын
    return rank(x) - rank(y);
  }
  return A.length - B.length;
}
export const compareText = (a, b) => kkCompare(a, b);
/* Мемлекеттік тізімдегідей: алдымен әріппен басталатын атаулар (әліпби бойынша), санмен басталатындар — соңында
   («101 дербес атқыштар бригадасы…», «1986-1990 жылдары…»). Атаудың ішіндегі сан бұрынғыдай әріптен бұрын салыстырылады. */
const digitFirst = s => (/^\d/.test(nameKey(s)) ? 1 : 0);
export const compareNames = (a, b) => digitFirst(a) - digitFirst(b) || kkCompare(nameKey(a), nameKey(b)) || (String(a ?? '') < String(b ?? '') ? -1 : String(a ?? '') > String(b ?? '') ? 1 : 0);

/** Санаттардың реті (6-бап): халықаралық → республикалық → жергілікті маңызы бар → анықталмаған. */
export const CATEGORY_ORDER = { intl: 0, rep: 1, local: 2 };
const catRank = c => (c in CATEGORY_ORDER ? CATEGORY_ORDER[c] : 3);

/* Мемлекеттік тізімнің құрылымы (үлгі — Ақтөбе облысы әкімдігінің 2020 ж. № 306 қаулысына қосымша, 2023 ж. редакциясы):
   әкімшілік-аумақтық бөлініс бойынша бөлімдер — алдымен облыс орталығы (қала), содан кейін аудандар әліпби ретімен
   (js/regions.js-тегі бірліктер реті — құжаттағы ретпен бірдей); бөлім ішінде алдымен қала құрылысы және сәулет,
   монументтік өнер, киелі нысандар мен ансамбльдер, соңында археология ескерткіштері; әр топта — атауы бойынша. */
const unitRank = memo(k => {
  const [oblast, district] = k.split('\u0001');
  const R = globalThis.MuraRegions && globalThis.MuraRegions.find ? globalThis.MuraRegions.find(oblast) : null;
  const i = R ? R.units.findIndex(u => u.v === district) : -1;
  if (i >= 0) return i;
  return /қаласы$|^город /i.test(district) ? 500 : 1000;        // тізімде жоқ: қала — аудандардан бұрын, ішінде әліпби
});
/** Бөлім ішіндегі топ: археология — соңында. */
export const typeGroup = t => (t === 'archeo' ? 1 : 0);
const blankLast = (x, y) => { x = String(x || '').trim(); y = String(y || '').trim(); return !x !== !y ? (x ? -1 : 1) : 0; };
/** Аудандарды салыстыру (бір облыс ішінде): мемлекеттік тізімдегі рет, ауданы көрсетілмегендер — соңында. */
export function compareDistricts(oblast, a, b) {
  a = String(a || '').trim(); b = String(b || '').trim();
  return blankLast(a, b) || (a && b ? unitRank(String(oblast || '').trim() + '\u0001' + a) - unitRank(String(oblast || '').trim() + '\u0001' + b) || compareText(a, b) : 0);
}
/* Қала аудандары. Мемлекеттік тізімде қала — бір бөлім (мыс. «Ақтөбе қаласы» — оның «Алматы ауданы» мен «Астана ауданы»
   бөлек бөлім емес). Аудан қай қалаға жататыны js/regions.js-тен алынады: облыстың ішіндегі қала ауданы (note: «Ақтөбе қ.»,
   «Қарағанды қ.») не республикалық маңызы бар қаланың (Астана, Алматы, Шымкент) кез келген ауданы.
   Деректер өзгермейді: біріктіру — тек көрсету мен сұрыптау тәсілі. */
const cityKey = memo(k => {
  const [oblast, district] = k.split('\u0001');
  const R = globalThis.MuraRegions && globalThis.MuraRegions.find ? globalThis.MuraRegions.find(oblast) : null;
  if (!R) return '';
  if (R.city) return R.name;                                   // республикалық маңызы бар қала: аудандары — сол қала
  const u = district ? R.units.find(x => x.v === district) : null;
  return u && u.note && / қ\.$/.test(u.note) ? u.note.replace(/ қ\.$/, ' қаласы') : '';
});
/** Аудан қаланың ауданы болса — сол қала («Алматы ауданы», Ақтөбе облысы → «Ақтөбе қаласы»), әйтпесе ''. */
export const cityOf = (oblast, district) => cityKey(String(oblast || '').trim() + '\u0001' + String(district || '').trim());
/** Көрсетілетін аудан: merge — қала аудандары қаланың өзіне біріктіріледі. */
export const districtOf = (oblast, district, merge) => (merge && cityOf(oblast, district)) || String(district || '').trim();
/** Кестедегі атаулар (show — атауды интерфейс тілінде көрсету, REG.show):
    group — бөлім: аудан; біріктірілсе — қала; бөлек болса — «Қала · аудан» (облыс ішіндегі қаланың аудандары);
    text — «Аудан / қала» бағаны: біріктірілсе — «Қала · аудан» (нақты ауданы да көрінеді), әйтпесе — аудан. */
export function districtLabels(oblast, district, merge, show = (n) => n) {
  const ob = String(oblast || '').trim(), d = String(district || '').trim();
  const eff = districtOf(ob, d, merge), city = cityOf(ob, d);
  const group = !eff ? '' : (!merge && city && city !== ob && city !== eff ? show(city) + ' · ' : '') + show(eff, ob);
  const text = eff && eff !== d ? show(eff) + (d ? ' · ' + show(d, ob) : '') : (d ? show(d, ob) : '');
  return { group, text };
}

/** Мемлекеттік тізімдегі рет: санат, облыс, аудан, топ (археология соңында), атауы (рим цифрлары ескеріледі), мерзімі.
    Жазба: { category, oblast, district, type, name, period }. opt.mergeCities — қала аудандары қаламен бір бөлім. */
export function compareMarks(a, b, opt) {
  const oa = String(a.oblast || '').trim(), ob = String(b.oblast || '').trim();
  const m = !!(opt && opt.mergeCities);
  return catRank(a.category) - catRank(b.category) || blankLast(oa, ob) || compareText(oa, ob) ||
    compareDistricts(oa, districtOf(oa, a.district, m), districtOf(ob, b.district, m)) || typeGroup(a.type) - typeGroup(b.type) ||
    compareNames(a.name, b.name) || compareText(a.period, b.period);
}
/** Құжаттағы (мемлекеттік тізімдегі) рет — compareMarks. */
export function sortMarks(list, opt) {
  return list.slice().sort((a, b) => compareMarks(a, b, opt));
}
