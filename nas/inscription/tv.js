// Flexin — TV en direct par un ou plusieurs serveurs Xtream.
// Les admins (comptes Jellyfin administrateurs) ajoutent les serveurs : nom, adresse, mot de passe, réseau de sortie
// (la connexion de la maison, ou AirVPN par le proxy du conteneur Gluetun-AirVPN). Chaque utilisateur n'entre que
// son code utilisateur pour le ou les serveurs qu'il utilise. Adresses et mots de passe ne quittent jamais le NAS :
// listes, guide, logos et flux passent par ici, et les adresses envoyées aux appareils sont chiffrées.
// Données dans /data : tv.json (serveurs), tv-codes.json (codes de chaque compte), tv.secret (clé de chiffrement),
// vpn-proxy.json (adresse et identifiants du proxy AirVPN, hors dépôt).
const fs = require('fs');
const http = require('http');
const https = require('https');
const tls = require('tls');
const crypto = require('crypto');
const { Readable } = require('stream');
const zlib = require('zlib');

// Identifiant d'une chaîne pour les appareils : numéro du serveur × 10⁸ + numéro de la chaîne sur ce serveur
// (reste un entier 32 bits tant qu'il y a au plus 20 serveurs)
const PAS = 100_000_000;
const MAX_SERVEURS = 20;

