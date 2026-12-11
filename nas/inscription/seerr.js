// Flexin — demandes de films et séries via Seerr (le même que sur Plex) : la recherche de l'appli et du site
// propose les titres absents de la bibliothèque, et « Demander » les ajoute à Seerr au nom de la personne.
// La clé de Seerr reste ici (/data/seerr.key), jamais dans l'appli ni le site.
// Comptes : Seerr est relié à Plex, les comptes Flexin n'y existent pas. /data/seerr.json garde, pour chaque compte
// Flexin (compte principal : ses profils demandent à son nom), l'utilisateur Seerr correspondant ; il est créé au
// premier envoi (utilisateur local « Flexin · Nom », sans mot de passe) avec les droits [DROITS] : leurs demandes
// attendent la validation d'un admin (onglet « Demandes d'ajout » du Dashboard).
// Suivi : chaque demande faite depuis Flexin est retenue (data/seerr.json « suivis ») ; toutes les 5 min, une demande
// devenue disponible ou refusée crée une notification pour le compte qui l'a faite (affichée à l'ouverture de
// l'appli ou du site, et tout de suite sur ses TV allumées).
// Profils enfants : pas de demandes. Au plus [PAR_JOUR] demandes par compte et par jour.
const fs = require('fs');

const DROITS = 32; // demander seulement : validation par un admin (32 + 128 = validation automatique)
const PAR_JOUR = 10;

