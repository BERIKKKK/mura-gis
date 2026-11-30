/* Ұсынылған плагиндерді бағдарламадан бөлек жаңарту (docs/PLUGINS.md → «Плагиндерді жаңарту»).
   GitHub-тағы «plugins» релизінде: plugins.json (тізім) + plugins.json.sig (Ed25519 қолтаңбасы, base64) + <id>-<нұсқа>.muraplug.
   Қолтаңба бағдарламаның ішіндегі ашық кілтпен (PUBLIC_KEY) тексеріледі, жабық кілт тек әзірлеушінің компьютерінде
   (scripts/plugins-keygen.cjs, scripts/plugins-publish.cjs). Тізімде әр архивтің SHA-256-ы мен өлшемі бар — архив соған
   сәйкес келмесе орнатылмайды. Сондықтан «ресми» мәртебесі қолтаңбаға сүйенеді, желі не GitHub тіркелгісіне емес.
   Желіге тек тізім мен таңдалған архив сұралады; ешқандай пайдаланушы дерегі жіберілмейді. */
const crypto = require('node:crypto');
const M = require('../../plugin-sdk/lib/manifest.cjs');
const Z = require('../../plugin-sdk/lib/zip.cjs');

/** Ресми плагиндердің ашық кілті (Ed25519, SPKI PEM). Жабық кілті: ~/.mura-gis-keys/plugins-ed25519.pem. */
const PUBLIC_KEY = "-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEAaq32d5JaPiJN3+0/+SQNnbk24S8vRQ9K+XpktL7joDw=\n-----END PUBLIC KEY-----\n";
const BASE = 'https://github.com/BERIKKKK/mura-gis/releases/download/plugins/';
const INDEX = 'plugins.json';
const MAX_INDEX = 512 * 1024;

const ID_RE = /^[a-z0-9][a-z0-9-]*(\.[a-z0-9][a-z0-9-]*)+$/;
const FILE_RE = /^[a-z0-9][a-z0-9.-]{2,140}\.muraplug$/;
const text = v => (typeof v === 'string' ? v.slice(0, 1000) : v && typeof v === 'object' && !Array.isArray(v)
  ? Object.fromEntries(Object.entries(v).filter(([k, s]) => /^[a-z]{2}$/.test(k) && typeof s === 'string').map(([k, s]) => [k, s.slice(0, 1000)])) : '');

/** Қолтаңбаны тексеру: raw — plugins.json байттары, sig — .sig файлының мәтіні (base64). Дұрыс болмаса — қате. */
function verify(raw, sig, key = PUBLIC_KEY) {
  if (!key) throw new Error('Бұл нұсқада ресми плагиндердің ашық кілті жоқ — желіден жаңарту өшірулі.');
  const s = Buffer.from(String(sig || '').trim(), 'base64');
  let ok = false;
  try { ok = s.length === 64 && crypto.verify(null, raw, crypto.createPublicKey(key), s); } catch (e) { ok = false; }
  if (!ok) throw new Error('Плагиндер тізімінің қолтаңбасы жарамсыз — тізім қабылданбады.');
}

/** Тізімді тексеру және тазалау: тек белгілі өрістер, дұрыс пішім. */
function parseIndex(raw) {
  let j;
  try { j = JSON.parse(Buffer.from(raw).toString('utf8')); } catch (e) { throw new Error('plugins.json — дұрыс JSON емес.'); }
  if (!j || j.format !== 1 || !Array.isArray(j.plugins)) throw new Error('plugins.json пішімі таныс емес.');
  const plugins = [];
  for (const p of j.plugins) {
    if (!p || !ID_RE.test(p.id) || !M.parseSemver(p.version) || !FILE_RE.test(p.file) || !/^[0-9a-f]{64}$/.test(p.sha256) ||
      !Number.isInteger(p.size) || p.size <= 0 || p.size > Z.LIMITS.archive || typeof p.apiVersion !== 'string' || !M.parseSemver(p.minAppVersion)) continue;
    if (plugins.some(x => x.id === p.id)) continue;
    plugins.push({ id: p.id, version: p.version, apiVersion: p.apiVersion, minAppVersion: p.minAppVersion, maxAppVersion: M.parseSemver(p.maxAppVersion) ? p.maxAppVersion : undefined,
      platforms: Array.isArray(p.platforms) ? p.platforms.filter(x => typeof x === 'string') : ['desktop'], file: p.file, size: p.size, sha256: p.sha256,
      name: text(p.name) || p.id, description: text(p.description), license: typeof p.license === 'string' ? p.license.slice(0, 60) : '',
      permissions: Array.isArray(p.permissions) ? p.permissions.filter(x => typeof x === 'string').slice(0, 50) : [] });
  }
  return { generated_at: typeof j.generated_at === 'string' ? j.generated_at : '', plugins };
}

async function get(fetchFn, url, limit) {
  const r = await fetchFn(url, { signal: AbortSignal.timeout(30000), cache: 'no-store' });
  if (r.status === 404) { const e = new Error('Жарияланған ресми плагиндер әзірге жоқ.'); e.code = 'none'; throw e; }
  if (!r.ok) throw new Error('GitHub жауабы: ' + r.status);
  const buf = Buffer.from(await r.arrayBuffer());
  if (buf.length > limit) throw new Error('Жауап тым үлкен.');
  return buf;
}

/** Желіден тізімді алу және тексеру → { index, raw, sig }. */
async function fetchIndex(fetchFn, key = PUBLIC_KEY, base = BASE) {
  if (!key) throw new Error('Бұл нұсқада ресми плагиндердің ашық кілті жоқ — желіден жаңарту өшірулі.');
  const raw = await get(fetchFn, base + INDEX, MAX_INDEX);
  const sig = (await get(fetchFn, base + INDEX + '.sig', 1024)).toString('utf8');
  verify(raw, sig, key);
  return { index: parseIndex(raw), raw, sig };
}

/** Архивті жүктеу: өлшемі мен SHA-256 қолтаңбалы тізімдегімен бірдей болуы керек. */
async function download(fetchFn, entry, base = BASE) {
  const buf = await get(fetchFn, base + entry.file, Z.LIMITS.archive);
  if (buf.length !== entry.size || crypto.createHash('sha256').update(buf).digest('hex') !== entry.sha256)
    throw new Error('Жүктелген архив қолтаңбалы тізімге сәйкес емес (өлшемі не SHA-256) — орнатылмайды.');
  return buf;
}

module.exports = { PUBLIC_KEY, BASE, INDEX, verify, parseIndex, fetchIndex, download };
