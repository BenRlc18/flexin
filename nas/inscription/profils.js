// Flexin — profils : plusieurs personnes sur un même compte, comme sur Netflix.
// Chaque profil est un utilisateur Jellyfin à part (caché de l'écran de connexion, mot de passe aléatoire gardé
// ici) : ses reprises, « Continuer à regarder », vus / pas vus et favoris lui sont propres, sans rien mélanger.
// Le compte principal (celui avec lequel on se connecte) est lui-même le premier profil.
// Profil enfant : Jellyfin ne lui montre que les films et séries tous publics (jusqu'à « 9+ »), rien de non classé,
// pas de TV en direct ; l'appli lui met en avant les dessins animés.
// Données dans /data/profils.json (mode 600) : {comptes: {idCompte: {nom, admin, avatar, profils: [{id, nom, avatar,
// enfant, pass, cree}]}}}. Les avatars sont des affiches de films de la bibliothèque (rien n'est copié ici).
const fs = require('fs');
const crypto = require('crypto');

// Avatars : affiche du film (Primary) découpée en rond — zoom en % de la largeur, cadrage x / y en % (comme
// background-size / background-position en CSS) ; le fond d'écran est l'image de fond (Backdrop) du même film.
const AVATARS = [
  ['ironman', 'Iron Man', 'Marvel', '74173b7b557a04d384bccc999f3b3344', 192, 50, 0],
  ['spiderman', 'Spider-Man', 'Marvel', '4e49faab4ddd52966e6464ecf3bfdee9', 143, 33, 12],
  ['avengers', 'Avengers', 'Marvel', 'f89c0267a281f61febf90cd2ee3e0287', 133, 50, 0],
  ['blackpanther', 'Black Panther', 'Marvel', 'f8312c08c973d863fb65d22a5f1acfc1', 333, 50, 0],
  ['thor', 'Thor', 'Marvel', '10be0e2fafb2f5778b0ce87b8ca5f312', 333, 47, 41],
  ['strange', 'Doctor Strange', 'Marvel', '28c5491e430350ea41fc5dcefac3887f', 333, 64, 21],
  ['deadpool', 'Deadpool', 'Marvel', 'ca260013a444ded8897a2e84fbd7a40e', 222, 54, 17],
  ['woody', 'Woody', 'Pixar', '9332fe2084f3596b03656423b3b7de5e', 286, 12, 57],
  ['joie', 'Joie', 'Pixar', '8d314f064ddf474f9cf47e00ca6291f2', 400, 50, 26],
  ['miguel', 'Miguel', 'Pixar', 'add07af6a0d19890ce8478bd52632e46', 286, 62, 43],
  ['sulli', 'Sulli', 'Pixar', '5b6fa4b9f24bb4fbbd24e71c56042709', 222, 50, 39],
  ['nemo', 'Nemo', 'Pixar', '43a512d5b91081309772973acb67a09f', 250, 37, 34],
  ['walle', 'WALL·E', 'Pixar', '14a0f3bc4765f26702d61a5acc95f301', 286, 19, 63],
  ['indestructibles', 'Indestructibles', 'Pixar', 'e5b3196cc638ca4506b7b753964ac3b5', 125, 50, 61],
  ['remy', 'Rémy', 'Pixar', '13f19caaadf3e0075342d59e02cacc11', 286, 42, 17],
  ['flash', 'Flash McQueen', 'Pixar', 'f01841ab82791555743bf5a1274704f2', 143, 83, 73],
  ['stitch', 'Stitch', 'Disney', 'b15a52006fde5ead7ebaff0c1baced13', 167, 37, 33],
  ['vaiana', 'Vaiana', 'Disney', 'ffa41abeed760ce3ec8d2bab7c6ea350', 333, 36, 15],
  ['mirabel', 'Mirabel', 'Disney', 'daa84726062ad0b298206a92f1709f19', 313, 50, 37],
  ['mufasa', 'Mufasa', 'Disney', 'd7cf921b76810337afa277ea018a6c46', 333, 50, 35],
  ['raiponce', 'Raiponce', 'Disney', '3dbef1186ea2302cd0aefafb9f711af8', 333, 46, 35],
  ['judy', 'Judy & Nick', 'Disney', '663743dd36a901f0ba4324c345553fcb', 278, 19, 71],
  ['aladdin', 'Aladdin', 'Disney', '6dc3dc464c769bc79531f7ef4aa86041', 278, 50, 43],
  ['grogu', 'Grogu', 'Star Wars', '5b43a36334e21c56bbe5016b4a734b80', 313, 10, 12],
].map(([cle, nom, univers, item, z, x, y]) => ({ cle, nom, univers, item, z, x, y }));
const AVATAR_PAR_DEFAUT = 'stitch';
const MAX_PROFILS = 6; // compte principal compris
// Profil enfant : classement maximum (Jellyfin : TP / U = 0, 6+, 9+ ; « Interdit aux moins de 10 ans » = 10)
const ENFANT_MAX = 9;
const NON_CLASSES = ['Movie', 'Trailer', 'Series', 'LiveTvChannel', 'LiveTvProgram', 'ChannelContent', 'Other'];

