#!/usr/bin/env node
/* Ұсынылған плагиндерді бағдарламадан бөлек жариялау (docs/PLUGINS.md → «Плагиндерді жаңарту»).
   node scripts/plugins-publish.cjs [--upload]
   1) main/plugins/catalog.js-тегі барлық плагинді .muraplug-қа жинайды (бағдарлама ішіндегімен бірдей тәсіл);
   2) dist-plugins/plugins.json тізімін жасайды (id, нұсқа, үйлесімділік, файл, өлшем, SHA-256) және оған
      ~/.mura-gis-keys/plugins-ed25519.pem кілтімен қол қояды → plugins.json.sig;
   3) --upload: GitHub-тағы «plugins» релизіне жүктейді (жоқ болса — prerelease, «Latest» емес ретінде жасалады:
      «Latest» әрқашан жұмыс үстелі релизінде тұруы керек, әйтпесе бағдарлама жаңартуы бұзылады).
   Қолтаңба тексерілмесе (кілт remote.js-тегімен сәйкес емес) — ештеңе жүктелмейді. */
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync } = require('node:child_process');
const catalog = require('../main/plugins/catalog');
const R = require('../main/plugins/remote');

const ROOT = path.join(__dirname, '..');
const OUT = path.join(ROOT, 'dist-plugins');
const KEY = path.join(process.env.MURA_KEYS_DIR || path.join(os.homedir(), '.mura-gis-keys'), 'plugins-ed25519.pem');
const TAG = 'plugins';

function main() {
  if (!fs.existsSync(KEY)) throw new Error('Кілт жоқ: ' + KEY + ' — алдымен: node scripts/plugins-keygen.cjs --write');
  const priv = crypto.createPrivateKey(fs.readFileSync(KEY));
  fs.mkdirSync(OUT, { recursive: true });
  const plugins = [], files = [];
  for (const c of catalog.list()) {
    const m = c.manifest, buf = catalog.pack(c.dir), file = m.id + '-' + m.version + '.muraplug';
    fs.writeFileSync(path.join(OUT, file), buf);
    files.push(path.join(OUT, file));
    plugins.push({ id: m.id, version: m.version, apiVersion: m.apiVersion, minAppVersion: m.minAppVersion, ...(m.maxAppVersion ? { maxAppVersion: m.maxAppVersion } : {}),
      platforms: m.platforms, name: m.name, description: m.description || '', license: m.license || '', permissions: m.permissions,
      file, size: buf.length, sha256: crypto.createHash('sha256').update(buf).digest('hex') });
    console.log('• ' + m.id + ' ' + m.version + ' — ' + file + ' (' + Math.ceil(buf.length / 1024) + ' КБ)');
  }
  const raw = Buffer.from(JSON.stringify({ format: 1, generated_at: new Date().toISOString(), plugins }, null, 1) + '\n');
  const sig = crypto.sign(null, raw, priv).toString('base64') + '\n';
  // Бағдарламадағы ашық кілтпен тексеру — кілттер сәйкес келмесе, жарияланған тізімді ешкім қабылдамайды
  R.verify(raw, sig);
  R.parseIndex(raw);
  fs.writeFileSync(path.join(OUT, R.INDEX), raw);
  fs.writeFileSync(path.join(OUT, R.INDEX + '.sig'), sig);
  console.log('✓ ' + path.join(OUT, R.INDEX) + ' және .sig — қолтаңба remote.js-тегі ашық кілтпен тексерілді.');
  if (!process.argv.includes('--upload')) { console.log('Жүктеу үшін: node scripts/plugins-publish.cjs --upload'); return; }
  const gh = args => execFileSync('gh', args, { cwd: ROOT, stdio: ['ignore', 'pipe', 'pipe'] }).toString();
  let exists = true;
  try { gh(['release', 'view', TAG]); } catch (e) { exists = false; }
  if (!exists) {
    gh(['release', 'create', TAG, '--prerelease', '--latest=false', '--title', 'Mura GIS — ресми плагиндер',
      '--notes', 'Ұсынылған плагиндердің жаңартулары (бағдарламадан бөлек). Mura GIS оларды «Файл → Плагиндер… → Плагин орнату» бөлімінде өзі тексереді; қолтаңба: plugins.json.sig.']);
    console.log('✓ «' + TAG + '» релизі жасалды (prerelease, Latest емес).');
  }
  // Алдымен архивтер, соңынан тізім: тізім жаңарғанда онда аталған файлдар релизде бар болуы керек
  gh(['release', 'upload', TAG, ...files, '--clobber']);
  gh(['release', 'upload', TAG, path.join(OUT, R.INDEX), path.join(OUT, R.INDEX + '.sig'), '--clobber']);
  console.log('✓ «' + TAG + '» релизіне жүктелді: ' + R.BASE + R.INDEX);
}
try { main(); } catch (e) { console.error('✗ ' + e.message); process.exit(1); }
