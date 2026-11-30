/* «Белгі қою» түтін тесті: белгілерді API арқылы қосады, рим цифрлы сұрыптауды, режимдердің бір-біріне кедергі
   келтірмейтінін, GeoJSON / DOCX / PDF экспортын тексереді, скриншот алып шығады.
   Іске қосу: npx electron scripts/smoke-marks.js [скриншот.png]   (деректер уақытша қалтада) */
const { app } = require('electron');
const path = require('node:path');
const fs = require('node:fs');
const os = require('node:os');

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'mura-marks-'));
app.setPath('userData', tmp);
// Жоба — уақытша .gpkg файлы (бағдарлама бастапқы терезесіз бірден ашады)
const gpkg = path.join(tmp, 'test.gpkg');
process.env.MURA_PROJECT = gpkg;
const countRows = t => { const { DatabaseSync } = require('node:sqlite'); const db = new DatabaseSync(gpkg); try { return db.prepare('SELECT count(*) AS n FROM "' + t + '"').get().n; } finally { db.close(); } };
const shot = process.argv.find(a => a.endsWith('.png')) || path.join(tmp, 'marks.png');
const errors = [];

app.on('browser-window-created', (_e, win) => {
  win.webContents.on('console-message', ev => { if (ev.level === 'error' || ev.level === 3) errors.push(ev.message); });
  if (win.webContents.getURL() || errors.started) return;
  errors.started = true;
  win.webContents.once('did-finish-load', () => setTimeout(() => run(win).catch(e => { console.error('FAIL', e); app.exit(1); }), 3500));
});