module.exports = function profils({ DATA, JF, jf, log, send }) {
  const FICHIER = `${DATA}/profils.json`;
  const lire = () => { try { return JSON.parse(fs.readFileSync(FICHIER, 'utf8')); } catch { return { comptes: {} }; } };
  const ecrire = (v) => { fs.writeFileSync(FICHIER + '.tmp', JSON.stringify(v, null, 2), { mode: 0o600 }); fs.renameSync(FICHIER + '.tmp', FICHIER); };
  const avatarOk = (c) => AVATARS.some(a => a.cle === c);

  // Profil → compte : {compte, profil} (profil null pour le compte principal lui-même)
  function rattache(id) {
    const d = lire();
    if (d.comptes[id]) return { compte: id, profil: null, d };
    for (const [cid, c] of Object.entries(d.comptes)) {
      const p = c.profils.find(x => x.id === id);
      if (p) return { compte: cid, profil: p, d };
    }
    return { compte: id, profil: null, d };
  }

  // Pour la TV en direct : un profil adulte a les mêmes accès que son compte (codes, serveurs des admins) ;
  // un profil enfant n'y a pas accès (null).
  function identiteTv(user) {
    const { compte, profil, d } = rattache(user.id);
    if (!profil) return user;
    if (profil.enfant) return null;
    const c = d.comptes[compte];
    return { id: compte, name: `${c.nom} (${profil.nom})`, admin: !!c.admin };
  }

  // Appelant : jeton Jellyfin de l'appli (compte ou profil), vérifié auprès de Jellyfin (gardé 5 min)
  const cache = new Map();
  async function qui(req) {
    const a = String(req.headers['authorization'] || req.headers['x-emby-authorization'] || '');
    const token = (/Token="([^"]+)"/.exec(a) || [])[1] || req.headers['x-emby-token'];
    if (!token || !/^[A-Za-z0-9]{16,64}$/.test(token)) return null;
    const hit = cache.get(token);
    if (hit && Date.now() - hit.at < 300_000) return hit.user;
    const r = await fetch(`${JF}/Users/Me`, { headers: { Authorization: `MediaBrowser Token="${token}"`, Accept: 'application/json' } });
    const user = r.ok ? await r.json().then(u => ({ id: u.Id, name: u.Name, admin: !!u.Policy?.IsAdministrator })) : null;
    if (cache.size > 500) cache.clear();
    cache.set(token, { at: Date.now(), user });
    return user;
  }

  // Compte de l'appelant, créé dans le fichier au premier passage (avatar par défaut)
  function compteDe(user) {
    const { compte, profil, d } = rattache(user.id);
    if (!d.comptes[compte]) {
      d.comptes[compte] = { nom: user.name, admin: user.admin, avatar: AVATAR_PAR_DEFAUT, profils: [] };
      ecrire(d);
    } else if (!profil && (d.comptes[compte].admin !== user.admin || d.comptes[compte].nom !== user.name)) {
      Object.assign(d.comptes[compte], { admin: user.admin, nom: user.name });
      ecrire(d);
    }
    return { id: compte, profil, d, c: d.comptes[compte] };
  }

  const vue = (id, c) => ({
    // configure : le compte a choisi son avatar (sinon, premier lancement : l'appli ouvre la création du profil)
    compte: { id, nom: c.nom, avatar: c.avatar, configure: !!c.configure },
    profils: [{ id, nom: c.nom, avatar: c.avatar, enfant: false, principal: true },
      ...c.profils.map(p => ({ id: p.id, nom: p.nom, avatar: p.avatar, enfant: !!p.enfant, principal: false }))],
  });

  const nomOk = (s) => String(s || '').normalize('NFC').replace(/\s+/g, ' ').trim().slice(0, 20);
  // Nom Jellyfin (unique, caractères acceptés par Jellyfin) : « BenRlc - Léa »
  function nomJellyfin(compteNom, nom, pris) {
    const base = `${compteNom} - ${nom}`.replace(/[^\p{L}\p{N} ._@'-]/gu, '').slice(0, 60).trim();
    let n = base, k = 2;
    while (pris.has(n.toLowerCase())) n = `${base} ${k++}`;
    return n;
  }
  function politique(modele, enfant) {
    return {
      ...modele, IsAdministrator: false, IsHidden: true, IsDisabled: false,
      EnableContentDeletion: false, EnableContentDeletionFromFolders: [], EnableUserPreferenceAccess: true,
      MaxParentalRating: enfant ? ENFANT_MAX : (modele.MaxParentalRating ?? null),
      BlockUnratedItems: enfant ? NON_CLASSES : (modele.BlockUnratedItems || []),
      EnableLiveTvAccess: enfant ? false : modele.EnableLiveTvAccess,
      EnableLiveTvManagement: false, EnableRemoteControlOfOtherUsers: false, EnableCollectionManagement: false,
    };
  }

  // En-tête d'appareil de l'appelant, repris pour la connexion du profil (la session apparaît au nom de la TV)
  function appareil(req, profilId) {
    const a = String(req.headers['authorization'] || req.headers['x-emby-authorization'] || '');
    const champ = (k) => ((new RegExp(`${k}="([^"]*)"`)).exec(a) || [])[1];
    const dev = (champ('DeviceId') || 'flexin-web').slice(0, 80);
    return `MediaBrowser Client="${champ('Client') || 'Flexin'}", Device="${champ('Device') || 'Flexin'}", DeviceId="${dev}-${profilId.slice(0, 8)}", Version="${champ('Version') || '1'}"`;
  }

  const corps = (req) => new Promise((ok, ko) => {
    let raw = '';
    req.on('data', c => { raw += c; if (raw.length > 4096) req.destroy(); });
    req.on('end', () => { try { ok(JSON.parse(raw || '{}')); } catch { ko(Object.assign(new Error('Requête invalide.'), { status: 400 })); } });
    req.on('error', ko);
  });

  let file = Promise.resolve();
  const enSerie = (fn) => (file = file.then(fn, fn));

  async function routes(req, res) {
    const p = new URL(req.url, 'http://x').pathname;
    const m = req.method;
    const user = await qui(req);
    if (!user) return send(res, 401, { error: 'Connecte-toi d’abord.' });

    if (m === 'GET' && p === '/api/profils/avatars') return send(res, 200, { avatars: AVATARS });

    const moi = compteDe(user);
    if (m === 'GET' && p === '/api/profils') return send(res, 200, vue(moi.id, moi.c));
    // Un profil enfant ne gère pas les profils (il peut seulement changer de profil)
    const gerer = () => !moi.profil?.enfant;

    if (m === 'POST' && p === '/api/profils') {
      if (!gerer()) return send(res, 403, { error: 'Un profil enfant ne peut pas créer de profil.' });
      const b = await corps(req);
      const nom = nomOk(b.nom);
      if (!nom) return send(res, 400, { error: 'Donne un nom au profil.' });
      const avatar = avatarOk(b.avatar) ? b.avatar : AVATAR_PAR_DEFAUT;
      return enSerie(async () => {
        const d = lire(); const c = d.comptes[moi.id];
        if (c.profils.length + 1 >= MAX_PROFILS) return send(res, 400, { error: `${MAX_PROFILS} profils au maximum par compte.` });
        if ([c.nom, ...c.profils.map(x => x.nom)].some(n => n.toLowerCase() === nom.toLowerCase())) return send(res, 409, { error: 'Ce nom de profil existe déjà.' });
        const users = await jf('GET', '/Users');
        const modele = users.find(u => u.Id === moi.id);
        if (!modele) return send(res, 404, { error: 'Compte introuvable.' });
        const pass = crypto.randomBytes(24).toString('base64url');
        const cree = await jf('POST', '/Users/New', { Name: nomJellyfin(c.nom, nom, new Set(users.map(u => u.Name.toLowerCase()))), Password: pass });
        try { await jf('POST', `/Users/${cree.Id}/Policy`, politique(modele.Policy, !!b.enfant)); }
        catch (e) { await jf('DELETE', `/Users/${cree.Id}`).catch(() => {}); throw e; }
        c.profils.push({ id: cree.Id, nom, avatar, enfant: !!b.enfant, pass, cree: new Date().toISOString() });
        ecrire(d);
        log(`profil « ${nom} »${b.enfant ? ' (enfant)' : ''} créé sur le compte ${c.nom}`);
        return send(res, 201, vue(moi.id, c));
      });
    }

    let mm;
    if ((mm = /^\/api\/profils\/([0-9a-f]{32})(\/connexion)?$/.exec(p))) {
      const id = mm[1];
      const d = lire(); const c = d.comptes[moi.id];
      const principal = id === moi.id;
      const prof = c.profils.find(x => x.id === id);
      if (!principal && !prof) return send(res, 404, { error: 'Profil introuvable.' });

      // Passer sur ce profil : jeton Jellyfin du profil pour cet appareil
      if (m === 'POST' && mm[2]) {
        if (principal) return send(res, 400, { error: 'Le compte principal se reprend avec sa propre connexion.' });
        const r = await fetch(`${JF}/Users/AuthenticateByName`, {
          method: 'POST',
          headers: { Authorization: appareil(req, id), 'Content-Type': 'application/json', Accept: 'application/json' },
          body: JSON.stringify({ Username: (await jf('GET', `/Users/${id}`)).Name, Pw: prof.pass }),
        });
        if (!r.ok) { log(`profil « ${prof.nom} » : connexion refusée par Jellyfin (HTTP ${r.status})`); return send(res, 502, { error: 'Connexion au profil impossible.' }); }
        const a = await r.json();
        return send(res, 200, { token: a.AccessToken, userId: a.User.Id, nom: prof.nom, enfant: !!prof.enfant, avatar: prof.avatar });
      }

      if (!gerer()) return send(res, 403, { error: 'Un profil enfant ne peut pas modifier les profils.' });
      if (m === 'POST' && !mm[2]) {
        const b = await corps(req);
        return enSerie(async () => {
          const d2 = lire(); const c2 = d2.comptes[moi.id];
          const cible = principal ? c2 : c2.profils.find(x => x.id === id);
          if (b.avatar !== undefined && avatarOk(b.avatar)) cible.avatar = b.avatar;
          if (principal) c2.configure = true;
          if (!principal && b.nom !== undefined) {
            const nom = nomOk(b.nom);
            if (!nom) return send(res, 400, { error: 'Donne un nom au profil.' });
            if ([c2.nom, ...c2.profils.filter(x => x.id !== id).map(x => x.nom)].some(n => n.toLowerCase() === nom.toLowerCase())) return send(res, 409, { error: 'Ce nom de profil existe déjà.' });
            if (nom !== cible.nom) {
              const u = await jf('GET', `/Users/${id}`);
              const pris = new Set((await jf('GET', '/Users')).filter(x => x.Id !== id).map(x => x.Name.toLowerCase()));
              await jf('POST', `/Users/${id}`, { ...u, Name: nomJellyfin(c2.nom, nom, pris) });
              cible.nom = nom;
            }
          }
          if (!principal && b.enfant !== undefined && !!b.enfant !== !!cible.enfant) {
            const modele = await jf('GET', `/Users/${moi.id}`);
            await jf('POST', `/Users/${id}/Policy`, politique(modele.Policy, !!b.enfant));
            cible.enfant = !!b.enfant;
          }
          ecrire(d2);
          return send(res, 200, vue(moi.id, c2));
        });
      }
      if (m === 'DELETE' && !mm[2]) {
        if (principal) return send(res, 400, { error: 'Le compte principal ne se supprime pas ici.' });
        if (moi.profil?.id === id) return send(res, 400, { error: 'Change de profil avant de supprimer celui-ci.' });
        return enSerie(async () => {
          await jf('DELETE', `/Users/${id}`).catch(e => { if (e.status !== 404) throw e; });
          const d2 = lire(); const c2 = d2.comptes[moi.id];
          c2.profils = c2.profils.filter(x => x.id !== id);
          ecrire(d2);
          log(`profil « ${prof.nom} » supprimé du compte ${c2.nom}`);
          return send(res, 200, vue(moi.id, c2));
        });
      }
    }
    return send(res, 404, { error: 'Introuvable' });
  }

  return {
    identiteTv,
    // Tout le fichier des profils (Dashboard des admins)
    donnees: () => lire(),
    // Retire un compte et ses profils du fichier (après leur suppression dans Jellyfin)
    oublier: (id) => enSerie(async () => { const d = lire(); delete d.comptes[id]; ecrire(d); }),
    qui,
    // Compte d'un utilisateur Jellyfin (lui-même si c'est un compte principal, son compte si c'est un profil)
    compteId: (id) => rattache(id).compte,
    // Compte d'un utilisateur, avec son nom et s'il est admin, et si c'est un profil enfant
    compteDe: (user) => {
      const { compte, profil, d } = rattache(user.id);
      const c = d.comptes[compte];
      return { id: compte, nom: c?.nom || user.name, admin: c ? !!c.admin : !!user.admin, enfant: !!profil?.enfant };
    },
    async handle(req, res) {
      try { await routes(req, res); }
      catch (e) { log(`profils : ${e.message}`); if (!res.headersSent) send(res, e.status === 400 ? 400 : 500, { error: e.status === 400 ? e.message : 'Le serveur n’a pas pu enregistrer le profil. Réessaie plus tard.' }); }
    },
  };
};