module.exports = function tv({ DATA, JF, log, send, limited, profils }) {
  const CONF = `${DATA}/tv.json`;
  const CODES = `${DATA}/tv-codes.json`;
  const PROXY = `${DATA}/vpn-proxy.json`;
  const readJson = (f, d) => { try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch { return d; } };
  const writeJson = (f, v) => { fs.writeFileSync(f + '.tmp', JSON.stringify(v, null, 2), { mode: 0o600 }); fs.renameSync(f + '.tmp', f); };

  // Serveurs : {sources: [{id, num, nom, type: 'xtream'|'m3u', server, password, epg?, reseau: 'maison'|'vpn'|'mullvad', ouvert, direct?, userAgent?}]}
  // direct : l'appli Android lit les flux par sa propre connexion (le site passe toujours par le NAS)
  // - xtream : adresse + mot de passe réglés par les admins, chaque compte entre son code utilisateur ;
  // - m3u : un lien de liste M3U (ex. iptv-org) pour tous, sans code ; guide XMLTV facultatif.
  // (l'ancien format à un seul serveur {server, password, ouvert} devient le serveur n° 1)
  function conf() {
    const c = readJson(CONF, {});
    if (Array.isArray(c.sources)) return c;
    if (c.server) return { sources: [{ id: 's1', num: 1, nom: 'TV', server: c.server, password: c.password || '', reseau: 'maison', ouvert: !!c.ouvert, userAgent: c.userAgent }] };
    return { sources: [] };
  }
  const sources = () => conf().sources;
  const source = (id) => sources().find(s => s.id === id);
  const sourceNum = (n) => sources().find(s => s.num === n);
  // Codes : {jellyfinUserId: {name, admin, sources: {idServeur: {code, at}}}}
  function codes() {
    const all = readJson(CODES, {});
    for (const e of Object.values(all)) {
      if (e.code && !e.sources) { e.sources = { [sources()[0]?.id || 's1']: { code: e.code, at: e.at } }; delete e.code; }
      e.sources = e.sources || {};
    }
    return all;
  }
  // Réseaux de sortie vers les serveurs TV : la Livebox en direct, ou un proxy HTTP de Gluetun (AirVPN, Mullvad)
  const RESEAUX = { maison: 'Livebox', vpn: 'AirVPN', mullvad: 'Mullvad' };
  const PROXIES = { vpn: PROXY, mullvad: `${DATA}/mullvad-proxy.json` };
  const proxyConf = (reseau = 'vpn') => PROXIES[reseau] ? readJson(PROXIES[reseau], null) : null;
  const nomReseau = (src) => RESEAUX[src.reseau] || 'Livebox';
  // Pauses imposées par les serveurs, gardées sur le disque : un redémarrage de Flexin ne relance pas de demandes
  const PAUSES = `${DATA}/tv-pauses.json`;
  const CACHE = `${DATA}/tv-cache`;

  // --- Chiffrement des adresses (AES-256-GCM) : l'appareil ne peut ni les lire ni en fabriquer ---
  const KEY = (() => {
    const f = `${DATA}/tv.secret`;
    if (!fs.existsSync(f)) fs.writeFileSync(f, crypto.randomBytes(32).toString('hex'), { mode: 0o600 });
    return Buffer.from(fs.readFileSync(f, 'utf8').trim(), 'hex');
  })();
  function seal(obj) {
    const iv = crypto.randomBytes(12);
    const c = crypto.createCipheriv('aes-256-gcm', KEY, iv);
    const ct = Buffer.concat([c.update(JSON.stringify(obj)), c.final()]);
    return Buffer.concat([iv, c.getAuthTag(), ct]).toString('base64url');
  }
  function open(tok) {
    try {
      const b = Buffer.from(tok, 'base64url');
      const d = crypto.createDecipheriv('aes-256-gcm', KEY, b.subarray(0, 12));
      d.setAuthTag(b.subarray(12, 28));
      return JSON.parse(Buffer.concat([d.update(b.subarray(28)), d.final()]).toString());
    } catch { return null; }
  }

  // Comptes qui ont aussi la TV en direct sur le site (mêmes admins que le Dashboard, voir admin.js)
  const accesTv = require('./tv-acces')(DATA);
  const ADMINS_WEB = (process.env.ADMINS || '').split(',');
  const depuisWeb = (req) => /Client="Flexin Web"/.test(String(req.headers['authorization'] || req.headers['x-emby-authorization'] || ''));

  // --- Qui appelle : le jeton Jellyfin de l'appli, vérifié auprès de Jellyfin (gardé 5 min) ---
  const whoCache = new Map();
  async function who(req) {
    const a = String(req.headers['authorization'] || req.headers['x-emby-authorization'] || '');
    const token = (/Token="([^"]+)"/.exec(a) || [])[1] || req.headers['x-emby-token'];
    if (!token || !/^[A-Za-z0-9]{16,64}$/.test(token)) return null;
    const hit = whoCache.get(token);
    if (hit && Date.now() - hit.at < 300_000) return hit.user;
    const r = await fetch(`${JF}/Users/Me`, { headers: { Authorization: `MediaBrowser Token="${token}"`, Accept: 'application/json' } });
    const user = r.ok ? await r.json().then(u => ({ id: u.Id, name: u.Name, admin: !!u.Policy?.IsAdministrator })) : null;
    if (whoCache.size > 500) whoCache.clear();
    // Profils : un profil adulte a les accès TV de son compte, un profil enfant n'a pas la TV en direct
    const ident = user && profils ? profils.identiteTv(user) : user;
    whoCache.set(token, { at: Date.now(), user: ident });
    return ident;
  }

  // --- Réseau : directement (connexion de la maison) ou par le proxy AirVPN ---
  // Flexin s'annonce sous son vrai nom. (Se faire passer pour VLC était suspect : le vrai VLC n'appelle jamais
  // player_api.php, et les anti-abus Xtream refusent alors toutes les demandes.) Réglable par serveur : « userAgent ».
  const entetes = (src) => ({ 'User-Agent': src.userAgent || 'Flexin/1.0 (Xtream; +https://flexin.example.com)', Accept: 'application/json, */*' });

  // Requête GET par le proxy HTTP d'un Gluetun (AirVPN ou Mullvad ; http : adresse complète ; https : tunnel CONNECT),
  // redirections suivies. Renvoie une Response comme fetch, avec finalUrl (adresse après redirection).
  function viaProxy(url, { headers, signal, reseau = 'vpn' }, redirects = 0) {
    const px = proxyConf(reseau);
    if (!px?.url) return Promise.reject(Object.assign(new Error(`serveur TV : réseau ${RESEAUX[reseau]} pas configuré`), { status: 502 }));
    const P = new URL(px.url);
    const auth = 'Basic ' + Buffer.from(`${px.user}:${px.password}`).toString('base64');
    return new Promise((resolve, reject) => {
      const u = new URL(url);
      let req;
      const done = (res) => {
        if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location && redirects < 5) {
          res.resume();
          return resolve(viaProxy(new URL(res.headers.location, url).href, { headers, signal, reseau }, redirects + 1));
        }
        const h = new Headers();
        for (const [k, v] of Object.entries(res.headers)) if (v != null) h.set(k, Array.isArray(v) ? v.join(', ') : String(v));
        const resp = new Response([204, 304].includes(res.statusCode) ? null : Readable.toWeb(res), { status: res.statusCode, headers: h });
        resolve(Object.assign(resp, { finalUrl: url }));
      };
      if (u.protocol === 'http:') {
        req = http.request({ host: P.hostname, port: P.port || 80, method: 'GET', path: url, headers: { ...headers, Host: u.host, 'Proxy-Authorization': auth } }, done);
      } else {
        const cible = `${u.hostname}:${u.port || 443}`;
        req = http.request({ host: P.hostname, port: P.port || 80, method: 'CONNECT', path: cible, headers: { Host: cible, 'Proxy-Authorization': auth } });
        req.on('connect', (res, socket) => {
          if (res.statusCode !== 200) { socket.destroy(); return reject(Object.assign(new Error(`serveur TV : proxy ${RESEAUX[reseau]} ${res.statusCode}`), { status: 502 })); }
          const r2 = https.request({
            host: u.hostname, port: u.port || 443, path: u.pathname + u.search, method: 'GET', headers: { ...headers, Host: u.host },
            createConnection: () => tls.connect({ socket, servername: u.hostname }),
          }, done);
          r2.on('error', reject);
          if (signal) signal.addEventListener('abort', () => r2.destroy(signal.reason), { once: true });
          r2.end();
        });
      }
      req.on('error', reject);
      if (signal) {
        if (signal.aborted) return reject(signal.reason);
        signal.addEventListener('abort', () => req.destroy(signal.reason), { once: true });
      }
      req.end();
    });
  }
  function net(src, url, { timeout, signal, headers } = {}) {
    const sigs = [signal, timeout ? AbortSignal.timeout(timeout) : null].filter(Boolean);
    const sig = sigs.length > 1 ? AbortSignal.any(sigs) : sigs[0];
    const h = { ...entetes(src), ...(headers || {}) };
    if (PROXIES[src.reseau]) return viaProxy(url, { headers: h, signal: sig, reseau: src.reseau });
    return fetch(url, { headers: h, signal: sig }).then(r => Object.assign(r, { finalUrl: r.url }));
  }
  const isM3u = (src) => src.type === 'm3u';

  // --- Appels aux serveurs Xtream ---
  // Les serveurs Xtream bloquent vite les rafales (HTTP 429) : par serveur, une seule demande à la fois, espacées
  // d'une demi-seconde, et plus aucune pendant la pause demandée après un 429.
  const etats = new Map();
  const st = (src) => {
    if (!etats.has(src.id)) {
      const p = readJson(PAUSES, {})[src.id] || {};
      etats.set(src.id, { file: Promise.resolve(), derniere: 0, pauseJusqua: p.jusqua || 0, niveau: p.niveau || 0, retryAfter: null, dernierManuel: 0, dernierTest: 0, epg: lireCache(src, 'epg'), refus: [] });
    }
    return etats.get(src.id);
  };
  const garderPause = (src) => {
    const all = readJson(PAUSES, {}); const s = st(src);
    all[src.id] = { jusqua: s.pauseJusqua, niveau: s.niveau };
    writeJson(PAUSES, all);
  };
  // Caches gardés sur le disque (liste des chaînes, guide) : relus au démarrage au lieu de redemander au serveur
  function lireCache(src, nom) {
    const c = readJson(`${CACHE}/${src.id}-${nom}.json`, null);
    if (!c) return null;
    if (nom === 'epg') return { ...c, parChaine: new Map(c.parChaine) };
    const out = { ...c, epgIds: new Map(c.epgIds || []), flux: c.flux ? new Map(c.flux) : undefined, logos: new Map(c.logos || []) };
    // Ancien cache (logos à adresse chiffrée) : converti une fois, sans redemander la liste au serveur TV
    if (!c.logos) {
      for (const ch of out.data?.chaines || []) {
        const t = ch.logo?.startsWith('/api/tv/logo/') ? open(ch.logo.slice(13)) : null;
        ch.logo = t?.u ? avecLogo(src, out.logos, ch.id, t.u) : null;
      }
      ecrireCache(src, nom, out);
    }
    return out;
  }
  function ecrireCache(src, nom, v) {
    try {
      fs.mkdirSync(CACHE, { recursive: true });
      const out = nom === 'epg' ? { ...v, parChaine: [...v.parChaine] } : { ...v, epgIds: [...(v.epgIds || [])], flux: v.flux ? [...v.flux] : undefined, logos: [...(v.logos || [])] };
      // Écrit sans mise en forme : ces fichiers font des dizaines de Mo sur les gros serveurs
      const f = `${CACHE}/${src.id}-${nom}.json`;
      fs.writeFileSync(f + '.tmp', JSON.stringify(out), { mode: 0o600 }); fs.renameSync(f + '.tmp', f);
    } catch (e) { log(`TV : cache non écrit (${e.message})`); }
  }
  const trop = () => Object.assign(new Error('serveur TV : trop de demandes'), { status: 429 });
  function enFile(src, fn) {
    const s = st(src);
    const run = s.file.then(async () => {
      if (Date.now() < s.pauseJusqua) throw trop();
      const attente = s.derniere + 500 - Date.now();
      if (attente > 0) await new Promise(r => setTimeout(r, attente));
      try { return await fn(); } finally { s.derniere = Date.now(); }
    });
    s.file = run.catch(() => {});
    return run;
  }
  async function upstream(src, url, timeout = 15_000) {
    const r = await net(src, url, { timeout });
    if (r.status === 429) {
      const s = st(src);
      const sec = Number(r.headers.get('retry-after'));
      s.retryAfter = r.headers.get('retry-after');
      // Pause demandée par le serveur, sinon de plus en plus longue : 30 min, 2 h, 6 h, puis 24 h
      s.niveau = Math.min((s.niveau || 0) + 1, 4);
      const defaut = [30, 120, 360, 1440][s.niveau - 1] * 60;
      s.pauseJusqua = Date.now() + (sec > 0 && sec < 86400 ? Math.max(sec, 60) : defaut) * 1000;
      garderPause(src);
      // Ce que le serveur dit de son blocage (durée, message), sans l'adresse ni les identifiants
      const t = (await r.text().catch(() => '')).replace(/\s+/g, ' ').slice(0, 160);
      log(`TV « ${src.nom} » : 429 du serveur (réseau ${src.reseau}), Retry-After=${r.headers.get('retry-after') ?? 'absent'}, réponse « ${t} »`);
      throw trop();
    }
    if (!r.ok) throw Object.assign(new Error(`serveur TV : HTTP ${r.status}`), { status: 502 });
    const s = st(src);
    if (s.niveau) { s.niveau = 0; s.pauseJusqua = 0; garderPause(src); }
    return r;
  }
  // Identifiants Xtream : identifiant (le « code utilisateur ») + son mot de passe ; si l'admin a réglé un mot de
  // passe commun, les comptes n'entrent que l'identifiant. essais : mot de passe en cours de vérification.
  const essais = new Map();
  function motDePasse(src, code) {
    const k = `${src.id}:${code}`;
    if (essais.has(k)) return essais.get(k);
    for (const e of Object.values(codes())) { const x = e.sources[src.id]; if (x && x.code === code && x.password) return x.password; }
    return src.password || '';
  }
  const apiUrl = (src, code, params = {}, page = 'player_api.php') =>
    `${src.server}/${page}?${new URLSearchParams({ username: code, password: motDePasse(src, code), ...params })}`;
  const xtream = (src, code, params) => enFile(src, async () => (await upstream(src, apiUrl(src, code, params))).json());
  const streamUrl = (src, code, id) => `${src.server}/live/${encodeURIComponent(code)}/${encodeURIComponent(motDePasse(src, code))}/${id}.m3u8`;

  // Infos mises à jour toutes les 24 h (ou à la demande) : liste par serveur et par code (l'ancienne resservie si
  // le serveur refuse), guide XMLTV en une seule demande par serveur
  const JOUR = 24 * 3600_000;
  const listCache = new Map(); // `${idServeur}:${code}` → {at, data, epgIds}
  // Logos : adresse courte signée (serveur.chaîne.signature) ; l'adresse d'origine reste sur le NAS (entry.logos).
  // Les anciennes adresses chiffrées (≈ 200 caractères par chaîne) gonflaient la liste de 51 000 chaînes à 12 Mo.
  const signe = (t) => crypto.createHmac('sha256', KEY).update('logo:' + t).digest('base64url').slice(0, 12);
  const logoPath = (src, id) => `/api/tv/logo/${src.id}.${id}.${signe(`${src.id}.${id}`)}`;
  function avecLogo(src, logos, id, u) {
    if (!/^https?:\/\//i.test(u || '')) return null;
    logos.set(id, u);
    return logoPath(src, id);
  }

  // Liste M3U : #EXTINF:-1 tvg-id="…" tvg-logo="…" group-title="…",Nom puis l'adresse du flux ; options VLC
  // (#EXTVLCOPT:http-user-agent / http-referrer) gardées pour la lecture. Identifiant stable : empreinte de
  // tvg-id + adresse (les favoris survivent aux mises à jour de la liste).
  function parseM3u(text) {
    const attr = (l, n) => (new RegExp(`${n}="([^"]*)"`, 'i').exec(l) || [])[1] || '';
    const head = text.split(/\r?\n/, 1)[0] || '';
    const out = { epgUrl: attr(head, 'x-tvg-url') || attr(head, 'url-tvg'), items: [] };
    let cur = null;
    for (const raw of text.split(/\r?\n/)) {
      const l = raw.trim();
      if (!l) continue;
      if (l.startsWith('#EXTINF')) cur = { tvgId: attr(l, 'tvg-id'), logo: attr(l, 'tvg-logo'), group: attr(l, 'group-title') || 'Autres', name: l.slice(l.lastIndexOf(',') + 1).trim(), headers: {} };
      else if (l.startsWith('#EXTVLCOPT:') && cur) {
        const [k, ...v] = l.slice(11).split('=');
        if (/^http-user-agent$/i.test(k)) cur.headers['User-Agent'] = v.join('=');
        if (/^http-referr?er$/i.test(k)) cur.headers['Referer'] = v.join('=');
      } else if (!l.startsWith('#') && cur) {
        if (/^https?:\/\//i.test(l)) out.items.push({ ...cur, url: l });
        cur = null;
      }
    }
    return out;
  }
  // Catégories des listes iptv-org (en anglais, parfois plusieurs : « General;News ») traduites en français
  const GROUPES_FR = { general: 'Généralistes', news: 'Infos', music: 'Musique', movies: 'Films', entertainment: 'Divertissement',
    undefined: 'Autres', series: 'Séries', kids: 'Enfants', sports: 'Sport', documentary: 'Documentaires', lifestyle: 'Art de vivre',
    comedy: 'Humour', cooking: 'Cuisine', culture: 'Culture', religious: 'Religion', shop: 'Achats', travel: 'Voyage',
    business: 'Économie', education: 'Éducation', classic: 'Classiques', animation: 'Animation', science: 'Sciences',
    weather: 'Météo', family: 'Famille', outdoor: 'Plein air', auto: 'Auto', legislative: 'Parlement', relax: 'Détente', public: 'Service public' };
  // Une seule catégorie par chaîne (la première) : les combinaisons créaient une foule de petits onglets
  const groupeFr = (g) => { const x = (g.split(';').map(y => y.trim()).find(Boolean) || ''); return GROUPES_FR[x.toLowerCase()] || x || 'Autres'; };
  const empreinte = (s) => parseInt(crypto.createHash('sha1').update(s).digest('hex').slice(0, 8), 16) % PAS;
  // --- Services gratuits financés par la pub (Pluto TV, Samsung TV Plus) ---
  // Ils ne publient pas de liste M3U : « fast:pluto », ou « fast:samsung » à la place du lien.
  // La liste des chaînes françaises vient des fichiers tenus par i.mjh.nz (Matt Huisman), le guide aussi ;
  // les flux sont ceux des services (Pluto : son serveur ; Samsung : redirection jmp2.uk vers le sien).
  const FAST = {
    pluto: { dossier: 'PlutoTV', flux: (id, dev) => `https://service-stitcher.clusters.pluto.tv/stitch/hls/channel/${id}/master.m3u8?appName=web&appVersion=unknown&clientTime=0&deviceDNT=0&deviceId=${dev}&deviceMake=Chrome&deviceModel=web&deviceType=web&deviceVersion=unknown&includeExtendedEvents=false&sid=${dev}&serverSideAds=true` },
    samsung: { dossier: 'SamsungTVPlus', flux: (id) => `https://jmp2.uk/stvp-${id}` },
  };
  const fastDe = (src) => FAST[(/^fast:([a-z]+)$/i.exec(src.server || '') || [])[1]?.toLowerCase()];
  async function m3uFast(src, f) {
    const buf = Buffer.from(await (await upstream(src, `https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/${f.dossier}/.channels.json.gz`, 60_000)).arrayBuffer());
    const j = JSON.parse((buf[0] === 0x1f && buf[1] === 0x8b ? zlib.gunzipSync(buf) : buf).toString('utf8'));
    const ch = j.regions?.fr?.channels || Object.fromEntries(Object.entries(j.channels || {}).filter(([, c]) => (c.regions || []).includes('fr')));
    // Identifiant d'appareil fixe par serveur : les adresses (donc les identifiants des chaînes et les favoris) restent stables
    const dev = crypto.createHash('sha1').update('flexin:' + src.id).digest('hex').slice(0, 32).replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-');
    const propre = (x) => String(x || '').replace(/[",\r\n]/g, ' ').trim();
    const l = [`#EXTM3U x-tvg-url="https://i.mjh.nz/${f.dossier}/fr.xml.gz"`];
    for (const [id, c] of Object.entries(ch).sort(([, a], [, b]) => (a.chno ?? 1e9) - (b.chno ?? 1e9)))
      l.push(`#EXTINF:-1 tvg-id="${propre(id)}" tvg-logo="${propre(c.logo)}" group-title="${propre(c.group) || 'Chaînes'}",${propre(c.name)}`, f.flux(id, dev));
    return l.join('\n');
  }

  // --- Ordre des chaînes : la TNT d'abord, dans l'ordre des numéros (numérotation du 6 juin 2025) ---
  const TNT = { tf1: 1, france2: 2, france3: 3, france4: 4, france5: 5, m6: 6, arte: 7, lcp: 8, lcppublicsenat: 8, publicsenat: 8,
    lcpassembleenationale: 8, w9: 9, tmc: 10, tfx: 11, gulli: 12, bfmtv: 13, cnews: 14, lci: 15, franceinfo: 16, cstar: 17, t18: 18,
    novo19: 19, tf1seriesfilms: 20, lequipe: 21, lachainelequipe: 21, '6ter': 22, rmcstory: 23, rmcdecouverte: 24, rmclife: 25, cherie25: 25 };
  // Nom affiché sans « (1080p) », « [Geo-blocked] »… ; clé : nom réduit (sans accents, HD/SD, « (France) »)
  const nomPropre = (n) => n.replace(/\s*\(\d{3,4}[pi]\)|\s*\[[^\]]*\]/gi, '').replace(/\s+/g, ' ').trim() || n;
  const cleNom = (n) => nomPropre(n).normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase()
    .replace(/\((france|fr)\)/g, '').replace(/\b(hd|sd|fhd|uhd|4k|fr)\b/g, '').replace(/[^a-z0-9]/g, '');
  const NOMS_TNT = [, 'TF1', 'France 2', 'France 3', 'France 4', 'France 5', 'M6', 'Arte', 'LCP', 'W9', 'TMC', 'TFX', 'Gulli', 'BFMTV',
    'CNews', 'LCI', 'franceinfo', 'CStar', 'T18', 'Novo19', 'TF1 Séries Films', "L'Équipe", '6ter', 'RMC Story', 'RMC Découverte', 'RMC Life'];
  const qualiteNom = (n) => Number((/\((\d{3,4})[pi]\)/i.exec(n) || [])[1]) || 0;

  // Test des flux (une fois par jour, en arrière-plan, après chaque mise à jour de la liste) : les chaînes qui ne
  // répondent pas sont masquées et, quand une chaîne existe en plusieurs versions, seule la meilleure qui marche
  // reste (1080p d'abord). La hauteur d'image vient de la liste de lecture (RESOLUTION=…), sinon du nom.
  async function sondeFlux(src, it) {
    try {
      const r = await net(src, it.url, { timeout: 10_000, headers: { Accept: '*/*', ...it.headers } });
      if (!r.ok) { r.body?.cancel().catch(() => {}); return [false, 0]; }
      const rd = r.body.getReader(); let buf = Buffer.alloc(0);
      while (buf.length < 65536) { const { done, value } = await rd.read(); if (done) break; buf = Buffer.concat([buf, value]); }
      rd.cancel().catch(() => {});
      const t = buf.toString('latin1');
      if (t.trimStart().startsWith('#EXTM3U')) {
        if (!/#EXT-X-STREAM-INF|#EXTINF|#EXT-X-TARGETDURATION/.test(t)) return [false, 0];
        const h = [...t.matchAll(/RESOLUTION=\d+x(\d+)/g)].map(m => +m[1]);
        return [true, h.length ? Math.max(...h) : 0];
      }
      if (/m3u8/i.test(it.url) || /^\s*</.test(t)) return [false, 0]; // page d'erreur à la place du flux
      return [true, 0];
    } catch { return [false, 0]; }
  }
  async function sonderTout(src, items) {
    const out = new Array(items.length); let n = 0;
    const tache = async () => { while (n < items.length) { const k = n++; out[k] = await sondeFlux(src, items[k]); } };
    await Promise.all(Array.from({ length: 12 }, tache));
    return new Map(items.map((it, k) => [it.url, out[k]]));
  }

  // Liste rangée : catégorie « TNT » en tête (par numéro), puis les autres catégories ; doublons écartés
  function rangerM3u(src, items, sondes, epgUrl) {
    // Test raté presque partout (réseau coupé ?) : on ne masque rien
    const fiable = sondes && [...sondes.values()].filter(x => x[0]).length >= sondes.size * 0.3;
    const etat = (it) => (fiable && sondes.get(it.url)) || [true, 0];
    const vus = items.map((it, rang) => {
      const [ok, h] = etat(it);
      const cle = cleNom(it.name);
      return { ...it, rang, ok, q: h || qualiteNom(it.name), cle, tnt: TNT[cle] || 0, group: TNT[cle] ? 'TNT' : groupeFr(it.group) };
    }).filter(x => x.ok);
    // Plusieurs versions d'une même chaîne : la meilleure qualité seulement (toutes celles à égalité restent)
    const meilleure = new Map();
    for (const x of vus) meilleure.set(x.cle, Math.max(meilleure.get(x.cle) || 0, Math.min(x.q, 1080)));
    const gardes = vus.filter(x => Math.min(x.q, 1080) >= meilleure.get(x.cle))
      .sort((a, b) => (a.tnt || 1e3) - (b.tnt || 1e3) || (a.tnt ? b.q - a.q : 0) || a.rang - b.rang)
      .filter((x, k, l) => !x.tnt || l[k - 1]?.tnt !== x.tnt); // une seule version par chaîne de la TNT
    const groupes = [...new Set(gardes.map(i => i.group))].sort((x, y) => (y === 'TNT') - (x === 'TNT') || (x === 'Autres') - (y === 'Autres') || x.localeCompare(y, 'fr'));
    const epgIds = new Map(), flux = new Map(), logos = new Map();
    const chaines = [];
    let suite = 30;
    for (const i of gardes) {
      let id = empreinte((i.tvgId || '') + '|' + i.url);
      while (flux.has(id)) id = (id + 1) % PAS;
      flux.set(id, { url: i.url, headers: i.headers });
      if (i.tvgId) epgIds.set(id, i.tvgId);
      chaines.push({ id, num: i.tnt || suite++, name: NOMS_TNT[i.tnt] || nomPropre(i.name), logo: avecLogo(src, logos, id, i.logo), cat: String(groupes.indexOf(i.group)), ...(i.q ? { q: i.q } : {}) });
    }
    return { at: Date.now(), data: { categories: groupes.map((g, n) => ({ id: String(n), name: g })), chaines }, epgIds, flux, logos, epgUrl,
      sondes: sondes ? [...sondes] : undefined, sondeAt: sondes ? Date.now() : undefined };
  }
  const sondesEnCours = new Set();
  async function channelsM3u(src, force) {
    const k = `${src.id}:m3u`;
    if (!listCache.has(k)) { const c = lireCache(src, 'liste'); if (c) listCache.set(k, c); }
    const hit = listCache.get(k);
    if (!force && hit && Date.now() - hit.at < JOUR) return hit;
    try {
      const f = fastDe(src);
      const text = await enFile(src, async () => f ? m3uFast(src, f) : (await upstream(src, src.server, 60_000)).text());
      if (!text.trimStart().startsWith('#EXTM3U')) throw Object.assign(new Error('serveur TV : ce lien n’est pas une liste M3U'), { status: 502 });
      const { epgUrl, items } = parseM3u(text);
      // Résultats du dernier test gardés en attendant le prochain (les nouvelles chaînes passent pour bonnes)
      const avant = hit?.sondes ? new Map(hit.sondes) : null;
      const entry = rangerM3u(src, items, avant, epgUrl);
      if (avant) { entry.sondes = hit.sondes; entry.sondeAt = hit.sondeAt; }
      listCache.set(k, entry);
      ecrireCache(src, 'liste', entry);
      if (!sondesEnCours.has(src.id)) {
        sondesEnCours.add(src.id);
        sonderTout(src, items).then((sondes) => {
          const e = rangerM3u(src, items, sondes, epgUrl);
          listCache.set(k, e);
          ecrireCache(src, 'liste', e);
          const ok = [...sondes.values()].filter(x => x[0]).length;
          log(`TV « ${src.nom} » : flux testés, ${ok}/${items.length} répondent, ${e.data.chaines.length} chaînes gardées`);
        }).catch(e => log(`TV « ${src.nom} » : test des flux raté (${e.message})`)).finally(() => sondesEnCours.delete(src.id));
      }
      return entry;
    } catch (e) {
      if (hit) return hit;
      throw e;
    }
  }

  async function channels(src, code, force = false) {
    if (isM3u(src)) return channelsM3u(src, force);
    const k = `${src.id}:${code}`;
    if (!listCache.has(k)) { const c = lireCache(src, 'liste'); if (c && c.code === code) listCache.set(k, c); }
    const hit = listCache.get(k);
    if (!force && hit && Date.now() - hit.at < JOUR) return hit;
    try {
      const cats = await xtream(src, code, { action: 'get_live_categories' });
      const streams = await xtream(src, code, { action: 'get_live_streams' });
      const epgIds = new Map(), logos = new Map(), vus = new Set();
      const data = {
        categories: (Array.isArray(cats) ? cats : []).map(c => ({ id: String(c.category_id), name: String(c.category_name || '') })),
        chaines: (Array.isArray(streams) ? streams : []).map(s => {
          const id = Number(s.stream_id);
          if (s.epg_channel_id) epgIds.set(id, String(s.epg_channel_id));
          return { id, num: Number(s.num) || null, name: String(s.name || ''), logo: avecLogo(src, logos, id, s.stream_icon), cat: s.category_id != null ? String(s.category_id) : null };
        // Une chaîne rangée dans plusieurs catégories revient plusieurs fois : une seule fois dans la liste
        // (des identifiants en double faisaient planter la liste des chaînes de l'appli)
        }).filter(s => Number.isInteger(s.id) && s.id >= 0 && s.id < PAS && !vus.has(s.id) && vus.add(s.id)),
      };
      const entry = { at: Date.now(), data, epgIds, logos, code };
      listCache.set(k, entry);
      ecrireCache(src, 'liste', entry);
      return entry;
    } catch (e) {
      if (hit) return hit;
      throw e;
    }
  }

  const xmlText = (s) => s.replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n))).replace(/&amp;/g, '&').trim();
  // « 20261208210000 +0100 » → millisecondes
  function xmlDate(s) {
    const m = /^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})\s*([+-]\d{4})?/.exec(s || '');
    if (!m) return NaN;
    const off = m[7] ? (m[7][0] === '-' ? -1 : 1) * (Number(m[7].slice(1, 3)) * 60 + Number(m[7].slice(3))) : 0;
    return Date.UTC(+m[1], m[2] - 1, +m[3], +m[4], +m[5], +m[6]) - off * 60_000;
  }
  // Guide commun à tous : demandé avec le code d'un admin sur ce serveur, puis servi à tous les comptes
  const adminCode = (src) => Object.values(codes()).find(e => e.admin && e.sources[src.id])?.sources[src.id].code;
  // Code utilisé pour la liste et le guide d'un serveur : celui d'un admin (un admin), partagé avec tous ;
  // sans code admin sur ce serveur, celui du compte qui demande. Les autres comptes n'interrogent le serveur que
  // pour vérifier leur code (une fois) et pour regarder une chaîne.
  const codeListe = (src, codeCompte) => adminCode(src) || codeCompte;
  async function epg(src, force = false) {
    const s = st(src);
    const avant = s.epg;
    let url;
    if (isM3u(src)) url = src.epg || (await channelsM3u(src).catch(() => null))?.epgUrl;
    else { const code = adminCode(src); if (code) url = apiUrl(src, code, {}, 'xmltv.php'); }
    if (!url) return new Map(); // pas de guide (Xtream : aucun admin n'a de code ; M3U : pas de lien de guide)
    if (!force && avant && Date.now() - avant.at < (avant.ok ? JOUR : 900_000)) return avant.parChaine;
    const parChaine = new Map();
    let ok = false;
    try {
      // Guide XMLTV, éventuellement compressé (.gz)
      const xml = await enFile(src, async () => {
        const buf = Buffer.from(await (await upstream(src, url, 120_000)).arrayBuffer());
        return (buf[0] === 0x1f && buf[1] === 0x8b ? zlib.gunzipSync(buf) : buf).toString('utf8');
      });
      const now = Date.now(), max = now + JOUR + 6 * 3600_000; // de quoi tenir jusqu'à la prochaine mise à jour
      for (const m of xml.matchAll(/<programme\b([^>]*)>([\s\S]*?)<\/programme>/g)) {
        const a = m[1];
        const ch = (/channel="([^"]*)"/.exec(a) || [])[1];
        const debut = xmlDate((/start="([^"]*)"/.exec(a) || [])[1]);
        const fin = xmlDate((/stop="([^"]*)"/.exec(a) || [])[1]);
        if (!ch || !(fin > now) || debut > max) continue;
        const titre = xmlText((/<title[^>]*>([\s\S]*?)<\/title>/.exec(m[2]) || [])[1] || '');
        const desc = xmlText((/<desc[^>]*>([\s\S]*?)<\/desc>/.exec(m[2]) || [])[1] || '').slice(0, 400);
        if (!titre) continue;
        const k = xmlText(ch);
        if (!parChaine.has(k)) parChaine.set(k, []);
        parChaine.get(k).push({ titre, desc, debut, fin });
      }
      for (const l of parChaine.values()) l.sort((x, y) => x.debut - y.debut).splice(60);
      ok = true;
    } catch (e) { log(`TV « ${src.nom} » : guide indisponible (${e.message})`); }
    // Échec : on garde l'ancien guide (et sa date) et on réessaiera dans 15 min
    s.epg = ok ? { at: Date.now(), ok, parChaine, majAt: Date.now() } : { at: Date.now(), ok, parChaine: avant?.parChaine || parChaine, majAt: avant?.majAt || null };
    if (ok) ecrireCache(src, 'epg', s.epg);
    return s.epg.parChaine;
  }

  // --- Ce que voit un compte : serveurs visibles et ses codes ---
  const visibleSource = (src, user) => !!src.server && (src.ouvert || user.admin);
  // actif : le compte peut voir ses chaînes (Xtream : il a un code ; M3U : toujours)
  function mesServeurs(user) {
    const mine = codes()[user.id]?.sources || {};
    return sources().filter(s => visibleSource(s, user)).map(src => {
      const code = isM3u(src) ? null : mine[src.id]?.code || null;
      return { src, code, actif: isM3u(src) || !!code };
    });
  }

  // Liste fusionnée de tous les serveurs où le compte a un code. Les identifiants et catégories sont préfixés par
  // le numéro du serveur ; avec plusieurs serveurs, le nom du serveur précède celui de la catégorie.
  // Listes fusionnées déjà construites (une par combinaison de serveurs et de versions de liste) : avec 50 000
  // chaînes, la reconstruire et la réécrire en JSON à chaque ouverture coûtait de la mémoire et du temps
  const memoListes = new Map();
  async function listeFusionnee(user, force = false) {
    const mine = mesServeurs(user).filter(x => x.actif);
    const plusieurs = mine.length > 1;
    const lus = [], erreurs = [];
    for (const { src, code } of mine) {
      try { lus.push({ src, entry: await channels(src, codeListe(src, code), force) }); }
      catch (e) { erreurs.push({ nom: src.nom, message: e.status === 429 ? 'le serveur limite les demandes' : 'le serveur ne répond pas' }); }
    }
    const cle = JSON.stringify([plusieurs, erreurs, lus.map(({ src, entry }) => [src.id, src.num, src.nom, entry.at, st(src).epg?.majAt])]);
    const deja = memoListes.get(cle);
    if (deja) return deja;
    const out = { categories: [], chaines: [], serveurs: [], erreurs, maj: null, guideMaj: null };
    for (const { src, entry: { at, data } } of lus) {
      {
        out.serveurs.push({ num: src.num, nom: src.nom });
        out.categories.push(...data.categories.map(c => ({ id: `${src.num}:${c.id}`, name: plusieurs ? `${src.nom} · ${c.name}` : c.name })));
        out.chaines.push(...data.chaines.map(c => ({ ...c, id: src.num * PAS + c.id, cat: c.cat != null ? `${src.num}:${c.cat}` : null, src: src.num })));
        out.maj = out.maj == null ? at : Math.min(out.maj, at);
        const g = st(src).epg?.majAt;
        if (g) out.guideMaj = out.guideMaj == null ? g : Math.min(out.guideMaj, g);
      }
    }
    out.francais = francais(lus, out);
    // « Toutes » sur « Tous les serveurs » : d'abord les chaînes françaises gratuites dans l'ordre de la catégorie
    // « Français » (TNT en tête), puis les autres chaînes des listes gratuites, et les serveurs Xtream à la fin
    if (out.francais?.length) {
      const rang = new Map(out.francais.map((id, k) => [id, k]));
      const libres = new Set(lus.filter(({ src }) => isM3u(src)).map(({ src }) => src.num));
      const poids = (c) => rang.has(c.id) ? rang.get(c.id) : libres.has(c.src) ? rang.size : rang.size + 1;
      out.chaines = out.chaines.map((c, k) => [c, k, poids(c)]).sort((a, b) => a[2] - b[2] || a[1] - b[1]).map(([c]) => c);
    }
    if (mine.length && !out.serveurs.length) throw Object.assign(new Error(out.erreurs.map(e => e.message)[0] || 'indisponible'), { status: out.erreurs.some(e => /limite/.test(e.message)) ? 429 : 502 });
    if (memoListes.size >= 8) memoListes.clear();
    memoListes.set(cle, out);
    return out;
  }
  // Catégorie « Français » de « Tous les serveurs » : les chaînes des listes gratuites (M3U : iptv-org, Pluto TV,
  // Samsung TV Plus… ; jamais les serveurs Xtream) réunies et rangées comme sur une box : la TNT par numéro, puis
  // infos, sport, cinéma, séries, divertissement, jeunesse, découverte, musique et le reste, par ordre alphabétique.
  // Une chaîne présente sur plusieurs listes n'apparaît qu'une fois : la meilleure image, sinon la première liste.
  // Renvoie les identifiants dans l'ordre (les chaînes gardent leur catégorie d'origine).
  const RAYONS = [[/^(tnt)$/], [/g[ée]n[ée]ralist|100% fran|service public|parlement/], [/info|actualit|news|[ée]conomie/], [/sport/],
    [/cin[ée]ma|film/], [/s[ée]rie|crime|polic|binge/], [/divertissement|r[ée]alit|humour|com[ée]die|cultes|jeux/],
    [/enfant|jeunesse|kids|anim/], [/documentaire|science|voyage|cuisine|gastronomie|art de vivre|plein air|auto|culture|[ée]ducation|d[ée]couverte/],
    [/musique|music/]];
  const rayon = (nomCat) => { const n = nomCat.toLowerCase(); const k = RAYONS.findIndex(([r]) => r.test(n)); return k < 0 ? RAYONS.length : k; };
  function francais(lus, out) {
    const libres = new Set(lus.filter(({ src }) => isM3u(src)).map(({ src }) => src.num));
    if (!libres.size || lus.length < 2) return undefined;
    const nomCat = new Map(out.categories.map(c => [c.id, c.name.split(' · ').pop()]));
    const ordreSrc = new Map(lus.map(({ src }, k) => [src.num, k]));
    const meilleures = new Map(); // clé de la chaîne → chaîne gardée
    for (const c of out.chaines) {
      if (!libres.has(c.src)) continue;
      const tnt = nomCat.get(c.cat) === 'TNT' ? c.num : 0;
      const x = { c, tnt, r: tnt ? 0 : rayon(nomCat.get(c.cat) || ''), q: Math.min(c.q || 0, 1080), nom: c.name.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase() };
      const cle = tnt ? 'tnt' + tnt : cleNom(c.name);
      const avant = meilleures.get(cle);
      if (!avant || x.q > avant.q || (x.q === avant.q && ordreSrc.get(c.src) < ordreSrc.get(avant.c.src))) meilleures.set(cle, x);
    }
    return [...meilleures.values()].sort((a, b) => a.r - b.r || (a.tnt && b.tnt ? a.tnt - b.tnt : 0) || a.nom.localeCompare(b.nom, 'fr')).map(x => x.c.id);
  }
  // Envoi de la liste : JSON préparé une fois, compressé en gzip quand l'appareil l'accepte (12 Mo → ~1 Mo)
  const prepare = new WeakMap();
  function envoyerListe(req, res, l) {
    let pr = prepare.get(l);
    if (!pr) { const json = Buffer.from(JSON.stringify(l)); pr = { json, gz: zlib.gzipSync(json, { level: 6 }) }; prepare.set(l, pr); }
    const gzip = /\bgzip\b/.test(String(req.headers['accept-encoding'] || ''));
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', Vary: 'Accept-Encoding', ...(gzip ? { 'Content-Encoding': 'gzip' } : {}) });
    res.end(gzip ? pr.gz : pr.json);
  }

  async function guide(user, ids) {
    const mine = new Map(mesServeurs(user).filter(x => x.actif).map(x => [x.src.num, x]));
    const out = {};
    const parServeur = new Map();
    for (const id of ids) { const n = Math.floor(id / PAS); if (mine.has(n)) { if (!parServeur.has(n)) parServeur.set(n, []); parServeur.get(n).push(id); } }
    const now = Date.now();
    for (const [n, list] of parServeur) {
      const { src, code } = mine.get(n);
      const entry = await channels(src, codeListe(src, code)).catch(() => null);
      const epgIds = entry?.epgIds || new Map();
      const par = await epg(src).catch(() => new Map());
      for (const id of list) out[id] = (par.get(epgIds.get(id % PAS)) || []).filter(p => p.fin > now).slice(0, 4);
    }
    return out;
  }

  // Mise à jour automatique : vérifiée toutes les heures, faite quand les infos ont plus de 24 h
  // (pour chaque serveur : guide avec le code d'un admin, puis la liste de chaque code, une demande à la fois)
  async function miseAJour() {
    const all = Object.values(codes());
    for (const src of sources().filter(s => s.server)) {
      await epg(src).catch(() => {});
      // Une seule liste par serveur (M3U : le lien ; Xtream : code d'un admin, sinon le premier code enregistré)
      const code = isM3u(src) ? 'm3u' : codeListe(src, all.map(e => e.sources[src.id]?.code).find(Boolean));
      if (code) await channels(src, code).catch(() => {});
    }
  }
  setTimeout(miseAJour, 15_000);
  setInterval(miseAJour, 3600_000).unref();

  // Mise à jour à la demande (n'importe quel compte) : au plus une toutes les 10 minutes par serveur
  async function miseAJourManuelle(user) {
    const mine = mesServeurs(user).filter(x => x.actif);
    const prets = mine.filter(({ src }) => st(src).dernierManuel + 600_000 <= Date.now());
    if (!prets.length) {
      const reste = Math.min(...mine.map(({ src }) => st(src).dernierManuel + 600_000 - Date.now()));
      return { ok: false, error: `Mise à jour déjà faite il y a peu. Réessaie dans ${Math.max(1, Math.ceil(reste / 60_000))} min.` };
    }
    log(`TV : mise à jour demandée par ${user.name}`);
    for (const { src, code } of prets) {
      st(src).dernierManuel = Date.now();
      await channels(src, codeListe(src, code), true).catch(() => {});
      await epg(src, true).catch(() => {});
    }
    return { ok: true };
  }

  // Test de connexion (admins) : une seule demande, au plus une par minute et par serveur, avec un vrai code
  async function testConnexion(src, user) {
    const s = st(src);
    const attendre = (ms) => { const m = Math.ceil(ms / 60_000); return m >= 60 ? `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, '0')}` : `${m} min`; };
    if (PROXIES[src.reseau] && !proxyConf(src.reseau)) return { etat: 'erreur', message: `Le réseau ${nomReseau(src)} n’est pas configuré sur le NAS.` };
    if (Date.now() < s.pauseJusqua) return { etat: 'bloque', message: `Le serveur a demandé une pause : prochain essai possible dans ${attendre(s.pauseJusqua - Date.now())}.` };
    if (Date.now() - s.dernierTest < 60_000) return { etat: 'erreur', message: 'Un test vient d’être fait. Réessaie dans une minute.' };
    if (isM3u(src)) {
      s.dernierTest = Date.now();
      const reseau = nomReseau(src);
      try {
        const e = await channelsM3u(src, true);
        log(`TV « ${src.nom} » : test de la liste M3U par ${user.name} (${reseau}) : ${e.data.chaines.length} chaînes`);
        return { etat: 'ok', message: `Liste M3U lue : ${e.data.chaines.length} chaînes, ${e.data.categories.length} catégories. Réseau : ${reseau}.` };
      } catch (e) {
        return { etat: e.status === 429 ? 'bloque' : 'erreur', message: `Liste M3U illisible (${e.message.replace('serveur TV : ', '')}). Réseau : ${reseau}.` };
      }
    }
    const all = codes();
    const code = all[user.id]?.sources[src.id]?.code || Object.values(all).map(e => e.sources[src.id]?.code).find(Boolean);
    // Sans code enregistré, pas d'essai avec un faux compte : le serveur le compte comme un abus
    if (!code) return { etat: 'erreur', message: 'Enregistre d’abord un code utilisateur sur ce serveur : le test se fait avec un vrai compte.' };
    s.dernierTest = Date.now();
    const reseau = nomReseau(src);
    try {
      const r = await xtream(src, code);
      log(`TV « ${src.nom} » : test de connexion par ${user.name} (${reseau}) : serveur joignable`);
      const ok = Number(r?.user_info?.auth) === 1;
      return { etat: 'ok', message: (ok ? `Le serveur répond et le code est accepté${r.user_info.status ? ` (${r.user_info.status})` : ''}.` : 'Le serveur répond, mais le code enregistré est refusé.') + ` Réseau : ${reseau}.` };
    } catch (e) {
      log(`TV « ${src.nom} » : test de connexion par ${user.name} (${reseau}) : ${e.message}`);
      if (e.status === 429) {
        const sec = Number(s.retryAfter);
        return { etat: 'bloque', message: `Le serveur bloque (trop de demandes) par le réseau ${reseau}.` + (sec > 0 ? ` Il annonce une levée dans ${attendre(sec * 1000)}.` : ' Il ne dit pas pour combien de temps.') };
      }
      return { etat: 'erreur', message: e.name === 'TimeoutError' ? `Le serveur ne répond pas (délai dépassé, réseau ${reseau}).` : `Le serveur ne répond pas correctement (${e.message.replace('serveur TV : ', '')}).` };
    }
  }

  // --- Relais des flux HLS : listes réécrites, chaque morceau passe par ici (par le réseau du serveur) ---
  async function relayPlaylist(res, src, url, tok, headers) {
    const r = await net(src, url, { timeout: 15_000, headers });
    if (!r.ok) return send(res, 502, { error: 'Chaîne indisponible.' });
    const base = r.finalUrl || url; // après redirection éventuelle vers un autre serveur
    const text = await r.text();
    if (!text.startsWith('#EXTM3U')) return send(res, 502, { error: 'Chaîne indisponible.' });
    const wrap = (u) => {
      const abs = new URL(u, base).href;
      const x = headers && Object.keys(headers).length ? { u: abs, h: headers } : { u: abs };
      return /\.m3u8?($|\?)/i.test(new URL(abs).pathname) ? `/api/tv/hls/${tok}/p/${seal(x)}.m3u8` : `/api/tv/hls/${tok}/s/${seal(x)}.ts`;
    };
    const out = text.split(/\r?\n/).map(l => {
      if (!l) return l;
      if (l.startsWith('#')) return l.replace(/URI="([^"]+)"/g, (_, u) => `URI="${wrap(u)}"`);
      return wrap(l.trim());
    }).join('\n');
    res.writeHead(200, { 'Content-Type': 'application/vnd.apple.mpegurl', 'Cache-Control': 'no-store', 'Access-Control-Allow-Origin': '*' });
    res.end(out);
  }

  async function relayBytes(req, res, src, url, type, cache, headers) {
    const ac = new AbortController();
    req.on('close', () => ac.abort());
    const r = await net(src, url, { signal: ac.signal, headers });
    if (!r.ok || !r.body) return send(res, 502, { error: 'Indisponible.' });
    res.writeHead(200, {
      'Content-Type': type || r.headers.get('content-type') || 'application/octet-stream',
      'Cache-Control': cache || 'no-store', 'Access-Control-Allow-Origin': '*', 'X-Content-Type-Options': 'nosniff',
    });
    Readable.fromWeb(r.body).on('error', () => res.destroy()).pipe(res);
  }

  // Logos des chaînes gardés 7 jours sur le NAS : chaque logo n'est demandé qu'une fois par semaine, quel que soit
  // le nombre d'appareils qui affichent la liste
  const LOGOS = `${DATA}/tv-logos`;
  // Adresse d'origine d'un logo : dans la liste en mémoire du serveur (ou son cache disque)
  function logoOrigine(src, id) {
    for (const [k, e] of listCache) if (k.startsWith(src.id + ':') && e.logos?.has(id)) return e.logos.get(id);
    const c = lireCache(src, 'liste');
    if (!c) return null;
    listCache.set(`${src.id}:${isM3u(src) ? 'm3u' : c.code}`, c);
    return c.logos.get(id) || null;
  }
  const enCours = new Map();
  async function logo(res, src, url) {
    const f = `${LOGOS}/${crypto.createHash('sha256').update(url).digest('hex').slice(0, 32)}`;
    let st0 = null; try { st0 = fs.statSync(f); } catch {}
    if (!st0 || Date.now() - st0.mtimeMs > 7 * JOUR) {
      if (!enCours.has(f)) enCours.set(f, (async () => {
        // Logo hébergé sur le serveur TV lui-même : dans la file du serveur (pas de rafale) ; ailleurs : directement
        const memeHote = new URL(url).host === new URL(src.server).host;
        const r = await (memeHote ? enFile(src, () => net(src, url, { timeout: 15_000 })) : net(src, url, { timeout: 15_000 }));
        if (!r.ok) throw new Error('logo ' + r.status);
        const type = r.headers.get('content-type') || 'image/png';
        if (!/^image\//.test(type)) throw new Error('pas une image');
        const buf = Buffer.from(await r.arrayBuffer());
        if (buf.length > 1_000_000) throw new Error('logo trop gros');
        fs.mkdirSync(LOGOS, { recursive: true });
        fs.writeFileSync(f + '.tmp', buf); fs.renameSync(f + '.tmp', f);
        fs.writeFileSync(f + '.type', type);
      })().finally(() => enCours.delete(f)));
      try { await enCours.get(f); } catch (e) { if (!st0) throw e; } // ancien logo resservi si le serveur refuse
    }
    let type = 'image/png'; try { type = fs.readFileSync(f + '.type', 'utf8'); } catch {}
    res.writeHead(200, { 'Content-Type': type, 'Cache-Control': 'public, max-age=604800', 'Access-Control-Allow-Origin': '*', 'X-Content-Type-Options': 'nosniff' });
    fs.createReadStream(f).pipe(res);
  }

  // Jeton de lecture : {u: compte, n: n° du serveur, s: chaîne, e: expiration}. Le compte doit toujours avoir un code.
  function playback(tok) {
    const t = open(tok);
    if (!t || !t.u || !t.n || t.s == null || Date.now() > t.e) return null;
    const src = sourceNum(t.n);
    if (src && isM3u(src)) return { ...t, src, code: null };
    const code = src && codes()[t.u]?.sources[src.id]?.code;
    return code ? { ...t, src, code } : null;
  }

  const body = (req) => new Promise((ok, ko) => {
    let raw = '';
    req.on('data', c => { raw += c; if (raw.length > 4096) req.destroy(); });
    req.on('end', () => { try { ok(JSON.parse(raw || '{}')); } catch { ko(Object.assign(new Error('Requête invalide.'), { status: 400 })); } });
    req.on('error', ko);
  });
  const TROP = 'Le serveur TV limite les demandes. Réessaie dans quelques minutes.';
  const mask = (c) => c.length > 4 ? '•'.repeat(c.length - 4) + c.slice(-4) : c;
  const CODE_OK = /^[A-Za-z0-9._@-]{3,64}$/;

  // --- Routes /api/tv/* ---
  async function handle(req, res, ip) {
    const url = new URL(req.url, 'http://x');
    const p = url.pathname;
    const m = req.method;

    // Flux et logos : protégés par leur jeton chiffré (le lecteur ne peut pas envoyer d'en-tête)
    let mm;
    if (m === 'GET' && (mm = /^\/api\/tv\/hls\/([\w-]+)\/index\.m3u8$/.exec(p))) {
      const t = playback(mm[1]);
      if (!t) return send(res, 403, { error: 'Lecture expirée.' });
      if (isM3u(t.src)) {
        const f = (await channelsM3u(t.src)).flux.get(t.s);
        if (!f) return send(res, 404, { error: 'Chaîne introuvable.' });
        return relayPlaylist(res, t.src, f.url, mm[1], f.headers);
      }
      return relayPlaylist(res, t.src, streamUrl(t.src, t.code, t.s), mm[1]);
    }
    if (m === 'GET' && (mm = /^\/api\/tv\/hls\/([\w-]+)\/(p|s)\/([\w-]+)\.(m3u8|ts)$/.exec(p))) {
      const t = playback(mm[1]);
      const u = open(mm[3]);
      if (!t || !u?.u) return send(res, 403, { error: 'Lecture expirée.' });
      if (mm[2] === 'p') return relayPlaylist(res, t.src, u.u, mm[1], u.h);
      return relayBytes(req, res, t.src, u.u, /\.(aac|mp4|m4s|key)$/i.test(new URL(u.u).pathname) ? null : 'video/mp2t', null, u.h);
    }
    if (m === 'GET' && (mm = /^\/api\/tv\/logo\/([0-9a-f]+)\.(\d+)\.([\w-]{12})$/.exec(p))) {
      const src = source(mm[1]);
      if (!src || mm[3] !== signe(`${mm[1]}.${mm[2]}`)) return send(res, 404, { error: 'Introuvable' });
      const u = logoOrigine(src, Number(mm[2]));
      if (!u) return send(res, 404, { error: 'Introuvable' });
      return logo(res, src, u).catch(() => send(res, 404, { error: 'Introuvable' }));
    }
    if (m === 'GET' && (mm = /^\/api\/tv\/logo\/([\w-]+)$/.exec(p))) {
      const u = open(mm[1]);
      const src = u && source(u.s);
      if (!u?.u || !src) return send(res, 404, { error: 'Introuvable' });
      return logo(res, src, u.u).catch(() => send(res, 404, { error: 'Introuvable' }));
    }

    const user = await who(req);
    if (!user) return send(res, 401, { error: 'Connecte-toi d’abord.' });

    // Sur le site, la TV en direct est réservée aux admins ; les autres comptes l'ont dans l'appli TV
    // Choix par compte (Dashboard) : le site et/ou l'appli TV ; les admins ont toujours tout
    if (!ADMINS_WEB.includes(user.id) && !user.admin) {
      const ac = accesTv.de(user.id);
      if (depuisWeb(req) ? !ac.web : !ac.app) {
        if (m === 'GET' && p === '/api/tv/etat') return send(res, 200, { visible: false, admin: false, code: null, serveurs: [] });
        return send(res, 403, { error: depuisWeb(req) ? 'La TV en direct n’est pas ouverte à ton compte sur le site.' : 'La TV en direct n’est pas ouverte à ton compte.' });
      }
    }

    // État pour l'appli : rubrique visible ? codes enregistrés sur quels serveurs ?
    if (m === 'GET' && p === '/api/tv/etat') {
      const mes = mesServeurs(user);
      const premier = mes.find(x => x.code);
      return send(res, 200, {
        visible: mes.length > 0, admin: user.admin,
        // Non nul dès qu'il y a des chaînes à montrer (un code Xtream, ou une liste M3U)
        code: premier ? mask(premier.code) : mes.some(x => x.actif) ? 'M3U' : null,
        // Serveurs qui demandent un code utilisateur (Xtream)
        serveurs: mes.filter(x => !isM3u(x.src)).map(({ src, code }) => ({ id: src.id, nom: src.nom, code: code ? mask(code) : null, motDePasse: !src.password })),
      });
    }

    if (p === '/api/tv/code') {
      const mes = mesServeurs(user).filter(x => !isM3u(x.src));
      if (!mes.length) return send(res, 404, { error: 'Introuvable' });
      if (m === 'DELETE') {
        const sid = url.searchParams.get('serveur');
        const all = codes();
        if (all[user.id]) { if (sid) delete all[user.id].sources[sid]; else all[user.id].sources = {}; writeJson(CODES, all); }
        log(`TV : ${user.name} a retiré ${sid ? `son code de « ${source(sid)?.nom || sid} »` : 'ses codes'}`);
        return send(res, 200, { ok: true });
      }
      if (m === 'POST') {
        if (limited(ip)) return send(res, 429, { error: 'Trop d’essais. Réessaie dans un quart d’heure.' });
        const b = await body(req);
        const sid = b.serveur || (mes.length === 1 ? mes[0].src.id : null);
        const src = mes.find(x => x.src.id === sid)?.src;
        if (!src) return send(res, 400, { error: 'Choisis le serveur TV.' });
        // Identifiant + mot de passe, ou un lien M3U Xtream collé (…get.php?username=…&password=…)
        let code = String(b.code || '').trim(), pass = typeof b.password === 'string' ? b.password : '';
        if (/^https?:\/\//i.test(code)) {
          try { const u = new URL(code); pass = u.searchParams.get('password') || pass; code = u.searchParams.get('username') || ''; } catch { code = ''; }
        }
        code = code.replace(/\s+/g, '');
        if (!CODE_OK.test(code)) return send(res, 400, { error: 'Code utilisateur invalide (lettres, chiffres, . _ - @).' });
        if (!src.password && !pass) return send(res, 400, { error: 'Entre aussi ton mot de passe.' });
        if (pass.length > 128) return send(res, 400, { error: 'Mot de passe trop long.' });
        // Les serveurs Xtream prennent les connexions refusées à répétition pour un abus : après 3 refus en
        // 15 min sur ce serveur, on ne lui envoie plus rien pendant 15 min
        const s = st(src);
        s.refus = s.refus.filter(t => Date.now() - t < 900_000);
        if (s.refus.length >= 3) return send(res, 429, { error: 'Plusieurs codes refusés : vérifie tes identifiants, puis réessaie dans un quart d’heure.' });
        if (Date.now() < s.pauseJusqua) return send(res, 429, { error: TROP });
        const k = `${src.id}:${code}`;
        if (pass) essais.set(k, pass);
        let info;
        try { info = (await xtream(src, code)).user_info; } catch (e) {
          log(`TV « ${src.nom} » : vérification du code impossible (${e.message})`);
          return send(res, e.status === 429 ? 429 : 502, { error: e.status === 429 ? TROP : 'Le serveur TV ne répond pas. Réessaie plus tard.' });
        } finally { essais.delete(k); }
        if (!info || Number(info.auth) !== 1) {
          s.refus.push(Date.now());
          log(`TV « ${src.nom} » : identifiants refusés pour ${user.name} (${ip})`);
          return send(res, 403, { error: src.password ? 'Code utilisateur refusé.' : 'Identifiant ou mot de passe refusé.' });
        }
        if (info.status && info.status !== 'Active') return send(res, 403, { error: 'Ce code utilisateur n’est plus actif.' });
        const all = codes();
        all[user.id] = all[user.id] || { name: user.name, admin: user.admin, sources: {} };
        Object.assign(all[user.id], { name: user.name, admin: user.admin });
        all[user.id].sources[src.id] = { code, ...(pass ? { password: pass } : {}), at: new Date().toISOString() };
        writeJson(CODES, all);
        if (user.admin) { st(src).epg = null; for (const k of [...listCache.keys()]) if (k.startsWith(src.id + ':') && k !== `${src.id}:${code}`) listCache.delete(k); }
        log(`TV « ${src.nom} » : code enregistré pour ${user.name}`);
        return send(res, 200, { ok: true, code: mask(code) });
      }
    }

    // Réglages (admins seulement)
    if (p === '/api/tv/admin' || p === '/api/tv/admin/test') {
      if (!user.admin) return send(res, 403, { error: 'Réservé aux administrateurs.' });
      if (m === 'POST' && p === '/api/tv/admin/test') {
        const src = source((await body(req)).serveur);
        if (!src) return send(res, 400, { error: 'Serveur inconnu.' });
        return send(res, 200, await testConnexion(src, user));
      }
      if (m === 'GET') {
        const all = Object.values(codes());
        return send(res, 200, {
          vpn: !!proxyConf('vpn')?.url,
          mullvad: !!proxyConf('mullvad')?.url,
          serveurs: sources().map(s => ({
            id: s.id, nom: s.nom, type: s.type || 'xtream', server: s.server, epg: s.epg || '', password: !!s.password, reseau: s.reseau || 'maison', ouvert: !!s.ouvert, direct: !!s.direct,
            comptes: all.filter(e => e.sources[s.id]).map(e => ({ name: e.name, code: mask(e.sources[s.id].code), at: e.sources[s.id].at })),
          })),
        });
      }
      if (m === 'POST') {
        const b = await body(req);
        const c = conf();
        if (b.action === 'supprimer') {
          const i = c.sources.findIndex(s => s.id === b.id);
          if (i < 0) return send(res, 404, { error: 'Serveur inconnu.' });
          const [gone] = c.sources.splice(i, 1);
          writeJson(CONF, c);
          const all = codes(); for (const e of Object.values(all)) delete e.sources[gone.id]; writeJson(CODES, all);
          etats.delete(gone.id);
          for (const n of ['liste', 'epg']) fs.rmSync(`${CACHE}/${gone.id}-${n}.json`, { force: true });
          const pz = readJson(PAUSES, {}); delete pz[gone.id]; writeJson(PAUSES, pz);
          for (const k of [...listCache.keys()]) if (k.startsWith(gone.id + ':')) listCache.delete(k);
          log(`TV : serveur « ${gone.nom} » supprimé par ${user.name}`);
          return send(res, 200, { ok: true });
        }
        // Ajout (sans id) ou modification
        let src = b.id ? c.sources.find(s => s.id === b.id) : null;
        if (b.id && !src) return send(res, 404, { error: 'Serveur inconnu.' });
        if (!src) {
          if (c.sources.length >= MAX_SERVEURS) return send(res, 400, { error: `${MAX_SERVEURS} serveurs au plus.` });
          const used = new Set(c.sources.map(s => s.num));
          let num = 1; while (used.has(num)) num++;
          src = { id: crypto.randomBytes(4).toString('hex'), num, nom: '', server: '', password: '', reseau: 'maison', ouvert: false };
          c.sources.push(src);
        }
        if (b.nom !== undefined) {
          const nom = String(b.nom).trim().slice(0, 40);
          if (!nom) return send(res, 400, { error: 'Donne un nom au serveur.' });
          src.nom = nom;
        }
        if (!src.nom) return send(res, 400, { error: 'Donne un nom au serveur.' });
        if (b.type !== undefined) {
          if (!['xtream', 'm3u'].includes(b.type)) return send(res, 400, { error: 'Type inconnu.' });
          src.type = b.type;
        }
        src.type = src.type || 'xtream';
        if (b.server !== undefined) {
          const s = String(b.server).trim();
          if (src.type === 'm3u') {
            let ok = /^fast:(pluto|samsung)$/i.test(s); try { ok = ok || /^https?:$/.test(new URL(s).protocol); } catch {}
            if (!ok || /\s/.test(s)) return send(res, 400, { error: 'Lien M3U invalide (ex. https://iptv-org.github.io/iptv/countries/fr.m3u, ou fast:pluto, fast:samsung).' });
            src.server = s;
          } else {
            const x = s.replace(/\/+$/, '');
            if (!/^https?:\/\/[^\s/?#]+(:\d+)?(\/[^\s?#]*)?$/i.test(x)) return send(res, 400, { error: 'Adresse invalide (ex. http://serveur.exemple:8080).' });
            src.server = x;
          }
        }
        if (b.epg !== undefined) {
          const e = String(b.epg).trim();
          if (e) { let ok = false; try { ok = /^https?:$/.test(new URL(e).protocol); } catch {} if (!ok) return send(res, 400, { error: 'Lien du guide invalide.' }); }
          src.epg = e;
        }
        if (!src.server) return send(res, 400, { error: 'Indique l’adresse du serveur.' });
        if (typeof b.password === 'string' && b.password) src.password = b.password;
        if (b.password === null) src.password = ''; // plus de mot de passe commun : chaque compte entre le sien
        if (b.reseau !== undefined) {
          if (!RESEAUX[b.reseau]) return send(res, 400, { error: 'Réseau inconnu.' });
          if (PROXIES[b.reseau] && !proxyConf(b.reseau)?.url) return send(res, 400, { error: `Le réseau ${RESEAUX[b.reseau]} n’est pas configuré sur le NAS.` });
          src.reseau = b.reseau;
        }
        if (b.direct !== undefined) src.direct = !!b.direct;
        if (b.ouvert !== undefined) src.ouvert = !!b.ouvert;
        writeJson(CONF, c);
        for (const k of [...listCache.keys()]) if (k.startsWith(src.id + ':')) listCache.delete(k);
        // Modifier un serveur ne lève pas la pause qu'il a imposée (sinon on le relancerait tout de suite)
        Object.assign(st(src), { epg: null });
        log(`TV : serveur « ${src.nom} » ${b.id ? 'modifié' : 'ajouté'} par ${user.name} (réseau ${nomReseau(src)}${src.direct ? ', appli en direct' : ''})`);
        return send(res, 200, { ok: true, id: src.id });
      }
    }

    // Le reste demande au moins un code enregistré
    const all = codes();
    const entry = all[user.id];
    if (entry && user.admin && !entry.admin) { entry.admin = true; writeJson(CODES, all); }
    if (!mesServeurs(user).some(x => x.actif)) return send(res, 403, { error: 'Entre d’abord ton code utilisateur.' });

    if (m === 'GET' && p === '/api/tv/chaines') return envoyerListe(req, res, await listeFusionnee(user));
    if (m === 'POST' && p === '/api/tv/actualiser') {
      const r = await miseAJourManuelle(user);
      if (!r.ok) return send(res, 429, r);
      const l = await listeFusionnee(user);
      return send(res, 200, { ok: true, maj: l.maj, guideMaj: l.guideMaj });
    }
    if (m === 'GET' && p === '/api/tv/guide') {
      const ids = (url.searchParams.get('ids') || '').split(',').map(Number).filter(Number.isInteger).slice(0, 500);
      return send(res, 200, await guide(user, ids));
    }
    if (m === 'POST' && p === '/api/tv/lecture') {
      const b = await body(req);
      const id = Number(b.id);
      const n = Math.floor(id / PAS);
      const src = sourceNum(n);
      if (!Number.isInteger(id) || !src || !visibleSource(src, user) || (!isM3u(src) && !codes()[user.id]?.sources[src.id])) return send(res, 400, { error: 'Chaîne inconnue.' });
      // Source en « lecture directe » et demande de l'appli Android : adresse réelle du flux, lue par la connexion
      // de l'appareil (le site n'envoie pas direct et passe toujours par le NAS)
      if (src.direct && b.direct === true) {
        if (isM3u(src)) {
          const f = (await channelsM3u(src)).flux.get(id % PAS);
          if (!f) return send(res, 404, { error: 'Chaîne introuvable.' });
          return send(res, 200, { url: f.url, direct: true, headers: { 'User-Agent': entetes(src)['User-Agent'], ...f.headers } });
        }
        return send(res, 200, { url: streamUrl(src, codes()[user.id].sources[src.id].code, id % PAS), direct: true, headers: { 'User-Agent': entetes(src)['User-Agent'] } });
      }
      const tok = seal({ u: user.id, n, s: id % PAS, e: Date.now() + 24 * 3600_000 });
      return send(res, 200, { url: `/api/tv/hls/${tok}/index.m3u8` });
    }
    return send(res, 404, { error: 'Introuvable' });
  }

  return (req, res, ip) => handle(req, res, ip).catch(e => {
    log(`TV : ${e.message}`);
    if (!res.headersSent) send(res, e.status || 500, { error: e.status === 400 ? e.message : e.status === 429 ? TROP : 'Le serveur TV ne répond pas.' });
    else res.destroy();
  });
};