async function run(win) {
  const js = s => win.webContents.executeJavaScript(s, true);
  const r = await js(`(async () => {
    const out = {}, M = window.__marks, wait = t => new Promise(r => setTimeout(r, t));
    out.loaded = !!M; out.kk = Intl.Collator.supportedLocalesOf(['kk']).join();
    const base = { oblast: 'Ақтөбе облысы', category: 'local', status: 'state', type: 'archeo' };
    const add = [
      { name: 'Қабантау-V қорғаны', district: 'Мәртөк ауданы', lat: 50.71, lon: 56.51, period: 'ерте темір дәуірі', place: 'Қарабұтақ ауылынан 3 км шығыста' },
      { name: 'Қабантау-ІҮ қорғаны', district: 'Мәртөк ауданы', lat: 50.712, lon: 56.512, place: 'Қарабұтақ ауылынан 3,2 км шығыста' },
      { name: 'Қабантау-ІІ қорғаны', district: 'Мәртөк ауданы', lat: 50.713, lon: 56.513 },
      { name: 'Қабантау-Х қорғаны', district: 'Мәртөк ауданы', lat: 50.714, lon: 56.514 },
      { name: 'Абат-Байтақ кесенесі', district: 'Алға ауданы', lat: 50.1, lon: 57.2, type: 'arch', period: 'XIV ғасыр', category: 'intl' },
      { name: 'Ескерткіш белгі', district: '', lat: 50.3, lon: 57.1, type: 'art', status: 'prelim' },
      { name: 'Райымбек батыр кесенесі', oblast: 'Алматы қаласы', district: 'Алмалы ауданы', lat: 43.25, lon: 76.93, type: 'sacred', status: 'archreg', category: 'rep' },
      { name: 'Тас мүсін', oblast: 'Алматы қаласы', district: 'Медеу ауданы', lat: 43.2, lon: 77.0, type: 'ensemble', status: 'excluded' },
    ];
    for (const m of add) await M.api('save', { data: JSON.stringify({ ...base, ...m }) });
    out.count = M.items.length;
    M.setTab('marks'); await wait(300);
    out.order = M.filtered().map(m => (m.district || '—') + ' / ' + m.name);
    out.cards = document.querySelectorAll('#marksGrid .mg-row').length + ' жол / ' + document.querySelectorAll('#marksGrid .mg-gr').length + ' бөлім: ' + [...document.querySelectorAll('#marksGrid .mg-gr')].map(x => x.textContent).join(' | ');
    out.title = document.getElementById('mkTitle').value;
    out.pins = document.querySelectorAll('.mk-pin').length;
    out.pinColors = [...new Set([...document.querySelectorAll('.mk-pin svg path')].map(p => p.getAttribute('fill')).filter(c => /^#/.test(c||'')))].join(' ');
    out.sections = M.exportSections().map(x => x.title + ' [' + x.marks.length + ']');
    out.titleMulti = document.getElementById('mkTitle').disabled + ' ' + document.getElementById('mkTitleMulti').textContent.slice(0, 60);
    out.obFilter = document.querySelectorAll('#marksGrid select[data-f="oblast"] option').length - 1;
    const ob = document.getElementById('qaOblast');
    out.regions = ob.tagName + ' ' + ob.options.length + ' / remembered ' + MuraRegions.remembered() + ' / districts ' + document.getElementById('qaDistrict').options.length;
    ob.value = 'Жетісу облысы'; out.progDistricts = [...document.getElementById('qaDistrict').options].map(o => o.value).slice(1, 4).join(', ');
    document.getElementById('qaDistrict').value = 'Ескі аудан'; out.legacy = document.getElementById('qaDistrict').value;
    ob.value = 'Шымкент қаласы'; ob.dispatchEvent(new Event('change', { bubbles: true })); out.remembered2 = MuraRegions.remembered() + ' / ' + document.getElementById('qaDistrict').options.length;

    // Режимдер: белгі қою → шекара нүктесі өшеді; шекара нүктесі → белгі қою өшеді
    const add0 = document.getElementById('qaAddMode').getAttribute('aria-pressed');
    M.setMarking(true); await wait(50);
    out.modeMark = [M.marking, document.getElementById('qaAddMode').getAttribute('aria-pressed'), document.getElementById('qaMap').className.includes('is-marking')].join();
    const pts0 = __qa.state.pts.length;
    const map = MuraMarks.map, c = map.getCenter();
    map.fire('click', { latlng: c, containerPoint: map.latLngToContainerPoint(c), originalEvent: new MouseEvent('click') });
    await wait(200);
    // Алдымен белгі түрі сұралады: «Ескерткіш белгісі» не «Өзге нысандар» (marks/places.js)
    out.chooser = [...document.querySelectorAll('.pl-choose .pl-opt b')].map(b => b.textContent).join(' | ');
    document.querySelector('.pl-choose [data-k="mark"]').click(); await wait(200);
    out.dialog = !!document.querySelector('.mk-dlg'); out.ptsAfterMarkClick = __qa.state.pts.length - pts0;
    document.getElementById('mkName').value = 'Тест-ІХ обасы';
    document.getElementById('mkName').dispatchEvent(new Event('input'));
    out.keyHint = document.getElementById('mkKey').textContent;
    document.querySelector('.mk-dlg').requestSubmit(); await wait(400);
    out.afterSave = M.items.length + ' / dialog ' + !!document.querySelector('.mk-dlg');
    document.getElementById('qaAddMode').click(); await wait(50);
    out.modeAdd = [M.marking, document.getElementById('qaAddMode').getAttribute('aria-pressed')].join();
    map.fire('click', { latlng: c, containerPoint: map.latLngToContainerPoint(c), originalEvent: new MouseEvent('click') });
    await wait(100);
    out.ptsAfterAddClick = __qa.state.pts.length - pts0; out.noDialog = !document.querySelector('.mk-dlg');
    out.pinPassThrough = getComputedStyle(document.querySelector('.mk-pin')).pointerEvents;
    __qa.state.pts.length = pts0;

    // Панельдер бір-бірін жабады
    document.getElementById('qaOpenInfo').click(); await wait(200);
    out.panels = 'marks hidden=' + document.getElementById('mkPanel').hidden + ', info hidden=' + document.getElementById('qaPanelInfo').hidden;
    M.openPanel(); await wait(200);
    out.panels += ' → marks hidden=' + document.getElementById('mkPanel').hidden + ', info hidden=' + document.getElementById('qaPanelInfo').hidden;

    // Құралдар жолағының реті және «Аяқтау» → мәліметтер терезесі → сақтау
    M.closePanel();
    out.toolbar = [...document.querySelectorAll('#qaTmain .qa-tgroup')].map(g => [...g.querySelectorAll('.qa-tbtn')].map(b => b.id.replace(/^(qa|mk)/, '')).join(',')).join(' | ');
    out.savedLabel = document.querySelector('#qaOpenSaved .qa-tl').textContent + ' / ' + document.querySelector('#zonesGrid .mg-title').textContent;
    out.finish0 = document.getElementById('qaFinish').disabled;
    out.saveHidden = getComputedStyle(document.getElementById('qaSave')).display;
    await M.api('save', { data: JSON.stringify({ name: 'Ішкі тест кешені', oblast: 'Ақтөбе облысы', district: 'Қарғалы ауданы', period: 'орта ғасырлар', place: 'Үлгі орны', type: 'ensemble', category: 'local', status: 'state', lat: 50.4123, lon: 57.0412 }) });
    document.getElementById('qaSample').click(); await wait(1200);
    document.getElementById('qaName').value = ''; document.getElementById('qaName').dispatchEvent(new Event('input'));
    out.finish1 = document.getElementById('qaFinish').disabled;
    document.getElementById('qaFinish').click(); await wait(200);
    const zd = document.querySelector('.zd-dlg');
    out.zdFields = !!(zd && zd.contains(document.getElementById('qaName')) && zd.contains(document.getElementById('qaD1')) && zd.contains(document.getElementById('qaRes')));
    out.zdAuto = (document.getElementById('zdMark') || {}).selectedOptions?.[0]?.textContent + ' → ' + document.getElementById('qaName').value + ' / ' + document.getElementById('qaType').value + ' / ' + document.getElementById('qaD1').value + ' м / ' + document.getElementById('qaPeriod').value;
    out.zdAddOff = document.getElementById('qaAddMode').getAttribute('aria-pressed');
    document.getElementById('qaName').value = ''; zd.requestSubmit(); await wait(100);
    out.zdNoName = document.getElementById('zdErr').textContent;
    document.getElementById('qaName').value = 'Аяқтау тесті қорымы'; document.getElementById('qaName').dispatchEvent(new Event('input'));
    zd.requestSubmit(); await wait(1500);
    out.zdAfter = 'dialog ' + !!document.querySelector('.zd-dlg') + ', loaded ' + __qa.state.loadedName + ', panelBack ' + document.getElementById('qaPanelInfo').contains(document.getElementById('qaName')) + ', saved ' + document.getElementById('qaSavedCount').textContent;
    out.titleLoaded = document.title + ' / ' + document.getElementById('qaLoaded').textContent + ' hidden=' + document.getElementById('qaLoaded').hidden;
    // Белгіден жаңа қорғау аймағын бастау: тазалауды растап, мәліметтер белгіден толтырылады
    const mk = M.items.find(m => m.name.startsWith('Абат'));
    const pz = MuraZone.startFromMark(mk); await wait(300);
    document.querySelector('.qa-dlg-back [data-v="1"]')?.click(); await pz; await wait(300);
    out.fromMark = __qa.state.pts.length + ' pts, name ' + document.getElementById('qaName').value + ' / ' + document.getElementById('qaDistrict').value + ' / ' + document.getElementById('qaType').value + ', add ' + document.getElementById('qaAddMode').getAttribute('aria-pressed');
    out.infoHidden = getComputedStyle(document.getElementById('qaOpenInfo')).display;
    // «Қорғау аймақтары» → «Өңдеу»: жазба ашылып, мәліметтер терезесі шығады
    document.getElementById('qaOpenSaved').click(); await wait(300);
    const ze = document.querySelector('#zonesGrid .mg-row [data-act="edit"]');
    out.savedActs = ze ? [...ze.parentNode.querySelectorAll('button')].map(b => b.textContent).join(', ') : 'жоқ';
    ze?.click(); await wait(800);
    out.zedit = 'dialog ' + !!document.querySelector('.zd-dlg') + ', loaded ' + __qa.state.loadedName + ', title ' + (document.getElementById('zdT') || {}).textContent;
    document.getElementById('zdCancel')?.click(); await wait(100);
    // Оң жақ батырма: картада
    const mp = MuraMarks.map, cc = mp.getCenter(), cp = mp.latLngToContainerPoint(cc), rr = document.getElementById('qaMap').getBoundingClientRect();
    const fireCtx = () => mp.fire('contextmenu', { latlng: cc, containerPoint: cp, originalEvent: new MouseEvent('contextmenu', { clientX: rr.left + cp.x, clientY: rr.top + cp.y }) });
    await mura.clipWrite('бос мәтін'); fireCtx(); await wait(300);
    out.ctxItems = [...document.querySelectorAll('.mura-ctx button')].map(b => (b.disabled ? '×' : '') + b.querySelector('span').firstChild.textContent).join(' | ');
    document.querySelector('.mura-ctx button[data-i="0"]').click(); await wait(200);
    out.ctxCopied = await mura.clipRead();
    await mura.clipWrite('50°24′44,4″ N, 57°02′28,4″ E'); fireCtx(); await wait(300);
    const pb = document.querySelector('.mura-ctx button[data-i="2"]');
    out.ctxPaste = (pb.disabled ? 'disabled' : 'enabled ' + pb.querySelector('small').textContent);
    pb.click(); await wait(300);
    out.ctxPasted = document.getElementById('qaInLat').value + ' / ' + document.getElementById('qaInLon').value;
    document.getElementById('qaInClear').click(); await wait(100);          // уақытша нүкте жабылды → өрістер бос
    out.inClear = JSON.stringify(document.getElementById('qaInLat').value + document.getElementById('qaInLon').value) + ', × hidden ' + document.getElementById('qaInClear').hidden;
    out.exportHidden = getComputedStyle(document.getElementById('qaExportBtn')).display;
    document.getElementById('qaOpenSaved').click(); await wait(300);
    out.savedActs2 = [...document.querySelector('#zonesGrid .mg-row .mg-act').querySelectorAll('button')].map(b => b.textContent).join(', ');
    document.querySelector('#zonesGrid .mg-row [data-act="exp"]').click(); await wait(200);
    out.expMenu = [...document.querySelectorAll('.mura-ctx button')].map(b => b.querySelector('span').firstChild.textContent).join(' | ');
    out.expOpts = !!document.querySelector('#qaPanelSaved .zd-expopts #qaGeoMode') + ' / ' + (document.querySelector('.zd-combt') || {}).textContent;
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    document.getElementById('qaOpenSaved').click(); await wait(200);
    // Шекараны 1-нүктені басып жабу → терезе ашылады
    document.getElementById('qaSample').click(); await wait(1200);
    document.querySelector('.qa-dlg-back [data-v="1"]')?.click(); await wait(1200);
    if (document.getElementById('qaAddMode').getAttribute('aria-pressed') !== 'true') document.getElementById('qaAddMode').click();
    await wait(200);
    const v1 = [...document.querySelectorAll('.qa-vx')].find(v => v.textContent.trim() === '1');
    const vr = v1.getBoundingClientRect(), xy = { clientX: vr.left + 5, clientY: vr.top + 5, bubbles: true };
    v1.dispatchEvent(new PointerEvent('pointerdown', xy)); v1.dispatchEvent(new MouseEvent('click', xy)); await wait(300);
    out.closeByFirst = 'dialog ' + !!document.querySelector('.zd-dlg') + ', pts ' + __qa.state.pts.length + ', add ' + document.getElementById('qaAddMode').getAttribute('aria-pressed');
    document.getElementById('zdCancel')?.click(); await wait(100);
    // Поповер батырманың астында
    document.getElementById('qaSnapBtn').click(); await wait(300);
    const pb2 = document.getElementById('qaSnapBtn').getBoundingClientRect(), pp = document.getElementById('qaPopMeasure').getBoundingClientRect();
    out.popUnder = Math.round(pp.left - pb2.left) + 'px / ' + Math.round(pp.top - pb2.bottom) + 'px';
    document.getElementById('qaSnapBtn').click(); await wait(100);
    document.getElementById('qaRectBtn').click(); await wait(300);
    const rb = document.getElementById('qaRectBtn').getBoundingClientRect(), rp = document.getElementById('qaPopRect').getBoundingClientRect();
    out.rectUnder = Math.round(rp.left - rb.left) + 'px / ' + Math.round(rp.top - rb.bottom) + 'px';
    document.getElementById('qaRectBtn').click(); await wait(100);
    out.moreMenu = [...document.querySelectorAll('#qaMoreMenu .qa-mi')].filter(b => getComputedStyle(b).display !== 'none' && !b.hidden).map(b => b.textContent.trim()).join(' | ');
    // Сызғыш: өлшеу, картадағы «×» арқылы өшіру
    document.getElementById('qaRuler').click(); await wait(100);
    const mq = MuraMarks.map, c0 = mq.getCenter(), c1 = { lat: c0.lat + 0.0003, lng: c0.lng + 0.0004 };
    for (const ll of [c0, c1]) { mq.fire('click', { latlng: ll, containerPoint: mq.latLngToContainerPoint(ll), originalEvent: new MouseEvent('click') }); await wait(150); }
    document.getElementById('qaRuler').click(); await wait(200);
    out.rulerBefore = document.querySelectorAll('#qaRulerList li').length + ' өлшем, × ' + document.querySelectorAll('.mura-rdel').length;
    document.querySelector('.mura-rdel')?.click(); await wait(200);
    out.rulerAfter = document.querySelectorAll('#qaRulerList li').length + ' өлшем, × ' + document.querySelectorAll('.mura-rdel').length;
    // Сызғышты шеткі нүктеден жалғастыру (магнит), циркуль, «Барлық өлшемді жабу»
    const at = (ll, dx = 0) => { const p = mq.latLngToContainerPoint(ll); p.x += dx; return { latlng: mq.containerPointToLatLng(p), containerPoint: p, originalEvent: new MouseEvent('click') }; };
    const click = async (ll, dx) => { mq.fire('click', at(ll, dx)); await wait(120); };
    const must = (ok, msg) => { if (!ok) throw new Error('Өлшеу: ' + msg); };
    // Шекарадан алыс бос жер, ірі масштаб — нүктелер сызықтарға магниттелмейді
    mq.setView([c0.lat + 0.05, c0.lng + 0.05], 18, { animate: false }); await wait(200);
    const b0 = mq.getCenter(), d0 = { lat: b0.lat, lng: b0.lng }, d1 = { lat: b0.lat + 0.0003, lng: b0.lng + 0.0004 };
    const c2 = { lat: b0.lat + 0.0006, lng: b0.lng - 0.0002 }, c3 = { lat: b0.lat - 0.0004, lng: b0.lng };
    document.getElementById('qaRuler').click(); await wait(100);
    await click(d0); await click(d1);                   // 1-кесінді
    await click(d1, 6); await click(c2);                // d1-ге 6 px жақын басу — соңынан жалғасады
    await click(d0, -5); await click(c3);               // басынан жалғасады
    const rli = document.querySelectorAll('#qaRulerList li');
    out.rulerChain = rli.length + ': ' + (rli[0] && rli[0].textContent);
    must(rli.length === 1 && /Σ/.test(rli[0].textContent) && /3 кесінді/.test(rli[0].textContent), 'жалғастыру: ' + out.rulerChain);
    const tot = [[c3, d0], [d0, d1], [d1, c2]].reduce((s, [a, b]) => s + mq.distance(a, b), 0);
    out.rulerTotal = 'Leaflet ' + tot.toFixed(2) + ' м / бағдарлама ' + rli[0].querySelector('b').textContent;
    must(Math.abs(parseFloat(rli[0].querySelector('b').textContent.replace('Σ', '').replace(',', '.')) - tot) < Math.max(0.5, tot * 0.01), 'жалпы ұзындық: ' + out.rulerTotal);
    document.getElementById('qaCompass').click(); await wait(100);
    out.modes = 'сызғыш ' + document.getElementById('qaRuler').getAttribute('aria-pressed') + ', циркуль ' + document.getElementById('qaCompass').getAttribute('aria-pressed');
    must(out.modes === 'сызғыш false, циркуль true', 'режимдер: ' + out.modes);
    await click(d0); await click(c2);
    const cli = document.querySelectorAll('#qaRulerList li');
    out.compass = cli.length + ' өлшем, × ' + document.querySelectorAll('.mura-rdel').length + ': ' + (cli[1] && cli[1].textContent);
    const R = mq.distance(d0, c2), Rv = parseFloat(cli[1].querySelector('b').textContent.replace('R', '').replace(',', '.'));
    must(cli.length === 2 && document.querySelectorAll('.mura-rdel').length === 2 && Math.abs(Rv - R) < Math.max(0.3, R * 0.01) && /D /.test(cli[1].textContent), 'циркуль: ' + out.compass);
    const clr = document.getElementById('qaMeasureClear');
    must(!clr.disabled, '«Жабу» батырмасы белсенді емес');
    clr.click(); await wait(150);
    out.cleared = document.querySelectorAll('#qaRulerList li').length + ' өлшем, жазу ' + document.querySelectorAll('.qa-rlbl').length + ', батырма ' + (clr.disabled ? 'өшік' : 'белсенді');
    must(out.cleared === '0 өлшем, жазу 0, батырма өшік', 'жабу: ' + out.cleared);
    document.getElementById('qaCompass').click(); await wait(100);
    // Импорт: KML, KMZ, GPX → «Импортталғандар», сәйкестендіру → белгі
    const kml = '<?xml version="1.0"?><kml xmlns="http://www.opengis.net/kml/2.2"><Document><name>Барлау 2025</name><Folder><name>Қорғандар</name>' +
      '<Placemark><name>Қорған-ІІІ</name><description><![CDATA[<b>диаметрі</b> 12 м]]></description><Point><coordinates>57.05,50.42,0</coordinates></Point></Placemark>' +
      '<Placemark><name>Қоршау</name><Polygon><outerBoundaryIs><LinearRing><coordinates>57.06,50.43 57.07,50.43 57.07,50.44 57.06,50.43</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark></Folder></Document></kml>';
    const gpx = '<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><wpt lat="50.45" lon="57.1"><name>Тас мүсін</name><desc>жол жиегінде</desc></wpt><wpt lat="50.46" lon="57.11"><name>WP2</name></wpt></gpx>';
    const ff = await new Promise(r => { const s = document.createElement('script'); s.src = 'vendor/fflate.js'; s.onload = () => r(globalThis.fflate); document.head.appendChild(s); });
    const kmz = ff.zipSync({ 'doc.kml': ff.strToU8(kml.replace('Қорған-ІІІ', 'Қорған-ІV')) });
    const dt = new DataTransfer();
    dt.items.add(new File([kml], 'barlau.kml')); dt.items.add(new File([kmz], 'barlau.kmz')); dt.items.add(new File([gpx], 'jol.gpx'));
    // Әр файлға «қайда импорттау керек?» сұралады — әдепкісі: ескерткіштерге («Импортталғандар»)
    const autoMarks = setInterval(() => document.querySelector('form.pl-choose')?.requestSubmit(), 100);
    const inp = document.getElementById('mkGeoFile'); inp.files = dt.files; inp.dispatchEvent(new Event('change')); await wait(2500);
    clearInterval(autoMarks);
    out.imported = M.imports.length + ': ' + M.imports.map(x => x.name + '@' + x.file).join(', ');
    out.impDesc = (M.imports.find(x => x.name === 'Қорған-ІІІ') || {}).desc + ' / ' + (M.imports.find(x => x.name === 'Қоршау') || {}).desc;
    out.impTab = document.getElementById('mkTabImpB').getAttribute('aria-selected') + ' / cards ' + document.querySelectorAll('#mkImpList .mk-impcard').length + ' / map ' + document.querySelectorAll('.mk-imp:not(.mk-imp--inline)').length;
    const before = M.items.length, x0 = M.imports.find(x => x.name === 'Тас мүсін');
    M.identify(x0); await wait(300);
    out.identDlg = document.getElementById('mkDlgT').textContent + ' / ' + document.getElementById('mkName').value + ' / ' + document.getElementById('mkNote').value.split(String.fromCharCode(10)).join(' | ');
    document.querySelector('.mk-dlg').requestSubmit(); await wait(800);
    out.identAfter = 'marks +' + (M.items.length - before) + ', imports ' + M.imports.length + ', left: ' + M.imports.map(x => x.name).join(', ');
    out.title = document.title + ' / status: ' + document.getElementById('muraRec').textContent;

    // Белгілер ↔ қорғау аймақтары синхрондауы (mark_id байланысы)
    const eq = (a, b, what) => { if (a !== b) throw new Error('Синхрондау — ' + what + ': ' + JSON.stringify(a) + ' ≠ ' + JSON.stringify(b)); };
    const sq = (la, lo) => [[-1, -1], [-1, 1], [1, 1], [1, -1]].map(([a, b]) => ({ lat: la + a * 0.0003, lon: lo + b * 0.0003 }));
    const zapi = async (op, data = {}) => { const fd = new FormData(); for (const [k, v] of Object.entries(data)) fd.append(k, v); const j = await (await fetch('mura://app/api?v=1&op=' + op, { method: 'POST', body: fd })).json(); if (!j.ok) throw new Error(j.error); return j; };
    const zf = (name, x) => ({ name, gen: '', period: '', oblast: 'Ақтөбе облысы', district: 'Мәртөк ауданы', place: '', desc: '', type: 'archeo', height: '', d1: '40', d2: '40', d3: '40', ...x });
    const zrec = async id => (await zapi('list')).items.find(r => r.id === id);
    const okBtn = () => document.querySelector('.qa-dlg-back [data-v="1"]')?.click();
    await M.api('save', { data: JSON.stringify({ ...base, name: 'Синхрон-I қорғаны', district: 'Мәртөк ауданы', lat: 50.6, lon: 57.6, period: 'қола дәуірі', place: 'А ауылынан 2 км' }) });
    const sA = M.items.find(m => m.name === 'Синхрон-I қорғаны');
    const zA = (await zapi('save', { data: JSON.stringify({ fields: zf('Синхрон-I қорғаны'), pts: sq(50.6, 57.6), mark_id: sA.id }) })).id;
    eq((await zrec(zA)).mark_id, sA.id, 'mark_id сақталды');
    await __qa.refreshSaved();
    // 1) белгі өңделді → байланысқан аймақ жаңарады (ілік септігі жаңа атаудан)
    M.openDialog(sA); await wait(200);
    let mf = document.querySelector('.mk-dlg').elements;
    mf.name.value = 'Синхрон-II қорғаны'; mf.place.value = 'А ауылынан 3 км'; mf.period.value = 'ерте темір дәуірі';
    document.querySelector('.mk-dlg').requestSubmit(); await wait(1200);
    let rA = await zrec(zA);
    eq(rA.fields.name + ' / ' + rA.fields.place + ' / ' + rA.fields.period, 'Синхрон-II қорғаны / А ауылынан 3 км / ерте темір дәуірі', 'белгі → аймақ');
    eq(rA.fields.gen, __qa.genitive('Синхрон-II қорғаны'), 'ілік септігі'); eq(rA.mark_id, sA.id, 'байланыс қалды');
    out.syncToast1 = document.getElementById('qaToast').textContent;
    // 2) аймақ ашылып, өзгертіліп сақталды → белгі жаңарады
    __qa.openSaved(zA); await wait(300); okBtn(); await wait(600);
    eq(__qa.state.loadedId + ' ' + __qa.state.markId, zA + ' ' + sA.id, 'аймақ ашылды');
    const qp = document.getElementById('qaPlace'); qp.value = 'Б ауылынан 1 км'; qp.dispatchEvent(new Event('input'));
    const qt = document.getElementById('qaType'); qt.value = 'ensemble'; qt.dispatchEvent(new Event('change'));
    document.getElementById('qaSave').click(); await wait(1200);
    let mA = M.items.find(m => m.id === sA.id);
    eq(mA.place + ' / ' + mA.type + ' / ' + mA.period, 'Б ауылынан 1 км / ensemble / ерте темір дәуірі', 'аймақ → белгі');
    out.syncToast2 = document.getElementById('qaToast').textContent;
    // 3) ашық жазба: белгі өзгерсе — редактордағы өріс те жаңарады, «сақталмаған» болмайды
    M.openDialog(mA); await wait(200);
    mf = document.querySelector('.mk-dlg').elements; mf.place.value = 'В ауылынан 5 км'; mf.type.value = 'archeo';
    document.querySelector('.mk-dlg').requestSubmit(); await wait(1200);
    eq(qp.value + ' / ' + qt.value + ' / ' + document.getElementById('qaD1').value, 'В ауылынан 5 км / archeo / 40', 'редактор жаңарды');
    eq(document.getElementById('qaDirty').hidden, true, 'сақталмаған өзгеріс жоқ');
    // Биіктік/қашықтық: «9,5» (үтір) теріледі → нүктеге ауысады, ереже бойынша қашықтық есептеледі
    const qType = document.getElementById('qaType'), qH = document.getElementById('qaHeight'), qD2 = document.getElementById('qaD2');
    const keepT = qType.value, keepH = qH.value, keepD2 = qD2.value;
    qType.value = 'arch'; qType.dispatchEvent(new Event('change', { bubbles: true }));
    qH.value = '9,5'; qH.dispatchEvent(new Event('input', { bubbles: true })); await wait(50);
    eq(qH.value + ' / ' + document.getElementById('qaD1').value, '9.5 / 19', 'биіктік 9,5 → 9.5, қашықтық 2 × h');
    qD2.value = '12,5'; qD2.dispatchEvent(new Event('input', { bubbles: true }));
    eq(qD2.value, '12.5', 'қашықтық 12,5 → 12.5');
    qType.value = keepT; qType.dispatchEvent(new Event('change', { bubbles: true })); qH.value = keepH; qD2.value = keepD2; qD2.dispatchEvent(new Event('input', { bubbles: true }));
    // Экспорт файлының атауы — құжат тілінде
    const names = [], aClick = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () { if (this.download) names.push(this.download.replace(/\\d{4}-\\d\\d-\\d\\d/, 'D')); else aClick.call(this); };
    for (const l of ['kk', 'ru']) { MuraI18n.setDocLang(l); document.getElementById('qaGeo').click(); document.getElementById('mkGeo').click(); }
    HTMLAnchorElement.prototype.click = aClick; MuraI18n.setDocLang('kk');
    // «Жабу»: екінші қатарда; ашық, сақталған жазба сұраусыз жабылады, тізімде қалады
    const cbtn = document.getElementById('qaClearBtn'), nSaved = document.getElementById('qaSavedCount').textContent;
    out.clearBtn = cbtn.closest('#qaTmain') ? cbtn.textContent + ' / ' + cbtn.dataset.tip.slice(0, 30) + ' / ⋯ ' + (document.getElementById('qaMoreBtn').hidden ? 'жасырын' : 'көрінеді') : 'жоқ';
    eq(cbtn.textContent, 'Жабу', 'ашық жазбада «Жабу»');
    cbtn.click(); await wait(300);
    eq(!!document.querySelector('.qa-dlg-back') + ' ' + __qa.state.loadedId + ' ' + __qa.state.pts.length + ' ' + document.getElementById('qaSavedCount').textContent + ' ' + cbtn.textContent,
      'false null 0 ' + nSaved + ' Тазалау', 'жазба жабылды');
    out.closeToast = document.getElementById('qaToast').textContent;
    __qa.openSaved(zA); await wait(600);
    qp.value = 'өзгерген'; qp.dispatchEvent(new Event('input')); await wait(50);
    cbtn.click(); await wait(300);
    out.closeDirtyAsk = (document.querySelector('.qa-dlg-back') || {}).textContent;
    document.querySelector('.qa-dlg-back [data-v="0"], .qa-dlg-back button:not([data-v="1"])')?.click(); await wait(200);
    eq(__qa.state.loadedId, zA, 'бас тартса — жазба ашық қалады');
    cbtn.click(); await wait(300); okBtn(); await wait(300);
    eq(__qa.state.loadedId + ' ' + (await zrec(zA)).fields.place, 'null В ауылынан 5 км', 'сақтамай жабылды, жазба өзгермеді');
    __qa.openSaved(zA); await wait(600);
    eq(names.join(' | '),'Синхрон-II_қорғаны_қорғау_аймағы.geojson | Ескерткіштер_тізімі_D.geojson | Синхрон-II_қорғаны_охранная_зона.geojson | Список_памятников_D.geojson', 'файл атауы тілге қарай');
    // 4) «Белгілермен синхрондау»: атауы бірдей жақын белгімен байланыстыру, белгісі жоқ аймаққа белгі жасау
    await M.api('save', { data: JSON.stringify({ ...base, name: 'Синхрон-III обасы', district: 'Мәртөк ауданы', lat: 50.61, lon: 57.61 }) });
    const sB = M.items.find(m => m.name === 'Синхрон-III обасы');
    const zB = (await zapi('save', { data: JSON.stringify({ fields: zf('Синхрон-III обасы', { period: 'сақ дәуірі' }), pts: sq(50.6101, 57.6101) }) })).id;
    const zC = (await zapi('save', { data: JSON.stringify({ fields: zf('Синхрон-IV қорымы', { place: 'Г ауылы' }), pts: sq(50.62, 57.62) }) })).id;
    const ps = __qa.syncAllMarks(); await wait(600);
    out.syncAsk = (document.querySelector('.qa-dlg-back') || {}).textContent;
    okBtn(); await ps; await wait(300);
    const rB = await zrec(zB), rC = await zrec(zC), mC = M.items.find(m => m.id === rC.mark_id);
    eq(rB.mark_id, sB.id, 'атауы бойынша байланысты'); eq(M.items.find(m => m.id === sB.id).period, 'сақ дәуірі', 'бос өріс толтырылды');
    eq(!!mC && mC.name + ' / ' + mC.place + ' / ' + mC.lat.toFixed(4) + ', ' + mC.lon.toFixed(4), 'Синхрон-IV қорымы / Г ауылы / 50.6200, 57.6200', 'жаңа белгі');
    out.syncToast3 = document.getElementById('qaToast').textContent;
    await __qa.syncAllMarks(); await wait(100);
    eq(document.getElementById('qaToast').textContent, 'Барлық аймақ белгілермен синхрондалған.', 'қайта синхрондау — өзгеріс жоқ');
    out.syncBadges = __qa.zonesGrid.rows.filter(r => r.mark_id && M.items.some(m => m.id === r.mark_id)).length + ' / ' + __qa.zonesGrid.rows.length;

    // 5) аймақ алдымен сызылды, белгі кейін қойылды → белгі терезесінде аймақ ұсынылады, мәліметтері толтырылады, сақтағанда байланысады
    const zD = (await zapi('save', { data: JSON.stringify({ fields: zf('Сәйкес-V қорғаны', { name_ru: 'Курган Сайкес-V', period: 'ерте темір дәуірі', place: 'Д ауылынан 4 км', type: 'archeo' }), pts: sq(50.63, 57.63) }) })).id;
    await __qa.refreshSaved();
    M.openDialog({ lat: 50.6301, lon: 57.6302 }); await wait(400);
    mf = document.querySelector('.mk-dlg').elements;
    const zs = document.getElementById('mkZoneSel');
    out.zoneLink = zs.selectedOptions[0].textContent + ' → ' + mf.name.value + ' / ' + mf.name_ru.value + ' / ' + mf.period.value + ' / ' + mf.district.value;
    eq(zs.value, zD, 'шекара ішіндегі аймақ өзі таңдалды'); eq(mf.place.value, 'Д ауылынан 4 км', 'аймақтан толтырылды');
    eq([...zs.options].some(o => o.value === zA), false, 'басқа белгіге байланысқан аймақ ұсынылмайды');
    document.querySelector('.mk-dlg').requestSubmit(); await wait(800);
    const sD = M.items.find(m => m.name === 'Сәйкес-V қорғаны');
    eq(!!sD && (await zrec(zD)).mark_id, sD && sD.id, 'аймақ жаңа белгіге байланысты');
    M.openDialog(sD); await wait(400);
    eq(document.getElementById('mkZoneSel').value, zD, 'байланысқан аймақ көрсетіледі');
    // Координатаны картадан таңдау: белгіше → терезе жасырылады → картаны басу → өрістер толады, терезе қайта көрінеді
    {
      const fm = document.querySelector('.mk-dlg'), back = fm.parentElement, nB = M.items.length;
      fm.elements.note.value = 'таңдау алдындағы мәтін';
      document.getElementById('mkPick').click(); await wait(50);
      eq(back.hidden + ' ' + map.getContainer().classList.contains('is-mk-picking'), 'true true', 'таңдау режимі: терезе жасырылды');
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })); await wait(50);
      eq(back.isConnected + ' ' + back.hidden + ' ' + fm.elements.lat.value, 'true false ' + (+sD.lat).toFixed(7), 'Esc — таңдаудан бас тарту, терезе қалды');
      M.setMarking(true);
      document.getElementById('mkPick').click(); await wait(50);
      const ll = L.latLng(50.64123456, 57.64234567);
      map.fire('click', { latlng: ll, containerPoint: map.latLngToContainerPoint(ll), originalEvent: new MouseEvent('click') }); await wait(200);
      M.setMarking(false);
      eq(fm.elements.lat.value + ' ' + fm.elements.lon.value + ' ' + back.hidden, '50.6412346 57.6423457 false', 'картадан таңдалған координата');
      eq(fm.elements.note.value + ' ' + document.querySelectorAll('.mk-dlg').length + ' ' + M.items.length, 'таңдау алдындағы мәтін 1 ' + nB, 'енгізілгені сақталды, жаңа белгі ашылмады');
      eq(map.getContainer().classList.contains('is-mk-picking'), false, 'таңдау режимі өшті');
      out.pickCoord = document.getElementById('mkCoordOk').textContent;
    }
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    // Өзге нысандар: белгі қою → «Өзге нысандар» → түрі, атауы → сақтау (ескерткіштерге түспейді); GeoJSON; импорт; маршрут А/Б
    const P = window.__places, nMarks = M.items.length;
    eq(!!P, true, 'places.js жүктелді');
    M.setMarking(true); await wait(50);
    const pc = map.getCenter();
    map.fire('click', { latlng: pc, containerPoint: map.latLngToContainerPoint(pc), originalEvent: new MouseEvent('click') }); await wait(200);
    document.querySelector('.pl-choose [data-k="place"]').click(); await wait(200);
    const pform = document.querySelector('.pl-dlg');
    pform.elements.name.value = 'Ақбұлақ'; pform.querySelector('input[name="kind"][value="well"]').click();
    pform.requestSubmit(); await wait(700);
    M.setMarking(false);
    const pA = P.items.find(x => x.name === 'Ақбұлақ');
    eq(pA && pA.kind + ' ' + /^[0-9a-f]{16}$/.test(pA.id) + ' ' + pA.lat.toFixed(4), 'well true ' + pc.lat.toFixed(4), 'өзге нысан сақталды');
    eq(M.items.length, nMarks, 'ескерткіштерге түспеді');
    M.setTab('places'); await wait(300);
    // Өзге нысандар сүзгісі картаға: түрі «Қыстау» → «0/1», тазарту → «1»
    const pk = document.getElementById('plFKind'); pk.value = 'qystau'; pk.dispatchEvent(new Event('change')); await wait(100);
    eq(document.getElementById('plCount').textContent + ' ' + document.getElementById('plFReset').hidden, '0/1 false', 'өзге нысандар картада сүзілді');
    document.getElementById('plFReset').click(); await wait(100);
    eq(document.getElementById('plCount').textContent, '1', 'өзге нысандар сүзгісі тазартылды');
    // Екінші қатардағы «Өзге нысандар» батырмасы: санауыш, қойындыны ашу/жабу, «Ескерткіштер» батырмасымен ауысу
    const plB = document.getElementById('plListBtn');
    eq(plB.getAttribute('aria-expanded') + ' ' + document.getElementById('plCount').textContent, 'true 1', '«Өзге нысандар» батырмасы');
    document.getElementById('mkListBtn').click(); await wait(100);
    eq(document.getElementById('marksGrid').hidden + ' ' + plB.getAttribute('aria-expanded') + ' ' + document.getElementById('mkPanel').hidden, 'false false true', '«Ескерткіштер» кестесі ашылды');
    plB.click(); await wait(100);
    eq(document.getElementById('mkTabPlaces').hidden, false, '«Өзге нысандар» қойындысы ашылды');
    plB.click(); await wait(100);
    eq(document.getElementById('mkPanel').hidden, true, 'қайта басқанда панель жабылды');
    plB.click(); await wait(300);
    out.placesTab = document.querySelectorAll('#plList .pl-card').length + ' карточка / таб ' + document.getElementById('plCount').textContent + ' / белгі ' + document.querySelectorAll('.pl-pin').length;
    const pg = P.geojson(P.items, 'x');
    eq(pg.features[0].properties.kind_kk + ' ' + pg.features[0].properties.mura_layer, 'Құдық places', 'GeoJSON өрістері');
    eq(P.isMuraPlaces(pg) + ' ' + P.isMuraPlaces(M.geojson(M.filtered(), 'x')), 'true false', 'файл түрін тану');
    // Android экспорты (name_kk + name_ru) → бірден өзге нысандарға
    const andr = { type: 'FeatureCollection', features: [{ type: 'Feature', geometry: { type: 'Point', coordinates: [57.3, 50.2] },
      properties: { id: '0123456789abcdef', name: 'Жаңа қыстау', name_kk: 'Жаңа қыстау', name_ru: 'Новая зимовка', kind: 'qystau', kind_kk: 'Қыстау', updated_at: '2026-01-01T00:00:00.000Z', mura_layer: 'places' } }] };
    const dt2 = new DataTransfer(); dt2.items.add(new File([JSON.stringify(andr)], 'android.geojson'));
    inp.files = dt2.files; inp.dispatchEvent(new Event('change')); await wait(900);
    const pB = P.items.find(x => x.id === '0123456789abcdef');
    eq(pB && pB.name + ' / ' + pB.name_ru + ' / ' + pB.kind, 'Жаңа қыстау / Новая зимовка / qystau', 'Android файлы');
    // Бөтен GeoJSON нүктесі: «Өзге нысандарға», түрі — Құдық
    const foreign = { type: 'FeatureCollection', features: [{ type: 'Feature', geometry: { type: 'Point', coordinates: [57.4, 50.3] }, properties: { name: 'Құдық-2' } }] };
    const autoPlaces = setInterval(() => {
      const f = document.querySelector('form.pl-choose');
      if (!f) return;
      f.querySelector('input[value="places"]').checked = true; f.querySelector('#plImpKind').value = 'well'; f.requestSubmit();
    }, 100);
    const dt3 = new DataTransfer(); dt3.items.add(new File([JSON.stringify(foreign)], 'wells.geojson'));
    inp.files = dt3.files; inp.dispatchEvent(new Event('change')); await wait(1200); clearInterval(autoPlaces);
    const pC = P.items.find(x => x.name === 'Құдық-2');
    eq(pC && pC.kind, 'well', 'бөтен нүкте → өзге нысан');
    eq(M.items.length, nMarks, 'импорт ескерткіштерге түспеді');
    // Импортталған нүкте → «Өзге нысан ретінде»
    const x1 = M.imports.find(x => x.name === 'WP2'), nImp = M.imports.length;
    P.identifyAsPlace(x1); await wait(300);
    document.querySelector('.pl-dlg').requestSubmit(); await wait(900);
    eq(P.items.some(x => x.name === 'WP2') + ' ' + (nImp - M.imports.length), 'true 1', 'импортталған нүкте → өзге нысан');
    // Маршрут құру: А/Б тізімінде өзге нысандар
    MuraRoutes.openPanel('find'); await wait(300);
    out.routeEnds = [...document.querySelectorAll('#rtTo optgroup')].map(g => g.label + ' ' + g.children.length).join(' | ');
    eq([...document.querySelectorAll('#rtTo option')].some(o => o.value === 'pl:' + pA.id), true, 'А/Б тізімінде өзге нысан');
    MuraRoutes.closePanel(); M.setTab('marks');

    // Картада тек сүзгідегілер: аудан + түрі → құралдар жолағында «1/N», белгі картадан алынады; сүзгіні тазарту → бәрі
    const fset = (k, v) => { const el = document.querySelector('#marksGrid select[data-f="' + k + '"]'); el.value = v; el.dispatchEvent(new Event('change', { bubbles: true })); };
    const total = M.items.length;
    fset('district', 'Алға ауданы'); fset('type', 'arch'); await wait(100);
    eq(document.getElementById('mkCount').textContent, '1/' + total, 'картада тек сүзгідегілер');
    const fReset = document.querySelector('#marksGrid .mg-reset');
    eq(fReset.hidden + ' ' + M.filtered().length, 'false 1', '«Сүзгіні тазарту» көрінеді, кестеде 1 жол');
    document.getElementById('mkMapF').click(); await wait(100);
    eq(document.getElementById('mkCount').textContent, String(total), 'ауыстырғыш өшірулі — картада бәрі');
    document.getElementById('mkMapF').click(); await wait(100);
    eq(document.getElementById('mkCount').textContent, '1/' + total, 'ауыстырғыш қайта қосулы');
    fReset.click(); await wait(100);
    eq(document.getElementById('mkCount').textContent + ' ' + fReset.hidden, total + ' true', 'сүзгі тазартылды');

    const g = M.geojson(M.filtered(), 'x'); out.geo = g.features.length + ' ' + JSON.stringify(g.features[0].geometry);
    const d = await M.buildDocx(); out.docx = d.size;
    const p = await M.buildPdf(); out.pdf = p.size + ' ' + (await p.slice(0, 5).text());
    window.__docx = new Uint8Array(await d.arrayBuffer()); window.__pdf = new Uint8Array(await p.arrayBuffer());
    return out;
  })().catch(e => ({ ERROR: String(e && e.stack || e) }))`);
  if (r.ERROR) { console.error('FAIL', r.ERROR); app.exit(1); return; }
  fs.writeFileSync(path.join(tmp, 'list.docx'), Buffer.from(await js('Array.from(window.__docx)')));
  fs.writeFileSync(path.join(tmp, 'list.pdf'), Buffer.from(await js('Array.from(window.__pdf)')));
  await js("__marks.closePanel(); __marks.openPanel(); MuraMarks.map.setView([50.712, 56.512], 15); 0");
  await new Promise(res => setTimeout(res, 2500));
  fs.writeFileSync(shot, (await win.webContents.capturePage()).toPNG());
  await js("(__marks.openDialog(__marks.items.find(m => m.name.includes('ІҮ'))), 0)");
  await new Promise(res => setTimeout(res, 500));
  fs.writeFileSync(shot.replace(/\.png$/, '-dlg.png'), (await win.webContents.capturePage()).toPNG());
  await js("document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })); __marks.closePanel(); MuraZone.openDialog(); 0");
  await new Promise(res => setTimeout(res, 500));
  fs.writeFileSync(shot.replace(/.png$/, '-zone.png'), (await win.webContents.capturePage()).toPNG());
  await js("document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })); (() => { const mp = MuraMarks.map, c = mp.getCenter(), p = mp.latLngToContainerPoint(c), r = document.getElementById('qaMap').getBoundingClientRect(); mp.fire('contextmenu', { latlng: c, containerPoint: p, originalEvent: new MouseEvent('contextmenu', { clientX: r.left + p.x, clientY: r.top + p.y }) }); })(); 0");
  await new Promise(res => setTimeout(res, 500));
  fs.writeFileSync(shot.replace(/.png$/, '-ctx.png'), (await win.webContents.capturePage()).toPNG());
  await js("document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' })); __marks.setTab('imp'); const b = L.latLngBounds(__marks.imports.map(x => [x.lat, x.lon])); MuraMarks.map.fitBounds(b.pad(0.3)); 0");
  await new Promise(res => setTimeout(res, 2500));
  fs.writeFileSync(shot.replace(/.png$/, '-imp.png'), (await win.webContents.capturePage()).toPNG());
  // Өзге нысандар: қойынды және белгі түрін таңдау терезесі
  await js("__marks.setTab('places'); MuraMarks.map.fitBounds(L.latLngBounds(__places.items.map(x => [x.lat, x.lon])).pad(0.3)); 0");
  await new Promise(res => setTimeout(res, 2500));
  fs.writeFileSync(shot.replace(/.png$/, '-places.png'), (await win.webContents.capturePage()).toPNG());
  await js("__marks.closePanel(); __places.choose(MuraMarks.map.getCenter() && { lat: MuraMarks.map.getCenter().lat, lon: MuraMarks.map.getCenter().lng }, () => {}); 0");
  await new Promise(res => setTimeout(res, 500));
  fs.writeFileSync(shot.replace(/.png$/, '-choose.png'), (await win.webContents.capturePage()).toPNG());
  await js("document.querySelector('.pl-choose [data-k=\"place\"]').click(); 0");
  await new Promise(res => setTimeout(res, 500));
  fs.writeFileSync(shot.replace(/.png$/, '-place-dlg.png'), (await win.webContents.capturePage()).toPNG());
  r.files = tmp;
  r.storePlaces = countRows('places') + ' өзге нысан (GeoPackage)';
  r.storeFile = countRows('marks') + ' белгі (GeoPackage)';
  console.log(JSON.stringify(r, null, 1));
  const real = errors.filter(e => !/tile|Failed to load resource/i.test(e));
  if (errors.length) console.log('Консоль қателері:\n  ' + errors.join('\n  '));
  app.exit(real.length ? 1 : 0);
}

require('../main/main.js');