module.exports = function seerr({ DATA, log, send, profils, notifier = () => {}, cast = null }) {
  const URL_SEERR = process.env.SEERR_URL || 'http://localhost:5055';
  const cle = () => { try { return fs.readFileSync(`${DATA}/seerr.key`, 'utf8').trim(); } catch { return null; } };
  const FICHIER = `${DATA}/seerr.json`;
  const lire = () => { try { return JSON.parse(fs.readFileSync(FICHIER, 'utf8')); } catch { return { comptes: {}, demandes: {} }; } };
  const ecrire = (v) => { fs.writeFileSync(FICHIER + '.tmp', JSON.stringify(v, null, 2), { mode: 0o600 }); fs.renameSync(FICHIER + '.tmp', FICHIER); };

  async function api(method, path, body, userId) {
    const k = cle();
    if (!k) throw Object.assign(new Error('Seerr pas configuré'), { publicMsg: 'Les demandes ne sont pas disponibles pour l’instant.' });
    const r = await fetch(URL_SEERR + '/api/v1' + path, {
      method,
      headers: { 'X-Api-Key': k, Accept: 'application/json', ...(userId ? { 'X-Api-User': String(userId) } : {}), ...(body ? { 'Content-Type': 'application/json' } : {}) },
      body: body ? JSON.stringify(body) : undefined,
      signal: AbortSignal.timeout(15000),
    });
    const t = await r.text();
    if (!r.ok) throw Object.assign(new Error(`Seerr ${method} ${path.split('?')[0]} -> HTTP ${r.status} ${t.slice(0, 160)}`), { status: r.status, corps: t });
    return t ? JSON.parse(t) : {};
  }

  // Titre et affiche d'un titre TMDB (gardés en mémoire)
  const infos = new Map();
  async function infosTitre(type, tmdb) {
    const k = `${type}:${tmdb}`;
    if (infos.has(k)) return infos.get(k);
    const x = await api('GET', `/${type}/${tmdb}?language=fr`).catch(() => ({}));
    const v = { titre: x.title || x.name || `TMDB ${tmdb}`, annee: String(x.releaseDate || x.firstAirDate || '').slice(0, 4) || null, affiche: img(x.posterPath, 'w342'), resume: x.overview || null };
    if (x.title || x.name) infos.set(k, v);
    return v;
  }

  // Notifications d'un compte : {id, texte, titre, type, tmdb, statut, at}
  function ajouterNotif(compteId, n) {
    const d = lire(); d.notifs = d.notifs || {};
    const l = (d.notifs[compteId] = d.notifs[compteId] || []);
    l.push({ id: Date.now().toString(36) + Math.random().toString(36).slice(2, 6), at: Date.now(), ...n });
    d.notifs[compteId] = l.slice(-20);
    ecrire(d);
    // TV allumées du compte : message tout de suite
    try { cast?.envoyerCompte?.(compteId, { type: 'message', texte: n.texte, de: 'Flexin' }); } catch {}
  }

  // Suivi des demandes faites depuis Flexin : disponible → « c'est prêt », refusée → « refusée »
  async function suivre() {
    const d = lire();
    const suivis = d.suivis || {};
    for (const [rid, s] of Object.entries(suivis)) {
      let r;
      try { r = await api('GET', `/request/${rid}`); }
      catch (e) { if (e.status === 404) { delete suivis[rid]; } continue; }
      const dispo = r.media?.status === 5 || (s.type === 'tv' && r.media?.status === 4 && !s.partiel);
      if (r.status === 3) {
        ajouterNotif(s.compte, { texte: `Ta demande « ${s.titre} » n'a pas été acceptée.`, titre: s.titre, type: s.type, tmdb: s.tmdb, statut: 'refusee' });
        delete suivis[rid];
      } else if (dispo) {
        const partiel = r.media?.status === 4;
        ajouterNotif(s.compte, { texte: partiel ? `Les premiers épisodes de « ${s.titre} » sont disponibles sur Flexin !` : `« ${s.titre} » est disponible sur Flexin !`, titre: s.titre, type: s.type, tmdb: s.tmdb, statut: 'disponible' });
        if (partiel) suivis[rid].partiel = true; else delete suivis[rid];
      }
    }
    const d2 = lire(); d2.suivis = suivis; ecrire(d2);
  }
  setInterval(() => suivre().catch(e => log(`seerr suivi : ${e.message}`)), 5 * 60_000).unref();

  // Dashboard : demandes en attente de validation (toutes celles de Seerr), avec qui les a faites
  async function enAttente() {
    const r = await api('GET', '/request?take=50&filter=pending&sort=added');
    const d = lire();
    const nomFlexin = new Map(Object.entries(d.suivis || {}).map(([rid, s]) => [Number(rid), s.nom]));
    return Promise.all((r.results || []).map(async x => {
      const type = x.type === 'tv' ? 'tv' : 'movie';
      const i = await infosTitre(type, x.media?.tmdbId);
      return {
        id: x.id, type, tmdb: x.media?.tmdbId, ...i,
        qui: nomFlexin.get(x.id) || x.requestedBy?.displayName || '?', flexin: nomFlexin.has(x.id),
        saisons: type === 'tv' ? (x.seasons || []).length : null, le: x.createdAt,
      };
    }));
  }
  // Valider (accepter) ou refuser, au nom de l'admin qui clique (utilisateur Seerr de l'admin)
  async function valider(rid, accepter, adminCompteId) {
    const sid = lire().comptes[adminCompteId];
    await api('POST', `/request/${rid}/${accepter ? 'approve' : 'decline'}`, undefined, sid);
    if (!accepter) suivre().catch(() => {});
  }

  // Statut Seerr d'un titre → ce que l'appli affiche
  const STATUTS = { 2: 'demande', 3: 'en_cours', 4: 'partiel', 5: 'disponible' };
  const statut = (r) => STATUTS[r.mediaInfo?.status] || 'demandable';
  const img = (p, w) => (p ? `https://image.tmdb.org/t/p/${w}${p}` : null);

  // Utilisateur Seerr d'un compte Flexin, créé au besoin
  let file = Promise.resolve();
  const enSerie = (fn) => (file = file.then(fn, fn));
  function utilisateurSeerr(compte) {
    return enSerie(async () => {
      const d = lire();
      if (d.comptes[compte.id]) return d.comptes[compte.id];
      const nom = `Flexin · ${compte.nom}`.slice(0, 60);
      // Mot de passe aléatoire jamais gardé : Seerr en exige un quand les e-mails sont coupés ; personne ne s'y connecte
      const password = require('crypto').randomBytes(24).toString('base64url');
      const u = await api('POST', '/user', { email: `flexin-${compte.id.slice(0, 12)}@flexin.example.com`, username: nom, password, permissions: DROITS });
      d.comptes[compte.id] = u.id;
      ecrire(d);
      log(`seerr : utilisateur « ${nom} » créé (n° ${u.id})`);
      return u.id;
    });
  }

  async function routes(req, res) {
    const u = new URL(req.url, 'http://x');
    const p = u.pathname, m = req.method;
    const user = await profils.qui(req);
    if (!user) return send(res, 401, { error: 'Connecte-toi d’abord.' });
    const compte = profils.compteDe(user);
    if (compte.enfant) return send(res, 403, { error: 'Les profils enfants ne peuvent pas faire de demandes.' });

    // Notifications du compte (disponible, refusée) : non lues, puis marquées lues
    if (m === 'GET' && p === '/api/demandes/notifs') return send(res, 200, { notifs: (lire().notifs || {})[compte.id] || [] });
    if (m === 'POST' && p === '/api/demandes/notifs/lu') {
      const d = lire(); if (d.notifs) delete d.notifs[compte.id]; ecrire(d);
      return send(res, 200, { ok: true });
    }

    // Titres trouvés par Seerr (TMDB) pour une recherche, avec leur statut
    if (m === 'GET' && p === '/api/demandes/recherche') {
      const q = String(u.searchParams.get('q') || '').trim().slice(0, 100);
      if (q.length < 2) return send(res, 200, { resultats: [] });
      const r = await api('GET', `/search?query=${encodeURIComponent(q)}&language=fr&page=1`);
      const resultats = (r.results || [])
        .filter(x => (x.mediaType === 'movie' || x.mediaType === 'tv') && !x.adult)
        .slice(0, 20)
        .map(x => ({
          tmdb: x.id, type: x.mediaType,
          titre: x.title || x.name || x.originalTitle || x.originalName || '',
          annee: String(x.releaseDate || x.firstAirDate || '').slice(0, 4) || null,
          affiche: img(x.posterPath, 'w342'), fond: img(x.backdropPath, 'w1280'),
          resume: x.overview || null, note: x.voteAverage || null,
          statut: statut(x),
        }));
      return send(res, 200, { resultats });
    }

    // Demander un titre : {tmdb, type: 'movie' | 'tv'} (série : toutes les saisons)
    if (m === 'POST' && p === '/api/demandes') {
      const b = await new Promise((ok, ko) => {
        let raw = ''; req.on('data', c => { raw += c; if (raw.length > 1024) req.destroy(); });
        req.on('end', () => { try { ok(JSON.parse(raw || '{}')); } catch { ko(Object.assign(new Error('Requête invalide.'), { status: 400 })); } });
        req.on('error', ko);
      });
      const tmdb = parseInt(b.tmdb, 10);
      const type = b.type === 'tv' ? 'tv' : b.type === 'movie' ? 'movie' : null;
      if (!tmdb || tmdb < 1 || !type) return send(res, 400, { error: 'Titre invalide.' });
      // Limite par compte et par jour
      const jour = new Date().toISOString().slice(0, 10);
      const d = lire();
      d.demandes = d.demandes || {};
      const cpt = d.demandes[compte.id]?.jour === jour ? d.demandes[compte.id].n : 0;
      if (cpt >= PAR_JOUR && !compte.admin) return send(res, 429, { error: `${PAR_JOUR} demandes par jour au maximum. Réessaie demain.` });
      const id = await utilisateurSeerr(compte);
      let titre = '';
      try {
        const r = await api('POST', '/request', type === 'tv' ? { mediaType: 'tv', mediaId: tmdb, seasons: 'all' } : { mediaType: 'movie', mediaId: tmdb }, id);
        titre = (await infosTitre(type, tmdb)).titre;
        if (r.id) { const d3 = lire(); d3.suivis = d3.suivis || {}; d3.suivis[r.id] = { compte: compte.id, nom: compte.nom, tmdb, type, titre, at: Date.now() }; ecrire(d3); }
      } catch (e) {
        // Déjà demandé par quelqu'un d'autre, ou déjà disponible
        if (e.status === 409 || /already|exist/i.test(e.corps || '')) return send(res, 200, { ok: true, statut: 'demande', deja: true });
        throw e;
      }
      const d2 = lire(); d2.demandes = d2.demandes || {};
      d2.demandes[compte.id] = { jour, n: cpt + 1 };
      ecrire(d2);
      log(`seerr : ${compte.nom} demande ${type} ${tmdb} ${titre}`);
      notifier('Flexin : demande à valider', `${compte.nom} demande ${type === 'tv' ? 'la série' : 'le film'} « ${titre} ». À valider dans le Dashboard.`, { url: 'https://flexin.example.com/#/dashboard?onglet=demandes' });
      return send(res, 200, { ok: true, statut: 'demande' });
    }
    return send(res, 404, { error: 'Introuvable' });
  }

  async function handle(req, res) {
    try { await routes(req, res); }
    catch (e) {
      log(`seerr : ${e.message}`);
      if (!res.headersSent) send(res, e.status === 400 ? 400 : 502, { error: e.status === 400 ? e.message : (e.publicMsg || 'Seerr ne répond pas. Réessaie plus tard.') });
    }
  }
  handle.enAttente = enAttente;
  handle.valider = valider;
  return handle;
};
