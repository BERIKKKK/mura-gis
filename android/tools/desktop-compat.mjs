// Android ↔ жұмыс үстелі үйлесімділігін тексеру: жұмыс үстелінің ӨЗ коды (main/gpkg.js, src/marks/export.js,
// src/routes/tracks.js) Node-та іске қосылады. Тек тестілерде қолданылады (core/src/test/.../DesktopCompatTest.kt).
//   node desktop-compat.mjs read-gpkg <file>         — жұмыс үстелі жобаны ашып, marks/routes қабаттарын JSON ретінде шығарады
//   node desktop-compat.mjs write-gpkg <file>        — жұмыс үстелі коды арқылы жоба жасайды (2 белгі, 1 маршрут)
//   node desktop-compat.mjs marks-geojson            — жұмыс үстеліндегі geojson() экспорты (stdout)
//   node desktop-compat.mjs routes-export            — жұмыс үстеліндегі toGeojson() және toGpx() (stdout, JSON)
//   node desktop-compat.mjs regions                  — src/js/regions.js: облыстар, аудандар және олардың орысша атаулары (JSON)
//   node desktop-compat.mjs find-path <file.json>    — routes/graph.js: желі құрып, жол іздейді ({routes, marks, queries} → нәтижелер)
//   node desktop-compat.mjs sync <dir> <gpkg> <edit.json> — main/sync/engine.js: қалтадағы «бұлтпен» синхрондау (Android ↔ жұмыс үстелі)
//   node desktop-compat.mjs zones <file.json>        — src/qorgau/app.js: computeZones, checkLegal, legalDistance, parseZonesGeojson
//                                                       ({ cases: [{ pts, dists, custom, method, f }], geojson: [...] } → нәтижелер)
//   node desktop-compat.mjs nipd <file.json>         — plugin-sdk/lib (attrs.js map/validate, geo.js orient/validate): НИПД экспорты
//   node desktop-compat.mjs decree [polyfill]        — кіріктірілген атау сәйкестендіргіш (assets/decree/bridge.js) плагиннің өзімен
//                                                       (plugin-sdk/tools/run.mjs) бірдей сақтайды және ұсынады; polyfill — DecompressionStream-сіз
//   node desktop-compat.mjs zone-doc <file.json>     — src/qorgau/app.js: infoFrom, docText (екі тіл), sectionXml, coordTableXml (DOCX мәтіні мен XML)
//   node desktop-compat.mjs zone-sync <file.json>    — src/qorgau/app.js: syncDiff, ringCenter, normName (аймақ ↔ белгі синхрондауы)
//   node desktop-compat.mjs plan-clean <file.json>   — main/plans.js (cleanObject, cleanPlan) және main/plan-geom.js (ellipse, rect, ring)
//   node desktop-compat.mjs plan-gpkg <file> [write] — main/gpkg.js: plan_objects, plans, plan_features қабаттарын оқу (cleanObject тексерісімен) не жазу
//   node desktop-compat.mjs plan-sheet <file.json>   — «Жоспар» парағы: assets/plan/plan-bridge.js пен desktop-тағы src/plan/sheet.js бірдей бет береді
//   node desktop-compat.mjs plan-inverse <file.json> — src/plan/geo.js: inverse (Винсенти) — [[lat1, lon1, lat2, lon2]…] → [{dist, az}…]
//   node desktop-compat.mjs zones-gpkg <file> [write] — main/gpkg.js + main/store.js: zones қабатын оқу (Store.clean тексерісімен) не жазу
import { createRequire } from 'node:module';
import { fileURLToPath, pathToFileURL } from 'node:url';
import path from 'node:path';

const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.resolve(here, '..', '..');
const require = createRequire(import.meta.url);
const [cmd, file] = process.argv.slice(2);

