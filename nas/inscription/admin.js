// Flexin — Dashboard des admins (les admins seulement) : comptes, appareils, lectures en cours, actions.
// Réservé aux comptes de ADMINS (identifiants Jellyfin) et à leurs profils adultes : tout autre appelant reçoit 403,
// même s'il connaît l'adresse. Les données viennent de Jellyfin (utilisateurs, appareils, sessions), du fichier des
// profils et des codes d'invitation.
// Alerte « compte partagé » (adresses IP vues par Jellyfin derrière le proxy, relevées ici toutes les minutes) :
//  - « à surveiller » : les TV du compte apparaissent depuis 2 réseaux le même jour, sur au moins 2 jours en 7 jours
//    (un simple changement d'adresse de la box ne donne qu'un seul jour avec les deux) ;
//  - « partage probable » : 2 lectures en même temps sur 2 TV de 2 réseaux différents.
// Les téléphones et navigateurs ne comptent pas (ils changent de réseau sans arrêt : 4G, travail…).
const fs = require('fs');
const crypto = require('crypto');

const ADMIN_PRINCIPAL = process.env.ADMIN_PRINCIPAL || '';
const ADMINS = (process.env.ADMINS || '').split(',');
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

module.exports = function admin({ DATA, jf, log, send, profils, cast, readCodes, writeCodes, notifier = () => {}, demandes = null }) {
  const accesTv = require('./tv-acces')(DATA);
  const IPS = `${DATA}/admin-ip.json`;
  const NOTES = `${DATA}/admin-notes.json`;
  const PLANTAGES = `${DATA}/plantages.json`;
  const plantages = () => { try { return JSON.parse(fs.readFileSync(PLANTAGES, 'utf8')); } catch { return []; } };
  const ecrirePlantages = (l) => { fs.writeFileSync(PLANTAGES + '.tmp', JSON.stringify(l), { mode: 0o600 }); fs.renameSync(PLANTAGES + '.tmp', PLANTAGES); };
  let dernierAvis = 0;
  const notes = () => { try { return JSON.parse(fs.readFileSync(NOTES, "utf8")); } catch { return {}; } };
  const lireIps = () => { try { return JSON.parse(fs.readFileSync(IPS, 'utf8')); } catch { return {}; } };
  let ips = lireIps(); // {deviceId: {user, tv, vu: {ip: {jour: derniereFois}}}}
  const prive = (ip) => !ip || /^(10\.|127\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|::1|fe80)/.test(ip);
  const masque = (ip) => (ip && !prive(ip) ? ip.split('.').slice(0, 2).join('.') + '.x.x' : 'réseau local');
  const jour = (t = Date.now()) => new Date(t).toISOString().slice(0, 10);

  // Appareil de type TV (ne bouge pas) : l'appli Flexin (TV), les applis Jellyfin TV, les noms de TV et de sticks
  const estTv = (client, nom) => /^Flexin$/i.test(client || '') || /android tv|fire ?tv|tv/i.test(client || '') ||
    /\bTV\b|^AFT|BRAVIA|SHIELD|Chromecast|Google TV|MiTV|MIBOX/i.test(nom || '');

  async function releverIps() {
    let sessions;
    try { sessions = await jf('GET', '/Sessions?ActiveWithinSeconds=900'); } catch { return; }
    const j = jour();
    for (const s of sessions) {
      const ip = String(s.RemoteEndPoint || '');
      if (!s.DeviceId || !s.UserId || prive(ip)) continue;
      const e = ips[s.DeviceId] || (ips[s.DeviceId] = { vu: {} });
      Object.assign(e, { user: s.UserId, tv: estTv(s.Client, s.DeviceName) });
      (e.vu[ip] = e.vu[ip] || {})[j] = Date.now();
    }
    // Plus de 8 jours : oublié
    const limite = jour(Date.now() - 8 * 86400000);
    for (const [d, e] of Object.entries(ips)) {
      for (const [ip, js] of Object.entries(e.vu)) { for (const k of Object.keys(js)) if (k < limite) delete js[k]; if (!Object.keys(js).length) delete e.vu[ip]; }
      if (!Object.keys(e.vu).length) delete ips[d];
    }
    try { fs.writeFileSync(IPS + '.tmp', JSON.stringify(ips), { mode: 0o600 }); fs.renameSync(IPS + '.tmp', IPS); } catch {}
  }
  setInterval(releverIps, 60_000).unref();
  setTimeout(releverIps, 5_000).unref();

  // Comptes : utilisateurs Jellyfin qui ne sont pas des profils ; chacun avec ses profils (ids Jellyfin)
  function comptesEtProfils(users) {
    const d = profils.donnees().comptes || {};
    const deProfil = new Map();
    for (const [cid, c] of Object.entries(d)) for (const p of c.profils || []) deProfil.set(p.id, cid);
    const comptes = users.filter(u => !deProfil.has(u.Id)).map(u => {
      const c = d[u.Id];
      return { user: u, profils: (c?.profils || []).map(p => ({ id: p.id, nom: p.nom, enfant: !!p.enfant })) };
    });
    return { comptes, d };
  }

  function invitation(nom) {
    for (const [k, v] of Object.entries(readCodes())) {
      const u = (v.used || []).find(x => x.username.toLowerCase() === nom.toLowerCase());
      // Note « invitation de Ben » : par = Ben ; une autre note est gardée telle quelle
      if (u) { const mm = /^invitation de (.+)$/i.exec(v.note || ''); return { code: `FLX-${k.slice(3, 7)}-${k.slice(7)}`, par: mm ? mm[1] : null, note: mm ? null : (v.note || null), le: u.at }; }
    }
    return null;
  }

  function alerte(idsCompte, sessions) {
    // Partage probable : 2 lectures en même temps, 2 TV, 2 réseaux
    const enLecture = sessions.filter(s => idsCompte.has(s.UserId) && s.NowPlayingItem && estTv(s.Client, s.DeviceName) && !prive(s.RemoteEndPoint));
    const reseaux = new Set(enLecture.map(s => s.RemoteEndPoint));
    if (reseaux.size >= 2) return { niveau: 'probable', texte: `2 TV regardent en même temps depuis ${reseaux.size} réseaux différents` };
    // À surveiller : TV vues depuis 2 réseaux le même jour, au moins 2 jours en 7 jours
    const parJour = {};
    for (const e of Object.values(ips)) {
      if (!e.tv || !idsCompte.has(e.user)) continue;
      for (const [ip, js] of Object.entries(e.vu)) for (const j of Object.keys(js)) (parJour[j] = parJour[j] || new Set()).add(ip);
    }
    const jours = Object.values(parJour).filter(s => s.size >= 2).length;
    if (jours >= 2) return { niveau: 'surveiller', texte: `TV vues depuis 2 réseaux différents, ${jours} jours sur les 7 derniers` };
    return null;
  }

  const enCours = (s) => {
    const it = s.NowPlayingItem;
    const ep = it.Type === 'Episode';
    const pos = s.PlayState?.PositionTicks || 0, dur = it.RunTimeTicks || 0;
    const v = (it.MediaStreams || []).find(x => x.Type === 'Video');
    return {
      session: s.Id, user: s.UserId, appareil: s.DeviceName, client: s.Client,
      titre: ep ? `${it.SeriesName || ''} · S${it.ParentIndexNumber ?? '?'} É${it.IndexNumber ?? '?'}` : it.Name,
      item: ep ? (it.SeriesId || it.Id) : it.Id,
      pct: dur ? Math.round(pos / dur * 100) : 0, pause: !!s.PlayState?.IsPaused,
      mode: s.PlayState?.PlayMethod === 'Transcode' ? 'Transcodé' : 'Direct',
      qualite: v?.Height >= 2000 ? '4K' : v?.Height >= 1000 ? '1080p' : v?.Height ? `${v.Height}p` : null,
      reseau: masque(s.RemoteEndPoint),
      pilotable: !!s.SupportsRemoteControl || /^Flexin$/i.test(s.Client || ''),
    };
  };

  async function vue() {
    const [users, appareils, sessions] = await Promise.all([jf('GET', '/Users'), jf('GET', '/Devices'), jf('GET', '/Sessions?ActiveWithinSeconds=900')]);
    const { comptes } = comptesEtProfils(users);
    const parId = new Map(users.map(u => [u.Id, u]));
    const lectures = sessions.filter(s => s.NowPlayingItem).map(enCours);
    const liste = comptes.map(({ user: u, profils: ps }) => {
      const ids = new Set([u.Id, ...ps.map(p => p.id)]);
      const derniere = [...ids].map(id => parId.get(id)?.LastActivityDate).filter(Boolean).sort().pop() || null;
      const apps = (appareils.Items || []).filter(a => ids.has(a.LastUserId));
      const regarde = lectures.filter(l => ids.has(l.user));
      const actif = sessions.some(s => ids.has(s.UserId) && Date.now() - Date.parse(s.LastActivityDate) < 5 * 60000);
      const suspendu = !!u.Policy?.IsDisabled;
      return {
        id: u.Id, nom: u.Name, admin: ADMINS.includes(u.Id), suspendu,
        profils: ps.length + 1, appareils: apps.length, derniere,
        statut: suspendu ? 'suspendu' : regarde.length ? 'regarde' : actif ? 'en_ligne' : 'hors_ligne',
        lectures: regarde.length,
        invitation: invitation(u.Name), note: notes()[u.Id] || null, tv: accesTv.de(u.Id),
        alerte: suspendu ? null : alerte(ids, sessions),
      };
    }).sort((a, b) => (b.admin - a.admin) || String(b.derniere || '').localeCompare(String(a.derniere || '')));
    // Lectures : au nom du compte (et du profil)
    const nomDe = (uid) => {
      const c = comptes.find(x => x.user.Id === uid || x.profils.some(p => p.id === uid));
      if (!c) return parId.get(uid)?.Name || '?';
      const p = c.profils.find(x => x.id === uid);
      return p ? `${c.user.Name} (${p.nom})` : c.user.Name;
    };
    for (const l of lectures) l.qui = nomDe(l.user);
    const auj = jour();
    const attente = demandes ? (await demandes.enAttente().catch(() => [])).length : 0;
    return {
      stats: {
        demandes: attente, plantages: plantages().filter(x => Date.now() - Date.parse(x.date) < 7 * 86400000).length,
        comptes: liste.length, admins: liste.filter(c => c.admin).length, suspendus: liste.filter(c => c.suspendu).length,
        lectures: lectures.length, transcodages: lectures.filter(l => l.mode === 'Transcodé').length, en4k: lectures.filter(l => l.qualite === '4K').length,
        appareils: (appareils.Items || []).length, actifsAuj: (appareils.Items || []).filter(a => String(a.DateLastActivity || '').startsWith(auj)).length,
        profils: liste.reduce((n, c) => n + c.profils, 0), alertes: liste.filter(c => c.alerte).length,
      },
      lectures, comptes: liste,
    };
  }

  async function detail(id) {
    const [users, appareils, sessions] = await Promise.all([jf('GET', '/Users'), jf('GET', '/Devices'), jf('GET', '/Sessions?ActiveWithinSeconds=900')]);
    const { comptes } = comptesEtProfils(users);
    const c = comptes.find(x => x.user.Id === id);
    if (!c) return null;
    const ids = new Set([id, ...c.profils.map(p => p.id)]);
    const nomProfil = (uid) => uid === id ? c.user.Name : (c.profils.find(p => p.id === uid)?.nom || '?');
    const apps = (appareils.Items || []).filter(a => ids.has(a.LastUserId)).map(a => {
      const s = sessions.find(x => x.DeviceId === a.Id);
      const vus = Object.keys(ips[a.Id]?.vu || {});
      return {
        id: a.Id, nom: a.Name, app: `${a.AppName || ''} ${a.AppVersion || ''}`.trim(), profil: nomProfil(a.LastUserId),
        derniere: a.DateLastActivity, tv: estTv(a.AppName, a.Name),
        reseau: s ? masque(s.RemoteEndPoint) : (vus[0] ? masque(vus[0]) : null), reseaux7j: vus.length,
        enLecture: !!s?.NowPlayingItem,
      };
    }).sort((a, b) => String(b.derniere || '').localeCompare(String(a.derniere || '')));
    return {
      id, nom: c.user.Name, admin: ADMINS.includes(id), suspendu: !!c.user.Policy?.IsDisabled,
      creeLe: c.user.DateCreated || null, invitation: invitation(c.user.Name), note: notes()[id] || null, tv: accesTv.de(id),
      profils: [{ id, nom: c.user.Name, principal: true, enfant: false }, ...c.profils.map(p => ({ ...p, principal: false }))],
      appareils: apps,
      lectures: sessions.filter(s => s.NowPlayingItem && ids.has(s.UserId)).map(enCours).map(l => ({ ...l, qui: nomProfil(l.user) })),
      alerte: alerte(ids, sessions),
    };
  }

  // Suivi HA : une alerte de compte partagé qui apparaît (ou passe à « probable ») est notifiée une fois
  const alertesVues = new Map();
  async function surveiller() {
    let v; try { v = await vue(); } catch { return; }
    for (const c of v.comptes) {
      const avant = alertesVues.get(c.id) || null, now = c.alerte?.niveau || null;
      if (now && now !== avant && !(avant === 'probable' && now === 'surveiller')) {
        notifier(now === 'probable' ? 'Flexin : partage probable' : 'Flexin : compte à surveiller', `${c.nom} : ${c.alerte.texte}.`, { niveau: now === 'probable' ? 'time-sensitive' : 'active' });
      }
      alertesVues.set(c.id, now);
    }
  }
  setInterval(surveiller, 5 * 60_000).unref();

  // Ids Jellyfin d'un compte (lui + ses profils)
  function idsDe(id) {
    const c = profils.donnees().comptes?.[id];
    return [id, ...((c?.profils || []).map(p => p.id))];
  }

  const corps = (req) => new Promise((ok, ko) => {
    let raw = ''; req.on('data', c => { raw += c; if (raw.length > 8192) req.destroy(); });
    req.on('end', () => { try { ok(JSON.parse(raw || '{}')); } catch { ko(Object.assign(new Error('Requête invalide.'), { status: 400 })); } });
    req.on('error', ko);
  });

  async function routes(req, res) {
    const u = new URL(req.url, 'http://x');
    const p = u.pathname, m = req.method;
    const user = await profils.qui(req);
    if (!user) return send(res, 401, { error: 'Connecte-toi d’abord.' });
    const moi = profils.compteDe(user);
    // Rapport de plantage envoyé par l'appli au prochain lancement : tout compte connecté, pas seulement les admins
    if (m === 'POST' && p === '/api/admin/plantage') {
      const b = await corps(req);
      const cut = (v, n) => String(v ?? '').slice(0, n);
      const liste = plantages();
      const entree = { date: new Date().toISOString(), qui: cut(user.Name, 60), appareil: cut(b.appareil, 80), version: cut(b.version, 20), android: cut(b.android, 20), ecran: cut(b.ecran, 60), quand: cut(b.quand, 40), trace: cut(b.trace, 3000) };
      // Un même plantage répété en boucle ne remplit pas la liste : on compte les répétitions
      const premiere = entree.trace.split('\n')[0];
      const meme = liste.find(x => x.qui === entree.qui && x.trace.split('\n')[0] === premiere && Date.now() - Date.parse(x.date) < 3600000);
      if (meme) { meme.n = (meme.n || 1) + 1; meme.date = entree.date; }
      else liste.unshift({ ...entree, n: 1 });
      ecrirePlantages(liste.slice(0, 100));
      log(`plantage : ${entree.qui} sur ${entree.appareil} (v${entree.version}) : ${premiere}`);
      if (!meme && Date.now() - dernierAvis > 600000) { dernierAvis = Date.now(); notifier('Flexin : plantage', `${entree.qui} (v${entree.version}) : ${premiere}`.slice(0, 200)); }
      return send(res, 200, { ok: true });
    }
    if (!ADMINS.includes(moi.id) || moi.enfant) return send(res, 403, { error: 'Réservé aux administrateurs.' });
    const qui = moi.nom;
    let mm0;

    if (m === 'GET' && p === '/api/admin') return send(res, 200, await vue());

    // TV en direct : accès par compte (site et/ou appli TV), en masse. Corps : { comptes: [{id, web?, app?}] }
    if (m === 'POST' && p === '/api/admin/tv-acces') {
      const b = await corps(req);
      const l = (Array.isArray(b.comptes) ? b.comptes : []).slice(0, 500).filter(c => c && /^[0-9a-f]{32}$/.test(String(c.id)) && !ADMINS.includes(c.id));
      if (!l.length) return send(res, 400, { error: 'Aucun compte à modifier.' });
      accesTv.appliquer(l);
      log(`dashboard : ${qui} règle la TV en direct de ${l.length} compte(s) : ${l.map(c => `${c.id.slice(0, 6)} site=${c.web ?? '-'} appli=${c.app ?? '-'}`).join(', ')}`);
      return send(res, 200, { ok: true, n: l.length });
    }

    // Demandes d'ajout (Seerr) en attente : V accepter, X refuser
    if (m === 'GET' && p === '/api/admin/demandes') return send(res, 200, { demandes: demandes ? await demandes.enAttente() : [] });
    if ((mm0 = /^\/api\/admin\/demandes\/(\d{1,9})$/.exec(p)) && m === 'POST') {
      const b = await corps(req);
      await demandes.valider(Number(mm0[1]), b.accepter === true, moi.id);
      log(`dashboard : ${qui} ${b.accepter === true ? 'accepte' : 'refuse'} la demande n° ${mm0[1]}`);
      return send(res, 200, { ok: true });
    }

    if (p === '/api/admin/plantages') {
      if (m === 'DELETE') { ecrirePlantages([]); log(`dashboard : ${qui} vide la liste des plantages`); return send(res, 200, { ok: true }); }
      if (m === 'GET') return send(res, 200, { items: plantages() });
    }

    if (m === 'GET' && p === '/api/admin/journal') {
      const jfl = await jf('GET', '/System/ActivityLog/Entries?limit=60').catch(() => ({ Items: [] }));
      let flex = [];
      try { flex = fs.readFileSync(`${DATA}/journal.log`, 'utf8').trim().split('\n').slice(-60).map(l => { const mm = /^\[([^\]]+)\] (.*)$/.exec(l); return mm ? { date: mm[1], texte: mm[2], source: 'Flexin' } : null; }).filter(Boolean); } catch {}
      const items = [...(jfl.Items || []).map(e => ({ date: e.Date, texte: e.Name, source: 'Jellyfin' })), ...flex]
        .sort((a, b) => String(b.date).localeCompare(String(a.date))).slice(0, 80);
      return send(res, 200, { items });
    }

    if (p === '/api/admin/codes') {
      if (m === 'GET') {
        const now = Date.now();
        const codes = Object.entries(readCodes()).map(([k, v]) => ({
          code: `FLX-${k.slice(3, 7)}-${k.slice(7)}`, note: v.note || '', expire: v.expiresAt,
          etat: (v.used || []).length >= (v.maxUses || 1) ? 'utilise' : now > v.expiresAt ? 'expire' : 'actif',
          comptes: (v.used || []).map(x => x.username),
        })).sort((a, b) => b.expire - a.expire);
        return send(res, 200, { codes });
      }
      if (m === 'POST') {
        const b = await corps(req);
        const jours = Math.min(90, Math.max(1, parseInt(b.jours, 10) || 30));
        const codes = readCodes();
        let c; do { c = Array.from(crypto.randomBytes(8), x => ALPHABET[x % ALPHABET.length]).join(''); } while (codes['FLX' + c]);
        codes['FLX' + c] = { createdAt: new Date().toISOString(), expiresAt: Date.now() + jours * 86400000, maxUses: 1, note: `invitation de ${qui}`, used: [] };
        writeCodes(codes);
        log(`dashboard : ${qui} crée le code FLX-${c.slice(0, 4)}-${c.slice(4)} (${jours} j)`);
        return send(res, 200, { code: `FLX-${c.slice(0, 4)}-${c.slice(4)}`, jours });
      }
    }

    // Lecture en cours : arrêter, envoyer un message
    let mm;
    if ((mm = /^\/api\/admin\/session\/([A-Za-z0-9-]{8,64})\/(arret|message)$/.exec(p)) && m === 'POST') {
      const sessions = await jf('GET', '/Sessions');
      const s = sessions.find(x => x.Id === mm[1]);
      if (!s) return send(res, 404, { error: 'Cette lecture est terminée.' });
      const b = mm[2] === 'message' ? await corps(req) : {};
      const texte = String(b.texte || '').trim().slice(0, 200);
      if (mm[2] === 'message' && !texte) return send(res, 400, { error: 'Écris un message.' });
      let ok = false;
      // L'appli Flexin reçoit par le canal du cast ; les autres applis Jellyfin par Jellyfin
      if (/^Flexin$/i.test(s.Client || '')) ok = cast.commande(s.DeviceId, mm[2] === 'message' ? { type: 'message', texte, de: qui } : { type: 'arret', de: qui });
      if (!ok && s.SupportsRemoteControl) {
        if (mm[2] === 'message') await jf('POST', `/Sessions/${s.Id}/Message`, { Header: `Message de ${qui}`, Text: texte, TimeoutMs: 15000 });
        else await jf('POST', `/Sessions/${s.Id}/Playing/Stop`);
        ok = true;
      }
      if (!ok) return send(res, 409, { error: 'Cet appareil ne peut pas être piloté à distance (site Flexin, ou appli trop ancienne).' });
      log(`dashboard : ${qui} → ${mm[2] === 'message' ? 'message' : 'arrêt'} sur ${s.DeviceName} (${s.UserName})`);
      return send(res, 200, { ok: true });
    }

    if ((mm = /^\/api\/admin\/compte\/([0-9a-f]{32})(?:\/(suspendre|deconnecter|motdepasse|note))?$/.exec(p))) {
      const id = mm[1], action = mm[2];
      if (m === "POST" && action === "note") {
        const b = await corps(req);
        const n = notes(); const t = String(b.note || "").trim().slice(0, 200);
        if (t) n[id] = t; else delete n[id];
        fs.writeFileSync(NOTES + ".tmp", JSON.stringify(n), { mode: 0o600 }); fs.renameSync(NOTES + ".tmp", NOTES);
        return send(res, 200, { ok: true, note: t || null });
      }
      if (m === 'GET' && !action) { const d = await detail(id); return d ? send(res, 200, d) : send(res, 404, { error: 'Compte introuvable.' }); }
      if (ADMINS.includes(id) && (action === 'suspendre' || m === 'DELETE')) return send(res, 400, { error: 'Un compte admin ne se suspend pas et ne se supprime pas ici.' });
      const compte = await jf('GET', `/Users/${id}`).catch(() => null);
      if (!compte) return send(res, 404, { error: 'Compte introuvable.' });

      // Suspendre / réactiver : le compte et tous ses profils (Jellyfin refuse alors toutes leurs demandes)
      if (m === 'POST' && action === 'suspendre') {
        const b = await corps(req);
        const coupe = b.actif === false;
        for (const uid of idsDe(id)) {
          const x = await jf('GET', `/Users/${uid}`).catch(() => null);
          if (x) await jf('POST', `/Users/${uid}/Policy`, { ...x.Policy, IsDisabled: coupe });
        }
        log(`dashboard : ${qui} ${coupe ? 'suspend' : 'réactive'} le compte ${compte.Name}`);
        if (qui !== ADMIN_PRINCIPAL) notifier('Flexin : Dashboard', `${qui} a ${coupe ? 'suspendu' : 'réactivé'} le compte ${compte.Name}.`);
        return send(res, 200, { ok: true, suspendu: coupe });
      }
      // Déconnecter un appareil ({appareil}) ou tous : son jeton est révoqué, l'appli redemande la connexion
      if (m === 'POST' && action === 'deconnecter') {
        const b = await corps(req);
        const ids = new Set(idsDe(id));
        const apps = ((await jf('GET', '/Devices')).Items || []).filter(a => ids.has(a.LastUserId) && (!b.appareil || a.Id === b.appareil));
        for (const a of apps) await jf('DELETE', `/Devices?id=${encodeURIComponent(a.Id)}`).catch(() => {});
        log(`dashboard : ${qui} déconnecte ${b.appareil ? '1 appareil' : 'tous les appareils'} de ${compte.Name}`);
        return send(res, 200, { ok: true, n: apps.length });
      }
      // Mot de passe provisoire, montré une fois à l'admin (à transmettre à la personne)
      if (m === 'POST' && action === 'motdepasse') {
        if (ADMINS.includes(id)) return send(res, 400, { error: 'Change ton mot de passe depuis Jellyfin.' });
        const mdp = Array.from(crypto.randomBytes(10), x => ALPHABET[x % ALPHABET.length]).join('');
        await jf('POST', `/Users/${id}/Password`, { ResetPassword: true });
        await jf('POST', `/Users/${id}/Password`, { CurrentPw: '', NewPw: mdp });
        log(`dashboard : ${qui} donne un mot de passe provisoire à ${compte.Name}`);
        return send(res, 200, { ok: true, motDePasse: mdp });
      }
      // Supprimer : le compte, ses profils (leurs reprises, listes, appareils)
      if (m === 'DELETE' && !action) {
        const ids = idsDe(id);
        for (const uid of ids.slice(1)) await jf('DELETE', `/Users/${uid}`).catch(e => { if (e.status !== 404) throw e; });
        await jf('DELETE', `/Users/${id}`);
        await profils.oublier(id);
        log(`dashboard : ${qui} supprime le compte ${compte.Name} (${ids.length - 1} profil(s))`);
        if (qui !== ADMIN_PRINCIPAL) notifier('Flexin : Dashboard', `${qui} a supprimé le compte ${compte.Name}.`);
        return send(res, 200, { ok: true });
      }
    }
    return send(res, 404, { error: 'Introuvable' });
  }

  return async function handle(req, res) {
    try { await routes(req, res); }
    catch (e) {
      log(`dashboard : ${e.message}`);
      if (!res.headersSent) send(res, e.status === 400 ? 400 : 500, { error: e.status === 400 ? e.message : 'Action impossible. Réessaie.' });
    }
  };
};
