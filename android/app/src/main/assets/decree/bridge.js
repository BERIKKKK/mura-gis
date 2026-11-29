/* Mura GIS Android: кіріктірілген «Атау сәйкестендіргіш» (plugin-sdk/examples/decree-matcher плагинінің функционалы).
   Плагиннің ӨЗ талдағыштары (files.js, decree.js, match.js — осы қалтадағы көшірмелер, өзгертілмеген) жасырын WebView-да
   орындалады; бұл файл плагиннің main.js-індегі жүктеу (топтау, екі тілді біріктіру, сақтау пішімі) және ұсыныс логикасын
   интерфейссіз қайталайды. Интерфейс, сақтау, тілдер — Android-та (ui/DecreesViewModel.kt).
   Node-та да жұмыс істейді (tools/desktop-compat.mjs decree — плагиннің өзімен салыстыру). */
(function (root, factory) {
  const m = factory(root);
  if (typeof module === 'object' && module.exports) module.exports = m; else root.MuraDecree = m;
})(globalThis, function (root) {
  'use strict';
  const F = () => root.DMFiles, D = () => root.DMDecree, M = () => root.DMMatch;

  /* ---------- Сақтау пішімі (main.js-пен бірдей) ---------- */
  const COLS = ['n', 'district_kk', 'district_ru', 'name_kk', 'name_ru', 'period_kk', 'period_ru', 'type', 'place_kk', 'place_ru', 'lat', 'lon'];
  const pack = r => COLS.map(k => (r[k] == null ? '' : r[k]));
  const unpack = a => { const r = {}; COLS.forEach((k, i) => { r[k] = a[i] === '' ? (k === 'lat' || k === 'lon' ? null : '') : a[i]; }); return r; };
  const idOf = m => String(m.regNumber ? 'r' + m.regNumber : 'n' + (m.number || 'x') + '_' + (m.date || '')).replace(/[^\w.-]/g, '_').slice(0, 60);

  /** Екі тілді нөмір бойынша біріктіру (main.js → merge). Ескертулер: мәтін (decree.js) не { code } (Android аударады). */
  function merge(id, kk, ru) {
    const byN = new Map(ru.rows.map(r => [r.n, r]));
    const used = new Set();
    const rows = [];
    for (const k of kk.rows) {
      const r = byN.get(k.n) || {};
      if (byN.has(k.n)) used.add(k.n);
      rows.push({ n: k.n, district_kk: k.district, district_ru: r.district || '', name_kk: k.name, name_ru: r.name || '', period_kk: k.period, period_ru: r.period || '',
        type: k.type || r.type || '', place_kk: k.place, place_ru: r.place || '', lat: k.lat != null ? k.lat : r.lat, lon: k.lon != null ? k.lon : r.lon });
    }
    for (const r of ru.rows) if (!used.has(r.n)) rows.push({ n: r.n, district_kk: '', district_ru: r.district, name_kk: '', name_ru: r.name, period_kk: '', period_ru: r.period, type: r.type, place_kk: '', place_ru: r.place, lat: r.lat, lon: r.lon });
    rows.sort((a, b) => a.n - b.n);
    const meta = { ...ru.meta, ...kk.meta, title_kk: kk.meta.title, title_ru: ru.meta.title, oblast: kk.meta.oblast || '', category: kk.meta.category || ru.meta.category };
    const warn = [...kk.warnings.map(w => ({ lang: 'kk', text: w })), ...ru.warnings.map(w => ({ lang: 'ru', text: w }))];
    if (kk.rows.length !== ru.rows.length) warn.push({ code: 'pair', number: meta.number || '?', kk: kk.rows.length, ru: ru.rows.length });
    const districts = new Set(rows.map(r => r.district_kk || r.district_ru).filter(Boolean)).size;
    const files = [{ name: kk.file, lang: 'kk', kind: kk.kind }, { name: ru.file, lang: 'ru', kind: ru.kind }];
    return {
      id, meta, warn, districts, count: rows.length, expected: kk.expected || ru.expected || 0, files,
      // Сақталатын жазба және тізім жолы — плагиндегі mura.storage пішімі (d:<id> және index)
      rec: { id, meta, rows: rows.map(pack) },
      index: { id, title_kk: meta.title_kk || '', title_ru: meta.title_ru || '', number: meta.number || '', date: meta.date || '', regNumber: meta.regNumber || '',
        regDate: meta.regDate || '', edition: meta.edition || '', category: meta.category || '', oblast: meta.oblast || '', rows: rows.length, districts, files },
    };
  }

  /** Файлдарды талдау (main.js → loadFlow, терезелерсіз): files — [{ name, data: Uint8Array }]. */
  async function analyze(files) {
    if (!files || files.length < 2) return { ready: [], errors: [{ code: 'needTwo' }] };
    const done = [], errors = [];
    for (const f of files) {
      try {
        const doc = await F().read(f.name, f.data);
        const a = D().analyze(doc);
        if (!a.lang) { errors.push({ code: 'langUnknown', file: f.name }); continue; }
        done.push({ file: f.name, kind: doc.kind, ...a });
      } catch (e) { errors.push({ code: 'read', file: f.name, message: e.message }); }
    }
    const groups = new Map();
    for (const x of done) { const k = idOf(x.meta); if (!groups.has(k)) groups.set(k, []); groups.get(k).push(x); }
    const ready = [];
    for (const [id, g] of groups) {
      const kk = g.filter(x => x.lang === 'kk'), ru = g.filter(x => x.lang === 'ru');
      const m0 = (kk[0] || ru[0]).meta;
      const nm = m0.number ? '№ ' + m0.number : g[0].file;
      if (kk.length > 1 || ru.length > 1) { const d = kk.length > 1 ? kk : ru; errors.push({ code: 'dupLang', title: nm, lang: kk.length > 1 ? 'kk' : 'ru', files: d.map(x => x.file).join(', ') }); continue; }
      if (!kk.length || !ru.length) { errors.push({ code: 'noPair', title: nm, lang: kk.length ? 'ru' : 'kk' }); continue; }
      ready.push(merge(id, kk[0], ru[0]));
    }
    return { ready, errors };
  }

  /* ---------- Ұсыныс (main.js → suggest) ---------- */
  let decs = [];
  let places = new Map();
  /** Сақталған қаулылар: [{ id, meta, rows (packed) }]. */
  function load(list) {
    decs = (list || []).filter(v => v && Array.isArray(v.rows)).map(v => ({ id: v.id, meta: v.meta || {}, prepared: M().prepare({ rows: v.rows.map(unpack) }) }));
    return { count: decs.length };
  }
  /** «Өзге нысандар»: [{ name, name_ru, lat, lon }] — «ауылдан N км» бойынша шамамен орын үшін. */
  function setPlaces(list) { places = M().placeIndex(list || []); return { count: places.size }; }
  /** q — { name, name_ru, district, oblast, lat, lon }. Нәтиже: жолдың өзі + қаулы мәліметі + қашықтық (мәтінін Android құрады). */
  function suggest(q, limit) {
    if (!decs.length) return { items: [], decrees: 0 };
    const res = M().suggest(decs, q || {}, places, { limit: limit || 6 });
    return {
      decrees: decs.length,
      items: res.map(x => ({ row: x.row, meta: { number: x.dec.meta.number || '', date: x.dec.meta.date || '', category: x.dec.meta.category || '', oblast: x.dec.meta.oblast || '' },
        d: x.d, approx: x.approx, village: x.village || '', nameScore: x.nameScore, score: x.score })),
    };
  }

  /* ---------- Android көпірі ---------- */
  const b64ToU8 = s => { const bin = atob(s); const u = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) u[i] = bin.charCodeAt(i); return u; };
  /** Android шақыруы: нәтиже (JSON) MuraAndroid.done(id, …) арқылы қайтады. files — файл саны (мазмұны MuraAndroid.file(i)-ден). */
  async function call(id, fn, argsJson) {
    let out;
    try {
      const a = JSON.parse(argsJson || '{}');
      if (fn === 'analyze') {
        const files = [];
        for (let i = 0; i < (a.names || []).length; i++) files.push({ name: a.names[i], data: b64ToU8(root.MuraAndroid.file(i)) });
        out = await analyze(files);
      } else if (fn === 'load') out = load(a.list);
      else if (fn === 'places') out = setPlaces(a.list);
      else if (fn === 'suggest') out = suggest(a.q, a.limit);
      else throw new Error('unknown: ' + fn);
    } catch (e) { out = { error: String(e && e.message || e) }; }
    root.MuraAndroid.done(id, JSON.stringify(out));
  }

  return { analyze, merge, load, setPlaces, suggest, call, pack, unpack, idOf };
});
