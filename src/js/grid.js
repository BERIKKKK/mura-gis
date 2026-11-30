/* Mura GIS: ескерткіштер тізімінің ортақ кестесі — «Ескерткіштер» (marks/marks.js) мен «Қорғау аймақтары» (qorgau/app.js).
   Excel тәрізді: толық экранға жайылады, тақырыбы айналдырғанда бекітулі, бағандардың енін өзгертуге, баған бойынша
   сұрыптауға және сүзуге, жалпы іздеуге болады; әр жолдағы әрекеттер — соңғы (бекітулі) бағанда.
   Әрекет картаға ауысатын болса (map: true) — кесте жабылады, бірақ іздеу, сүзгі, сұрыптау, айналдыру орны және белгіленген
   жол сақталады: қайта ашқанда кесте сол күйінде тұрады.
   Жолдар идентификатор (rowId) бойынша анықталады — атауы бойынша емес.
   Өнімділік: тек көрініп тұрған жолдар салынады (виртуалды айналдыру, жол биіктігі тұрақты), іздеу мәтіні мен сүзгі мәндері
   setRows кезінде бір рет есептеледі.
   Модуль ережелері: деректі модульдің өзі береді (әдепкі рет — мемлекеттік тізім реті, marks/sort.js), кесте оны өзгертпейді. */

const RH = 34;                         // жол биіктігі (px) — виртуалды айналдыру үшін тұрақты
const OVER = 12;                       // көрінетін аймақтан тыс салынатын жолдар
const EMPTY = '\u0000';                // сүзгідегі «бос мән» таңдауы
const RU = !!(globalThis.MuraI18n && globalThis.MuraI18n.ru);
const tx = (kk, ru) => (RU ? ru : kk);
const esc = s => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const store = {
  get(k) { try { return JSON.parse(localStorage.getItem(k) || 'null'); } catch (e) { return null; } },
  set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); } catch (e) { /* жеке режим */ } },
};
const IC = {
  search: '<path d="m21 21-4.34-4.34"/><circle cx="11" cy="11" r="8"/>',
  map: '<path d="M14.106 5.553a2 2 0 0 0 1.788 0l3.659-1.83A1 1 0 0 1 21 4.619v12.764a1 1 0 0 1-.553.894l-4.553 2.277a2 2 0 0 1-1.788 0l-4.212-2.106a2 2 0 0 0-1.788 0l-3.659 1.83A1 1 0 0 1 3 19.381V6.618a1 1 0 0 1 .553-.894l4.553-2.277a2 2 0 0 1 1.788 0z"/><path d="M15 5.764v15"/><path d="M9 3.236v15"/>',
};
const svg = (p, s = 16) => '<svg class="qa-ic" viewBox="0 0 24 24" width="' + s + '" height="' + s + '" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + p + '</svg>';
const collator = new Intl.Collator(RU ? 'ru' : 'kk', { numeric: true, sensitivity: 'base' });
const plainCmp = (a, b) => (typeof a === 'number' && typeof b === 'number' ? a - b : collator.compare(String(a ?? ''), String(b ?? '')));

/**
 * o.id — кілт (баған ені мен сұрыптау localStorage-та: mura.grid.<id>);
 * o.columns — [{ key, label, width, min, align, text(r) — көрсетілетін мәтін, html(r) — (міндетті емес) жасушаның HTML-і,
 *   sort(r) — сұрыптау кілті (әйтпесе text), cmp(a, b) — кілттерді салыстыру, filter: 'select' | 'text' | null,
 *   fval(r) — сүзгі мәні (әйтпесе text), flabel(v) — сүзгі тізіміндегі атауы, fcmp — сүзгі мәндерінің реті }];
 * o.rowId(r); o.search(r) — іздеу мәтіні; o.matches(hay, q); o.group(r) — топ атауы (тек әдепкі ретте);
 * o.actions — [{ id, label, title, danger, map, show(r) }]; o.onAction(id, r, ev); o.onContext(r, ev);
 * o.selection — Set (жол таңдау бағаны), o.onSelect(); o.rowClass(r); o.onView() — сүзгіден өткендер өзгерді;
 * o.empty() — бос тізім мәтіні; o.title, o.icon; o.defaultLabel — әдепкі реттің атауы.
 */
