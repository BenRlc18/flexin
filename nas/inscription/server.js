// Flexin — inscription par code d'invitation, Flexin web (l'appli dans le navigateur, dossier web/)
// et TV en direct (tv.js).
// POST /api/inscription {code, username, password} : vérifie le code, crée le compte Jellyfin
// avec les droits du compte modèle, puis marque le code comme utilisé.
// Aucune dépendance : node:http + fetch. Données dans /data (codes.json, jellyfin.key, journal.log).
const http = require('http');
const fs = require('fs');

const DATA = process.env.DATA_DIR || '/data';
const PORT = parseInt(process.env.PORT || '8425', 10);
const JF = process.env.JF_URL || 'http://localhost:8096';
const TEMPLATE_USER = process.env.TEMPLATE_USER || 'modele';
const CODES = `${DATA}/codes.json`;
const JF_KEY = fs.readFileSync(`${DATA}/jellyfin.key`, 'utf8').trim();

const log = (m) => {
  const l = `[${new Date().toISOString()}] ${m}`;
  console.log(l);
  try { fs.appendFileSync(`${DATA}/journal.log`, l + '\n'); } catch {}
};
const readCodes = () => (fs.existsSync(CODES) ? JSON.parse(fs.readFileSync(CODES, 'utf8')) : {});
const writeCodes = (c) => { fs.writeFileSync(CODES + '.tmp', JSON.stringify(c, null, 2)); fs.renameSync(CODES + '.tmp', CODES); };

// Limite d'essais par adresse IP : 8 tentatives par quart d'heure (contre ceux qui devinent les codes)
const attempts = new Map();
function limited(ip) {
  const now = Date.now(), win = 15 * 60 * 1000;
  const list = (attempts.get(ip) || []).filter(t => now - t < win);
  list.push(now);
  attempts.set(ip, list);
  return list.length > 8;
}