const MARKS = [
  { id: '0123456789abcdef', name: 'Сүткент қалашығы', period: 'IX–XV ғғ.', oblast: 'Түркістан облысы', district: 'Байдібек ауданы', place: 'Сүткент ауылынан 2 км',
    type: 'archeo', category: 'rep', status: 'state', note: 'ескертпе', lat: 42.6512345, lon: 68.1234567, created_at: '2025-01-01T00:00:00.000Z', updated_at: '2025-02-01T00:00:00.000Z' },
  { id: 'fedcba9876543210', name: 'Қабантау-ІҮ қорғаны', period: 'б.з.б. V ғ.', oblast: 'Түркістан облысы', district: '', place: '',
    type: 'sacred', category: '', status: 'prelim', note: '', lat: 43.1, lon: 69.2, created_at: '2025-01-01T00:00:00.000Z', updated_at: '2025-03-01T00:00:00.000Z' },
];
const ROUTES = [{ id: 'aaaaaaaaaaaaaaaa', name: 'Шымкент — Сүткент', a_name: 'Шымкент', b_name: 'Сүткент', vehicle: 'car', season: 'dry', checked: '2025-05-01', note: 'жол',
  pts: [[42.3, 69.6], [42.5, 68.9], [42.6512345, 68.1234567]], updated_at: '2025-04-01T00:00:00.000Z' }];

// Өзге нысандар — жұмыс үстеліндегі жазба пішімі (main/places.js): name — қазақша, name_ru — орысша
const PLACES = [{ id: 'bbbbbbbbbbbbbbbb', name: 'Ақбұлақ', name_ru: 'Акбулак', kind: 'spring', lat: 49.1234567, lon: 57.7654321,
  created_at: '2025-01-01T00:00:00.000Z', updated_at: '2025-05-01T00:00:00.000Z' }];

