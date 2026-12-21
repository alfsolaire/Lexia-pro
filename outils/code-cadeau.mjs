#!/usr/bin/env node
// Codes cadeaux d'Alf TV Pro (sur le Mac). Même format que app/.../billing/GiftCodes.kt.
//
//   node outils/code-cadeau.mjs --type A --renouvelable --note "Julie"   → imprime un code
//   node outils/code-cadeau.mjs --type T --note "cadeau 3 mois"          → 3 mois, non renouvelable
//   node outils/code-cadeau.mjs --liste                                    → codes émis
//   node outils/code-cadeau.mjs --arreter ABCDE                            → publie l'arrêt du code
//   node outils/code-cadeau.mjs --cle-publique                             → clé à mettre dans GiftCodes.kt
//   node outils/code-cadeau.mjs --creer-release                            → release « codes » (liste vide)
//
// Types : M = 1 mois, T = 3 mois, A = 1 an, V = à vie (propriétaire).
// Clé privée : ~/.alftv/cle-codes.pem (créée une seule fois, droits 600). Elle ne va JAMAIS dans le dépôt.
// Codes émis : ~/.alftv/codes.json.

import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const REPO = 'alfsolaire/Lexia-pro';
const RELEASE = 'codes';
const LIST_FILE = 'codes-arretes.json';
// ALFTV_DIR : autre dossier (tests uniquement).
const DIR = process.env.ALFTV_DIR || path.join(os.homedir(), '.alftv');
const KEY_FILE = path.join(DIR, 'cle-codes.pem');
const CODES_FILE = path.join(DIR, 'codes.json');
const LIST_LOCAL = path.join(DIR, LIST_FILE);
const ALPHABET = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';
const DOMAIN = Buffer.from('ALFTV-CODE-1', 'ascii');
const EPOCH_2024 = Date.UTC(2024, 0, 1);
const TYPES = { M: 0, A: 1, V: 2, T: 3 };
const LABELS = { M: '1 mois', T: '3 mois', A: '1 an', V: 'à vie' };
const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

function die(msg) { console.error('✖ ' + msg); process.exit(1); }

// ---------- Sécurité : la clé privée ne doit jamais être dans le dépôt ----------
function checkRepoClean() {
  let files = [];
  try {
    files = execFileSync('git', ['-C', ROOT, 'ls-files', '-co', '--exclude-standard'], { encoding: 'utf8' })
      .split('\n').filter(Boolean);
  } catch { return; }
  for (const f of files) {
    const p = path.join(ROOT, f);
    if (path.basename(f) === 'cle-codes.pem') die(`clé privée trouvée dans le dépôt : ${f} — retire-la avant tout.`);
    if (!/\.(pem|key|txt|json)$/i.test(f)) continue;
    try {
      if (fs.readFileSync(p, 'utf8').includes('PRIVATE KEY')) die(`clé privée trouvée dans le dépôt : ${f}`);
    } catch { /* fichier supprimé */ }
  }
  if (path.resolve(KEY_FILE).startsWith(ROOT + path.sep)) die('la clé privée ne doit pas être dans le dépôt');
}

function loadKey() {
  if (!fs.existsSync(KEY_FILE)) {
    fs.mkdirSync(DIR, { recursive: true, mode: 0o700 });
    const { privateKey } = crypto.generateKeyPairSync('ed25519');
    fs.writeFileSync(KEY_FILE, privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
    console.error(`Nouvelle clé créée : ${KEY_FILE} (droits 600). Mets la clé publique dans GiftCodes.kt :`);
    console.error(publicHex(privateKey));
  }
  fs.chmodSync(KEY_FILE, 0o600);
  return crypto.createPrivateKey(fs.readFileSync(KEY_FILE));
}

function publicHex(privateKey) {
  const der = crypto.createPublicKey(privateKey).export({ type: 'spki', format: 'der' });
  return der.subarray(der.length - 32).toString('hex');
}

// ---------- Format ----------
function encode(bytes) {
  let out = '', buffer = 0, bits = 0;
  for (const b of bytes) {
    buffer = (buffer << 8) | b; bits += 8;
    while (bits >= 5) { out += ALPHABET[(buffer >>> (bits - 5)) & 31]; bits -= 5; }
    buffer &= (1 << bits) - 1;
  }
  if (bits > 0) out += ALPHABET[(buffer << (5 - bits)) & 31];
  return out;
}

function checkChars(bytes) {
  const h = crypto.createHash('sha256').update(bytes).digest();
  const v = (h[0] << 8) | h[1];
  return [10, 5, 0].map((s) => ALPHABET[(v >>> (s + 1)) & 31]).join('');
}

function idString(n) { return [20, 15, 10, 5, 0].map((s) => ALPHABET[(n >>> s) & 31]).join(''); }

function makeCode(key, type, renewable, idNum, day) {
  const head = (1 << 5) | (TYPES[type] << 3) | ((renewable ? 1 : 0) << 2);
  const payload = Buffer.from([head, (day >>> 8) & 255, day & 255, (idNum >>> 16) & 255, (idNum >>> 8) & 255, idNum & 255]);
  const sig = crypto.sign(null, Buffer.concat([DOMAIN, payload]), key);
  const bytes = Buffer.concat([payload, sig]);
  const s = encode(bytes) + checkChars(bytes);
  return 'ALF-' + s.match(/.{1,5}/g).join('-');
}

// ---------- Registre local ----------
function readJson(file, fallback) {
  try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch { return fallback; }
}
function writeJson(file, data, mode = 0o600) {
  fs.mkdirSync(DIR, { recursive: true, mode: 0o700 });
  fs.writeFileSync(file, JSON.stringify(data, null, 2) + '\n', { mode });
}

function gh(args) { return execFileSync('gh', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'inherit'] }); }

