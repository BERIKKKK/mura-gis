#!/usr/bin/env node
/* Ресми плагиндерге қол қоятын Ed25519 кілтін жасау (бір рет).
   Жабық кілт: ~/.mura-gis-keys/plugins-ed25519.pem — репозиторийге, GitHub-қа, чатқа ЕШҚАШАН салынбайды; жоғалса не
   ұрланса — жаңа кілт жасалып, ашық кілті main/plugins/remote.js-ке жазылады және бағдарламаның жаңа нұсқасы шығады.
   Ашық кілт экранға шығады және --write берілсе main/plugins/remote.js-тегі PUBLIC_KEY-ге жазылады. */
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const crypto = require('node:crypto');

const DIR = process.env.MURA_KEYS_DIR || path.join(os.homedir(), '.mura-gis-keys');
const FILE = path.join(DIR, 'plugins-ed25519.pem');
const REMOTE = path.join(__dirname, '..', 'main', 'plugins', 'remote.js');

let pub;
if (fs.existsSync(FILE)) {
  console.log('Кілт бар (жаңасы жасалмады): ' + FILE);
  pub = crypto.createPublicKey(crypto.createPrivateKey(fs.readFileSync(FILE))).export({ type: 'spki', format: 'pem' });
} else {
  const { privateKey, publicKey } = crypto.generateKeyPairSync('ed25519');
  fs.mkdirSync(DIR, { recursive: true });
  fs.writeFileSync(FILE, privateKey.export({ type: 'pkcs8', format: 'pem' }), { flag: 'wx', mode: 0o600 });
  pub = publicKey.export({ type: 'spki', format: 'pem' });
  console.log('✓ Жабық кілт жасалды: ' + FILE + '\n  Оның көшірмесін сенімді жерде (флешка, құпиясөз менеджері) сақтаңыз.');
}
console.log('\nАшық кілт:\n' + pub);
if (process.argv.includes('--write')) {
  const src = fs.readFileSync(REMOTE, 'utf8');
  const line = 'const PUBLIC_KEY = ' + JSON.stringify(pub) + ';';
  const out = src.replace(/^const PUBLIC_KEY = .*;$/m, line);
  if (out === src && !src.includes(line)) { console.error('✗ remote.js-те PUBLIC_KEY жолы табылмады.'); process.exit(1); }
  fs.writeFileSync(REMOTE, out);
  console.log('✓ main/plugins/remote.js → PUBLIC_KEY жазылды.');
}
