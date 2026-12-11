// Flexin — « Caster sur ma TV » : Flexin web (téléphone, PC) envoie ce qu'il lit à une TV du même compte.
// Les TV (appli Flexin) attendent les envois en « long polling » : GET /api/cast/ecoute reste ouvert jusqu'à 25 s
// et répond dès qu'un envoi arrive. Le site liste les TV du compte (vues dans la dernière minute) et envoie
// {tv, item, position} ; le profil est celui de l'expéditeur (déduit de son jeton, jamais du corps de la requête) :
// la TV passe sur ce profil et reprend la lecture au même moment.
// Tout est en mémoire : un redémarrage du service perd seulement les envois en cours (1 min de validité).
module.exports = function cast({ log, send, profils }) {
  const comptes = new Map(); // idCompte → Map(idAppareil → {nom, vu, attente, file})
  const VALIDITE = 60_000;
  const EN_LIGNE = 60_000;

  const corps = (req) => new Promise((ok, ko) => {
    let raw = '';
    req.on('data', c => { raw += c; if (raw.length > 2048) req.destroy(); });
    req.on('end', () => { try { ok(JSON.parse(raw || '{}')); } catch { ko(Object.assign(new Error('Requête invalide.'), { status: 400 })); } });
    req.on('error', ko);
  });
  const tvsDe = (compte) => { if (!comptes.has(compte)) comptes.set(compte, new Map()); return comptes.get(compte); };
  const frais = (tv) => { tv.file = tv.file.filter(e => Date.now() - e.at < VALIDITE); return tv.file; };

  async function routes(req, res) {
    const u = new URL(req.url, 'http://x');
    const p = u.pathname, m = req.method;
    const user = await profils.qui(req);
    if (!user) return send(res, 401, { error: 'Connecte-toi d’abord.' });
    const compte = profils.compteId(user.id);

    // TV : attend un envoi. ?appareil=<id stable de la TV>&nom=<nom de la TV>
    if (m === 'GET' && p === '/api/cast/ecoute') {
      const id = String(u.searchParams.get('appareil') || '').slice(0, 80);
      if (!/^[A-Za-z0-9._-]{4,80}$/.test(id)) return send(res, 400, { error: 'Appareil invalide.' });
      const nom = String(u.searchParams.get('nom') || 'TV').replace(/[\u0000-\u001f]/g, '').trim().slice(0, 40) || 'TV';
      const tvs = tvsDe(compte);
      // Une TV n'appartient qu'à un compte : reconnectée sur un autre compte, elle quitte l'ancien
      for (const [cid, autres] of comptes) if (cid !== compte) autres.delete(id);
      const tv = tvs.get(id) || { file: [] };
      if (tv.attente) { try { send(tv.attente, 204, {}); } catch {} }
      Object.assign(tv, { nom, vu: Date.now(), attente: null });
      tvs.set(id, tv);
      const e = frais(tv).shift();
      if (e) return send(res, 200, e);
      tv.attente = res;
      const t = setTimeout(() => { if (tv.attente === res) { tv.attente = null; tv.vu = Date.now(); send(res, 204, {}); } }, 25_000);
      res.on('close', () => { clearTimeout(t); if (tv.attente === res) { tv.attente = null; tv.vu = Date.now(); } });
      return;
    }

    // Site : TV du compte joignables
    if (m === 'GET' && p === '/api/cast/tv') {
      const tvs = [...tvsDe(compte)].filter(([, tv]) => tv.attente || Date.now() - tv.vu < EN_LIGNE)
        .map(([id, tv]) => ({ id, nom: tv.nom }));
      return send(res, 200, { tvs });
    }

    // Site : envoie la lecture en cours à une TV
    if (m === 'POST' && p === '/api/cast/envoyer') {
      const b = await corps(req);
      const tv = tvsDe(compte).get(String(b.tv || ''));
      if (!tv) return send(res, 404, { error: 'Cette TV n’est plus joignable. Ouvre Flexin dessus et réessaie.' });
      if (!/^[0-9a-f]{32}$/.test(String(b.item || ''))) return send(res, 400, { error: 'Titre invalide.' });
      const position = Math.max(0, Math.floor(Number(b.position) || 0)); // en millisecondes
      const envoi = { item: b.item, position, profil: user.id, de: user.name, at: Date.now() };
      // Un seul envoi en attente par TV : le dernier remplace les précédents
      tv.file = [envoi];
      if (tv.attente) { const r = tv.attente; tv.attente = null; tv.file = []; send(r, 200, envoi); }
      log(`cast : ${user.name} → ${tv.nom}`);
      return send(res, 200, { ok: true, nom: tv.nom });
    }
    return send(res, 404, { error: 'Introuvable' });
  }

  async function handle(req, res) {
    try { await routes(req, res); }
    catch (e) { log(`cast : ${e.message}`); if (!res.headersSent) send(res, e.status === 400 ? 400 : 500, { error: e.status === 400 ? e.message : 'Envoi impossible. Réessaie.' }); }
  }
  // Dashboard : commande pour l'appli d'une TV ({type: 'message', texte} ou {type: 'arret'}), retrouvée par l'identifiant
  // d'appareil de sa session Jellyfin (un profil y ajoute « -xxxxxxxx »). Vrai si la TV écoute.
  // Message à toutes les TV d'un compte qui écoutent (« ton film est disponible »)
  handle.envoyerCompte = (compteId, envoi) => {
    for (const tv of (comptes.get(compteId) || new Map()).values()) {
      const e = { ...envoi, item: '', profil: '', at: Date.now() };
      if (tv.attente) { const r = tv.attente; tv.attente = null; send(r, 200, e); } else tv.file = [e];
    }
  };
  handle.commande = (deviceId, envoi) => {
    for (const tvs of comptes.values()) for (const [id, tv] of tvs) {
      if (deviceId !== id && !String(deviceId).startsWith(id + '-')) continue;
      const e = { ...envoi, item: '', profil: '', at: Date.now() };
      if (tv.attente) { const r = tv.attente; tv.attente = null; send(r, 200, e); } else tv.file = [e];
      return true;
    }
    return false;
  };
  return handle;
};