function fetchStopList() {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'alftv-'));
  try {
    gh(['release', 'download', RELEASE, '-R', REPO, '-p', LIST_FILE, '-D', tmp, '--clobber']);
    return readJson(path.join(tmp, LIST_FILE), { arretes: [] });
  } catch {
    return readJson(LIST_LOCAL, { arretes: [] });
  } finally { fs.rmSync(tmp, { recursive: true, force: true }); }
}

function publishStopList(list) {
  list.maj = new Date().toISOString();
  writeJson(LIST_LOCAL, list, 0o644);
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'alftv-'));
  const file = path.join(tmp, LIST_FILE);
  fs.writeFileSync(file, JSON.stringify(list, null, 2) + '\n');
  try { gh(['release', 'upload', RELEASE, file, '-R', REPO, '--clobber']); }
  finally { fs.rmSync(tmp, { recursive: true, force: true }); }
}

// ---------- Commandes ----------
const args = process.argv.slice(2);
const opt = (name) => { const i = args.indexOf(name); return i >= 0 ? (args[i + 1] ?? '') : null; };
const has = (name) => args.includes(name);

checkRepoClean();

if (has('--cle-publique')) {
  console.log(publicHex(loadKey()));
} else if (has('--liste')) {
  const codes = readJson(CODES_FILE, []);
  const stopped = new Set(readJson(LIST_LOCAL, { arretes: [] }).arretes);
  for (const c of codes) {
    console.log(`${c.id}  ${c.type} ${c.renouvelable ? 'renouvelable' : 'unique'}  ${c.date.slice(0, 10)}  ${stopped.has(c.id) ? 'ARRÊTÉ ' : ''}${c.note || ''}`);
  }
} else if (has('--creer-release')) {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'alftv-'));
  const file = path.join(tmp, LIST_FILE);
  fs.writeFileSync(file, JSON.stringify({ arretes: [] }, null, 2) + '\n');
  gh(['release', 'create', RELEASE, file, '-R', REPO, '--latest=false', '--title', 'Codes cadeaux arrêtés',
    '--notes', 'Liste publique des codes cadeaux renouvelables arrêtés (lue par l\'appli au plus une fois par jour). Ne contient aucun code, seulement des identifiants.']);
  fs.rmSync(tmp, { recursive: true, force: true });
  console.log('Release « codes » créée avec une liste vide.');
} else if (opt('--arreter') !== null) {
  const id = opt('--arreter').toUpperCase();
  if (!/^[2-9A-HJ-NP-Z]{5}$/.test(id)) die('identifiant attendu : 5 caractères (voir --liste)');
  const codes = readJson(CODES_FILE, []);
  if (!codes.some((c) => c.id === id)) console.error(`⚠ ${id} n'est pas dans ${CODES_FILE} (arrêt publié quand même).`);
  const list = fetchStopList();
  list.arretes = Array.from(new Set([...(list.arretes || []), id])).sort();
  publishStopList(list);
  console.log(`Code ${id} arrêté : il se termine à la fin de sa période en cours (à vie : tout de suite).`);
} else {
  const type = (opt('--type') || '').toUpperCase();
  if (!(type in TYPES)) die('usage : --type M|T|A|V [--renouvelable] [--note "…"]');
  const renewable = has('--renouvelable') && type !== 'V';
  const note = opt('--note') || '';
  const key = loadKey();
  const codes = readJson(CODES_FILE, []);
  const used = new Set(codes.map((c) => c.id));
  let idNum, id;
  do { idNum = crypto.randomInt(0, 1 << 24); id = idString(idNum); } while (used.has(id));
  const day = Math.floor((Date.now() - EPOCH_2024) / 86400000);
  const code = makeCode(key, type, renewable, idNum, day);
  codes.push({ id, code, type, renouvelable: renewable, note, date: new Date().toISOString() });
  writeJson(CODES_FILE, codes);
  console.log(code);
  console.error(`${LABELS[type]}${renewable ? ', renouvelable' : ''} — identifiant ${id}${note ? ' — ' + note : ''}`);
  if (renewable) console.error(`Pour l'arrêter : node outils/code-cadeau.mjs --arreter ${id}`);
}
