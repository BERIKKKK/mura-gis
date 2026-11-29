/* Mura GIS Android: «Жоспар» парағы — жұмыс үстеліндегі src/plan/sheet.js пен geo.js (осы қалтадағы өзгертілмеген көшірмелер)
   жасырын WebView-да орындалады. Бұл файл src/plan/plan.js → exportPdf-тегі бет тізімін құру логикасын интерфейссіз қайталайды:
   general — жалпы жоспар, detail — таңдалған нысанның жеке жоспары, combined — жалпы жоспар және барлық жеке сызба.
   Таңдалған масштабта сыймаған бет ұсынылған (сыйымды) масштабпен шығады (desktop-та пайдаланушы растайды — мұнда хабарланады).
   Нәтиже: { html (pdfHtml — басып шығаруға), pages, adjusted, page { w, h, name }, warn[] }. Node-та да жұмыс істейді (desktop-compat.mjs plan-sheet). */
import { renderPage, pdfHtml } from './sheet.js';
import { hasContour, cmpNum } from './geo.js';

export function pages(ctx, kind, objId) {
  const p = ctx.plan || {};
  const objs = (ctx.objects || []).slice().sort(cmpNum);
  const list = [];
  if (kind === 'general' || kind === 'combined') list.push({ k: 'general', o: null, s: p.scale_general || 0 });
  if (kind === 'detail') {
    const o = objs.find(x => x.id === objId);
    if (!o || !hasContour(o)) return { error: 'nocontour' };
    list.push({ k: 'detail', o, s: p.scale_detail || 0 });
  }
  if (kind === 'combined') for (const o of objs.filter(hasContour)) list.push({ k: 'detail', o, s: p.scale_detail || 0 });
  const c = { ...ctx, objects: objs };
  let pg = list.map(x => ({ ...x, pg: renderPage(c, x.k, x.o, x.s) }));
  const adjusted = pg.filter(x => !x.pg.fits).length;
  pg = pg.map(x => (x.pg.fits ? x : { ...x, pg: renderPage(c, x.k, x.o, x.pg.suggest) }));
  const svgs = pg.flatMap(x => [x.pg.svg, ...(x.pg.more || [])]);
  const title = (ctx.names && ctx.names.title && ctx.names.title[0]) || 'plan';
  return { html: pdfHtml(svgs, title, pg[0].pg.page), pages: svgs.length, adjusted, page: pg[0].pg.page, warn: [...new Set(pg.flatMap(x => x.pg.warn || []))] };
}

/* Android көпірі: MuraSheetAndroid.done(id, JSON) */
if (typeof window !== 'undefined' && window.MuraSheetAndroid) {
  window.MuraSheet = {
    call(id, argsJson) {
      let out;
      try { const a = JSON.parse(argsJson); out = pages(a.ctx, a.kind, a.obj); } catch (e) { out = { error: String(e && e.message || e) }; }
      window.MuraSheetAndroid.done(id, JSON.stringify(out));
    },
  };
  window.MuraSheetAndroid.ready();
}