if (cmd === 'read-gpkg') {
  const { Project } = require(path.join(repo, 'main', 'gpkg.js'));
  const p = Project.open(file);
  const out = { meta: p.meta(), marks: p.load('marks'), routes: p.load('routes'), places: p.load('places'), counts: p.counts() };
  // Жұмыс үстелінің өз тексерулері (MarksStore.clean / RoutesStore.clean) Android жазбаларын қабылдай ма
  const { MarksStore } = require(path.join(repo, 'main', 'marks.js'));
  const { RoutesStore } = require(path.join(repo, 'main', 'routes.js'));
  out.marksValid = out.marks.map(m => { try { MarksStore.clean(m); return true; } catch (e) { return e.message; } });
  out.routesValid = out.routes.map(r => { try { RoutesStore.clean(r); return true; } catch (e) { return e.message; } });
  const { PlacesStore } = require(path.join(repo, 'main', 'places.js'));
  out.placesValid = out.places.map(x => { try { return PlacesStore.clean(x).kind === x.kind; } catch (e) { return e.message; } });
  p.close();
  process.stdout.write(JSON.stringify(out));
} else if (cmd === 'write-gpkg') {
  const { Project } = require(path.join(repo, 'main', 'gpkg.js'));
  const p = Project.create(file, { name: 'Desktop test' });
  p.write('marks', MARKS);
  p.write('routes', ROUTES);
  p.write('places', PLACES);
  p.close();
} else if (cmd === 'marks-geojson') {
  const { geojson } = await import(pathToFileURL(path.join(repo, 'src', 'marks', 'export.js')).href);
  process.stdout.write(JSON.stringify(geojson(MARKS, 'test')));
} else if (cmd === 'routes-export') {
  const { toGeojson, toGpx } = await import(pathToFileURL(path.join(repo, 'src', 'routes', 'tracks.js')).href);
  process.stdout.write(JSON.stringify({ geojson: toGeojson(ROUTES), gpx: toGpx(ROUTES.map(r => ({ name: r.name, desc: r.note, pts: r.pts }))) }));
} else if (cmd === 'regions') {
  const fs = await import('node:fs');
  const vm = await import('node:vm');
  const ctx = { window: {}, document: { getElementById: () => null }, localStorage: { getItem: () => null, setItem() {} } };
  vm.createContext(ctx);
  vm.runInContext(fs.readFileSync(path.join(repo, 'src', 'js', 'regions.js'), 'utf8'), ctx);
  const R = ctx.window.MuraRegions;
  process.stdout.write(JSON.stringify(R.list.map(r => ({ kk: r.name, ru: R.ru(r.name), city: !!r.city,
    units: r.units.map(u => ({ kk: u.v, ru: R.ru(u.v, r.name), note: u.note || '' })) }))));
} else if (cmd === 'find-path') {
  const { buildNetwork, findPath } = await import(pathToFileURL(path.join(repo, 'src', 'routes', 'graph.js')).href);
  const fs = await import('node:fs');
  const inp = JSON.parse(fs.readFileSync(file, 'utf8'));
  const net = buildNetwork(inp.routes, inp.marks);
  const out = inp.queries.map(q => {
    const r = findPath(net, q.from, q.to, q.opt);
    return r.ok ? { ok: true, len: r.len, time: r.time, n: r.coords.length, legs: r.legs.map(l => l.route.id),
      offStart: r.offStart ? r.offStart.len : 0, offEnd: r.offEnd ? r.offEnd.len : 0 } : { ok: false };
  });
  process.stdout.write(JSON.stringify({ nodes: net.nodes.length, edges: net.edges.length, results: out }));
} else if (cmd === 'sync') {
  // Синхрондау: <dir> — «бұлт» (файлдар қалтасы), <gpkg> — жұмыс үстелінің жобасы (жоқ болса құрылады), <edit> — JSON
  // { project, device, marks?: [жаңа/өзгерген белгілер], del?: [id] }. Жұмыс үстелінің ӨЗ қозғалтқышы (main/sync/engine.js)
  // Android жазған файлдарды оқиды, өз өзгерісін жариялайды; stdout — жобаның marks/routes қабаттары мен күйі.
  const fs = require('node:fs');
  const [gpkgFile, editFile] = process.argv.slice(4);
  const E = require(path.join(repo, 'main', 'sync', 'engine.js'));
  const { gpkgLocal } = require(path.join(repo, 'main', 'sync', 'index.js'));
  const { Project } = require(path.join(repo, 'main', 'gpkg.js'));
  const { MarksStore } = require(path.join(repo, 'main', 'marks.js'));
  const edit = JSON.parse(fs.readFileSync(editFile, 'utf8'));
  const dir = file;
  const crypto = require('node:crypto');
  const rev = t => crypto.createHash('sha1').update(t).digest('hex');      // нұсқа — мазмұн хеші (Kotlin тестіндегідей)
  const cloud = {
    list: async () => fs.readdirSync(dir).filter(n => n.endsWith('.json')).map(n => ({ name: n, rev: rev(fs.readFileSync(path.join(dir, n))) })),
    read: async f => fs.readFileSync(path.join(dir, f.name), 'utf8'),
    write: async (name, text) => { fs.writeFileSync(path.join(dir, name), text); return { name, rev: rev(Buffer.from(text)) }; },
  };
  const p = fs.existsSync(gpkgFile) ? Project.open(gpkgFile) : Project.create(gpkgFile, { name: 'Жұмыс үстелі', sync_id: edit.project });
  const stFile = gpkgFile + '.state.json';
  const state = E.fixState(fs.existsSync(stFile) ? JSON.parse(fs.readFileSync(stFile, 'utf8')) : null, edit.project, edit.device);
  const persist = s => fs.writeFileSync(stFile, JSON.stringify(s));
  const run = async () => E.syncProject({ cloud, files: await cloud.list(), local: gpkgLocal(p), state, device: { id: edit.device, name: 'PC', platform: 'desktop' }, persist });
  const r1 = await run();
  const ms = new MarksStore(p.table('marks'), p.table('imports'));
  for (const m of edit.marks || []) {
    const cur = ms.list().find(x => x.id === m.id);
    ms.save(JSON.stringify({ ...(cur || {}), ...m }));
  }
  if ((edit.del || []).length) ms.remove(edit.del.join(','));
  const r2 = await run();
  process.stdout.write(JSON.stringify({ marks: p.load('marks'), routes: p.load('routes'), meta: p.meta(), conflicts: Object.keys(state.conflicts), r1, r2 }));
  p.close();
} else if (cmd === 'zones') {
  // app.js-тің DOM-ға тәуелсіз бөліктері (геометрия, заңнамаға сәйкестік, GeoJSON импорты) node:vm-да орындалады —
  // жұмыс үстелінің ӨЗ коды, өзгертілмей (белгілермен кесіп алынады; белгі табылмаса — тест құлайды).
  const fs = await import('node:fs');
  const vm = await import('node:vm');
  const src = fs.readFileSync(path.join(repo, 'src', 'qorgau', 'app.js'), 'utf8');
  const cut = (a, b) => { const i = src.indexOf(a), j = src.indexOf(b, i + 1); if (i < 0 || j < 0) throw new Error('app.js белгісі табылмады: ' + a); return src.slice(i, j); };
  const code = [
    "const RU = false, tx = (kk, ru) => kk, UI = 'kk', docLang = () => 'kk', dl = (l, kk, ru) => (l === 'ru' ? ru : kk), I18N = { ru: false };",
    cut('const ZONES = [', '/* ======================= Күй'),
    cut('/* ======================= Заңнамаға сәйкестік', '/* ======================= Ережелер'),
    cut('const NAME_KEYS', '/** Файлдың мәтіні'),
    cut('const DEG = Math.PI / 180;', 'const fmtAz ='),
    cut('export function rectangle', "$('qaRectFrom')"),
    cut('function circleRing', '/** Циркульдің нүктесі'),
    'globalThis.__z = { computeZones, checkLegal, legalDistance, parseZonesGeojson, roundHa, rectangle, bearing, distM, circleRing };',
  ].join('\n').replace(/^export /gm, '');
  const ctx = { localStorage: { getItem: () => null, setItem() {} }, globalThis: {} };
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(code, ctx);
  const Z = ctx.__z;
  const inp = JSON.parse(fs.readFileSync(file, 'utf8'));
  const ll = r => r.map(p => [p.lat, p.lon]);
  const cases = (inp.cases || []).map(c => {
    const r = Z.computeZones(c.pts, c.dists, c.custom || null, c.method || 'center');
    const legal = Z.checkLegal(c.pts, c.custom || null, c.f || {});
    return {
      error: r.error || null,
      ...(r.error ? {} : { ccw: r.ccw.map(ll), num: r.num.map(ll), outer: r.outer, ringArea: r.ringArea, notes: r.notes.length, custom: r.custom,
        ha: r.ringArea.map(Z.roundHa) }),
      legal: legal ? { d: legal.d, items: legal.items.map(x => ({ zone: x.zone, min: x.min, med: x.med, req: x.req, status: x.status })) } : null,
      legalDistance: Z.legalDistance(c.f || {}),
    };
  });
  const geojson = (inp.geojson || []).map(g => { try { return Z.parseZonesGeojson(g); } catch (e) { return { error: e.message }; } });
  const rects = (inp.rects || []).map(r => Z.rectangle(r.origin, r.L, r.W, r.az, r.fromP1).map(p => [p.lat, p.lon]));
  const measures = (inp.measures || []).map(m => ({ az: Z.bearing(m.a, m.b), len: Z.distM(m.a, m.b) }));
  const circles = (inp.measures || []).map(m => Z.circleRing(m.a, Z.distM(m.a, m.b), 16).map(p => [p.lat, p.lon]));
  process.stdout.write(JSON.stringify({ cases, geojson, rects, measures, circles }));
} else if (cmd === 'nipd') {
  // nipd-exporter плагині қолданатын SDK көмекшілері: { schema, items: [{ sources, ring }] } → { records, errors, ring, gerr }
  const fs = require('node:fs');
  const A = require(path.join(repo, 'plugin-sdk', 'lib', 'attrs.js'));
  const G = require(path.join(repo, 'plugin-sdk', 'lib', 'geo.js'));
  const inp = JSON.parse(fs.readFileSync(file, 'utf8'));
  const schema = inp.schema || JSON.parse(fs.readFileSync(path.join(repo, 'plugin-sdk', 'examples', 'nipd-exporter', 'config', 'nipd-schema.json'), 'utf8'));
  const out = inp.items.map(it => {
    const rec = A.map(it.sources, schema);
    const v = A.validate(rec, schema);
    const ring = it.ring ? G.orient(it.ring, true) : null;
    const gv = ring ? G.validate({ type: 'Polygon', coordinates: [ring] }) : null;
    return { record: rec, errors: v.errors.map(e => e.field + ': ' + e.message), ring, gerr: gv ? gv.errors : null };
  });
  process.stdout.write(JSON.stringify(out));
} else if (cmd === 'decree') {
  const fs = require('node:fs'), os = require('node:os'), zlib = require('node:zlib'), vm = require('node:vm');
  const assets = path.join(repo, 'android', 'app', 'src', 'main', 'assets', 'decree');
  const { makeDocx, makePdf } = require(path.join(repo, 'scripts', 'fixtures', 'decree-fixture.cjs'));
  const kk = makeDocx(), ru = makePdf();
  // Android-тағы орта: assets/decree скрипттері бір контексте (WebView-дағыдай), MuraAndroid — Kotlin көпірінің орнында
  const usePoly = file === 'polyfill';
  const ctx = { atob, btoa, TextDecoder, Uint8Array, Map, Set, Promise, setTimeout, performance, console, String, Number, Math, JSON, Array, Object, RegExp, Error, TypeError, Date, isFinite, parseInt, parseFloat };
  if (!usePoly) ctx.DecompressionStream = DecompressionStream;
  const inflates = [];
  let filesB64 = [];
  ctx.MuraAndroid = {
    file: i => filesB64[i],
    inflate: (b64, fmt) => { inflates.push(fmt); const b = Buffer.from(b64, 'base64'); try { return (fmt === 'deflate-raw' ? zlib.inflateRawSync(b, { finishFlush: zlib.constants.Z_SYNC_FLUSH }) : zlib.inflateSync(b, { finishFlush: zlib.constants.Z_SYNC_FLUSH })).toString('base64'); } catch (e) { return '!'; } },
    done: (id, json) => { ctx.__out = JSON.parse(json); },
  };
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  for (const f of ['inflate-polyfill.js', 'files.js', 'decree.js', 'match.js', 'bridge.js']) vm.runInContext(fs.readFileSync(path.join(assets, f), 'utf8'), ctx, { filename: f });
  const call = async (fn, args) => { ctx.__out = null; await ctx.MuraDecree.call(1, fn, JSON.stringify(args)); return ctx.__out; };
  filesB64 = [kk.toString('base64'), ru.toString('base64')];
  const an = await call('analyze', { names: ['q306.kaz.docx', 'q306.rus.pdf'] });
  const one = await (async () => { filesB64 = [kk.toString('base64')]; return call('analyze', { names: ['q306.kaz.docx'] }); })();
  // Плагиннің өзі (SDK тестілеу құралы): сол екі файлды жүктеп сақтайды
  const { run } = await import(pathToFileURL(path.join(repo, 'plugin-sdk', 'tools', 'run.mjs')).href);
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'mura-dm-'));
  const kf = path.join(tmp, 'q306.kaz.docx'), rf = path.join(tmp, 'q306.rus.pdf');
  fs.writeFileSync(kf, kk); fs.writeFileSync(rf, ru);
  const DM = path.join(repo, 'plugin-sdk', 'examples', 'decree-matcher');
  const fx = o => ({ lang: 'kk', storage: {}, layers: {}, answers: { dialog: 'primary' }, ...o });
  const r = await run({ dir: DM, command: 'manage', fixture: fx({ files: [kf, rf], answers: { panel: ['load'], dialog: 'primary', values: { exp_r7334: 2 } } }), out: path.join(tmp, 'o1'), quiet: true });
  const plugin = { rec: r.storage['d:r7334'], index: (r.storage.index || []).map(({ loadedAt, ...x }) => x) };
  // Ұсыныстар: бірдей сұраулар плагинге (mark.suggest) және көпірге
  await call('load', { list: [an.ready[0].rec] });
  await call('places', { list: [{ name: 'Қос-Естек', name_ru: 'Кос-Истек', lat: 50, lon: 57 }] });
  const qs = [
    { name: 'Тест-3 қорғаны', district: 'Тест ауданы', oblast: 'Ақтөбе облысы', lat: 50.2, lon: 57.3 },
    { name: 'Айтпайка', district: 'Тест ауданы', oblast: 'Ақтөбе облысы' },
    { name: 'Тест-3', oblast: 'Түркістан облысы' },
    { name: '', lat: 49.973, lon: 57.0 },
  ];
  const sugBridge = [], sugPlugin = [];
  for (const q of qs) {
    sugBridge.push(await call('suggest', { q, limit: 6 }));
    const sel = { layer: 'marks', id: null, saved: false, lat: q.lat ?? null, lon: q.lon ?? null, fields: { name: q.name, district: q.district || '', oblast: q.oblast || '' } };
    const layers = { places: [{ id: 'p1', name: 'Қос-Естек', name_ru: 'Кос-Истек', kind: 'village', lat: 50, lon: 57 }] };
    const s = await run({ dir: DM, command: 'suggest', fixture: fx({ storage: r.storage, selection: sel, layers }), out: path.join(tmp, 'o' + sugPlugin.length + 2), quiet: true });
    sugPlugin.push((s.result.items || []).map(it => ({ title: it.title, fields: it.fields })));
  }
  process.stdout.write(JSON.stringify({ bridge: { ready: an.ready.map(x => ({ rec: x.rec, index: x.index, warn: x.warn, expected: x.expected })), errors: an.errors }, one, plugin, sugBridge, sugPlugin, inflates }));
} else if (cmd === 'zone-doc') {
  // Құжат мәтіні мен Word XML — desktop кодының өзі (node:vm). Мәтін енін өлшеу — тестке ортақ қарапайым өлшегіш (1 таңба = 7,5 px).
  const fs = await import('node:fs');
  const vm = await import('node:vm');
  const src = fs.readFileSync(path.join(repo, 'src', 'qorgau', 'app.js'), 'utf8');
  const cut = (a, b) => { const i = src.indexOf(a), j = src.indexOf(b, i + 1); if (i < 0 || j < 0) throw new Error('app.js белгісі табылмады: ' + a); return src.slice(i, j); };
  const ctx = { localStorage: { getItem: () => null, setItem() {} }, document: { getElementById: () => null,
    createElement: () => ({ getContext: () => ({ font: '', measureText: t => ({ width: t.length * 7.5 }) }) }) } };
  ctx.globalThis = ctx; ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(fs.readFileSync(path.join(repo, 'src', 'js', 'regions.js'), 'utf8'), ctx);
  const code = [
    "const RU = false, tx = (kk, ru) => kk, UI = 'kk', dl = (l, kk, ru) => (l === 'ru' ? ru : kk), REG = globalThis.MuraRegions;",
    "let DOCLANG = 'kk'; const docLang = () => DOCLANG;",
    "const I18N = { ru: false, field(o, key, l) { if (!o) return ''; const kk = String(o[key] == null ? '' : o[key]).trim(), ru = String(o[key + '_ru'] == null ? '' : o[key + '_ru']).trim(); return l === 'ru' ? (ru || kk) : (kk || ru); } };",
    cut('const ZONES = [', '/* ======================= Күй'),
    cut('/* ======================= Заңнамаға сәйкестік', '/* ======================= Ережелер'),
    cut('function haValues', '/* ======================= Экспорт: GeoJSON'),
    cut('const xml = s =>', '/** Дайын дене (body XML)'),
    'globalThis.__d = { computeZones, infoFrom, docText, sectionXml, coordTableXml, genitive, genitiveRu, setLang: l => { DOCLANG = l; } };',
  ].join('\n').replace(/^export /gm, '');
  vm.runInContext(code, ctx);
  const Z = ctx.__d;
  const inp = JSON.parse(fs.readFileSync(file, 'utf8'));
  const out = inp.cases.map(c => {
    Z.setLang(c.lang);
    const R = Z.computeZones(c.pts, c.dists, null, 'center');
    const T = Z.docText(R, Z.infoFrom(c.fields, c.lang));
    return { title: T.title, period: T.period, body: T.body, schemeTitle: T.schemeTitle, gen: T.I.gen,
      section: Z.sectionXml(T, R, c.img, c.idx, c.opt || {}), coords: Z.coordTableXml(R, c.lang) };
  });
  const words = (inp.words || []).map(w => ({ kk: Z.genitive(w), ru: Z.genitiveRu(w) }));
  process.stdout.write(JSON.stringify({ cases: out, words }));
} else if (cmd === 'zone-sync') {
  const fs = await import('node:fs');
  const vm = await import('node:vm');
  const src = fs.readFileSync(path.join(repo, 'src', 'qorgau', 'app.js'), 'utf8');
  const cut = (a, b) => { const i = src.indexOf(a), j = src.indexOf(b, i + 1); if (i < 0 || j < 0) throw new Error('app.js белгісі табылмады: ' + a); return src.slice(i, j); };
  const ctx = { localStorage: { getItem: () => null, setItem() {} } };
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  const code = [
    "const RU = false, tx = (kk, ru) => kk, UI = 'kk', docLang = () => 'kk', dl = (l, kk, ru) => (l === 'ru' ? ru : kk), I18N = { ru: false };",
    cut('const ZONES = [', '/* ======================= Күй'),
    cut('/* ======================= Заңнамаға сәйкестік', '/* ======================= Ережелер'),
    cut('const SYNC_KEYS', '/** Сақталған аймақтың мәліметтерін'),
    cut('function ringCenter', 'const hex16'),
    'globalThis.__s = { syncDiff, ringCenter, normName, distLL };',
  ].join('\n').replace(/^export /gm, '');
  vm.runInContext(code, ctx);
  const S = ctx.__s;
  const inp = JSON.parse(fs.readFileSync(file, 'utf8'));
  process.stdout.write(JSON.stringify({
    diffs: inp.diffs.map(c => S.syncDiff(c.f, c.m, c.prefer)),
    centers: inp.rings.map(r => S.ringCenter(r)),
    names: inp.names.map(n => S.normName(n)),
    dists: inp.pairs.map(([a, b]) => S.distLL(a, b)),
  }));
} else if (cmd === 'plan-clean') {
  const fs = require('node:fs');
  const P = require(path.join(repo, 'main', 'plans.js'));
  const G = require(path.join(repo, 'main', 'plan-geom.js'));
  const inp = JSON.parse(fs.readFileSync(file, 'utf8'));
  const run = (fn, d) => { try { return { ok: fn(d) }; } catch (e) { return { error: e.message, field: e.field || '' }; } };
  process.stdout.write(JSON.stringify({
    objects: inp.objects.map(d => run(P.cleanObject, d)),
    plans: inp.plans.map(d => run(P.cleanPlan, d)),
    features: (inp.features || []).map(d => run(P.cleanFeature, d)),
    rings: inp.rings.map(r => G.ring(r)),
  }));
} else if (cmd === 'plan-gpkg') {
  const { Project } = require(path.join(repo, 'main', 'gpkg.js'));
  const P = require(path.join(repo, 'main', 'plans.js'));
  if (process.argv[4] === 'write') {
    const p = Project.create(file, { name: 'Desktop plan' });
    p.write('marks', MARKS);
    const st = new P.PlansStore(p.table('plan_objects'), p.table('plans'), p.table('plan_features'));
    const m = MARKS[0].id;
    st.save(JSON.stringify({ mark_id: m, num: '1', kind: 'kurgan', shape: 'circle', lat: 42.6512, lon: 68.1234, diam: 18.5, height: 1.2, name: 'Үлкен қорған', ktype: 'stone', surface: ['pit'], dug: true,
      mus: [[[42.6513, 68.1236], [42.6516, 68.1240]]], lbl: [3, -2] }));
    st.save(JSON.stringify({ mark_id: m, num: '2', kind: 'kesene', shape: 'free', lat: 42.6510, lon: 68.1230, material: 'brick_fired', state: 'fair',
      pts: [[42.6510, 68.1230], [42.6510, 68.1232], [42.6511, 68.1232], [42.6511, 68.1230]], dim: [0, 2] }));
    st.save(JSON.stringify({ mark_id: m, num: '3', kind: 'kulpytas', lat: 42.6509, lon: 68.1229, subtype: 'classic', note: 'жазуы бар' }));
    st.savePlan(JSON.stringify({ mark_id: m, lang: 'ru', scale_general: 500, paper: { size: 'A3', orient: 'landscape' }, expl: { short: true } }));
    st.saveFeature(JSON.stringify({ mark_id: m, kind: 'road', name: 'жол', pts: [[42.650, 68.122], [42.652, 68.125]] }));
    st.saveFeature(JSON.stringify({ mark_id: m, kind: 'height', value: 312.5, lat: 42.6505, lon: 68.1235 }));
    p.close();
  } else {
    const p = Project.open(file);
    const out = { objects: p.load('plan_objects'), plans: p.load('plans'), features: p.load('plan_features') };
    out.valid = out.objects.map(o => { try { P.cleanObject(o); return true; } catch (e) { return e.message; } });
    out.plansValid = out.plans.map(o => { try { P.cleanPlan(o); return true; } catch (e) { return e.message; } });
    out.featuresValid = out.features.map(o => { try { P.cleanFeature(o); return true; } catch (e) { return e.message; } });
    p.close();
    process.stdout.write(JSON.stringify(out));
  }
} else if (cmd === 'plan-sheet') {
  const fs = await import('node:fs');
  const inp = JSON.parse(fs.readFileSync(file, 'utf8'));
  const B = await import(pathToFileURL(path.join(repo, 'android', 'app', 'src', 'main', 'assets', 'plan', 'plan-bridge.js')).href);
  const S = await import(pathToFileURL(path.join(repo, 'src', 'plan', 'sheet.js')).href);
  const G = await import(pathToFileURL(path.join(repo, 'src', 'plan', 'geo.js')).href);
  const out = inp.calls.map(c => {
    const r = B.pages(inp.ctx, c.kind, c.obj);
    if (r.error) return r;
    // Desktop: exportPdf-тегі тізім, тікелей sheet.js-пен
    const p = inp.ctx.plan || {}, objs = inp.ctx.objects.slice().sort(G.cmpNum), ctx = { ...inp.ctx, objects: objs };
    const list = [];
    if (c.kind !== 'detail') list.push({ k: 'general', o: null, s: p.scale_general || 0 });
    if (c.kind === 'detail') list.push({ k: 'detail', o: objs.find(x => x.id === c.obj), s: p.scale_detail || 0 });
    if (c.kind === 'combined') for (const o of objs.filter(G.hasContour)) list.push({ k: 'detail', o, s: p.scale_detail || 0 });
    const pg = list.map(x => { const r0 = S.renderPage(ctx, x.k, x.o, x.s); return r0.fits ? r0 : S.renderPage(ctx, x.k, x.o, r0.suggest); });
    const html = S.pdfHtml(pg.flatMap(x => [x.svg, ...(x.more || [])]), (ctx.names.title || [])[0] || 'plan', pg[0].page);
    return { same: html === r.html, pages: r.pages, adjusted: r.adjusted, page: r.page, hasName: r.html.includes((ctx.names.title || [])[0] || '\u0000') };
  });
  process.stdout.write(JSON.stringify(out));
} else if (cmd === 'plan-inverse') {
  const fs = await import('node:fs');
  const G = await import(pathToFileURL(path.join(repo, 'src', 'plan', 'geo.js')).href);
  process.stdout.write(JSON.stringify(JSON.parse(fs.readFileSync(file, 'utf8')).map(q => G.inverse(q[0], q[1], q[2], q[3]))));
} else if (cmd === 'zones-gpkg') {
  const { Project } = require(path.join(repo, 'main', 'gpkg.js'));
  const { Store } = require(path.join(repo, 'main', 'store.js'));
  if (process.argv[4] === 'write') {
    const p = Project.create(file, { name: 'Desktop zones' });
    const st = new Store(p.table('zones'));
    st.save(JSON.stringify({ fields: { name: 'Домбар-II қорымы', name_ru: 'Могильник Домбар-II', type: 'archeo', d1: '40', d2: '40', d3: '40', district: 'Қобда ауданы', desc: 'сипаттама' },
      pts: [{ lat: 50.1, lon: 57.1 }, { lat: 50.1, lon: 57.101 }, { lat: 50.1006, lon: 57.101 }, { lat: 50.1006, lon: 57.1 }],
      custom: { rings: [[{ lat: 50.0995, lon: 57.0994 }, { lat: 50.0995, lon: 57.1016 }, { lat: 50.1011, lon: 57.1016 }, { lat: 50.1011, lon: 57.0994 }], null, null], source: 'test.gpkg' },
      mark_id: '0123456789abcdef' }));
    p.close();
  } else {
    const p = Project.open(file);
    const zones = p.load('zones');
    const valid = zones.map(z => { try { Store.clean(z); return true; } catch (e) { return e.message; } });
    p.close();
    process.stdout.write(JSON.stringify({ zones, valid }));
  }
} else {
  console.error('Белгісіз команда'); process.exit(2);
}