export function createGrid(o) {
  const KEY = 'mura.grid.' + o.id;
  const saved = store.get(KEY) || {};
  const cols = o.columns.map(c => ({ min: 48, width: 140, ...c }));
  const widths = Object.assign({}, saved.widths || {});
  let sort = saved.sort && cols.some(c => c.key === saved.sort.key) ? saved.sort : null;   // { key, dir: 1 | -1 }
  // Қала аудандары: біріктіріп (қала — бір бөлім, мемлекеттік тізімдегідей; әдепкі) не бөлек көрсету (o.merge)
  let merged = saved.merged !== false;
  const filters = new Map();                                // key → мән ('' — барлығы)
  let q = '';
  let rows = [];                                            // әдепкі ретпен (модуль берген)
  let meta = [];                                            // әр жолға: { hay, f: { key: мән }, s: { key: кілт } }
  let viewRows = null, items = [];                          // сүзгіден өткендер (көрсетілетін ретпен), салынатын тізім (топ тақырыптарымен)
  let isOpen = false, scrollTop = 0, active = null;
  const sel = o.selection || null;
  const acts = o.actions || [];
  const actW = o.actionsWidth || Math.max(90, Math.round(acts.reduce((s, a) => s + 22 + 7.4 * String(typeof a.label === "function" ? "Открыта" : a.label).length, 14)));

  /* ---------- DOM ---------- */
  const el = document.createElement('section');
  el.className = 'mg qa-glass';
  el.id = o.id + 'Grid';
  el.hidden = true;
  el.setAttribute('role', 'dialog');
  el.setAttribute('aria-label', o.title);
  el.innerHTML =
    '<header class="mg-bar">' +
      '<h2 class="mg-title">' + (o.icon || '') + '<span>' + esc(o.title) + '</span></h2>' +
      '<label class="mg-search">' + svg(IC.search) + '<input type="search" autocomplete="off" placeholder="' + esc(o.placeholder || tx('Іздеу…', 'Поиск…')) + '" aria-label="' + esc(tx('Тізімнен іздеу', 'Поиск по списку')) + '"></label>' +
      '<span class="mg-info" role="status"></span>' +
      '<button type="button" class="lnk mg-reset" hidden>' + tx('Сүзгіні тазарту', 'Сбросить фильтр') + '</button>' +
      '<button type="button" class="lnk mg-unsort" hidden title="' + esc(tx('Әдепкі рет: ', 'Порядок по умолчанию: ') + (o.defaultLabel || '')) + '">' + esc(o.defaultLabel || tx('Әдепкі рет', 'Порядок по умолчанию')) + '</button>' +
      (o.merge ? '<label class="qa-check mg-merge" hidden title="' + esc(tx('Қала аудандарын (мыс. Ақтөбе қаласының Алматы және Астана аудандары) қаламен бір бөлім ретінде көрсету — мемлекеттік тізімдегідей. Белгіні алсаңыз — әр аудан бөлек.', 'Показывать районы города (напр. районы Алматы и Астана города Актобе) одним разделом с городом — как в Государственном списке. Если снять — каждый район отдельно.')) + '"><input type="checkbox" class="mg-merge-c"> ' + tx('Қала аудандарын біріктіру', 'Объединять районы города') + '</label>' : '') +
      '<span class="mg-tools"></span>' +
      '<button type="button" class="btn btn--sm btn--steppe mg-close" title="' + esc(tx('Картаға оралу (Esc). Тізімнің күйі сақталады.', 'Вернуться к карте (Esc). Состояние списка сохраняется.')) + '">' + svg(IC.map) + '<span>' + tx('Карта', 'Карта') + '</span></button>' +
    '</header>' +
    '<div class="mg-scroll" tabindex="-1"><div class="mg-inner">' +
      '<div class="mg-head" role="row"></div>' +
      '<div class="mg-body"><div class="mg-win"></div></div>' +
      '<div class="mg-empty" hidden></div>' +
    '</div></div>' +
    '<footer class="mg-foot"></footer>';
  (o.host || document.getElementById('qaStage') || document.body).appendChild(el);
  const $ = s => el.querySelector(s);
  const scroller = $('.mg-scroll'), inner = $('.mg-inner'), head = $('.mg-head'), body = $('.mg-body'), win = $('.mg-win');
  const qIn = $('.mg-search input');

  /* ---------- Бағандар ---------- */
  const w = c => Math.max(c.min, widths[c.key] || c.width);
  function paintCols() {
    const t = (sel ? '34px ' : '') + cols.map(c => w(c) + 'px').join(' ') + ' ' + actW + 'px';
    inner.style.setProperty('--mg-cols', t);
    inner.style.width = ((sel ? 34 : 0) + cols.reduce((s, c) => s + w(c), 0) + actW) + 'px';
  }
  function paintHead() {
    let h = '<div class="mg-hr">';
    if (sel) h += '<div class="mg-hc mg-sel"><input type="checkbox" class="mg-all" aria-label="' + esc(tx('Барлығын таңдау (сүзгіден өткендерді)', 'Выбрать все (прошедшие фильтр)')) + '"></div>';
    for (const c of cols) {
      const s = sort && sort.key === c.key ? sort.dir : 0;
      h += '<div class="mg-hc' + (c.align === 'right' ? ' is-r' : '') + '" data-col="' + esc(c.key) + '" role="columnheader" aria-sort="' + (s > 0 ? 'ascending' : s < 0 ? 'descending' : 'none') + '">' +
        '<button type="button" class="mg-hl" data-sort="' + esc(c.key) + '" title="' + esc((c.title || c.label) + tx(' — сұрыптау', ' — сортировка')) + '">' + esc(c.label) +
        '<i class="mg-ar">' + (s > 0 ? '▲' : s < 0 ? '▼' : '') + '</i></button>' +
        '<span class="mg-rs" data-rs="' + esc(c.key) + '" title="' + esc(tx('Енін өзгерту (екі рет басу — бастапқы ені)', 'Изменить ширину (двойной щелчок — исходная)')) + '"></span></div>';
    }
    h += '<div class="mg-hc mg-act">' + tx('Әрекеттер', 'Действия') + '</div></div><div class="mg-fr">';
    if (sel) h += '<div class="mg-fc mg-sel"></div>';
    for (const c of cols) {
      h += '<div class="mg-fc" data-fcol="' + esc(c.key) + '">';
      if (c.filter === 'select') h += '<select data-f="' + esc(c.key) + '" aria-label="' + esc(c.label + tx(' — сүзгі', ' — фильтр')) + '"></select>';
      else if (c.filter === 'text') h += '<input type="search" data-f="' + esc(c.key) + '" autocomplete="off" placeholder="' + esc(tx('сүзгі…', 'фильтр…')) + '" aria-label="' + esc(c.label + tx(' — сүзгі', ' — фильтр')) + '">';
      h += '</div>';
    }
    h += '<div class="mg-fc mg-act"></div></div>';
    head.innerHTML = h;
    for (const [k, v] of filters) { const f = head.querySelector('[data-f="' + CSS.escape(k) + '"]'); if (f && f.tagName === 'INPUT') f.value = v; }
    paintOptions();
  }
  /** Сүзгі тізімдері: бар жазбалардың мәндері (таңдалған мән сақталады). */
  function paintOptions() {
    cols.forEach((c, ci) => {
      if (c.filter !== 'select') return;
      const s = head.querySelector('select[data-f="' + CSS.escape(c.key) + '"]');
      if (!s) return;
      const cnt = new Map();
      let blanks = 0;
      for (const m of meta) { const v = m.f[ci]; if (v === '') blanks++; else cnt.set(v, (cnt.get(v) || 0) + 1); }
      const vals = [...cnt.keys()].sort(c.fcmp || plainCmp);
      const cur = filters.get(c.key) || '';
      s.innerHTML = '<option value="">' + esc(tx('Барлығы', 'Все')) + '</option>' +
        vals.map(v => '<option value="' + esc(v) + '">' + esc(c.flabel ? c.flabel(v) : v) + ' (' + cnt.get(v) + ')</option>').join('') +
        (blanks ? '<option value="' + EMPTY + '">' + esc(tx('(көрсетілмеген)', '(не указано)')) + ' (' + blanks + ')</option>' : '');
      if (cur && !(cur === EMPTY ? blanks : cnt.has(cur))) filters.delete(c.key);
      s.value = filters.get(c.key) || '';
      s.classList.toggle('is-on', !!s.value);
    });
  }

  /* ---------- Деректер ---------- */
  function setRows(list) {
    rows = list.slice();
    meta = rows.map(r => ({
      hay: o.search ? o.search(r) : '',
      f: cols.map(c => (c.filter ? String((c.fval ? c.fval(r) : c.text(r)) ?? '').trim() : '')),
      s: null,
    }));
    paintOptions();
    viewRows = null;
    paint();
  }
  const sortKey = (ci, i) => {
    const m = meta[i];
    if (!m.s) m.s = [];
    if (!(ci in m.s)) { const c = cols[ci]; m.s[ci] = c.sort ? c.sort(rows[i]) : c.text(rows[i]); }
    return m.s[ci];
  };
  /** Сүзгіден өткендер көрсетілетін ретпен (сұрыптау қосулы болса — сол бойынша, әйтпесе әдепкі рет). */
  function view() {
    if (viewRows) return viewRows;
    const fs = cols.map((c, ci) => [ci, filters.get(c.key) || '', c.filter]).filter(x => x[1]);
    const qq = q.trim();
    let idx = [];
    for (let i = 0; i < rows.length; i++) {
      const m = meta[i];
      let ok = true;
      for (const [ci, v, kind] of fs) {
        const x = m.f[ci];
        if (kind === 'select' ? (v === EMPTY ? x !== '' : x !== v) : !(o.matches ? o.matches(x, v) : x.toLowerCase().includes(v.toLowerCase()))) { ok = false; break; }
      }
      if (ok && qq && !(o.matches ? o.matches(m.hay, qq) : m.hay.toLowerCase().includes(qq.toLowerCase()))) ok = false;
      if (ok) idx.push(i);
    }
    if (sort) {
      const ci = cols.findIndex(c => c.key === sort.key), c = cols[ci], cmp = c.cmp || plainCmp, d = sort.dir;
      idx.sort((a, b) => {
        const ka = sortKey(ci, a), kb = sortKey(ci, b);
        const ea = ka === '' || ka == null, eb = kb === '' || kb == null;
        if (ea !== eb) return ea ? 1 : -1;                // бос мәндер — әрқашан соңында
        return d * cmp(ka, kb) || a - b;                  // тең болса — әдепкі рет
      });
    }
    viewRows = idx.map(i => rows[i]);
    return viewRows;
  }
  const active_ = () => !!q.trim() || [...filters.values()].some(Boolean);

  /* ---------- Салу ---------- */
  function paint() {
    const list = view();
    items = [];
    if (!sort && o.group) {
      let last = null;
      for (const r of list) { const g = o.group(r); if (g != null && g !== last) { items.push({ g }); last = g; } items.push({ r }); }
    } else for (const r of list) items.push({ r });
    body.style.height = items.length * RH + 'px';
    const emptyEl = $('.mg-empty');
    emptyEl.hidden = !!list.length;
    if (!list.length) emptyEl.innerHTML = rows.length ? esc(tx('Сүзгіге сай жазба табылмады.', 'Нет записей, подходящих под фильтр.')) : (o.empty ? o.empty() : '');
    $('.mg-info').textContent = (list.length === rows.length ? rows.length : list.length + ' / ' + rows.length) + (o.unit ? ' ' + o.unit : '');
    $('.mg-reset').hidden = !active_();
    $('.mg-unsort').hidden = !sort;
    if (o.merge) paintMerge();
    paintAll();
    drawWindow(true);
  }
  function paintAll() {
    if (!sel) return;
    const all = head.querySelector('.mg-all');
    if (!all) return;
    const list = view(), n = list.filter(r => sel.has(o.rowId(r))).length;
    all.checked = !!list.length && n === list.length;
    all.indeterminate = n > 0 && n < list.length;
    all.disabled = !list.length;
  }
  let drawn = [-1, -1];
  function rowHtml(it) {
    if (it.g != null) return '<div class="mg-gr" role="row"><span>' + esc(it.g) + '</span></div>';
    const r = it.r, id = String(o.rowId(r));
    let h = '<div class="mg-row' + (id === active ? ' is-active' : '') + (sel && sel.has(id) ? ' is-sel' : '') + (o.rowClass ? ' ' + o.rowClass(r) : '') + '" data-rid="' + esc(id) + '" role="row">';
    if (sel) h += '<div class="mg-c mg-sel"><input type="checkbox" data-rsel' + (sel.has(id) ? ' checked' : '') + ' aria-label="' + esc(tx('Таңдау', 'Выбрать')) + '"></div>';
    for (const c of cols) {
      const t = c.text(r);
      h += '<div class="mg-c' + (c.align === 'right' ? ' is-r' : '') + (c.cls ? ' ' + c.cls : '') + '" title="' + esc(t) + '">' + (c.html ? c.html(r) : esc(t)) + '</div>';
    }
    h += '<div class="mg-c mg-act">';
    for (const a of acts) {
      if (a.show && !a.show(r)) continue;
      const dis = a.disabled && a.disabled(r);
      h += '<button type="button" class="mg-b' + (a.danger ? ' is-danger' : '') + (a.primary ? ' is-primary' : '') + '" data-act="' + esc(a.id) + '"' + (a.title ? ' title="' + esc(typeof a.title === 'function' ? a.title(r) : a.title) + '"' : '') + (dis ? ' disabled' : '') + '>' + esc(typeof a.label === 'function' ? a.label(r) : a.label) + '</button>';
    }
    return h + '</div></div>';
  }
  function drawWindow(force) {
    if (!isOpen) return;
    const top = scroller.scrollTop, hh = head.offsetHeight;
    const s = Math.max(0, Math.floor((top - hh) / RH) - OVER);
    const e = Math.min(items.length, Math.ceil((top - hh + scroller.clientHeight) / RH) + OVER);
    if (!force && s === drawn[0] && e === drawn[1]) return;
    drawn = [s, e];
    win.style.transform = 'translateY(' + s * RH + 'px)';
    let h = '';
    for (let i = s; i < e; i++) h += rowHtml(items[i]);
    win.innerHTML = h;
  }
  let raf = 0;
  scroller.addEventListener('scroll', () => { if (!raf) raf = requestAnimationFrame(() => { raf = 0; drawWindow(false); }); }, { passive: true });
  new ResizeObserver(() => drawWindow(false)).observe(scroller);

  /* ---------- Оқиғалар ---------- */
  const changed = () => { viewRows = null; paint(); o.onView && o.onView(); };
  let qt = 0;
  qIn.addEventListener('input', () => { clearTimeout(qt); qt = setTimeout(() => { q = qIn.value; scroller.scrollTop = 0; changed(); }, 160); });
  head.addEventListener('change', e => {
    const f = e.target.closest('select[data-f]');
    if (f) { if (f.value) filters.set(f.dataset.f, f.value); else filters.delete(f.dataset.f); f.classList.toggle('is-on', !!f.value); scroller.scrollTop = 0; changed(); return; }
    if (e.target.classList.contains('mg-all') && sel) {
      for (const r of view()) { const id = String(o.rowId(r)); if (e.target.checked) sel.add(id); else sel.delete(id); }
      drawWindow(true); paintAll(); o.onSelect && o.onSelect();
    }
  });
  let ft = 0;
  head.addEventListener('input', e => {
    const f = e.target.closest('input[data-f]');
    if (!f) return;
    clearTimeout(ft);
    ft = setTimeout(() => { if (f.value.trim()) filters.set(f.dataset.f, f.value.trim()); else filters.delete(f.dataset.f); f.classList.toggle('is-on', !!f.value.trim()); scroller.scrollTop = 0; changed(); }, 200);
  });
  head.addEventListener('click', e => {
    const b = e.target.closest('[data-sort]');
    if (!b) return;
    const k = b.dataset.sort;
    sort = !sort || sort.key !== k ? { key: k, dir: 1 } : sort.dir === 1 ? { key: k, dir: -1 } : null;   // ▲ → ▼ → әдепкі рет
    persist(); paintHead(); viewRows = null; paint();
  });
  // Бағанның енін өзгерту: тақырыптың оң жиегін сүйреу
  head.addEventListener('pointerdown', e => {
    const h = e.target.closest('[data-rs]');
    if (!h) return;
    e.preventDefault();
    const c = cols.find(x => x.key === h.dataset.rs), x0 = e.clientX, w0 = w(c);
    h.setPointerCapture(e.pointerId);
    el.classList.add('is-resizing');
    const mv = ev => { widths[c.key] = Math.max(c.min, Math.round(w0 + ev.clientX - x0)); paintCols(); };
    const up = () => { h.removeEventListener('pointermove', mv); h.removeEventListener('pointerup', up); h.removeEventListener('pointercancel', up); el.classList.remove('is-resizing'); persist(); };
    h.addEventListener('pointermove', mv); h.addEventListener('pointerup', up); h.addEventListener('pointercancel', up);
  });
  head.addEventListener('dblclick', e => { const h = e.target.closest('[data-rs]'); if (h) { delete widths[h.dataset.rs]; paintCols(); persist(); } });
  $('.mg-reset').addEventListener('click', () => reset());
  $('.mg-unsort').addEventListener('click', () => { sort = null; persist(); paintHead(); viewRows = null; paint(); });
  $('.mg-close').addEventListener('click', () => close());
  const rowOf = t => { const rr = t.closest('[data-rid]'); return rr ? { el: rr, r: rows.find(x => String(o.rowId(x)) === rr.dataset.rid) } : null; };
  function setActive(id) {
    active = id;
    for (const x of win.querySelectorAll('.mg-row.is-active')) x.classList.remove('is-active');
    const rr = id != null ? win.querySelector('[data-rid="' + CSS.escape(id) + '"]') : null;
    if (rr) rr.classList.add('is-active');
  }
  function runAction(a, r, ev) {
    setActive(String(o.rowId(r)));
    if (a.map) close();                             // картаға ауысады — кестенің күйі сақталады
    o.onAction && o.onAction(a.id, r, ev);
  }
  win.addEventListener('click', e => {
    const x = rowOf(e.target);
    if (!x || !x.r) return;
    const b = e.target.closest('[data-act]');
    if (b) { const a = acts.find(y => y.id === b.dataset.act); if (a) runAction(a, x.r, e); return; }
    if (e.target.closest('[data-rsel]')) return;
    setActive(x.el.dataset.rid);
  });
  win.addEventListener('dblclick', e => {
    const x = rowOf(e.target);
    if (!x || !x.r || e.target.closest('button, input')) return;
    const a = acts.find(y => y.dbl) || acts.find(y => y.map && (!y.show || y.show(x.r)));
    if (a) runAction(a, x.r, e);
  });
  win.addEventListener('change', e => {
    const c = e.target.closest('[data-rsel]'), x = rowOf(e.target);
    if (!c || !x || !sel) return;
    if (c.checked) sel.add(x.el.dataset.rid); else sel.delete(x.el.dataset.rid);
    x.el.classList.toggle('is-sel', c.checked);
    paintAll(); o.onSelect && o.onSelect();
  });
  win.addEventListener('contextmenu', e => {
    const x = rowOf(e.target);
    if (!x || !x.r || !o.onContext) return;
    e.preventDefault();
    setActive(x.el.dataset.rid);
    o.onContext(x.r, e);
  });
  document.addEventListener('keydown', e => {
    if (!isOpen || e.key !== 'Escape' || e.defaultPrevented) return;
    if (document.querySelector('.qa-dlg-back, .mk-dlg-back, .qa-pop:not([hidden]), .mura-ctx:not([hidden])')) return;
    e.preventDefault(); e.stopPropagation();
    close();
  }, true);

  // Басқа қызметке ауысса (Маршруттар, Жоспар…) — кесте жабылады (күйі сақталады)
  document.getElementById('qaApp')?.addEventListener('mura:service', e => { if (o.service && e.detail && e.detail.id !== o.service) close(); });

  function persist() { store.set(KEY, { widths, sort, merged }); }
  if (o.merge) {
    const mc = $('.mg-merge-c');
    mc.checked = merged;
    mc.addEventListener('change', () => { merged = mc.checked; persist(); o.merge.onChange && o.merge.onChange(merged); });
  }
  /** Қала аудандары бар ма — ауыстырғыш тек сонда көрінеді. */
  function paintMerge() { const l = $('.mg-merge'); if (l) l.hidden = !(o.merge.has ? rows.some(o.merge.has) : true); }

  /* ---------- Ашу / жабу ---------- */
  function open() {
    if (isOpen) { qIn.focus({ preventScroll: true }); return; }
    isOpen = true;
    el.hidden = false;
    document.body.classList.add('has-mgrid');
    paint();
    scroller.scrollTop = scrollTop;                 // соңғы орын
    drawWindow(true);
    if (active != null) requestAnimationFrame(() => { const rr = win.querySelector('[data-rid="' + CSS.escape(active) + '"]'); if (!rr) scrollToId(active); });
    o.onOpen && o.onOpen();
  }
  function close() {
    if (!isOpen) return;
    scrollTop = scroller.scrollTop;
    isOpen = false;
    el.hidden = true;
    if (!document.querySelector('.mg:not([hidden])')) document.body.classList.remove('has-mgrid');
    o.onClose && o.onClose();
  }
  /** Жолды көрсету: айналдырып, белгілеу (жол сүзгіден өтпесе — ештеңе). */
  function scrollToId(id) {
    const i = items.findIndex(it => it.r && String(o.rowId(it.r)) === String(id));
    if (i < 0) return false;
    const hh = head.offsetHeight, y = hh + i * RH;
    if (y < scroller.scrollTop + hh || y + RH > scroller.scrollTop + scroller.clientHeight) scroller.scrollTop = Math.max(0, y - hh - scroller.clientHeight / 3);
    setActive(String(id));
    drawWindow(true);
    return true;
  }
  function reset() {
    q = ''; qIn.value = '';
    filters.clear();
    for (const f of head.querySelectorAll('[data-f]')) { f.value = ''; f.classList.remove('is-on'); }
    scroller.scrollTop = 0;
    changed();
  }

  paintCols();
  paintHead();
  return {
    el, tools: $('.mg-tools'), foot: $('.mg-foot'),
    setRows, view, open, close, reset, scrollToId,
    get isOpen() { return isOpen; },
    /** Іздеу не баған сүзгісі қойылған ба. */
    active: active_,
    /** Деректер өзгермей, жолдарды қайта салу (таңдау, белгілер т.б.). */
    refresh() { paintAll(); drawWindow(true); },
    /** Сүзгі тізімдері мен санды жаңарту (жолдардың мәндері өзгерсе — setRows). */
    get rows() { return rows; },
    /** Қала аудандары біріктірілген бе (o.merge). */
    get merged() { return merged; },
  };
}