async function jf(method, path, body) {
  const r = await fetch(`${JF}${path}`, {
    method,
    headers: { Authorization: `MediaBrowser Token="${JF_KEY}"`, Accept: 'application/json', ...(body ? { 'Content-Type': 'application/json' } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const t = await r.text();
  if (!r.ok) { const e = new Error(`Jellyfin ${method} ${path.split('?')[0]} -> HTTP ${r.status} ${t.slice(0, 120)}`); e.status = r.status; throw e; }
  return t ? JSON.parse(t) : {};
}

function send(res, status, obj) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(obj));
}

// Un seul traitement à la fois : deux inscriptions simultanées ne peuvent pas consommer le même code
let queue = Promise.resolve();
const serial = (fn) => (queue = queue.then(fn, fn));

async function register(body, ip) {
  const code = String(body.code || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
  const username = String(body.username || '').trim();
  const password = String(body.password || '');
  if (!/^[A-Za-z0-9._-]{3,20}$/.test(username)) return [400, { error: 'Le nom d’utilisateur doit faire 3 à 20 caractères : lettres, chiffres, point, tiret ou tiret bas.' }];
  if (password.length < 6 || password.length > 128) return [400, { error: 'Le mot de passe doit faire au moins 6 caractères.' }];

  const key = code.length === 8 ? 'FLX' + code : code;
  const codes = readCodes();
  const entry = codes[key];
  const now = Date.now();
  if (!entry) { log(`code inconnu « ${code} » (${ip})`); return [403, { error: 'Code d’invitation invalide.' }]; }
  if (entry.expiresAt && now > entry.expiresAt) return [403, { error: 'Ce code d’invitation a expiré.' }];
  if ((entry.used || []).length >= (entry.maxUses || 1)) return [403, { error: 'Ce code d’invitation a déjà été utilisé.' }];

  const users = await jf('GET', '/Users');
  if (users.some(u => u.Name.toLowerCase() === username.toLowerCase())) return [409, { error: 'Ce nom d’utilisateur est déjà pris.' }];
  const template = users.find(u => u.Name === TEMPLATE_USER);
  if (!template) throw new Error(`compte modèle ${TEMPLATE_USER} introuvable`);

  const created = await jf('POST', '/Users/New', { Name: username, Password: password });
  const policy = { ...template.Policy, IsAdministrator: false, IsDisabled: false, IsHidden: true, EnableContentDeletion: false, EnableContentDeletionFromFolders: [] };
  try {
    await jf('POST', `/Users/${created.Id}/Policy`, policy);
  } catch (e) {
    // Droits non appliqués : on retire le compte plutôt que de laisser un compte aux droits par défaut
    await jf('DELETE', `/Users/${created.Id}`).catch(() => {});
    throw e;
  }
  entry.used = (entry.used || []).concat({ username, at: new Date(now).toISOString() });
  writeCodes(codes);
  log(`compte « ${username} » créé avec le code ${code} (${ip})`);
  notifier('Flexin : nouveau compte', `${username} a créé son compte${entry.note ? ` (${entry.note})` : ''}.`);
  return [201, { ok: true, username }];
}

// GET /api/fonds : films « à la une » (collection 🔥 Tendances, sinon les derniers films ajoutés) pour le fond
// de l'écran de connexion à la première ouverture de l'appli, avant tout compte. Seulement des identifiants
// d'éléments : les images Jellyfin se lisent sans connexion. Gardé en mémoire une heure.
let fonds = { at: 0, ids: [] };
async function backdrops() {
  if (Date.now() - fonds.at < 3600 * 1000 && fonds.ids.length) return fonds.ids;
  const withBackdrop = (items) => items.filter(i => (i.BackdropImageTags || []).length).map(i => i.Id);
  let ids = [];
  try {
    const cols = (await jf('GET', `/Items?IncludeItemTypes=BoxSet&Recursive=true&SearchTerm=${encodeURIComponent('Tendances')}`)).Items || [];
    const col = cols.find(c => c.Name.includes('Tendances'));
    if (col) ids = withBackdrop((await jf('GET', `/Items?ParentId=${col.Id}&Fields=BackdropImageTags&Limit=20`)).Items || []);
  } catch (e) { log(`fonds : ${e.message}`); }
  if (!ids.length) {
    ids = withBackdrop((await jf('GET', '/Items?IncludeItemTypes=Movie&Recursive=true&SortBy=DateCreated&SortOrder=Descending&ImageTypes=Backdrop&Fields=BackdropImageTags&Limit=10')).Items || []);
  }
  fonds = { at: Date.now(), ids: ids.slice(0, 10) };
  return fonds.ids;
}

// Flexin web : l'appli dans le navigateur (fichiers statiques de web/, à côté de ce script)
const path = require('path');
const WEB = path.join(__dirname, 'web');
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.ttf': 'font/ttf', '.png': 'image/png', '.svg': 'image/svg+xml', '.json': 'application/json', '.ico': 'image/x-icon', '.webmanifest': 'application/manifest+json' };
const CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https: data: blob:; media-src 'self' https: blob:; connect-src 'self' https:; worker-src 'self' blob:; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'";
function serveStatic(req, res) {
  let rel;
  try { rel = decodeURIComponent(req.url.split('?')[0]); } catch { return send(res, 400, { error: 'Requête invalide.' }); }
  if (rel === '/' || !path.extname(rel)) rel = '/index.html';
  const file = path.join(WEB, path.normalize(rel));
  if (!file.startsWith(WEB + path.sep)) return send(res, 404, { error: 'Introuvable' });
  fs.readFile(file, (err, buf) => {
    if (err) return send(res, 404, { error: 'Introuvable' });
    const html = file.endsWith('.html');
    res.writeHead(200, {
      'Content-Type': TYPES[path.extname(file)] || 'application/octet-stream',
      // index.html toujours relu (il pointe vers les fichiers versionnés ?v=…) ; le reste gardé une journée
      'Cache-Control': html ? 'no-cache' : 'public, max-age=86400',
      'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'no-referrer',
      ...(html ? { 'Content-Security-Policy': CSP, 'X-Frame-Options': 'DENY' } : {}),
    });
    res.end(req.method === 'HEAD' ? undefined : buf);
  });
}

const notifier = require('./suivi')({ DATA, log });
const profils = require('./profils')({ DATA, JF, jf, log, send });
const tv = require('./tv')({ DATA, JF, log, send, limited, profils });
const cast = require('./cast')({ log, send, profils });
const demandes = require('./seerr')({ DATA, log, send, profils, notifier, cast });
const admin = require('./admin')({ DATA, jf, log, send, profils, cast, readCodes, writeCodes, notifier, demandes });

http.createServer((req, res) => {
  const ip = String(req.headers['x-real-ip'] || req.socket.remoteAddress || '?');
  if (req.url.startsWith('/api/tv/')) return void tv(req, res, ip);
  if (req.url.startsWith('/api/cast/')) return void cast(req, res);
  if (req.url === '/api/admin' || req.url.startsWith('/api/admin/')) return void admin(req, res);
  if (req.url === '/api/demandes' || req.url.startsWith('/api/demandes/') || req.url.startsWith('/api/demandes?')) return void demandes(req, res);
  if (req.url === '/api/profils' || req.url.startsWith('/api/profils/')) return void profils.handle(req, res);
  if ((req.method === 'GET' || req.method === 'HEAD') && !req.url.startsWith('/api/')) return serveStatic(req, res);
  if (req.method === 'GET' && req.url === '/api/sante') return send(res, 200, { ok: true });
  if (req.method === 'GET' && req.url === '/api/fonds') {
    backdrops().then(ids => send(res, 200, { ids }), e => { log(`fonds : ${e.message}`); send(res, 200, { ids: [] }); });
    return;
  }
  if (req.method !== 'POST' || req.url !== '/api/inscription') return send(res, 404, { error: 'Introuvable' });
  if (limited(ip)) return send(res, 429, { error: 'Trop d’essais. Réessaie dans un quart d’heure.' });
  let raw = '';
  req.on('data', (c) => { raw += c; if (raw.length > 4096) req.destroy(); });
  req.on('end', () => {
    let body;
    try { body = JSON.parse(raw || '{}'); } catch { return send(res, 400, { error: 'Requête invalide.' }); }
    serial(async () => {
      try {
        const [status, obj] = await register(body, ip);
        send(res, status, obj);
      } catch (e) {
        log(`ERREUR ${e.message}`);
        send(res, 500, { error: 'Le serveur n’a pas pu créer le compte. Réessaie plus tard.' });
      }
    });
  });
}).listen(PORT, () => log(`inscription Flexin à l’écoute sur ${PORT}`));
