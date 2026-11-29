/* DecompressionStream('deflate-raw' | 'deflate') жоқ ескі WebView-ға (Chromium < 103) алмастырғыш: деректер Android-қа
   (java.util.zip.Inflater, MuraAndroid.inflate) беріліп, ашылған мазмұн қайтарылады. files.js тек осы бөлігін пайдаланады:
   writable.getWriter().write/close және readable.getReader().read. WebView-да өз DecompressionStream-і болса — тиілмейді. */
(function () {
  'use strict';
  try { if (typeof DecompressionStream === 'function') { new DecompressionStream('deflate-raw'); return; } } catch (e) { /* алмастырамыз */ }
  const toB64 = u8 => { let s = ''; for (let i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000)); return btoa(s); };
  const fromB64 = s => { const bin = atob(s); const u = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) u[i] = bin.charCodeAt(i); return u; };
  globalThis.DecompressionStream = function (fmt) {
    const chunks = [];
    let closed;
    const whenClosed = new Promise(r => { closed = r; });
    let done = false;
    this.writable = { getWriter: () => ({ write: u8 => { chunks.push(u8); return Promise.resolve(); }, close: () => { closed(); return Promise.resolve(); } }) };
    this.readable = { getReader: () => ({ read: async () => {
      if (done) return { done: true, value: undefined };
      await whenClosed;
      done = true;
      const n = chunks.reduce((s, c) => s + c.length, 0), all = new Uint8Array(n);
      let o = 0; for (const c of chunks) { all.set(c, o); o += c.length; }
      const r = globalThis.MuraAndroid.inflate(toB64(all), String(fmt));
      if (r == null || r === '!') throw new TypeError('inflate failed');
      return { done: false, value: fromB64(r) };
    } }) };
  };
})();
