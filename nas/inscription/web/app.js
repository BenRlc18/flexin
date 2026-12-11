// Flexin web — la même appli que sur la TV, dans le navigateur.
// Parle directement à Jellyfin (CORS ouvert) ; l'inscription et les fonds de connexion passent par /api du même site.
'use strict';

const DEFAULT_SERVER = 'https://jellyfin.example.com';
const VERSION = '1.0.0';
const FIELDS = 'Overview,Genres,ProductionYear,OfficialRating,CommunityRating,CriticRating,ParentId,ChildCount';

// ---------- Stockage (le navigateur peut le refuser : tout marche sans) ----------
const store = {
  get(k, d = null) { try { const v = localStorage.getItem('flexin.' + k); return v === null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { v === null ? localStorage.removeItem('flexin.' + k) : localStorage.setItem('flexin.' + k, JSON.stringify(v)); } catch {} },
};
const tab = {
  get(k) { try { const v = sessionStorage.getItem('flexin.' + k); return v === null ? null : JSON.parse(v); } catch { return null; } },
  set(k, v) { try { v === null ? sessionStorage.removeItem('flexin.' + k) : sessionStorage.setItem('flexin.' + k, JSON.stringify(v)); } catch {} },
};

// ---------- Session ----------
const S = {
  deviceId: store.get('deviceId') || (() => { const id = (crypto.randomUUID ? crypto.randomUUID() : String(Math.random()).slice(2) + Date.now()); store.set('deviceId', id); return id; })(),
  get server() { return store.get('server', DEFAULT_SERVER); },
  set server(v) { store.set('server', v.trim().replace(/\/+$/, '')); },
  get remember() { return store.get('remember', true); },
  set remember(v) { store.set('remember', v); },
  get auth() { return tab.get('auth') || store.get('auth'); }, // {token, userId, userName}
  set auth(v) { tab.set('auth', v); store.set('auth', v && this.remember ? v : null); },
  get token() { return this.auth?.token; },
  get uid() { return this.auth?.userId; },
  get userName() { return this.auth?.userName || store.get('lastUser', ''); },
  get isDefault() { return this.server === DEFAULT_SERVER; },
  // Profils : le compte de la connexion ({id, nom, token}) ; auth est le profil en cours (enfant : accueil des petits)
  get compte() { return tab.get('compte') || store.get('compte'); },
  set compte(v) { tab.set('compte', v); store.set('compte', v && this.remember ? v : null); },
  get enfant() { return !!this.auth?.enfant; },
  // Réglage propre au profil en cours (le compte principal garde les anciennes clés)
  pk(k) { const c = this.compte; return c && this.uid && this.uid !== c.id ? `${this.uid}:${k}` : k; },
  get avatar() { return store.get(this.pk('avatar')); },
  set avatar(v) { store.set(this.pk('avatar'), v); },
  pref(k, d) { return store.get('pref.' + this.pk(k), d); },
  setPref(k, v) { store.set('pref.' + this.pk(k), v); },
};
// Anciennes connexions : le compte connecté devient le compte principal
if (S.token && !S.compte) S.compte = { id: S.uid, nom: S.userName, token: S.token };

function deviceName() {
  const ua = navigator.userAgent;
  const b = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'Navigateur';
  const os = /iPhone|iPad/.test(ua) ? 'iOS' : /Android/.test(ua) ? 'Android' : /Mac OS X/.test(ua) ? 'Mac' : /Windows/.test(ua) ? 'Windows' : /Linux/.test(ua) ? 'Linux' : '';
  return `${b}${os ? ' ' + os : ''}`;
}
const authHeader = (tok = S.token) => `MediaBrowser Client="Flexin Web", Device="${deviceName()}", DeviceId="${S.deviceId}", Version="${VERSION}"` + (tok ? `, Token="${tok}"` : '');

// ---------- API Jellyfin ----------
class HttpError extends Error { constructor(status, msg) { super(msg); this.status = status; } }
async function api(method, path, body, opts = {}) {
  let r;
  try {
    r = await fetch(S.server + path, {
      method,
      headers: { Authorization: authHeader(), Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) },
      body: body !== undefined ? JSON.stringify(body) : undefined,
      keepalive: !!opts.keepalive,
    });
  } catch { throw new HttpError(0, 'Le serveur ne répond pas. Vérifie ta connexion.'); }
  if (r.status === 401) {
    if (S.token && !opts.noLogout) { S.auth = null; go('#/connexion'); }
    throw new HttpError(401, 'Identifiants refusés.');
  }
  if (!r.ok) throw new HttpError(r.status, `Erreur serveur ${r.status}`);
  const t = await r.text();
  return t ? JSON.parse(t) : {};
}
const get = (p) => api('GET', p);
const enc = encodeURIComponent;

const J = {
  views: () => get(`/Users/${S.uid}/Views`).then(r => r.Items || []),
  resume: () => get(`/Users/${S.uid}/Items/Resume?Limit=16&MediaTypes=Video&Fields=${FIELDS}`).then(r => r.Items || []),
  // Épisodes à suivre : pour chaque série, l'épisode qui suit le DERNIER regardé (Jellyfin prend le plus avancé)
  async nextUp() {
    const r = await get(`/Users/${S.uid}/Items?IncludeItemTypes=Episode&Recursive=true&Filters=IsPlayed&SortBy=DatePlayed&SortOrder=Descending&Limit=60&Fields=${FIELDS}`);
    const seen = new Set(), last = [];
    for (const e of r.Items || []) { if (e.SeriesId && !seen.has(e.SeriesId)) { seen.add(e.SeriesId); last.push(e); } }
    // L'épisode suivant porte la date de l'épisode regardé, pour le comparer aux épisodes en cours
    const next = await Promise.all(last.slice(0, 12).map(e => J.nextEpisode(e).then(n => n && { ...n, UserData: { ...(n.UserData || {}), LastPlayedDate: e.UserData?.LastPlayedDate } }).catch(() => null)));
    return next.filter(Boolean);
  },
  // Épisode qui suit [ep] (saison suivante comprise, hors spéciaux)
  async nextEpisode(ep) {
    if (!ep.SeriesId) return null;
    const r = await get(`/Shows/${ep.SeriesId}/Episodes?UserId=${S.uid}&StartItemId=${ep.Id}&Limit=6&Fields=${FIELDS}`);
    return (r.Items || []).filter(e => e.Id !== ep.Id).find(e => e.ParentIndexNumber !== 0 || ep.ParentIndexNumber === 0) || null;
  },
  // Lecture aléatoire : un épisode au hasard de la série, toutes saisons (hors spéciaux), autre que [exclude]
  async randomEpisode(sid, exclude) {
    const all = ((await get(`/Shows/${sid}/Episodes?UserId=${S.uid}&Fields=${FIELDS}`)).Items || []).filter(e => e.ParentIndexNumber !== 0 && e.Id !== exclude);
    return all.length ? all[Math.floor(Math.random() * all.length)] : null;
  },
  // Intro / récap / générique repérés par le plugin Intro Skipper (en secondes)
  async segments(id) {
    const r = await get(`/MediaSegments/${id}`).catch(() => ({}));
    const kind = { Intro: 'intro', 5: 'intro', Recap: 'recap', 3: 'recap', Outro: 'outro', 4: 'outro' };
    return (r.Items || []).map(x => ({ kind: kind[x.Type], start: x.StartTicks / 1e7, end: x.EndTicks / 1e7 })).filter(x => x.kind && x.end > x.start);
  },
  markPlayed: (id) => api('POST', `/UserPlayedItems/${id}?userId=${S.uid}`, undefined, { noLogout: true }),
  removeFromResume: (id) => api('POST', `/UserItems/${id}/UserData?userId=${S.uid}`, { PlaybackPositionTicks: 0 }, { noLogout: true }),
  latest: (pid) => get(`/Users/${S.uid}/Items/Latest?ParentId=${pid}&Limit=20&Fields=${FIELDS}`),
  featured: () => get(`/Users/${S.uid}/Items?IncludeItemTypes=Movie,Series&Recursive=true&SortBy=Random&Limit=8&ImageTypes=Backdrop,Logo&MinCommunityRating=6.5&Fields=${FIELDS}`).then(r => r.Items || []),
  async daily(search, name) {
    const cols = (await get(`/Users/${S.uid}/Items?IncludeItemTypes=BoxSet&Recursive=true&SearchTerm=${enc(search)}`)).Items || [];
    const col = cols.find(c => c.Name.endsWith(name));
    return col ? ((await get(`/Users/${S.uid}/Items?ParentId=${col.Id}&Fields=${FIELDS}`)).Items || []) : [];
  },
  item: (id) => get(`/Users/${S.uid}/Items/${id}?Fields=${FIELDS},MediaSources,MediaStreams,Path,People`),
  library: (pid) => get(`/Users/${S.uid}/Items?ParentId=${pid}&IncludeItemTypes=Movie,Series&Recursive=true&SortBy=SortName&SortOrder=Ascending&Fields=ProductionYear,Genres,DateCreated,PremiereDate,CommunityRating&EnableImageTypes=Primary,Backdrop&ImageTypeLimit=1`).then(r => r.Items || []),
  favorites: () => get(`/Users/${S.uid}/Items?Filters=IsFavorite&Recursive=true&IncludeItemTypes=Movie,Series&SortBy=DateCreated&SortOrder=Descending&Fields=ProductionYear,Genres,DateCreated,PremiereDate,CommunityRating`).then(r => r.Items || []),
  search: (q) => get(`/Users/${S.uid}/Items?SearchTerm=${enc(q)}&Recursive=true&IncludeItemTypes=Movie,Series&Limit=60&Fields=ProductionYear`).then(r => r.Items || []),
  seasons: (sid) => get(`/Shows/${sid}/Seasons?UserId=${S.uid}&Fields=${FIELDS}`).then(r => r.Items || []),
  episodes: (sid, season) => get(`/Shows/${sid}/Episodes?UserId=${S.uid}&SeasonId=${season}&Fields=${FIELDS}`).then(r => r.Items || []),
  similar: (id, limit = 16) => get(`/Items/${id}/Similar?UserId=${S.uid}&Limit=${limit}&Fields=${FIELDS}`).then(r => r.Items || []),
  // « Vous pourriez aimer… » : titres proches de ce que le profil a regardé ces 90 derniers jours (films, et séries des
  // épisodes vus). Ceux qui reviennent souvent, et ceux liés aux visionnages récents, passent devant ; déjà vus écartés.
  // Films et séries mélangés (chaque rubrique garde les siens). Gardé 10 minutes.
  async suggestions() {
    const c = J._sugg;
    if (c && c.uid === S.uid && Date.now() - c.at < 600_000) return c.list;
    const depuis = new Date(Date.now() - 90 * 864e5).toISOString().slice(0, 19);
    const vus = ((await get(`/Users/${S.uid}/Items?IncludeItemTypes=Movie,Episode&Recursive=true&Filters=IsPlayed&SortBy=DatePlayed&SortOrder=Descending&Limit=200&Fields=ProductionYear`)).Items || [])
      .filter(i => (i.UserData?.LastPlayedDate || '') >= depuis);
    const graines = [...new Set(vus.map(i => i.Type === 'Episode' ? i.SeriesId : i.Id).filter(Boolean))].slice(0, 12);
    const listes = await Promise.all(graines.map(g => J.similar(g, 20).catch(() => [])));
    const ecartes = new Set([...graines, ...vus.map(i => i.Id)]);
    const score = new Map(), parId = new Map();
    listes.forEach((l, k) => {
      const poids = 1 / (1 + k * 0.15);
      l.forEach((it, rang) => {
        if (ecartes.has(it.Id) || it.UserData?.Played) return;
        parId.set(it.Id, it);
        score.set(it.Id, (score.get(it.Id) || 0) + poids * (1 - rang / 40));
      });
    });
    const list = [...score].sort((a, b) => b[1] - a[1]).map(([id]) => parId.get(id));
    J._sugg = { uid: S.uid, at: Date.now(), list };
    return list;
  },
  setFavorite: (id, on) => api(on ? 'POST' : 'DELETE', `/Users/${S.uid}/FavoriteItems/${id}`),
};

// ---------- Images (lisibles sans connexion) ----------
const dpr = Math.min(window.devicePixelRatio || 1, 2);
const img = (id, type = 'Primary', w = 400) => `${S.server}/Items/${id}/Images/${type}?maxWidth=${Math.round(w * dpr)}&quality=85`;
const bgWidth = () => Math.min(3840, Math.round(window.innerWidth * dpr / 480) * 480 || 1920);
function backdrop(it) {
  if (it.BackdropImageTags?.length) return img(it.Id, 'Backdrop/0', bgWidth() / dpr);
  if (it.ParentBackdropItemId) return img(it.ParentBackdropItemId, 'Backdrop/0', bgWidth() / dpr);
  return null;
}
function logo(it) {
  if (it.ImageTags?.Logo) return img(it.Id, 'Logo', 600);
  if (it.ParentLogoItemId) return img(it.ParentLogoItemId, 'Logo', 600);
  return null;
}
const poster = (it) => it.Type === 'Episode' && it.SeriesId ? img(it.SeriesId, 'Primary', 260) : img(it.Id, 'Primary', 260);
function thumb(it) {
  if (it.Type === 'Episode' && it.ImageTags?.Primary) return img(it.Id, 'Primary', 400);
  if (it.ImageTags?.Thumb) return img(it.Id, 'Thumb', 400);
  if (it.ParentThumbItemId) return img(it.ParentThumbItemId, 'Thumb', 400);
  if (it.BackdropImageTags?.length) return img(it.Id, 'Backdrop/0', 400);
  if (it.ParentBackdropItemId) return img(it.ParentBackdropItemId, 'Backdrop/0', 400);
  return img(it.Id, 'Primary', 400);
}

// ---------- Construction du DOM (jamais de HTML venu des données) ----------
function h(tag, attrs, ...kids) {
  const e = document.createElement(tag);
  if (attrs) for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k.startsWith('__')) e[k] = v; // donnée attachée à l'élément (ex. le titre d'une carte)
    else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k === 'class') e.className = v;
    else if (k === 'style') e.style.cssText = v;
    else if (k === 'dataset') Object.assign(e.dataset, v);
    else if (k in e && typeof v !== 'string') e[k] = v;
    else e.setAttribute(k, v === true ? '' : v);
  }
  for (const c of kids.flat(Infinity)) if (c != null && c !== false) e.append(c instanceof Node ? c : String(c));
  return e;
}
const SVGNS = 'http://www.w3.org/2000/svg';
const ICONS = {
  play: 'M8 5v14l11-7z',
  pause: 'M6 5h4v14H6zM14 5h4v14h-4z',
  back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z',
  left: 'M15.41 7.41 14 6l-6 6 6 6 1.41-1.41L10.83 12z',
  right: 'M8.59 16.59 10 18l6-6-6-6-1.41 1.41L13.17 12z',
  add: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z',
  check: 'M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z',
  search: 'M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z',
  info: 'M11 7h2v2h-2zm0 4h2v6h-2zm1-9C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8z',
  replay: 'M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z',
  rew: 'M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z',
  fwd: 'M12 5V1l5 5-5 5V7c-3.31 0-6 2.69-6 6s2.69 6 6 6 6-2.69 6-6h2c0 4.42-3.58 8-8 8s-8-3.58-8-8 3.58-8 8-8z',
  audio: 'M3 9v6h4l5 5V4L7 9H3zm13.5 3A4.5 4.5 0 0 0 14 7.97v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z',
  mute: 'M16.5 12A4.5 4.5 0 0 0 14 7.97v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51A8.8 8.8 0 0 0 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3 3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06a8.99 8.99 0 0 0 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4 9.91 6.09 12 8.18V4z',
  subs: 'M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zM4 12h4v2H4v-2zm10 6H4v-2h10v2zm6 0h-4v-2h4v2zm0-4H10v-2h10v2z',
  hq: 'M19 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-8 12H9.5v-2h-2v2H6V9h1.5v2.5h2V9H11v6zm7-1c0 .55-.45 1-1 1h-.75v1.5h-1.5V15H14c-.55 0-1-.45-1-1v-4c0-.55.45-1 1-1h3c.55 0 1 .45 1 1v4zm-3.5-.5h2v-3h-2v3z',
  full: 'M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z',
  airplay: 'M6 22h12l-6-6-6 6zM21 3H3c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h4v-2H3V5h18v12h-4v2h4c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2z',
  cast: 'M21 3H3c-1.1 0-2 .9-2 2v3h2V5h18v14h-7v2h7c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zM1 18v3h3c0-1.66-1.34-3-3-3zm0-4v2c2.76 0 5 2.24 5 5h2c0-3.87-3.13-7-7-7zm0-4v2c4.97 0 9 4.03 9 9h2c0-6.08-4.93-11-11-11z',
  unfull: 'M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z',
  eye: 'M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17a5 5 0 1 1 0-10 5 5 0 0 1 0 10zm0-8a3 3 0 1 0 0 6 3 3 0 0 0 0-6z',
  eyeoff: 'M12 7a5 5 0 0 1 5 5c0 .65-.13 1.26-.36 1.83l2.92 2.92A11.82 11.82 0 0 0 23 12c-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46A11.8 11.8 0 0 0 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55A2.82 2.82 0 0 0 9 12a3 3 0 0 0 3 3c.22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53a5 5 0 0 1-5-5c0-.79.2-1.53.53-2.2zm4.31-.78 3.15 3.15.02-.16a3 3 0 0 0-3-3l-.17.01z',
  plus: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z',
  dash: 'M3 13h8V3H3v10zm0 8h8v-6H3v6zm10 0h8V11h-8v10zm0-18v6h8V3h-8z',
  gear: 'M19.14 12.94a7.07 7.07 0 0 0 0-1.88l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.49.49 0 0 0-.59-.22l-2.39.96a7.03 7.03 0 0 0-1.62-.94l-.36-2.54a.48.48 0 0 0-.48-.41h-3.84a.48.48 0 0 0-.47.41l-.36 2.54a7.4 7.4 0 0 0-1.62.94l-2.39-.96a.48.48 0 0 0-.59.22L2.74 8.87a.47.47 0 0 0 .12.61l2.03 1.58a7.4 7.4 0 0 0 0 1.88l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54a7.4 7.4 0 0 0 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32a.47.47 0 0 0-.12-.61l-2.01-1.58zM12 15.6A3.6 3.6 0 1 1 12 8.4a3.6 3.6 0 0 1 0 7.2z',
  user: 'M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z',
  logout: 'M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z',
  next: 'M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z',
  lang: 'M12.87 15.07l-2.54-2.51.03-.03A17.52 17.52 0 0 0 14.07 6H17V4h-7V2H8v2H1v1.99h11.17C11.5 7.92 10.44 9.75 9 11.35 8.07 10.32 7.3 9.19 6.69 8h-2c.73 1.63 1.73 3.17 2.98 4.56l-5.09 5.02L4 19l5-5 3.11 3.11.76-2.04zM18.5 10h-2L12 22h2l1.12-3h4.75L21 22h2l-4.5-12zm-2.62 7l1.62-4.33L19.12 17h-3.24z',
  shuffle: 'M10.59 9.17 5.41 4 4 5.41l5.17 5.17 1.42-1.41zM14.5 4l2.04 2.04L4 18.59 5.41 20 17.96 7.46 20 9.5V4h-5.5zm.33 9.41-1.41 1.41 3.13 3.13L14.5 20H20v-5.5l-2.04 2.04-3.13-3.13z',
  close: 'M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  star: 'M12 17.27 18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z',
};
function icon(name) {
  const s = document.createElementNS(SVGNS, 'svg');
  s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('aria-hidden', 'true'); s.setAttribute('fill', 'currentColor');
  const p = document.createElementNS(SVGNS, 'path'); p.setAttribute('d', ICONS[name]); s.append(p);
  return s;
}
function logoMark(size) {
  const wrap = h('span', { class: 'logo', style: size ? `font-size:${size}px` : null });
  const s = document.createElementNS(SVGNS, 'svg');
  s.setAttribute('viewBox', '0 0 112 112'); s.setAttribute('aria-hidden', 'true');
  const add = (tag, a) => { const e = document.createElementNS(SVGNS, tag); for (const k in a) e.setAttribute(k, a[k]); s.append(e); };
  add('circle', { cx: 56, cy: 56, r: 50, fill: 'none', stroke: '#7CC4FF', 'stroke-width': 5, class: 'halo' });
  add('circle', { cx: 56, cy: 56, r: 38, fill: 'none', stroke: '#7CC4FF', 'stroke-opacity': .7, 'stroke-width': 7 });
  add('circle', { cx: 56, cy: 56, r: 26, fill: '#fff' });
  add('path', { d: 'M50 44 L68 56 L50 68Z', fill: '#070B14' });
  wrap.append(s, 'Flexin');
  return wrap;
}
const ARIA = { left: 'Précédent', right: 'Suivant', add: 'Ajouter à ma liste', check: 'Retirer de ma liste', replay: 'Reprendre du début' };
const pill = (label, ic, onclick, cls = '') => h('button', { class: `pill ${cls}`, onclick, type: 'button', 'aria-label': label ? null : (ARIA[ic] || ic) }, ic ? icon(ic) : null, label);
const fill = (el, ...kids) => el.replaceChildren(...kids.flat(Infinity).filter(k => k != null && k !== false));
const spinner = () => h('div', { class: 'center' }, h('div', { class: 'spinner', role: 'status', 'aria-label': 'Chargement' }));

// ---------- Mise en forme (comme MediaInfo.kt) ----------
const FR = new Set(['fre', 'fra', 'fr']);
const isFrench = (c) => FR.has((c || '').toLowerCase());
const LANGS = { fre: 'Français', fra: 'Français', fr: 'Français', eng: 'Anglais', en: 'Anglais', spa: 'Espagnol', ger: 'Allemand', deu: 'Allemand', ita: 'Italien', jpn: 'Japonais', kor: 'Coréen', chi: 'Chinois', zho: 'Chinois', por: 'Portugais', dut: 'Néerlandais', nld: 'Néerlandais', rus: 'Russe', ara: 'Arabe' };
function languageName(code) {
  const c = (code || '').toLowerCase();
  if (!c || c === 'und') return 'Langue inconnue';
  if (LANGS[c]) return LANGS[c];
  try { const n = new Intl.DisplayNames(['fr'], { type: 'language' }).of(c); if (n && n.toLowerCase() !== c) return n[0].toUpperCase() + n.slice(1); } catch {}
  return c.toUpperCase();
}
function audioCodecLabel(s) {
  const hint = `${s.Profile || ''} ${s.DisplayTitle || ''} ${s.Title || ''}`;
  const atmos = /atmos/i.test(hint);
  const c = (s.Codec || '').toLowerCase();
  let base = { truehd: 'TrueHD', eac3: 'Dolby Digital+', ac3: 'Dolby Digital', aac: 'AAC', flac: 'FLAC', opus: 'Opus', mp3: 'MP3' }[c];
  if (c === 'dts') base = /DTS[:-]X/i.test(hint) ? 'DTS:X' : (/MA|HD/.test(hint) ? 'DTS-HD MA' : 'DTS');
  if (!base) base = c ? c.toUpperCase() : 'Audio';
  return atmos && !base.includes('Atmos') ? base + ' Atmos' : base;
}
const channelsLabel = (ch) => ({ 1: 'Mono', 2: 'Stéréo', 6: '5.1', 7: '6.1', 8: '7.1' }[ch] || (ch ? `${ch} canaux` : null));
function resolutionLabel(w = 0, h = 0) {
  if (w >= 3200 || h >= 2000) return '4K';
  if (w >= 1800 || h >= 1000) return '1080p';
  if (w >= 1200 || h >= 700) return '720p';
  return w > 0 ? 'SD' : null;
}
function rangeLabels(s) {
  const r = s.VideoRangeType || '', out = [];
  if (r.startsWith('DOVI')) out.push('Dolby Vision');
  if (/HDR10Plus/i.test(r)) out.push('HDR10+'); else if (/HDR10/i.test(r)) out.push('HDR10'); else if (/HLG/i.test(r)) out.push('HLG');
  return out;
}
const videoCodecLabel = (c) => ({ hevc: 'HEVC', h265: 'HEVC', h264: 'H.264', avc: 'H.264', av1: 'AV1', vp9: 'VP9', mpeg2video: 'MPEG-2' }[(c || '').toLowerCase()] || (c ? c.toUpperCase() : null));
const sortTracks = (list) => [...list].sort((a, b) => (isFrench(b.Language) - isFrench(a.Language)) || ((b.IsDefault ? 1 : 0) - (a.IsDefault ? 1 : 0)) || languageName(a.Language).localeCompare(languageName(b.Language), 'fr') || a.Index - b.Index);
const isImax = (it) => [it.Path, it.MediaSources?.[0]?.Path, it.MediaSources?.[0]?.Name].some(p => p && /(^|[^a-z])imax([^a-z]|$)/i.test(p));
const streams = (it, type) => (it.MediaSources?.[0]?.MediaStreams || []).filter(s => s.Type === type);
function techBadges(it) {
  const v = streams(it, 'Video')[0], audios = streams(it, 'Audio'), out = [];
  if (isImax(it)) out.push('IMAX');
  if (v) { const r = resolutionLabel(v.Width, v.Height); if (r) out.push(r); out.push(...rangeLabels(v)); }
  const best = sortTracks(audios)[0];
  if (best) out.push([audioCodecLabel(best), channelsLabel(best.Channels)].filter(Boolean).join(' '));
  const fr = audios.some(a => isFrench(a.Language)), other = audios.some(a => !isFrench(a.Language) && a.Language);
  if (fr && other) out.push('VF + VO'); else if (fr) out.push('VF'); else if (other) out.push('VO');
  return out;
}
const variantOf = (s) => (/\b(VFF|VFQ|VFI|VF2)\b/i.exec(s.Title || '') || [])[0]?.toUpperCase();
const short = (l) => l.replace('Dolby Digital+', 'DD+').replace('Dolby Digital', 'DD');
function techInfo(it) {
  const src = it.MediaSources?.[0]; if (!src) return null;
  const v = streams(it, 'Video')[0];
  const nf = new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 1, minimumFractionDigits: 1 });
  const video = v && [resolutionLabel(v.Width, v.Height), [videoCodecLabel(v.Codec), v.BitDepth > 8 ? `${v.BitDepth} bits` : null].filter(Boolean).join(' ') || null, rangeLabels(v)[0], (v.BitRate || src.Bitrate) ? `${nf.format((v.BitRate || src.Bitrate) / 1e6)} Mb/s` : null].filter(Boolean).join(' · ');
  const audio = sortTracks(streams(it, 'Audio')).map(s => [languageName(s.Language) + (variantOf(s) ? ` (${variantOf(s)})` : ''), short(audioCodecLabel(s)), channelsLabel(s.Channels)].filter(Boolean).join(' ')).join(' · ');
  const subs = [...new Set(sortTracks(streams(it, 'Subtitle')).map(s => languageName(s.Language)))].join(', ');
  const file = [src.Container?.toUpperCase(), src.Size ? `${nf.format(src.Size / 1e9)} Go` : null].filter(Boolean).join(' · ');
  return { video, audio, subs, file };
}
const minutes = (it) => it.RunTimeTicks ? Math.round(it.RunTimeTicks / 6e8) : 0;
const fmtMin = (m) => m >= 60 ? `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, '0')}` : `${m} min`;
function fmtTime(s) {
  s = Math.max(0, Math.floor(s || 0));
  const hh = Math.floor(s / 3600), mm = Math.floor(s % 3600 / 60), ss = s % 60;
  return hh ? `${hh}:${String(mm).padStart(2, '0')}:${String(ss).padStart(2, '0')}` : `${mm}:${String(ss).padStart(2, '0')}`;
}
const collator = new Intl.Collator('fr', { sensitivity: 'base', numeric: true });

function metaRow(it, extra) {
  const parts = [];
  if (it.ProductionYear) parts.push(String(it.ProductionYear));
  if (it.CommunityRating) parts.push(h('span', null, h('span', { class: 'star' }, '★ '), it.CommunityRating.toFixed(1).replace('.', ',')));
  if (it.CriticRating != null) parts.push(`${it.CriticRating} % critiques`);
  if (minutes(it) > 0 && it.Type !== 'Series') parts.push(fmtMin(minutes(it)));
  if (it.Genres?.length) parts.push(it.Genres.slice(0, 3).join(' · '));
  if (extra) parts.push(extra);
  const row = h('div', { class: 'meta' });
  parts.forEach((p, i) => { if (i) row.append(h('span', { class: 'sep' }, '•')); row.append(h('span', null, p)); });
  if (it.OfficialRating) { const r = it.OfficialRating.replace(/^FR-/, ''); row.append(h('span', { class: 'age' }, /^\d+$/.test(r) ? r + '+' : r)); }
  return row;
}
const badgesRow = (list) => list.length ? h('div', { class: 'badges' }, list.map(b => h('span', { class: 'badge' + (b === 'IMAX' ? ' imax' : '') }, b))) : null;
function titleOrLogo(it) {
  const l = logo(it), t = h('h1', { class: 'title-text' }, it.Name);
  if (!l) return t;
  const i = h('img', { class: 'title-logo', src: l, alt: it.Name });
  i.onerror = () => i.replaceWith(t);
  return i;
}

// ---------- Cartes et rangées ----------
function imgOr(src, alt) {
  const box = h('div', { class: 'fallback' }, alt);
  const i = h('img', { src, alt: '', loading: 'lazy', decoding: 'async' });
  i.onload = () => box.remove();
  i.onerror = () => i.remove();
  return [box, i];
}
function posterCard(it, opts = {}) {
  const id = it.Type === 'Episode' && it.SeriesId ? it.SeriesId : it.Id;
  const ud = it.UserData || {};
  const card = h('a', { class: 'poster', href: `#/fiche/${id}`, title: it.Name, __item: it },
    h('div', { class: 'img' }, imgOr(poster(it), it.Name),
      ud.Played && !opts.noSeen ? h('span', { class: 'seen', title: 'Vu' }, icon('check')) : null,
      ud.PlayedPercentage > 0 && !ud.Played ? h('div', { class: 'progress' }, h('i', { style: `width:${ud.PlayedPercentage}%` })) : null),
    opts.noName ? null : h('span', { class: 'name' }, it.Name));
  return card;
}
function wideCard(it) {
  const ud = it.UserData || {};
  const ep = it.Type === 'Episode';
  const title = ep ? (it.SeriesName || it.Name) : it.Name;
  const sub = ep ? `S${it.ParentIndexNumber ?? '?'} · É${it.IndexNumber ?? '?'} · ${it.Name}` : (ud.PlaybackPositionTicks ? `Reste ${fmtMin(Math.max(1, Math.round((it.RunTimeTicks - ud.PlaybackPositionTicks) / 6e8)))}` : (it.ProductionYear || ''));
  const ficheId = ep && it.SeriesId ? it.SeriesId : it.Id;
  return h('div', { class: 'wide', __item: it },
    h('a', { href: `#/lecture/${it.Id}`, 'aria-label': `Lire ${title}` },
      h('div', { class: 'img' }, imgOr(thumb(it), title),
        h('div', { class: 'playico' }, h('span', null, icon('play'))),
        ud.PlayedPercentage > 0 ? h('div', { class: 'progress' }, h('i', { style: `width:${ud.PlayedPercentage}%` })) : null)),
    h('a', { class: 'info', href: `#/fiche/${ficheId}`, title: 'Voir la fiche', 'aria-label': `Fiche de ${title}` }, icon('info')),
    h('span', { class: 't' }, title), sub ? h('span', { class: 's' }, sub) : null);
}
/**
 * Carte de « Continuer à regarder » avec un bouton ✕ pour la retirer : un film ou épisode commencé revient au début
 * sur le serveur ; l'épisode suivant d'une série (pas commencé) est masqué dans ce navigateur.
 */
function continueCard(it, rowData) {
  const c = wideCard(it);
  if (it.SeriesId) c.dataset.serie = it.SeriesId;
  const rm = h('button', { class: 'rm', type: 'button', title: 'Retirer de la liste', 'aria-label': 'Retirer de Continuer à regarder', onclick: async (e) => {
    e.preventDefault(); e.stopPropagation();
    if ((it.UserData?.PlaybackPositionTicks || 0) > 0) J.removeFromResume(it.Id).catch(() => {});
    else store.set(S.pk('hiddenNextUp'), [...store.get(S.pk('hiddenNextUp'), []), it.Id].slice(-200));
    // Épisode : toute la série sort de la rangée (jusqu'au prochain épisode regardé)
    if (it.SeriesId) store.set(S.pk('hiddenSeries'), { ...store.get(S.pk('hiddenSeries'), {}), [it.SeriesId]: new Date().toISOString().slice(0, 19) });
    rowData.items = rowData.items.filter(x => x.Id !== it.Id);
    // Animation : la carte s'efface en rétrécissant, les suivantes glissent à sa place ; plus aucune carte :
    // la rangée « Continuer à regarder » se replie à son tour
    const sec = c.closest('section.row');
    await fondre(c);
    if (it.SeriesId) for (const autre of [...(sec?.querySelectorAll('[data-serie="' + it.SeriesId + '"]') || [])]) await fondre(autre);
    rowData.items = rowData.items.filter(x => !it.SeriesId || x.SeriesId !== it.SeriesId);
    if (!rowData.items.length && sec) await repli(sec);
  } }, icon('close'));
  c.append(rm);
  return c;
}
// Animations de retrait (désactivées si le système demande moins d'animations)
const calme = () => matchMedia('(prefers-reduced-motion: reduce)').matches;
async function fondre(el) {
  if (calme() || !el.animate) return el.remove();
  const w = el.getBoundingClientRect().width;
  const gap = parseFloat(getComputedStyle(el.parentElement).columnGap) || 0;
  el.style.pointerEvents = 'none';
  await el.animate([{ opacity: 1, transform: 'scale(1)' }, { opacity: 0, transform: 'scale(.86)' }], { duration: 200, easing: 'ease-in', fill: 'forwards' }).finished.catch(() => {});
  await el.animate([{ width: `${w}px`, marginRight: '0px' }, { width: '0px', marginRight: `${-gap}px` }], { duration: 260, easing: 'cubic-bezier(.4,0,.2,1)', fill: 'forwards' }).finished.catch(() => {});
  el.remove();
}
async function repli(el) {
  if (calme() || !el.animate) return el.remove();
  const h = el.getBoundingClientRect().height;
  el.style.overflow = 'hidden';
  await el.animate([{ height: `${h}px`, opacity: 1 }, { height: '0px', opacity: 0, marginTop: '0px', marginBottom: '0px', paddingTop: '0px', paddingBottom: '0px' }], { duration: 320, easing: 'cubic-bezier(.4,0,.2,1)', fill: 'forwards' }).finished.catch(() => {});
  el.remove();
}
function rankedCard(it, n) {
  return h('div', { class: 'ranked' }, h('span', { class: 'num', 'aria-hidden': 'true' }, n), posterCard(it, { noName: true }));
}
function row(title, cards) {
  const track = h('div', { class: 'track' }, cards);
  const l = h('button', { class: 'scroller l', 'aria-label': 'Précédents', type: 'button', onclick: () => track.scrollBy({ left: -track.clientWidth * .85, behavior: 'smooth' }) }, icon('left'));
  const r = h('button', { class: 'scroller r', 'aria-label': 'Suivants', type: 'button', onclick: () => track.scrollBy({ left: track.clientWidth * .85, behavior: 'smooth' }) }, icon('right'));
  const upd = () => { l.disabled = track.scrollLeft < 8; r.disabled = track.scrollLeft + track.clientWidth > track.scrollWidth - 8; };
  track.addEventListener('scroll', upd, { passive: true });
  requestAnimationFrame(upd);
  return h('section', { class: 'row' }, h('h2', null, title), h('div', { class: 'wrap' }, l, track, r));
}

// ---------- Fond animé (fondu entre deux images) ----------
/**
 * Fond des rubriques (Films, Séries, Animation, Ma liste, Recherche) : l'image du film survolé (ou sélectionné
 * au clavier), floutée et assombrie, comme l'accueil de l'appli TV. Halos animés tant que rien n'est survolé ;
 * sur téléphone (pas de survol), le premier titre affiché.
 */
function pageBackdrop(main) {
  const layer = bgLayer();
  const box = h('div', { class: 'pagebg', 'aria-hidden': 'true' }, h('div', { class: 'aurora' }, h('i'), h('i'), h('i')), layer, h('div', { class: 'veil' }));
  main.classList.add('withbg');
  main.prepend(box);
  const src = (it) => {
    if (!it) return null;
    if (it.BackdropImageTags?.length) return img(it.Id, 'Backdrop/0', 960);
    if (it.ParentBackdropItemId) return img(it.ParentBackdropItemId, 'Backdrop/0', 960);
    return null;
  };
  let t = null;
  const set = (it) => { const u = src(it); if (!u) return; clearTimeout(t); t = setTimeout(() => layer.show(u), 120); };
  const pick = (e) => { const c = e.target.closest?.('.poster, .wide'); if (c?.__item) set(c.__item); };
  main.addEventListener('pointerover', pick);
  main.addEventListener('focusin', pick);
  return {
    set,
    // Sans survol possible (téléphone, tablette) : le premier titre qui a une image de fond
    first(list) { if (!matchMedia('(hover: hover)').matches) set((list || []).find(i => src(i))); },
  };
}

function bgLayer() {
  const box = h('div', { class: 'bg' });
  let cur = null;
  box.show = (src) => {
    if (!src) { if (cur) cur.classList.remove('on'); cur = null; return; }
    if (cur && cur.dataset.src === src) return;
    const i = h('img', { alt: '', dataset: { src } });
    i.onload = () => {
      [...box.children].forEach(c => { if (c !== i) { c.classList.remove('on'); setTimeout(() => c.remove(), 1000); } });
      requestAnimationFrame(() => i.classList.add('on'));
    };
    i.src = src;
    box.append(i); cur = i;
  };
  return box;
}

// ---------- Barre du haut ----------
const SECTIONS = [['#/', 'Accueil'], ['#/films', 'Films'], ['#/series', 'Séries'], ['#/animation', 'Animation'], ['#/maliste', 'Ma liste']];
function topbar(active) {
  let menu = null;
  const close = () => { menu?.remove(); menu = null; document.removeEventListener('click', outside, true); };
  const outside = (e) => { if (menu && !menu.contains(e.target) && !av.contains(e.target)) close(); };
  const av = h('button', { class: 'avatar', type: 'button', 'aria-label': 'Profil', onclick: () => {
    if (menu) return close();
    menu = h('div', { class: 'menu', role: 'menu' },
      h('div', { class: 'who' }, h('b', null, S.userName), S.server.replace(/^https?:\/\//, '')),
      S.isDefault ? h('a', { href: '#/profils', onclick: close }, icon('user'), 'Changer de profil') : null,
      estAdmin() ? h('a', { href: '#/dashboard', onclick: close }, icon('dash'), 'Dashboard') : null,
      h('a', { href: '#/parametres', onclick: close }, icon('gear'), 'Paramètres'),
      h('a', { href: '#/compte', onclick: close }, icon('user'), 'Compte'),
      S.enfant ? null : h('a', { href: '#/lien', onclick: close }, icon('cast'), 'Connecter une TV'),
      h('button', { type: 'button', onclick: () => { close(); tutoriel(); } }, icon('info'), 'Tutoriel'),
      h('button', { type: 'button', onclick: () => { close(); logout(); } }, icon('logout'), 'Se déconnecter'));
    bar.append(menu);
    setTimeout(() => document.addEventListener('click', outside, true));
  } }, PF.avatar(S.avatar) ? avatarEl(PF.avatar(S.avatar), 36) : (S.userName || '?').slice(0, 1).toUpperCase());
  if (S.isDefault && !PF.avatars.length) PF.charger().then(() => { const a = PF.avatar(S.avatar); if (a && av.isConnected) fill(av, avatarEl(a, 36)); }).catch(() => {});
  // « TV en direct » s'ajoute avant « Ma liste » dès qu'on sait que la rubrique existe
  const links = () => SECTIONS.flatMap(([href, label]) => [
    ...(href === '#/maliste' && TV.etat?.visible ? [['#/direct', 'TV en direct']] : []), [href, label]])
    .map(([href, label]) => h('a', { href, class: active === href ? 'on' : null }, label));
  const nav = h('nav', { class: 'nav' }, links());
  if (!TV.etat) tvEtat().then(() => { if (TV.etat?.visible && nav.isConnected) fill(nav, links()); });
  const bar = h('header', { class: 'topbar' },
    h('a', { href: '#/', 'aria-label': 'Accueil' }, logoMark()),
    nav,
    h('div', { class: 'actions' },
      h('a', { class: 'iconbtn', href: '#/recherche', 'aria-label': 'Rechercher', title: 'Rechercher' }, icon('search')), av));
  const onScroll = () => bar.classList.toggle('solid', window.scrollY > 40);
  window.addEventListener('scroll', onScroll, { passive: true });
  cleanups.push(() => window.removeEventListener('scroll', onScroll));
  return bar;
}
async function logout() {
  try { await api('POST', '/Sessions/Logout', undefined, { noLogout: true }); } catch {}
  S.auth = null; S.compte = null; profilChoisi = false; store.set('autoProfil', null);
  Object.assign(TV, { etat: null, chargement: null, liste: null, cat: null }); TV.guide.clear();
  go('#/connexion');
}

// ---------- Routeur ----------
const app = document.getElementById('app');
let cleanups = [];
const scrolls = new Map();
let currentHash = null;
const go = (hash) => { if (location.hash === hash) route(); else location.hash = hash; };
function mount(...nodes) {
  cleanups.forEach(f => { try { f(); } catch {} });
  cleanups = [];
  app.replaceChildren(...nodes);
}
const cache = new Map(); // données déjà chargées, pour revenir instantanément en arrière

async function route() {
  if (currentHash !== null) scrolls.set(currentHash, window.scrollY);
  const hash = location.hash || '#/';
  currentHash = hash;
  const [path, query] = hash.slice(1).split('?');
  const parts = path.split('/').filter(Boolean);
  const q = new URLSearchParams(query || '');
  const open = ['connexion', 'inscription'].includes(parts[0]);
  if (!S.token && !open) { if (parts[0] === 'lien') { try { sessionStorage.setItem('flexin.apres', hash); } catch {} } return go('#/connexion'); }
  if (S.token && open) return go('#/');
  document.title = 'Flexin';
  const restore = () => { const y = scrolls.get(hash); window.scrollTo(0, y || 0); };
  try {
    switch (parts[0] || '') {
      case '':
        // « Qui regarde ? » une fois par visite (passé tout seul s'il n'y a qu'un profil)
        if (S.isDefault && !profilChoisi) return go('#/profils?auto=1');
        await homePage(restore); tutoSiPremiere(); invitationInstall(); nouvellesDemandes(); break;
      case 'profils': await whoPage(q.get('auto') === '1'); break;
      case 'profil': await profileEditPage(parts[1] === 'nouveau' ? null : parts[1]); break;
      case 'films': case 'series': case 'animation': case 'maliste': await sectionPage(parts[0], restore); break;
      case 'recherche': searchPage(q.get('q') || ''); break;
      case 'fiche': await detailsPage(parts[1], restore); break;
      case 'lecture': await playerPage(parts[1], { restart: q.get('debut') === '1', audio: q.get('audio'), quality: q.get('qualite'), shuffle: q.get('aleatoire') === '1' }); break;
      case 'direct': if (parts[1]) await livePlayerPage(parts[1]); else await livePage(); break;
      case 'parametres': settingsPage(); break;
      case 'compte': accountPage(); break;
      case 'lien': await lienPage(q.get('code')); break;
      case 'dashboard': if (estAdmin()) await dashboardPage(q.get('onglet')); else go('#/'); break;
      case 'connexion': loginPage(); break;
      case 'inscription': registerPage(); break;
      default: go('#/');
    }
  } catch (e) {
    if (e.status === 401) return;
    mount(topbar(''), h('main', null, h('div', { class: 'page-head' }, h('h1', null, 'Oups')), h('p', { class: 'err' }, e.message || 'Erreur inattendue'),
      h('div', { style: 'padding:0 var(--gouttiere)' }, pill('Réessayer', 'replay', () => route()))));
  }
}
window.addEventListener('hashchange', route);

// ---------- Profils ----------
// Chaque profil est un utilisateur Jellyfin à part (reprises, liste, réglages), créé par le NAS. Avatars : affiches
// de films de la bibliothèque, découpées en rond ; le fond d'écran suit l'avatar choisi.
// « Qui regarde ? » à chaque lancement du site ou de l'appli de l'écran d'accueil
let profilChoisi = false;
const PF = {
  avatars: [],
  avatar(cle) { return this.avatars.find(a => a.cle === cle) || null; },
  async charger() { if (!this.avatars.length) this.avatars = (await pfApi('GET', '/avatars')).avatars || []; return this.avatars; },
};
const UNIVERS = ['Disney', 'Pixar', 'Marvel', 'Star Wars'];
async function pfApi(method, path, body, tok) {
  let r;
  try {
    r = await fetch('/api/profils' + path, { method, headers: { Authorization: authHeader(tok), Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) }, body: body !== undefined ? JSON.stringify(body) : undefined });
  } catch { throw new HttpError(0, 'Le serveur ne répond pas. Vérifie ta connexion.'); }
  const d = await r.json().catch(() => ({}));
  if (!r.ok) throw new HttpError(r.status, d.error || `Erreur serveur ${r.status}`);
  return d;
}
const avatarImg = (a) => `${S.server}/Items/${a.item}/Images/Primary?maxWidth=${Math.round(400 * dpr)}&quality=90`;
const avatarFond = (a) => a ? `${S.server}/Items/${a.item}/Images/Backdrop/0?maxWidth=${bgWidth()}&quality=85` : null;
function avatarEl(a, size, cls = '') {
  return h('span', { class: 'pf-av ' + cls, style: `width:${size}px;height:${size}px;background-image:url("${avatarImg(a)}");background-size:${a.z}%;background-position:${a.x}% ${a.y}%`, role: 'img', 'aria-label': a.nom });
}
// Fond d'écran en fondu : l'image du film de l'avatar
function fondProfils() {
  const box = h('div', { class: 'pf-fond', 'aria-hidden': 'true' });
  let cur = null;
  return { el: box, set(url) {
    if (!url || url === cur) return; cur = url;
    const i = h('div', { class: 'pf-fond-img' }); i.style.backgroundImage = `url("${url}")`;
    box.append(i); requestAnimationFrame(() => i.classList.add('on'));
    setTimeout(() => { while (box.children.length > 2) box.firstChild.remove(); }, 900);
  } };
}
async function passerSur(p) {
  // Compte principal perdu (stockage du navigateur vidé) : la connexion en cours le remplace si c'est lui
  if (!S.compte && S.token && S.uid === p.id) S.compte = { id: S.uid, nom: S.userName, token: S.token };
  const c = S.compte;
  if (!c) { S.auth = null; go('#/connexion'); throw new Error('Reconnecte-toi pour changer de profil.'); }
  if (p.principal) S.auth = { token: c.token, userId: c.id, userName: c.nom };
  else {
    const r = await pfApi('POST', `/${p.id}/connexion`, undefined, c.token);
    S.auth = { token: r.token, userId: r.userId, userName: r.nom, enfant: !!r.enfant };
  }
  S.avatar = p.avatar;
  profilChoisi = true;
  cache.clear();
  Object.assign(TV, { etat: null, chargement: null, liste: null, cat: null }); TV.guide.clear();
}
async function whoPage(auto) {
  const fond = fondProfils();
  const main = h('main', { class: 'pf-page pf-who' });
  mount(fond.el, main);
  main.append(spinner());
  let list, compte;
  try { await PF.charger(); ({ profils: list, compte } = await pfApi('GET', '')); }
  catch (e) { if (auto) { profilChoisi = true; return go('#/'); } throw e; }
  // Nouveau compte : on commence par créer son profil (avatar)
  if (auto && compte && !compte.configure && !S.enfant) return go('#/profil/' + compte.id);
  // Profil coché « Toujours lancer ce profil » sur cet appareil : on y va directement
  const lance = auto ? list.find(p => p.id === store.get('autoProfil')) : null;
  if (lance) {
    try { if (lance.id !== S.uid) await passerSur(lance); else { S.avatar = lance.avatar; profilChoisi = true; } return go('#/'); }
    catch { /* profil injoignable : on montre le choix */ }
  } else if (auto && store.get('autoProfil')) store.set('autoProfil', null);
  document.title = 'Qui regarde ? · Flexin';
  let gerer = false;
  const titre = h('h1', { class: 'pf-titre' });
  const rangee = h('div', { class: 'pf-rangee' });
  const msg = h('p', { class: 'msg bad', hidden: true });
  const gererBtn = pill('', null, () => { gerer = !gerer; draw(); });
  // Case propre au profil survolé / sélectionné : cochée seulement si c'est lui qui se lance tout seul
  let vise = list.find(p => p.id === S.uid) || list[0];
  const caseAuto = h('input', { type: 'checkbox', onchange: () => { store.set('autoProfil', caseAuto.checked ? vise.id : null); } });
  const nomAuto = h('span', { class: 'muted' });
  const ligneAuto = h('label', { class: 'check pf-auto' }, caseAuto, 'Toujours lancer ce profil', nomAuto);
  const viser = (p) => { vise = p; caseAuto.checked = store.get('autoProfil') === p.id; nomAuto.textContent = `(${p.nom})`; };
  function draw() {
    titre.textContent = gerer ? 'Gérer les profils' : 'Qui regarde ?';
    gererBtn.textContent = gerer ? 'Terminé' : 'Gérer les profils';
    fill(rangee, list.map(p => {
      const a = PF.avatar(p.avatar);
      const b = h('button', { type: 'button', class: 'pf-tuile' + (p.id === S.uid ? ' actuel' : ''),
        onmouseenter: () => { fond.set(avatarFond(a)); viser(p); }, onfocus: () => { fond.set(avatarFond(a)); viser(p); },
        onclick: async () => {
          if (gerer) return go('#/profil/' + p.id);
          b.disabled = true;
          try { await passerSur(p); go('#/'); } catch (e) { msg.textContent = e.message; msg.hidden = false; b.disabled = false; }
        } },
        h('span', { class: 'pf-rond' }, a ? avatarEl(a, 120) : null, gerer ? h('span', { class: 'pf-crayon' }, icon('gear')) : null),
        p.enfant ? h('span', { class: 'pf-enfant' }, 'ENFANT') : null,
        h('span', { class: 'pf-nom' }, p.nom));
      return b;
    }), list.length < 6 && !S.enfant ? h('button', { type: 'button', class: 'pf-tuile', onclick: () => go('#/profil/nouveau') },
      h('span', { class: 'pf-rond pf-ajout' }, '+'), h('span', { class: 'pf-nom' }, 'Ajouter')) : null);
  }
  draw();
  viser(vise);
  fond.set(avatarFond(PF.avatar(vise?.avatar)));
  const dessous = h('div', { class: 'pf-dessous' }, ligneAuto, S.enfant ? null : gererBtn);
  gererBtn.addEventListener('click', () => { ligneAuto.hidden = gerer; });
  fill(main, titre, rangee, msg, dessous);
  (rangee.querySelector('.actuel') || rangee.firstChild)?.focus({ preventScroll: true });
}
async function profileEditPage(id) {
  const fond = fondProfils();
  const main = h('main', { class: 'pf-page pf-edit' });
  mount(fond.el, h('div', { class: 'pf-voile' }), main);
  main.append(spinner());
  await PF.charger();
  const vue = await pfApi('GET', '');
  const list = vue.profils;
  const ex = id ? list.find(p => p.id === id) : null;
  const premier = !!ex?.principal && !vue.compte?.configure; // premier lancement : création du profil du compte
  if (id && !ex) return go('#/profils');
  const principal = !!ex?.principal;
  const pris = new Set(list.map(p => p.avatar));
  const st = { nom: ex?.nom || '', avatar: ex?.avatar || (PF.avatars.find(a => !pris.has(a.cle)) || PF.avatars[0])?.cle, enfant: !!ex?.enfant, audio: 'fr', subs: 'auto' };
  document.title = (ex ? 'Modifier le profil' : 'Nouveau profil') + ' · Flexin';
  const apercu = h('span', { class: 'pf-apercu' });
  const grandNom = h('div', { class: 'pf-grand-nom' });
  const sousNom = h('div', { class: 'muted' });
  const nom = h('input', { id: 'pfnom', maxlength: 20, value: st.nom, placeholder: 'Prénom', autocomplete: 'off', oninput: () => { st.nom = nom.value; maj(); } });
  const options = h('div', { class: 'pf-options' });
  const msg = h('p', { class: 'msg bad', hidden: true });
  const univers = h('div', { class: 'pf-univers' });
  const bande = h('div', { class: 'pf-bande' });
  const tries = [...PF.avatars].sort((a, b) => (UNIVERS.indexOf(a.univers) + 99) % 99 - (UNIVERS.indexOf(b.univers) + 99) % 99);
  function maj() {
    const a = PF.avatar(st.avatar);
    fill(apercu, a ? avatarEl(a, 112) : null);
    grandNom.textContent = st.nom.trim() || 'Nouveau profil';
    sousNom.textContent = a ? `Avatar : ${a.nom} · ${a.univers}` : '';
    fond.set(avatarFond(a));
    fill(univers, UNIVERS.map(u => h('span', { class: a?.univers === u ? 'on' : null }, u)));
    bande.querySelectorAll('.pf-choix').forEach(b => b.classList.toggle('on', b.dataset.cle === st.avatar));
  }
  const chip = (label, on, fn) => h('button', { type: 'button', class: 'chip' + (on ? ' on' : ''), onclick: fn }, label);
  function drawOptions() {
    fill(options,
      principal ? null : chip(`Profil enfant · ${st.enfant ? 'oui' : 'non'}`, st.enfant, () => { st.enfant = !st.enfant; drawOptions(); }),
      ex ? null : chip(`Audio · ${st.audio === 'fr' ? 'VF' : 'VO'}`, false, () => { st.audio = st.audio === 'fr' ? 'orig' : 'fr'; drawOptions(); }),
      ex ? null : chip(`Sous-titres · ${({ fr: 'français', off: 'non' })[st.subs] || 'auto'}`, false, () => { st.subs = ({ auto: 'fr', fr: 'off' })[st.subs] || 'auto'; drawOptions(); }),
      st.enfant && !principal ? h('p', { class: 'muted', style: 'flex-basis:100%;margin:2px 0 0' }, 'Seulement les films et séries tous publics, avec les dessins animés en avant. Pas de TV en direct.') : null);
  }
  fill(bande, tries.map(a => h('button', { type: 'button', class: 'pf-choix', 'data-cle': a.cle, 'aria-label': a.nom,
    onmouseenter: () => { fond.set(avatarFond(a)); }, onfocus: () => { st.avatar = a.cle; maj(); }, onclick: () => { st.avatar = a.cle; maj(); } },
    avatarEl(a, 64), h('span', null, a.nom))));
  let confirmer = false;
  const suppr = ex && !principal && ex.id !== S.uid ? pill('Supprimer', null, async () => {
    if (!confirmer) { confirmer = true; suppr.textContent = 'Confirmer la suppression'; return; }
    try { await pfApi('DELETE', '/' + ex.id); go('#/profils'); } catch (e) { msg.textContent = e.message; msg.hidden = false; }
  }) : null;
  const ok = pill(ex && !premier ? 'Enregistrer' : 'Créer le profil', null, async () => {
    const n = st.nom.trim();
    if (!n && !principal) { msg.textContent = 'Donne un nom au profil.'; msg.hidden = false; return; }
    ok.disabled = true; msg.hidden = true;
    try {
      if (!ex) {
        const l = (await pfApi('POST', '', { nom: n, avatar: st.avatar, enfant: st.enfant })).profils;
        const nv = l.find(p => !p.principal && p.nom.toLowerCase() === n.toLowerCase());
        if (nv) { store.set(`pref.${nv.id}:audio`, st.audio); store.set(`pref.${nv.id}:subs`, st.subs); }
      } else {
        await pfApi('POST', '/' + ex.id, principal ? { avatar: st.avatar } : { nom: n, avatar: st.avatar, enfant: st.enfant });
        if (ex.id === S.uid) S.avatar = st.avatar;
      }
      go('#/profils');
    } catch (e) { msg.textContent = e.message; msg.hidden = false; ok.disabled = false; }
  }, 'primary');
  drawOptions();
  fill(main,
    h('div', { class: 'pf-gauche' },
      h('div', { class: 'pf-etiquette' }, premier ? 'Bienvenue ! Crée ton profil' : ex ? (principal ? 'Compte principal' : 'Modifier le profil') : 'Nouveau profil'),
      h('div', { class: 'pf-tete' }, apercu, h('div', null, grandNom, sousNom)),
      principal ? null : h('div', { class: 'field' }, h('label', { for: 'pfnom' }, 'Nom'), h('div', { class: 'input' }, nom)),
      options,
      // Premier lancement : « Plus tard » garde l'avatar proposé (pour ne plus revenir ici)
      h('div', { class: 'pf-boutons' }, ok, pill(premier ? 'Plus tard' : 'Annuler', null, () => premier ? ok.click() : go('#/profils')), suppr),
      msg),
    h('div', { class: 'pf-carrousel' },
      h('div', { class: 'pf-univers-ligne' }, univers, h('span', { class: 'muted pf-aide' }, 'Le fond change avec l’avatar')),
      bande));
  maj();
  bande.querySelector('.pf-choix.on')?.scrollIntoView({ inline: 'center', block: 'nearest' });
  if (!ex) nom.focus({ preventScroll: true });
}
// Accueil d'un profil enfant : les héros des petits et les dessins animés en avant (Jellyfin ne renvoie que du
// tous publics pour ce profil)
async function kidsHome(main) {
  main.append(spinner());
  const safe = (p) => p.catch(() => []);
  const anim = 'Animation|Kids|Children';
  const q = (types, { genres, studios, sort = 'Random', limit = 24 } = {}) => safe(get(`/Users/${S.uid}/Items?IncludeItemTypes=${types}&Recursive=true` +
    (genres ? `&Genres=${enc(genres)}` : '') + (studios ? `&Studios=${enc(studios)}` : '') + `&SortBy=${sort}&SortOrder=Descending&Limit=${limit}&Fields=${FIELDS}&ImageTypeLimit=1`).then(r => r.Items || []));
  const [resume, next, heros, dessins, pixar, disney, autres, famille, nouveaux] = await Promise.all([
    safe(J.resume()), safe(J.nextUp()),
    q('Series', { genres: `${anim}|Familial|Family` }),
    q('Movie', { genres: anim, sort: 'CommunityRating', limit: 30 }),
    q('Movie', { studios: 'Pixar', sort: 'PremiereDate', limit: 30 }),
    q('Movie', { studios: 'Walt Disney Animation Studios|Walt Disney Pictures', sort: 'PremiereDate', limit: 30 }),
    q('Movie', { studios: 'DreamWorks Animation|Illumination|Illumination Entertainment|Nickelodeon Movies|Sony Pictures Animation', sort: 'PremiereDate', limit: 30 }),
    q('Movie', { genres: 'Familial|Family', limit: 40 }),
    q('Movie,Series', { genres: `${anim}|Familial|Family`, sort: 'DateCreated', limit: 20 }),
  ]);
  const rows = [];
  const hidden = new Set(store.get(S.pk('hiddenNextUp'), []));
  const cont = continuer(resume, next, hidden);
  if (cont.length) rows.push({ title: 'Continuer à regarder', items: cont, kind: 'wide' });
  const add = (title, items) => { if (items.length >= 3) rows.push({ title, items, kind: 'poster' }); };
  add('Les héros des petits', heros); add('Dessins animés préférés', dessins); add('Pixar', pixar); add('Disney', disney);
  add('DreamWorks, Illumination et compagnie', autres); add('En famille', famille.filter(it => !(it.Genres || []).includes('Animation')));
  add('Nouveautés pour les petits', nouveaux);
  const data = { featured: [...dessins].sort(() => Math.random() - .5).filter(f => backdrop(f)).slice(0, 8), trending: false, rows };
  cache.set('home', data);
  return data;
}

// « Continuer à regarder » : une seule carte par série, celle du dernier épisode regardé (en cours, ou le suivant
// d'un épisode terminé), le plus récent d'abord
function continuer(resume, next, hidden) {
  const vus = new Set();
  // Série retirée (croix) : cachée tant qu'aucun épisode n'a été regardé depuis le retrait
  const retirees = store.get(S.pk('hiddenSeries'), {});
  const retiree = (it) => it.SeriesId && retirees[it.SeriesId] && (it.UserData?.LastPlayedDate || '').slice(0, 19) <= retirees[it.SeriesId];
  return [...resume, ...next.filter(n => !hidden.has(n.Id))].filter(it => !retiree(it))
    .sort((a, b) => (b.UserData?.LastPlayedDate || '').localeCompare(a.UserData?.LastPlayedDate || ''))
    .filter(it => { const k = it.SeriesId || it.Id; if (vus.has(k)) return false; vus.add(k); return true; });
}

// ---------- Accueil ----------
async function homePage(restore) {
  const bar = topbar('#/');
  const main = h('main');
  mount(bar, main);
  let data = cache.get('home');
  if (!data && S.enfant) data = await kidsHome(main);
  if (!data) {
    main.append(spinner());
    const safe = (p) => p.catch(() => []);
    const [views, resume, next, topM, topS, trend, feat, sugg] = await Promise.all([
      J.views(), safe(J.resume()), safe(J.nextUp()), safe(J.daily('Top 10', 'Top 10 films')), safe(J.daily('Top 10', 'Top 10 séries')), safe(J.daily('Tendances', 'Tendances')), safe(J.featured()), safe(J.suggestions()),
    ]);
    const v = views.filter(x => ['movies', 'tvshows', 'homevideos', undefined, null].includes(x.CollectionType));
    const order = ['films', 'séries', 'films animations', 'anime', 'dessin animé', 'films anime'];
    const rank = (n) => { const i = order.indexOf(n.toLowerCase()); return i < 0 ? order.length : i; };
    v.sort((a, b) => rank(a.Name) - rank(b.Name));
    const latest = await Promise.all(v.map(x => safe(J.latest(x.Id)).then(items => [x, items])));
    const rows = [];
    const hidden = new Set(store.get(S.pk('hiddenNextUp'), []));
    const cont = continuer(resume, next, hidden);
    if (cont.length) rows.push({ title: 'Continuer à regarder', items: cont, kind: 'wide' });
    if (topM.length) rows.push({ title: 'Top 10 des films', items: topM, kind: 'ranked' });
    if (topS.length) rows.push({ title: 'Top 10 des séries', items: topS, kind: 'ranked' });
    // Juste sous les tops : films et séries mélangés, d'après les visionnages des 90 derniers jours
    if (sugg.length >= 3) rows.push({ title: 'Vous pourriez aimer…', items: sugg.slice(0, 20), kind: 'poster' });
    latest.forEach(([x, items]) => { if (items.length) rows.push({ title: `Ajoutés récemment dans ${x.Name}`, items, kind: 'poster' }); });
    data = { featured: (trend.length ? trend : feat).filter(f => backdrop(f)), trending: trend.length > 0, rows };
    cache.set('home', data);
    store.set('loginBackdrops', data.featured.slice(0, 6).map(f => f.Id));
  }
  fill(main);
  if (data.featured.length) main.append(hero(data.featured, data.trending));
  else main.append(h('div', { style: 'height:96px' }));
  main.append(h('div', { class: 'rows' }, data.rows.filter(r => r.items.length).map(r => row(r.title, r.items.map((it, i) =>
    r.kind === 'wide' ? continueCard(it, r) : r.kind === 'ranked' ? rankedCard(it, i + 1) : posterCard(it))))));
  restore();
}
function hero(list, trending) {
  let i = 0, timer = null;
  const bg = bgLayer();
  const inner = h('div', { class: 'inner' });
  const dots = h('div', { class: 'dots' }, list.map((_, k) => h('button', { type: 'button', 'aria-label': `Film ${k + 1}`, onclick: () => show(k) })));
  function show(k) {
    i = (k + list.length) % list.length;
    const it = list[i];
    bg.show(backdrop(it));
    [...dots.children].forEach((d, n) => d.classList.toggle('on', n === i));
    fill(inner, 
      h('div', { class: 'kicker' }, trending ? `Tendance n° ${i + 1}` : 'À découvrir'),
      titleOrLogo(it), metaRow(it),
      it.Overview ? h('p', { class: 'overview' }, it.Overview) : null,
      h('div', { class: 'buttons' },
        h('a', { class: 'pill primary', href: `#/lecture/${it.Id}` }, icon('play'), it.UserData?.PlaybackPositionTicks ? 'Reprendre' : 'Lecture'),
        h('a', { class: 'pill', href: `#/fiche/${it.Id}` }, icon('info'), 'Plus d’infos')),
      list.length > 1 ? dots : null);
    clearTimeout(timer);
    if (list.length > 1) timer = setTimeout(() => show(i + 1), 10000);
  }
  cleanups.push(() => clearTimeout(timer));
  const arrows = list.length > 1 ? h('div', { class: 'arrows' }, pill(null, 'left', () => show(i - 1), 'icon'), pill(null, 'right', () => show(i + 1), 'icon')) : null;
  show(0);
  return h('section', { class: 'hero' }, bg, h('div', { class: 'scrim' }), inner, arrows);
}

// ---------- Sections (Films, Séries, Animation, Ma liste) ----------
const TRIS = [['titre', 'Titre (A → Z)'], ['ajout', 'Date d’ajout'], ['recent', 'Sortie (récents d’abord)'], ['ancien', 'Sortie (anciens d’abord)'], ['note', 'Note']];
const TETE = 30, MIN_GENRE = 4;
const sortie = (it) => it.PremiereDate || (it.ProductionYear ? String(it.ProductionYear).padStart(4, '0') : null);
const byDesc = (f) => (a, b) => { const x = f(a), y = f(b); if (x == null && y == null) return 0; if (x == null) return 1; if (y == null) return -1; return x < y ? 1 : x > y ? -1 : 0; };
const byAsc = (f) => (a, b) => { const x = f(a), y = f(b); if (x == null && y == null) return 0; if (x == null) return 1; if (y == null) return -1; return x < y ? -1 : x > y ? 1 : 0; };
const byName = (a, b) => collator.compare(a.Name, b.Name);
function trie(list, tri) {
  const l = [...list];
  const then = (c) => (a, b) => c(a, b) || byName(a, b);
  switch (tri) {
    case 'ajout': return l.sort(then(byDesc(x => x.DateCreated)));
    case 'recent': return l.sort(then(byDesc(sortie)));
    case 'ancien': return l.sort(then(byAsc(sortie)));
    case 'note': return l.sort(then(byDesc(x => x.CommunityRating)));
    default: return l.sort(byName);
  }
}
function genresOf(all) {
  const m = new Map();
  all.forEach(it => new Set(it.Genres || []).forEach(g => m.set(g, (m.get(g) || 0) + 1)));
  return [...m].sort((a, b) => b[1] - a[1] || collator.compare(a[0], b[0]));
}
function rayons(all, genre, tri, maListe) {
  const base = genre ? all.filter(i => i.Genres?.includes(genre)) : all;
  const out = [];
  const add = (t, l) => { if (l.length && !out.some(o => o.t === t)) out.push({ t, l }); };
  if (maListe) add('Dans ma liste', base);
  else add('Ajoutés récemment', [...base].sort(byDesc(x => x.DateCreated)).slice(0, TETE));
  const nonVus = base.filter(i => !i.UserData?.Played);
  if (nonVus.length && nonVus.length < base.length) add('Pas encore vus', [...nonVus].sort(byDesc(x => x.DateCreated)).slice(0, TETE));
  add('Les mieux notés', base.filter(i => i.CommunityRating != null).sort(byDesc(x => x.CommunityRating)).slice(0, TETE));
  const films = base.filter(i => i.Type !== 'Series'), series = base.filter(i => i.Type === 'Series');
  if (films.length && series.length) { add('Films', trie(films, tri)); add('Séries', trie(series, tri)); }
  if (!genre) genresOf(base).filter(([, n]) => n >= MIN_GENRE).forEach(([g]) => add(g, trie(base.filter(i => i.Genres?.includes(g)), tri)));
  else {
    const groups = new Map();
    base.forEach(i => { const d = i.ProductionYear ? (i.ProductionYear < 1970 ? 0 : Math.floor(i.ProductionYear / 10) * 10) : null; if (!groups.has(d)) groups.set(d, []); groups.get(d).push(i); });
    [...groups].sort((a, b) => (b[0] ?? -1) - (a[0] ?? -1)).forEach(([d, l]) => add(d == null ? 'Année inconnue' : d === 0 ? 'Classiques (avant 1970)' : `Années ${d}`, trie(l, tri)));
  }
  return out;
}
async function sectionPage(key, restore) {
  const titles = { films: 'Films', series: 'Séries', animation: 'Animation', maliste: 'Ma liste' };
  const bar = topbar(`#/${key}`);
  const main = h('main');
  mount(bar, main);
  document.title = `${titles[key]} · Flexin`;
  let all = cache.get('sec.' + key);
  if (!all) {
    main.append(spinner());
    if (key === 'maliste') all = await J.favorites();
    else {
      const views = await J.views();
      const anim = (v) => /anim/i.test(v.Name);
      const ids = views.filter(v => key === 'films' ? v.CollectionType === 'movies' : key === 'series' ? v.CollectionType === 'tvshows' : ['movies', 'tvshows'].includes(v.CollectionType) && anim(v)).map(v => v.Id);
      const lists = await Promise.all(ids.map(J.library));
      const seen = new Set();
      all = lists.flat().filter(i => !seen.has(i.Id) && seen.add(i.Id)).sort(byName);
    }
    cache.set('sec.' + key, all);
  }
  const st = cache.get('secstate.' + key) || { genre: null, tri: key === 'maliste' ? 'ajout' : 'titre' };
  cache.set('secstate.' + key, st);
  const rowsBox = h('div', { class: 'rows' });
  const chips = h('div', { class: 'chips', role: 'tablist' });
  // Tendances (carrousel), top 10 et « Vous pourriez aimer… » de la rubrique, sur « Tout » : chargés après les affiches
  const heroBox = h('div', { class: 'section-hero' });
  let extras = cache.get('secx.' + key) || null;
  let bg = null;
  const select = h('select', { 'aria-label': 'Trier par', onchange: (e) => { st.tri = e.target.value; draw(); } }, TRIS.map(([v, l]) => h('option', { value: v, selected: st.tri === v }, l)));
  function draw() {
    fill(chips, 
      h('button', { class: 'chip' + (st.genre ? '' : ' on'), type: 'button', onclick: () => { st.genre = null; draw(); } }, 'Tout'),
      genresOf(all).map(([g, n]) => h('button', { class: 'chip' + (st.genre === g ? ' on' : ''), type: 'button', onclick: () => { st.genre = g; draw(); } }, g, h('small', null, n))));
    const r = rayons(all, st.genre, st.tri, key === 'maliste');
    const haut = !st.genre && extras ? extras.rows : [];
    heroBox.hidden = !!st.genre || !heroBox.firstChild;
    fill(rowsBox, ...(r.length ? [...haut, ...r].map(x => row(x.t, x.l.map((i, n) => x.ranked ? rankedCard(i, n + 1) : posterCard(i)))) : [h('p', { class: 'empty' }, key === 'maliste' ? 'Ta liste est vide. Ajoute des films avec le bouton + de leur fiche.' : 'Rien ici pour l’instant.')]));
  }
  function montrerExtras() {
    if (extras.hero.length) fill(heroBox, hero(extras.hero, true));
    draw();
  }
  if (key !== 'maliste') {
    if (extras) queueMicrotask(montrerExtras);
    else {
      const safe = (p) => p.catch(() => []);
      const [tN, topN, topT] = { films: ['Tendances', 'Top 10 films', 'Top 10 des films'], series: ['Tendances séries', 'Top 10 séries', 'Top 10 des séries'], animation: ['Tendances animation', 'Top 10 animation', 'Top 10 animation'] }[key];
      const ids = new Set(all.map(i => i.Id));
      const dans = (l) => l.filter(i => ids.has(i.Id));
      Promise.all([safe(J.daily('Tendances', tN)), safe(J.daily('Top 10', topN)), safe(J.suggestions())]).then(([t, top, sugg]) => {
        const rows = [];
        if (dans(top).length) rows.push({ t: topT, l: dans(top), ranked: true });
        if (dans(sugg).length >= 3) rows.push({ t: 'Vous pourriez aimer…', l: dans(sugg).slice(0, 20) });
        extras = { hero: dans(t).filter(i => backdrop(i)), rows };
        cache.set('secx.' + key, extras);
        if (rowsBox.isConnected) montrerExtras();
      });
    }
  }
  fill(main, heroBox,
    h('div', { class: 'page-head' }, h('h1', null, titles[key]), h('div', { class: 'sub' }, `${all.length} titre${all.length > 1 ? 's' : ''}`),
      all.length ? h('div', { class: 'filters' }, chips, h('label', { class: 'select' }, 'Trier par', select)) : null),
    rowsBox);
  bg = pageBackdrop(main);
  draw();
  bg.first(rayons(all, st.genre, st.tri, key === 'maliste')[0]?.l);
  restore();
}

// ---------- Recherche ----------
function searchPage(initial) {
  const bar = topbar('');
  const results = h('div', { class: 'grid' });
  const status = h('p', { class: 'empty' }, 'Tape un titre de film ou de série.');
  // Titres absents de la bibliothèque, trouvés par Seerr : on peut les demander (pas les profils enfants)
  const absentsBox = h('section', { class: 'demandes', hidden: true });
  const peutDemander = S.isDefault && !S.enfant;
  let t = null, seq = 0;
  const input = h('input', { type: 'search', placeholder: 'Rechercher un film, une série…', value: initial, 'aria-label': 'Rechercher', autocomplete: 'off', oninput: () => { clearTimeout(t); t = setTimeout(run, 300); } });
  async function run() {
    const q = input.value.trim();
    history.replaceState(null, '', q ? `#/recherche?q=${enc(q)}` : '#/recherche');
    currentHash = location.hash;
    const n = ++seq;
    if (q.length < 2) { fill(results); status.textContent = 'Tape un titre de film ou de série.'; status.hidden = false; return; }
    status.textContent = 'Recherche…'; status.hidden = false;
    try {
      const items = await J.search(q);
      if (n !== seq) return;
      fill(results, ...items.map(i => posterCard(i)));
      bg.first(items);
      status.hidden = items.length > 0;
      status.textContent = `Aucun résultat pour « ${q} ».`;
    } catch (e) { if (n === seq) status.textContent = e.message; }
    if (peutDemander) absents(q, n);
  }
  async function absents(q, n) {
    absentsBox.hidden = true;
    let liste;
    try { liste = (await demApi('GET', `/recherche?q=${enc(q)}`)).resultats || []; } catch { return; }
    if (n !== seq) return;
    liste = liste.filter(r => r.statut !== 'disponible');
    if (!liste.length) return;
    fill(absentsBox,
      h('div', { class: 'demandes-tete' }, h('h2', null, 'Pas encore sur Flexin'), h('p', null, 'Demande-les : ils seront ajoutés dès que possible.')),
      h('div', { class: 'grid' }, ...liste.map(r => demandeCard(r))));
    absentsBox.hidden = false;
    if (status.textContent.startsWith('Aucun résultat')) status.hidden = true;
  }
  const main = h('main', null, h('div', { class: 'page-head' }, h('h1', null, 'Rechercher'), h('div', { class: 'searchbox' }, icon('search'), input)), status, results, absentsBox);
  const bg = pageBackdrop(main);
  mount(bar, main);
  document.title = 'Rechercher · Flexin';
  input.focus();
  if (initial) run();
}

// ---------- Demandes (Seerr, via le NAS : /api/demandes) ----------
// « Ton film est disponible » / « demande refusée » : montré une fois, à l'ouverture de l'accueil
let notifsVues = false;
async function nouvellesDemandes() {
  if (notifsVues || !S.isDefault || S.enfant) return;
  notifsVues = true;
  let l;
  try { l = (await demApi('GET', '/notifs')).notifs || []; } catch { return; }
  if (!l.length) return;
  feuille(l.some(n => n.statut === 'disponible') ? 'Bonne nouvelle !' : 'Tes demandes', null, [
    h('div', { class: 'dsh-apps' }, ...l.map(n => h('div', { class: 'dsh-app' },
      h('span', { class: 'pastille ' + (n.statut === 'disponible' ? 'ok' : 'rouge') }),
      h('div', null, h('b', null, n.texte)),
      n.statut === 'disponible' ? h('a', { class: 'pill', href: `#/recherche?q=${enc(n.titre)}` }, 'Voir') : null))),
  ]);
  demApi('POST', '/notifs/lu').catch(() => {});
}
async function demApi(method, path, body) {
  let r;
  try {
    r = await fetch('/api/demandes' + path, { method, headers: { Authorization: authHeader(), Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) }, body: body !== undefined ? JSON.stringify(body) : undefined });
  } catch { throw new HttpError(0, 'Le serveur ne répond pas. Vérifie ta connexion.'); }
  const d = await r.json().catch(() => ({}));
  if (!r.ok) throw new HttpError(r.status, d.error || `Erreur serveur ${r.status}`);
  return d;
}
const STATUT_DEMANDE = { demande: 'Demandé', en_cours: 'En cours d’ajout', partiel: 'En partie dispo' };
function demandeCard(r) {
  const badge = h('span', { class: 'dem-statut' + (r.statut === 'demandable' ? ' libre' : '') }, STATUT_DEMANDE[r.statut] || (r.type === 'tv' ? 'Série' : 'Film'));
  const card = h('button', { class: 'poster dem', type: 'button', title: r.titre, onclick: () => demandeSheet(r, (st) => { r.statut = st; badge.className = 'dem-statut'; badge.textContent = STATUT_DEMANDE[st] || st; }) },
    h('div', { class: 'img' }, imgOr(r.affiche, r.titre), badge),
    h('span', { class: 'name' }, r.titre + (r.annee ? ` (${r.annee})` : '')));
  return card;
}
function demandeSheet(r, onDone) {
  const voile = h('div', { class: 'pwa-voile', onclick: () => fermer() });
  const msg = h('p', { class: 'dem-msg', hidden: true });
  const libre = r.statut === 'demandable';
  const btn = h('button', { class: 'pill primary', type: 'button', disabled: !libre, onclick: async () => {
    btn.disabled = true; btn.textContent = 'Envoi…';
    try {
      const d = await demApi('POST', '', { tmdb: r.tmdb, type: r.type });
      onDone(d.statut || 'demande');
      msg.textContent = d.deja ? 'Déjà demandé : il arrive bientôt.' : 'C’est demandé ! Il apparaîtra dans Flexin dès qu’il sera ajouté.';
      msg.hidden = false; btn.textContent = 'Demandé';
      setTimeout(fermer, 2200);
    } catch (e) { msg.textContent = e.message; msg.hidden = false; btn.disabled = false; btn.textContent = 'Demander'; }
  } }, libre ? 'Demander' : (STATUT_DEMANDE[r.statut] || 'Demandé'));
  const sheet = h('div', { class: 'pwa-sheet dem-sheet', role: 'dialog', 'aria-modal': 'true', 'aria-label': r.titre },
    h('div', { class: 'pwa-poign', 'aria-hidden': 'true' }),
    h('div', { class: 'dem-tete' },
      r.affiche ? h('img', { src: r.affiche, alt: '' }) : null,
      h('div', null,
        h('div', { class: 'pwa-titre' }, r.titre),
        h('div', { class: 'pwa-txt' }, [r.type === 'tv' ? 'Série (toutes les saisons)' : 'Film', r.annee, r.note ? `★ ${r.note.toFixed(1)}` : null].filter(Boolean).join(' · ')),
        r.resume ? h('p', { class: 'dem-resume' }, r.resume) : null)),
    msg,
    h('div', { class: 'dem-actions' }, btn, h('button', { class: 'pill', type: 'button', onclick: () => fermer() }, 'Annuler')));
  function fermer() { sheet.classList.add('sort'); voile.classList.add('sort'); setTimeout(() => { sheet.remove(); voile.remove(); }, 280); document.removeEventListener('keydown', esc); }
  const esc = (e) => { if (e.key === 'Escape') fermer(); };
  document.addEventListener('keydown', esc);
  cleanups.push(() => { sheet.remove(); voile.remove(); document.removeEventListener('keydown', esc); });
  document.body.append(voile, sheet);
  (libre ? btn : sheet.querySelector('.pill:last-child')).focus();
}

// ---------- Fiche ----------
async function detailsPage(id, restore) {
  const bar = topbar('');
  const bg = bgLayer();
  const content = h('div', { class: 'content' });
  mount(bar, h('main', { class: 'details' }, bg, h('div', { class: 'scrim' }), content));
  content.append(spinner());
  const it = await J.item(id);
  document.title = `${it.Name} · Flexin`;
  bg.show(backdrop(it));
  const isSeries = it.Type === 'Series';
  let seasons = [], season = null, episodes = [], target = isSeries ? null : it;
  const similarP = J.similar(id).catch(() => []);
  if (isSeries) {
    seasons = await J.seasons(id).catch(() => []);
    season = seasons.find(s => (s.UserData?.UnplayedItemCount || 0) > 0) || seasons[0] || null;
  }
  const head = h('div', { class: 'head' });
  const seasonBox = h('div');
  async function loadSeason(s) {
    season = s;
    episodes = s ? await J.episodes(id, s.Id).catch(() => []) : [];
    target = episodes.find(e => (e.UserData?.PlaybackPositionTicks || 0) > 0) || episodes.find(e => !e.UserData?.Played) || episodes[0] || null;
    if (target && !target.MediaSources) target = await J.item(target.Id).catch(() => target);
    drawHead(); drawSeasons();
  }
  function drawHead() {
    const pos = target?.UserData?.PlaybackPositionTicks || 0;
    let extra = null;
    if (!isSeries && minutes(it) > 0) {
      const left = minutes(it) - Math.floor(pos / 6e8);
      const d = new Date(Date.now() + left * 60000);
      extra = `Fin à ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
    } else if (isSeries && it.ChildCount) extra = `${it.ChildCount} saison${it.ChildCount > 1 ? 's' : ''}`;
    const label = isSeries && target ? `${pos ? 'Reprendre' : 'Lecture'} S${target.ParentIndexNumber} · É${target.IndexNumber}` : pos ? 'Reprendre' : 'Lecture';
    const audios = target ? streams(target, 'Audio').sort((a, b) => a.Index - b.Index) : [];
    const pref = S.pref('audio', 'fr');
    let audioIdx = Math.max(0, audios.findIndex(a => pref === 'fr' ? isFrench(a.Language) : pref === 'en' ? /^en/.test(a.Language || '') : a.IsDefault));
    if (pref === 'orig' && !audios[audioIdx]?.IsDefault) audioIdx = Math.max(0, audios.findIndex(a => a.IsDefault));
    const audioLabels = audios.map(a => languageName(a.Language) + (variantOf(a) ? ` (${variantOf(a)})` : ''));
    const audioBtn = audios.length > 1 ? pill(`Audio : ${audioLabels[audioIdx]} ›`, 'lang', () => { audioIdx = (audioIdx + 1) % audios.length; audioBtn.lastChild.textContent = `Audio : ${audioLabels[audioIdx]} ›`; }) : null;
    const play = (restart) => { if (!target) return; const qs = new URLSearchParams(); if (restart) qs.set('debut', '1'); if (audios.length > 1) qs.set('audio', audios[audioIdx].Index); go(`#/lecture/${target.Id}${qs.toString() ? '?' + qs : ''}`); };
    let fav = !!it.UserData?.IsFavorite;
    const favBtn = pill(null, fav ? 'check' : 'add', async () => {
      fav = !fav; fill(favBtn, icon(fav ? 'check' : 'add')); favBtn.title = fav ? 'Retirer de ma liste' : 'Ajouter à ma liste';
      cache.delete('sec.maliste');
      try { await J.setFavorite(it.Id, fav); } catch {}
    }, 'icon');
    favBtn.title = fav ? 'Retirer de ma liste' : 'Ajouter à ma liste';
    fill(head, 
      titleOrLogo(it), metaRow(it, extra), badgesRow(techBadges(it.MediaSources?.length ? it : (target || it))),
      it.Overview ? h('p', { class: 'overview' }, it.Overview) : null,
      h('div', { class: 'buttons' },
        pill(label, 'play', () => play(false), 'primary'),
        audioBtn,
        pos > 0 ? Object.assign(pill(null, 'replay', () => play(true), 'icon'), { title: 'Reprendre du début' }) : null,
        // Séries : un épisode au hasard, puis un autre au hasard à la fin, et ainsi de suite
        isSeries ? pill('Aléatoire', 'shuffle', async () => { const ep = await J.randomEpisode(it.Id).catch(() => null); if (ep) go(`#/lecture/${ep.Id}?debut=1&aleatoire=1`); }) : null,
        favBtn));
  }
  function drawSeasons() {
    if (!isSeries) return;
    fill(seasonBox, 
      seasons.length > 1 ? h('div', { class: 'chips', style: 'padding:0 var(--gouttiere) 12px' }, seasons.map(s => h('button', { type: 'button', class: 'chip' + (s.Id === season?.Id ? ' on' : ''), onclick: () => loadSeason(s) }, s.Name))) : null,
      episodes.length ? row(season?.Name || 'Épisodes', episodes.map(e => {
        const c = wideCard(e);
        c.querySelector('.t').textContent = `${e.IndexNumber ?? ''}. ${e.Name}`;
        const s = c.querySelector('.s'); if (s) s.textContent = [minutes(e) ? fmtMin(minutes(e)) : null, e.UserData?.Played ? 'Vu' : null].filter(Boolean).join(' · ');
        c.querySelector('.info')?.remove();
        return c;
      })) : null);
  }
  fill(content, 
    h('div', { class: 'backline' }, h('button', { class: 'back', type: 'button', 'aria-label': 'Retour', title: 'Retour', onclick: () => history.length > 1 ? history.back() : go('#/') }, icon('back'))),
    head, seasonBox);
  if (isSeries) await loadSeason(season); else drawHead();
  const info = techInfo(it);
  if (info && !isSeries) content.append(h('section', { class: 'row' }, h('h2', null, 'Infos techniques'), h('div', { class: 'techcard' },
    info.video ? h('div', null, h('span', null, 'Vidéo'), h('span', null, info.video)) : null,
    info.audio ? h('div', null, h('span', null, 'Audio'), h('span', null, info.audio)) : null,
    h('div', null, h('span', null, 'Sous-titres'), h('span', null, info.subs || 'Aucun')),
    info.file ? h('div', null, h('span', null, 'Fichier'), h('span', null, info.file)) : null)));
  const people = it.People || [];
  const cast = [...people.filter(p => p.Type === 'Director').slice(0, 2), ...people.filter(p => p.Type === 'Actor').slice(0, 30)];
  if (cast.length) content.append(row('Distribution', cast.map(p => {
    const initials = p.Name.split(' ').filter(Boolean).slice(0, 2).map(w => w[0]).join('').toUpperCase();
    const ph = h('div', { class: 'ph' }, initials);
    if (p.PrimaryImageTag) { const i = h('img', { src: img(p.Id, 'Primary', 180), alt: '', loading: 'lazy' }); i.onerror = () => i.remove(); ph.append(i); }
    const role = p.Type === 'Director' ? 'Réalisation' : p.Role;
    return h('div', { class: 'person', title: role ? `${p.Name} — ${role}` : p.Name }, ph, h('b', null, p.Name), role ? h('small', null, role) : null);
  })));
  const similar = await similarP;
  if (similar.length) content.append(row('Dans le même genre', similar.map(s => posterCard(s))));
  restore();
}

// ---------- Lecteur ----------
// Safari (iPhone, iPad, Mac) : AirPlay vers une Apple TV. Il ne marche qu'avec le lecteur HLS natif de Safari
// (pas avec hls.js), qu'on utilise donc toujours sur Safari.
const AIRPLAY = !!window.WebKitPlaybackTargetAvailabilityEvent;
const can = (type) => { const v = document.createElement('video'); return !!v.canPlayType && v.canPlayType(type).replace('no', '') !== ''; };
const mse = (type) => { try { return !!(window.MediaSource && MediaSource.isTypeSupported(type)); } catch { return false; } };
function deviceProfile(maxHeight) {
  const audioMp4 = ['aac', 'mp3', 'flac', 'opus'];
  if (can('audio/mp4; codecs="ac-3"') || mse('audio/mp4; codecs="ac-3"')) audioMp4.push('ac3');
  if (can('audio/mp4; codecs="ec-3"') || mse('audio/mp4; codecs="ec-3"')) audioMp4.push('eac3');
  const videoMp4 = ['h264'];
  const cond = maxHeight ? [{ Condition: 'LessThanEqual', Property: 'Height', Value: String(maxHeight), IsRequired: false }] : [];
  return {
    Name: 'Flexin Web',
    MaxStreamingBitrate: 120e6,
    MaxStaticBitrate: 120e6,
    MusicStreamingTranscodingBitrate: 384000,
    DirectPlayProfiles: [
      { Container: 'mp4,m4v', Type: 'Video', VideoCodec: videoMp4.join(','), AudioCodec: audioMp4.join(',') },
      ...(can('video/webm') ? [{ Container: 'webm', Type: 'Video', VideoCodec: 'vp8,vp9,av1', AudioCodec: 'vorbis,opus' }] : []),
    ],
    TranscodingProfiles: [
      { Container: 'ts', Type: 'Video', VideoCodec: 'h264', AudioCodec: 'aac' + (audioMp4.includes('ac3') ? ',ac3' : ''), Context: 'Streaming', Protocol: 'hls', MaxAudioChannels: '6', MinSegments: '1', BreakOnNonKeyFrames: true },
    ],
    ContainerProfiles: [],
    CodecProfiles: [
      { Type: 'Video', Codec: 'h264', Conditions: [
        { Condition: 'EqualsAny', Property: 'VideoProfile', Value: 'high|main|baseline|constrained baseline', IsRequired: false },
        { Condition: 'LessThanEqual', Property: 'VideoLevel', Value: '52', IsRequired: false },
        { Condition: 'NotEquals', Property: 'IsInterlaced', Value: 'true', IsRequired: false },
        { Condition: 'LessThanEqual', Property: 'VideoBitDepth', Value: '8', IsRequired: false },
        ...cond] },
    ],
    SubtitleProfiles: [
      { Format: 'vtt', Method: 'External' },
      { Format: 'srt', Method: 'External' },
      { Format: 'subrip', Method: 'External' },
      { Format: 'ass', Method: 'External' },
      { Format: 'ssa', Method: 'External' },
      { Format: 'pgssub', Method: 'Encode' },
      { Format: 'dvdsub', Method: 'Encode' },
    ],
    ResponseProfiles: [{ Type: 'Video', Container: 'm4v', MimeType: 'video/mp4' }],
  };
}
const QUALITIES = { auto: { label: 'Auto (1080p)', height: 1080, bitrate: 20e6 }, 2160: { label: '4K', height: null, bitrate: 80e6 }, 1080: { label: '1080p', height: 1080, bitrate: 20e6 }, 720: { label: '720p', height: 720, bitrate: 6e6 } };

function pickAudio(item) {
  const audios = streams(item, 'Audio');
  const pref = S.pref('audio', 'fr');
  const def = audios.find(a => a.IsDefault) || audios[0];
  if (pref === 'fr') return (audios.find(a => isFrench(a.Language)) || def)?.Index;
  if (pref === 'en') return (audios.find(a => /^en/.test(a.Language || '')) || def)?.Index;
  return def?.Index;
}
function pickSubtitle(item, audioIndex) {
  const subs = streams(item, 'Subtitle');
  const pref = S.pref('subs', 'auto');
  if (pref === 'off' || !subs.length) return -1;
  const forced = (s) => s.IsForced || /forc/i.test(s.Title || '');
  if (pref === 'fr') return (subs.find(s => isFrench(s.Language) && !forced(s)) || subs.find(s => isFrench(s.Language)))?.Index ?? -1;
  // Auto : les sous-titres forcés (dans la langue de l'audio choisi, sinon en français), sinon ceux marqués par défaut
  const audio = streams(item, 'Audio').find(a => a.Index === audioIndex);
  const f = subs.find(s => forced(s) && (s.Language === audio?.Language || isFrench(s.Language)));
  if (f) return f.Index;
  const d = subs.find(s => s.IsDefault);
  return d ? d.Index : -1;
}

async function playerPage(id, opts) {
  const item = await J.item(id);
  const title = item.Type === 'Episode' ? (item.SeriesName || item.Name) : item.Name;
  document.title = `${title} · Flexin`;
  const video = h('video', { playsinline: true, autoplay: true, crossorigin: 'anonymous', preload: 'auto', 'x-webkit-airplay': 'allow' });
  const root = h('div', { class: 'player' });
  let state = {
    audio: opts.audio != null ? Number(opts.audio) : pickAudio(item),
    sub: null,
    quality: opts.quality || S.pref('quality', 'auto'),
    session: null, method: 'Transcode', hls: null, offset: 0, ended: false,
  };
  state.sub = pickSubtitle(item, state.audio);
  const startTicks = opts.restart ? 0 : (item.UserData?.PlaybackPositionTicks || 0);
  let pending = null;

  // --- Interface ---
  const done = h('div', { class: 'done' }), buf = h('div', { class: 'buf' }), knob = h('div', { class: 'knob' }), tip = h('div', { class: 'tip', hidden: true });
  const bar = h('div', { class: 'bar', role: 'slider', 'aria-label': 'Position', tabindex: '0' }, h('div', { class: 'rail' }, buf, done), knob, tip);
  const timeEl = h('span', { class: 'time' }, '0:00 / 0:00');
  const playBtn = h('button', { class: 'cbtn big', type: 'button', 'aria-label': 'Lecture/Pause', onclick: () => toggle() }, icon('pause'));
  const muteBtn = h('button', { class: 'cbtn hide-s', type: 'button', 'aria-label': 'Couper le son', onclick: () => { video.muted = !video.muted; } }, icon('audio'));
  const vol = h('input', { class: 'vol', type: 'range', min: 0, max: 1, step: .05, value: store.get('volume', 1), 'aria-label': 'Volume', oninput: (e) => { video.volume = +e.target.value; video.muted = false; store.set('volume', video.volume); } });
  const fullBtn = h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Plein écran', onclick: () => fullscreen() }, icon('full'));
  const centerState = h('div', { class: 'center-state' });
  // Séries : épisode suivant (ou au hasard en lecture aléatoire) ; bouton masqué tant qu'on ne le connaît pas
  const nextBtn = h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Épisode suivant', title: 'Épisode suivant', hidden: true, onclick: () => playNext() }, icon('next'));
  // Façon Netflix : « Passer l'intro / le récap / le générique » pendant les 15 premières secondes du passage
  const skipBtn = h('button', { class: 'skipbtn', type: 'button', hidden: true, onclick: (e) => { e.stopPropagation(); doSkip(); } });
  let segments = [], nextEp = null, skipSeg = null;
  const toastEl = h('div', { class: 'toast', hidden: true });
  let popup = null;
  const sub = item.Type === 'Episode' ? `S${item.ParentIndexNumber ?? '?'} · É${item.IndexNumber ?? '?'} · ${item.Name}` : (item.ProductionYear ? String(item.ProductionYear) : '');
  const ui = h('div', { class: 'ui' },
    h('div', { class: 'top' }, h('button', { class: 'back', type: 'button', 'aria-label': 'Quitter la lecture', onclick: () => leave() }, icon('back')),
      h('div', { class: 't' }, h('b', null, title), sub ? h('small', null, sub) : null),
      h('button', { class: 'cbtn castbtn', type: 'button', 'aria-label': 'Caster sur ma TV', title: 'Caster sur ma TV', onclick: (e) => castMenu(e) }, icon('cast'))),
    h('div', { class: 'bottom' }, bar, h('div', { class: 'controls' },
      playBtn,
      h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Reculer de 10 secondes', onclick: () => seekBy(-10) }, icon('rew'), h('span', { class: 'n' }, '10')),
      h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Avancer de 30 secondes', onclick: () => seekBy(30) }, icon('fwd'), h('span', { class: 'n' }, '30')),
      nextBtn,
      muteBtn, vol, timeEl, h('span', { class: 'grow' }),
      h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Langue audio', title: 'Langue audio', onclick: (e) => menu(e, 'audio') }, icon('lang')),
      h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Sous-titres', title: 'Sous-titres', onclick: (e) => menu(e, 'subs') }, icon('subs')),
      h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Qualité', title: 'Qualité', onclick: (e) => menu(e, 'quality') }, icon('hq')),
      fullBtn)));
  root.append(video, centerState, ui, skipBtn, toastEl);
  mount(root);
  video.volume = store.get('volume', 1);

  // --- Interface qui disparaît après 3 s sans bouger ---
  let idleT = null;
  const wake = () => { root.classList.remove('idle'); clearTimeout(idleT); idleT = setTimeout(() => { if (!video.paused && !popup) root.classList.add('idle'); }, 3000); };
  root.addEventListener('mousemove', wake);
  root.addEventListener('touchstart', wake, { passive: true });
  video.addEventListener('click', () => { if (matchMedia('(hover: hover)').matches) toggle(); else wake(); });
  video.addEventListener('dblclick', () => fullscreen());
  wake();
  let toastT = null;
  const toast = (m) => { toastEl.textContent = m; toastEl.hidden = false; clearTimeout(toastT); toastT = setTimeout(() => { toastEl.hidden = true; }, 3500); };

  // --- Temps : en transcodage, la vidéo peut commencer plus loin que 0 (offset) ---
  const duration = () => item.RunTimeTicks ? item.RunTimeTicks / 1e7 : (video.duration || 0);
  const now = () => state.offset + (video.currentTime || 0);
  function paint() {
    const d = duration(), t = now();
    const pct = d ? Math.min(100, t / d * 100) : 0;
    done.style.width = pct + '%'; knob.style.left = pct + '%';
    let b = 0; for (let i = 0; i < video.buffered.length; i++) if (video.buffered.start(i) <= video.currentTime + 1) b = Math.max(b, video.buffered.end(i));
    buf.style.width = d ? Math.min(100, (state.offset + b) / d * 100) + '%' : '0';
    timeEl.textContent = `${fmtTime(t)} / ${fmtTime(d)}`;
    bar.setAttribute('aria-valuenow', Math.round(t));
  }
  video.addEventListener('timeupdate', paint);
  video.addEventListener('timeupdate', () => {
    const t = now();
    const sg = segments.find(x => t >= x.start && t < x.end - 1 && t < x.start + 15) || null;
    if (sg === skipSeg) return;
    skipSeg = sg;
    skipBtn.hidden = !sg;
    if (sg) fill(skipBtn, icon('next'), sg.kind === 'intro' ? 'Passer l’intro' : sg.kind === 'recap' ? 'Passer le récap' : nextEp ? 'Épisode suivant' : 'Passer le générique');
  });
  video.addEventListener('progress', paint);
  video.addEventListener('play', () => { fill(playBtn, icon('pause')); wake(); report('Progress'); });
  video.addEventListener('pause', () => { fill(playBtn, icon('play')); root.classList.remove('idle'); report('Progress'); });
  video.addEventListener('waiting', () => fill(centerState, h('div', { class: 'spinner' })));
  video.addEventListener('playing', () => fill(centerState));
  video.addEventListener('canplay', () => fill(centerState));
  video.addEventListener('webkitcurrentplaybacktargetiswirelesschanged', () => {
    toast(video.webkitCurrentPlaybackTargetIsWireless ? 'Lecture sur l’Apple TV' : 'Lecture sur cet appareil');
  });
  video.addEventListener('volumechange', () => fill(muteBtn, icon(video.muted || video.volume === 0 ? 'mute' : 'audio')));

  // --- Démarrage d'une lecture (au début, ou après un changement d'audio / sous-titres / qualité) ---
  async function load(atSeconds) {
    if (state.session) await stopReport(false);
    destroyHls();
    fill(centerState, h('div', { class: 'spinner' }));
    const q = QUALITIES[state.quality] || QUALITIES.auto;
    const defaultAudio = (streams(item, 'Audio').find(a => a.IsDefault) || streams(item, 'Audio')[0])?.Index;
    const info = await api('POST', `/Items/${id}/PlaybackInfo?UserId=${S.uid}`, {
      DeviceProfile: deviceProfile(q.height),
      MaxStreamingBitrate: q.bitrate,
      StartTimeTicks: Math.round(atSeconds * 1e7),
      AudioStreamIndex: state.audio, SubtitleStreamIndex: state.sub,
      MediaSourceId: item.MediaSources?.[0]?.Id || id,
      EnableDirectPlay: state.audio === defaultAudio && state.quality !== '720',
      EnableDirectStream: true, EnableTranscoding: true, AllowVideoStreamCopy: true, AllowAudioStreamCopy: true, AutoOpenLiveStream: true,
    });
    const src = info.MediaSources?.[0];
    if (!src) throw new Error('Ce fichier ne peut pas être lu ici.');
    state.session = info.PlaySessionId;
    state.mediaSourceId = src.Id;
    [...video.querySelectorAll('track')].forEach(t => t.remove());
    let url;
    if (src.SupportsDirectPlay || (src.SupportsDirectStream && !src.TranscodingUrl)) {
      state.method = src.SupportsDirectPlay ? 'DirectPlay' : 'DirectStream';
      url = `${S.server}/Videos/${id}/stream?static=true&MediaSourceId=${enc(src.Id)}&DeviceId=${enc(S.deviceId)}&PlaySessionId=${enc(info.PlaySessionId)}&api_key=${enc(S.token)}`;
      state.offset = 0;
      video.src = url;
      video.addEventListener('loadedmetadata', () => { if (atSeconds > 1) video.currentTime = atSeconds; }, { once: true });
    } else if (src.TranscodingUrl) {
      state.method = /VideoCodec=copy|videocodec=copy/i.test(src.TranscodingUrl) ? 'DirectStream' : 'Transcode';
      url = S.server + src.TranscodingUrl;
      // Jellyfin découpe tout le film : la position dans le flux = la position dans le film
      state.offset = 0;
      if (window.Hls && Hls.isSupported() && !(AIRPLAY && can('application/vnd.apple.mpegurl'))) {
        const hls = new Hls({ startPosition: atSeconds, maxBufferLength: 40, maxMaxBufferLength: 120, backBufferLength: 60, manifestLoadingTimeOut: 20000, manifestLoadingMaxRetry: 3, fragLoadingTimeOut: 60000 });
        state.hls = hls;
        hls.on(Hls.Events.ERROR, (_, d) => {
          if (!d.fatal) return;
          if (d.type === Hls.ErrorTypes.NETWORK_ERROR) hls.startLoad();
          else if (d.type === Hls.ErrorTypes.MEDIA_ERROR) hls.recoverMediaError();
          else fail('Lecture impossible : ' + d.details);
        });
        hls.loadSource(url);
        hls.attachMedia(video);
      } else if (can('application/vnd.apple.mpegurl')) {
        video.src = url;
        video.addEventListener('loadedmetadata', () => { if (atSeconds > 1) video.currentTime = atSeconds; }, { once: true });
      } else throw new Error('Ce navigateur ne sait pas lire la vidéo.');
    } else throw new Error('Ce fichier ne peut pas être lu ici.');
    // Sous-titres texte : fichier WebVTT à part ; les sous-titres en image sont incrustés par le serveur
    const sst = (src.MediaStreams || []).find(s => s.Type === 'Subtitle' && s.Index === state.sub);
    if (sst && sst.DeliveryMethod === 'External' && sst.DeliveryUrl) {
      const vtt = S.server + sst.DeliveryUrl + (/api_key=/i.test(sst.DeliveryUrl) ? '' : (sst.DeliveryUrl.includes('?') ? '&' : '?') + 'api_key=' + enc(S.token));
      const tr = h('track', { kind: 'subtitles', src: vtt, srclang: sst.Language || 'und', label: languageName(sst.Language), default: true });
      video.append(tr);
      tr.addEventListener('load', () => { tr.track.mode = 'showing'; });
      setTimeout(() => { if (tr.track) tr.track.mode = 'showing'; }, 300);
    }
    try { await video.play(); } catch { root.classList.remove('idle'); fill(playBtn, icon('play')); }
    report('Playing');
  }
  function destroyHls() { if (state.hls) { state.hls.destroy(); state.hls = null; } video.removeAttribute('src'); try { video.load(); } catch {} }
  function fail(m) { fill(centerState, h('div', { class: 'toast', style: 'position:static;transform:none' }, m)); }

  // --- Suivi de lecture côté Jellyfin (reprise, « vu », statistiques) ---
  const payload = () => ({
    ItemId: id, MediaSourceId: state.mediaSourceId, PlaySessionId: state.session, PositionTicks: Math.round(now() * 1e7),
    IsPaused: video.paused, IsMuted: video.muted, VolumeLevel: Math.round(video.volume * 100), PlayMethod: state.method,
    AudioStreamIndex: state.audio, SubtitleStreamIndex: state.sub, CanSeek: true,
  });
  function report(kind) {
    if (!state.session) return;
    const path = kind === 'Playing' ? '/Sessions/Playing' : '/Sessions/Playing/Progress';
    api('POST', path, payload(), { noLogout: true }).catch(() => {});
  }
  async function stopReport(keepalive) {
    if (!state.session) return;
    const p = payload();
    state.session = null;
    // Arrêt pendant le générique de fin : l'épisode (ou le film) compte comme vu, le suivant sera proposé
    const outro = segments.find(x => x.kind === 'outro');
    const seen = outro && p.PositionTicks / 1e7 >= outro.start;
    await api('POST', '/Sessions/Playing/Stopped', p, { keepalive, noLogout: true }).catch(() => {});
    if (seen) await J.markPlayed(id).catch(() => {});
  }
  const ticker = setInterval(() => { if (!video.paused) report('Progress'); }, 10000);

  // --- Commandes ---
  function toggle() { if (video.paused) video.play().catch(() => {}); else video.pause(); wake(); }
  function seekTo(s) {
    s = Math.max(0, Math.min(duration() - 1, s));
    video.currentTime = s - state.offset;
    paint(); wake(); report('Progress');
  }
  const seekBy = (d) => seekTo(now() + d);
  function fullscreen() {
    if (document.fullscreenElement) document.exitFullscreen?.();
    else if (root.requestFullscreen) root.requestFullscreen().catch(() => {});
    else if (video.webkitEnterFullscreen) video.webkitEnterFullscreen();
  }
  const onFs = () => fill(fullBtn, icon(document.fullscreenElement ? 'unfull' : 'full'));
  document.addEventListener('fullscreenchange', onFs);
  // Barre de progression : clic ou glisser
  let dragging = false;
  const posAt = (e) => { const r = bar.getBoundingClientRect(); return Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)) * duration(); };
  bar.addEventListener('pointerdown', (e) => { dragging = true; bar.setPointerCapture(e.pointerId); preview(e); });
  bar.addEventListener('pointermove', (e) => { const r = bar.getBoundingClientRect(); tip.hidden = false; tip.style.left = Math.max(0, Math.min(r.width, e.clientX - r.left)) + 'px'; tip.textContent = fmtTime(posAt(e)); if (dragging) preview(e); });
  bar.addEventListener('pointerleave', () => { if (!dragging) tip.hidden = true; });
  bar.addEventListener('pointerup', (e) => { if (!dragging) return; dragging = false; tip.hidden = true; seekTo(posAt(e)); });
  function preview(e) { const pct = posAt(e) / (duration() || 1) * 100; done.style.width = pct + '%'; knob.style.left = pct + '%'; }
  bar.addEventListener('keydown', (e) => { if (e.key === 'ArrowLeft') { seekBy(-10); e.preventDefault(); } if (e.key === 'ArrowRight') { seekBy(30); e.preventDefault(); } });

  // --- Menus audio / sous-titres / qualité ---
  function menu(e, kind) {
    e.stopPropagation();
    if (popup) { const same = popup.dataset.kind === kind; popup.remove(); popup = null; if (same) return; }
    const opt = (label, on, pick) => h('button', { type: 'button', onclick: () => { popup?.remove(); popup = null; pick(); } }, h('span', { class: 'ck' }, on ? icon('check') : null), h('span', null, label));
    let title, items;
    if (kind === 'audio') {
      title = 'Langue audio';
      items = streams(item, 'Audio').sort((a, b) => a.Index - b.Index).map(a => opt([languageName(a.Language) + (variantOf(a) ? ` (${variantOf(a)})` : ''), short(audioCodecLabel(a)), channelsLabel(a.Channels)].filter(Boolean).join(' · '), a.Index === state.audio, () => change({ audio: a.Index })));
    } else if (kind === 'subs') {
      title = 'Sous-titres';
      const subs = sortTracks(streams(item, 'Subtitle'));
      items = [opt('Aucun', state.sub === -1, () => change({ sub: -1 })), ...subs.map(s => opt([languageName(s.Language), (s.IsForced || /forc/i.test(s.Title || '')) ? 'forcés' : null, /sdh|malentendant/i.test(s.Title || '') ? 'sourds et malentendants' : null, s.Title && !/forc|sdh/i.test(s.Title) && s.Title.length < 26 ? s.Title : null].filter(Boolean).join(' · '), s.Index === state.sub, () => change({ sub: s.Index })))];
    } else {
      title = 'Qualité';
      const v = streams(item, 'Video')[0];
      items = Object.entries(QUALITIES).filter(([k]) => k !== '2160' || (v?.Height || 0) > 1100).map(([k, q]) => opt(q.label, String(state.quality) === k, () => change({ quality: k })));
      items.push(h('p', { class: 'muted', style: 'padding:6px 10px;margin:0' }, state.method === 'DirectPlay' ? 'Lecture du fichier d’origine.' : state.method === 'DirectStream' ? 'Image d’origine, son adapté par le serveur.' : 'Vidéo adaptée par le serveur pour ce navigateur.'));
    }
    popup = h('div', { class: 'popup', dataset: { kind }, onclick: (ev) => ev.stopPropagation() }, h('h3', null, title), items);
    root.append(popup);
    wake();
  }
  const closePopup = () => { if (popup) { popup.remove(); popup = null; } };
  root.addEventListener('click', closePopup);

  // --- Caster sur ma TV : la TV (appli Flexin du même compte) passe sur ce profil et reprend au même moment ---
  async function castMenu(e) {
    e.stopPropagation();
    if (popup) { const same = popup.dataset.kind === 'cast'; popup.remove(); popup = null; if (same) return; }
    const list = h('div', null, h('p', { class: 'muted', style: 'padding:6px 10px;margin:0' }, 'Recherche des TV…'));
    const box = h('div', { class: 'popup', dataset: { kind: 'cast' }, onclick: (ev) => ev.stopPropagation() }, h('h3', null, 'Caster sur ma TV'), list);
    popup = box; root.append(box); wake();
    const note = (m) => fill(list, h('p', { class: 'muted', style: 'padding:6px 10px;margin:0;max-width:260px' }, m));
    // AirPlay (Apple TV) : Safari ouvre sa propre liste d'appareils ; la lecture continue d'être suivie d'ici
    const airplayBtn = AIRPLAY && video.webkitShowPlaybackTargetPicker ? h('button', { type: 'button', onclick: () => {
      closePopup();
      try { video.webkitShowPlaybackTargetPicker(); } catch { toast('AirPlay n’est pas disponible ici.'); }
    } }, h('span', { class: 'ck' }, icon('airplay')), h('span', null, 'Apple TV (AirPlay)')) : null;
    let tvs = [], erreur = null;
    try { tvs = (await castApi('GET', '/tv')).tvs || []; } catch (err) { erreur = err.message; }
    if (popup !== box) return;
    if (!tvs.length && !airplayBtn) return note(erreur || 'Aucune TV trouvée. Ouvre Flexin sur la TV (connectée au même compte), puis réessaie.');
    fill(list, [...tvs.map(tv => h('button', { type: 'button', onclick: () => envoyer(tv) }, h('span', { class: 'ck' }, icon('cast')), h('span', null, tv.nom))), airplayBtn]);
    async function envoyer(tv) {
      note(`Envoi à ${tv.nom}…`);
      try {
        // Vidéo pas encore démarrée : on envoie le point de reprise
        const pos = now() > 1 ? now() : startTicks / 1e7;
        await castApi('POST', '/envoyer', { tv: tv.id, item: id, position: Math.round(pos * 1000) });
      } catch (err) { if (popup === box) note(err.message); return; }
      // La TV prend le relais : on s'arrête ici (la position est enregistrée) et on revient à la fiche
      video.pause();
      closePopup();
      toast(`Lecture envoyée sur ${tv.nom}`);
      await stopReport(false);
      setTimeout(leave, 1200);
    }
  }
  async function change(patch) {
    const at = now();
    Object.assign(state, patch);
    try { await load(at); } catch (e) { fail(e.message); }
  }

  // --- Clavier ---
  const onKey = (e) => {
    if (e.target.tagName === 'INPUT' && e.target.type !== 'range') return;
    const k = e.key;
    if (k === ' ' || k === 'k' || k === 'MediaPlayPause') { toggle(); e.preventDefault(); }
    else if (k === 'ArrowLeft' || k === 'j') { seekBy(-10); e.preventDefault(); }
    else if (k === 'ArrowRight' || k === 'l') { seekBy(30); e.preventDefault(); }
    else if (k === 'ArrowUp') { video.volume = Math.min(1, video.volume + .05); store.set('volume', video.volume); vol.value = video.volume; e.preventDefault(); wake(); }
    else if (k === 'ArrowDown') { video.volume = Math.max(0, video.volume - .05); store.set('volume', video.volume); vol.value = video.volume; e.preventDefault(); wake(); }
    else if (k === 'f') fullscreen();
    else if (k === 'm') video.muted = !video.muted;
    else if (k === 'Escape' && !document.fullscreenElement) { if (popup) closePopup(); else leave(); }
  };
  document.addEventListener('keydown', onKey);

  // --- Fin : épisode suivant, sinon retour à la fiche ---
  function doSkip() {
    const sg = skipSeg; if (!sg) return;
    if (sg.kind === 'outro' && nextEp) playNext(); else seekTo(sg.end);
  }
  async function playNext() {
    if (!nextEp || state.ended) return;
    state.ended = true;
    await stopReport(false);
    cache.delete('home');
    toast(`Épisode suivant : ${nextEp.Name}`);
    location.replace(`#/lecture/${nextEp.Id}${opts.shuffle ? '?debut=1&aleatoire=1' : ''}`);
  }
  video.addEventListener('ended', async () => {
    if (state.ended) return;
    if (nextEp) return playNext();
    state.ended = true;
    await stopReport(false);
    leave();
  });
  (async () => {
    segments = await J.segments(id);
    if (item.Type === 'Episode' && item.SeriesId) {
      nextEp = await (opts.shuffle ? J.randomEpisode(item.SeriesId, id) : J.nextEpisode(item)).catch(() => null);
      nextBtn.hidden = !nextEp;
    }
  })();

  let left = false;
  function leave() {
    if (left) return; left = true;
    if (document.fullscreenElement) document.exitFullscreen?.().catch(() => {});
    cache.delete('home');
    if (history.length > 1) history.back(); else go(item.Type === 'Episode' && item.SeriesId ? `#/fiche/${item.SeriesId}` : `#/fiche/${id}`);
  }
  const onUnload = () => { stopReport(true); };
  window.addEventListener('pagehide', onUnload);
  cleanups.push(() => {
    clearInterval(ticker); clearTimeout(idleT); clearTimeout(toastT);
    document.removeEventListener('keydown', onKey);
    document.removeEventListener('fullscreenchange', onFs);
    window.removeEventListener('pagehide', onUnload);
    cache.delete('home');
    stopReport(true);
    destroyHls();
  });

  try { await load(startTicks / 1e7); }
  catch (e) { fail(e.message || 'Lecture impossible'); }
  if (startTicks > 0) toast(`Reprise à ${fmtTime(startTicks / 1e7)}`);
}

// ---------- TV en direct (serveur Xtream relayé par le NAS : /api/tv) ----------
const TV = { etat: null, chargement: null, liste: null, guide: new Map(), cat: null };
async function castApi(method, path, body) {
  let r;
  try {
    r = await fetch('/api/cast' + path, { method, headers: { Authorization: authHeader(), Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) }, body: body !== undefined ? JSON.stringify(body) : undefined });
  } catch { throw new HttpError(0, 'Le serveur ne répond pas. Vérifie ta connexion.'); }
  const d = await r.json().catch(() => ({}));
  if (!r.ok) throw new HttpError(r.status, d.error || `Erreur serveur ${r.status}`);
  return d;
}
async function tvApi(method, path, body) {
  let r;
  try {
    r = await fetch('/api/tv' + path, { method, headers: { Authorization: authHeader(), Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) }, body: body !== undefined ? JSON.stringify(body) : undefined });
  } catch { throw new HttpError(0, 'Le serveur ne répond pas. Vérifie ta connexion.'); }
  const d = await r.json().catch(() => ({}));
  if (!r.ok) throw new HttpError(r.status, d.error || `Erreur serveur ${r.status}`);
  return d;
}
// La rubrique n'existe que sur le serveur benplex, et seulement si un admin l'a réglée (ou pour les admins)
function tvEtat(force) {
  if (!S.isDefault || !S.token) return Promise.resolve(null);
  if (force || !TV.chargement) TV.chargement = tvApi('GET', '/etat').then(e => (TV.etat = e), () => (TV.etat = null));
  return TV.chargement;
}
const tvFavs = { get: () => new Set(store.get(S.pk('tv.favoris'), [])), toggle(id) { const s = this.get(); s.has(id) ? s.delete(id) : s.add(id); store.set(S.pk('tv.favoris'), [...s]); return s.has(id); } };
const hm = (ms) => new Date(ms).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
const enCours = (list) => (list || []).find(p => p.debut <= Date.now() && p.fin > Date.now());
const ensuite = (list) => (list || []).find(p => p.debut >= Date.now());
async function tvGuide(ids) {
  const manque = ids.filter(id => { const g = TV.guide.get(id); return !g || Date.now() - g.at > 300_000; });
  for (let i = 0; i < manque.length; i += 60) {
    const r = await tvApi('GET', '/guide?ids=' + manque.slice(i, i + 60).join(','));
    for (const [id, l] of Object.entries(r)) TV.guide.set(Number(id), { at: Date.now(), l });
  }
}

async function livePage() {
  const main = h('main');
  // Fond : halos qui dérivent et une lueur qui traverse lentement la page
  const bg = h('div', { class: 'pagebg live', 'aria-hidden': 'true' }, h('div', { class: 'aurora' }, h('i'), h('i'), h('i')), h('div', { class: 'sweep' }), h('div', { class: 'veil' }));
  mount(topbar('#/direct'), h('div', { class: 'withbg' }, bg, main));
  document.title = 'TV en direct · Flexin';
  main.append(spinner());
  const etat = await tvEtat(true);
  if (!etat?.visible) return go('#/');
  if (!etat.code) return fill(main, h('div', { class: 'page-head' }, h('h1', null, 'TV en direct')), tvCodeForm(etat, () => livePage()));

  if (!TV.liste) TV.liste = await tvApi('GET', '/chaines');
  const { categories, chaines: toutes } = TV.liste;
  // Plusieurs serveurs : on choisit celui qu'on regarde (ou tous), choix gardé sur cet appareil
  const serveurs = TV.liste.serveurs || [];
  let srv = 'all';
  try { srv = localStorage.getItem('tvServeur') || 'all'; } catch {}
  if (serveurs.length < 2 || !serveurs.some(x => String(x.num) === srv)) srv = 'all';
  let chaines, cats;
  function calcule() {
    const sv = serveurs.find(x => String(x.num) === srv);
    chaines = sv ? toutes.filter(c => c.src === sv.num) : toutes;
    const favs = tvFavs.get();
    const pleines = new Set(chaines.map(x => x.cat));
    // « Français » : chaînes gratuites de tous les serveurs réunies, dans l'ordre d'une box (seulement sur « Tous »)
    const fr = !sv && TV.liste.francais?.length;
    cats = [...(chaines.some(c => favs.has(c.id)) ? [['fav', 'Favoris']] : []), ...(fr ? [['fr', 'Français']] : []), ['all', 'Toutes'],
      ...categories.filter(c => pleines.has(c.id)).map(c => [c.id, sv && c.name.startsWith(sv.nom + ' · ') ? c.name.slice(sv.nom.length + 3) : c.name])];
    if (!cats.some(([k]) => k === TV.cat)) TV.cat = cats[0][0];
  }
  calcule();
  const chips = h('div', { class: 'chips', role: 'tablist' });
  const choixSrv = h('div', { class: 'seg', role: 'radiogroup', 'aria-label': 'Serveur TV', hidden: serveurs.length < 2 });
  const compte = h('span');
  const list = h('div', { class: 'live-list' });
  const shown = () => {
    const f = tvFavs.get();
    if (TV.cat === 'fr') return listeFr();
    return chaines.filter(c => TV.cat === 'all' || (TV.cat === 'fav' ? f.has(c.id) : c.cat === TV.cat));
  };
  function card(c) {
    const g = TV.guide.get(c.id)?.l, now = enCours(g), nxt = ensuite(g);
    const pct = now ? Math.min(100, (Date.now() - now.debut) / (now.fin - now.debut) * 100) : 0;
    const fav = tvFavs.get().has(c.id);
    return h('div', { class: 'live-card' },
      h('a', { class: 'live-main', href: `#/direct/${c.id}` },
        h('span', { class: 'live-logo' }, c.logo ? h('img', { src: c.logo, alt: '', loading: 'lazy', onerror: (e) => e.target.remove() }) : null, h('b', null, c.name.slice(0, 2))),
        h('span', { class: 'live-txt' },
          h('span', { class: 'live-name' }, c.num ? h('small', null, c.num) : null, c.name),
          h('span', { class: 'live-now' }, now ? `${hm(now.debut)} · ${now.titre}` : 'Programme inconnu'),
          now ? h('span', { class: 'progress' }, h('i', { style: `width:${pct}%` })) : null,
          nxt ? h('span', { class: 'live-next' }, `Ensuite ${hm(nxt.debut)} · ${nxt.titre}`) : null)),
      h('button', { class: 'live-fav' + (fav ? ' on' : ''), type: 'button', 'aria-label': fav ? 'Retirer des favoris' : 'Ajouter aux favoris', 'aria-pressed': String(fav), onclick: () => { tvFavs.toggle(c.id); draw(); } }, icon('star')));
  }
  // Affichage par tranches de 120 chaînes, la suivante quand on approche du bas : un gros serveur en a plus de
  // 50 000, les afficher (et demander leur guide) d'un coup figeait la page
  const TRANCHE = 120;
  let vues = TRANCHE;
  const bas = new IntersectionObserver((e) => { if (e.some(x => x.isIntersecting)) { vues += TRANCHE; draw(); } }, { rootMargin: '800px' });
  function draw(sansGuide) {
    calcule();
    compte.textContent = `${chaines.length} chaîne${chaines.length > 1 ? 's' : ''}`;
    if (serveurs.length > 1) fill(choixSrv, [['all', 'Tous les serveurs'], ...serveurs.map(x => [String(x.num), x.nom])].map(([k, l]) =>
      h('button', { type: 'button', role: 'radio', 'aria-checked': String(srv === k), class: srv === k ? 'on' : null, onclick: () => {
        srv = k; try { localStorage.setItem('tvServeur', k); } catch {}
        TV.cat = null; vues = TRANCHE; draw(); window.scrollTo(0, 0);
      } }, l)));
    fill(chips, cats.map(([k, l]) => h('button', { class: 'chip' + (TV.cat === k ? ' on' : ''), type: 'button', onclick: () => { TV.cat = k; vues = TRANCHE; draw(); window.scrollTo(0, 0); } }, l)));
    const l = shown();
    bas.disconnect();
    if (!l.length) return fill(list, h('p', { class: 'empty' }, TV.cat === 'fav' ? 'Aucun favori : touche l’étoile d’une chaîne pour l’ajouter.' : 'Aucune chaîne ici.'));
    const part = l.slice(0, vues);
    fill(list, part.map(card));
    if (part.length < l.length) { const fin = h('div', { class: 'live-more', 'aria-hidden': 'true', style: 'height:1px' }); list.append(fin); bas.observe(fin); }
    // Guide des chaînes affichées seulement
    if (!sansGuide) tvGuide(part.map(c => c.id)).then(() => { if (list.isConnected) draw(true); }).catch(() => {});
  }
  // Codes utilisateur : un par serveur TV (ajouter un serveur, changer ou retirer un code)
  const codesBox = h('div', { hidden: true, style: 'padding:0 0 18px' });
  const changer = h('button', { class: 'linkbtn', type: 'button', onclick: () => {
    if (!codesBox.hidden) { codesBox.hidden = true; return; }
    fill(codesBox, tvCodeForm(etat, () => { TV.liste = null; TV.guide.clear(); livePage(); }));
    codesBox.hidden = false;
  } }, 'Mes codes');
  // Infos mises à jour toutes les 24 h par le NAS ; n'importe qui peut demander une mise à jour
  const quand = (ms) => !ms ? 'jamais' : new Date(ms).toDateString() === new Date().toDateString() ? `aujourd’hui à ${hm(ms)}` : new Date(ms).toLocaleDateString('fr-FR', { day: 'numeric', month: 'long' }) + ` à ${hm(ms)}`;
  const majMsg = h('span', { class: 'msg', hidden: true });
  const majBtn = h('button', { class: 'linkbtn', type: 'button', onclick: async () => {
    majBtn.disabled = true; majBtn.textContent = 'Mise à jour…'; majMsg.hidden = true;
    try { await tvApi('POST', '/actualiser'); TV.liste = null; TV.guide.clear(); return livePage(); }
    catch (err) { majMsg.textContent = err.message; majMsg.className = 'msg bad'; majMsg.hidden = false; }
    majBtn.disabled = false; majBtn.textContent = 'Mettre à jour';
  } }, 'Mettre à jour');
  fill(main,
    h('div', { class: 'page-head' }, h('h1', null, 'TV en direct'),
      h('div', { class: 'sub' }, compte,
        (etat.serveurs || []).length ? [' · ', changer] : null),
      h('div', { class: 'sub' }, `Infos mises à jour ${quand(TV.liste.maj)} · `, majBtn, ' ', majMsg),
      (TV.liste.erreurs || []).length ? h('p', { class: 'msg bad' }, TV.liste.erreurs.map(x => `${x.nom} : ${x.message}`).join(' · ')) : null,
      choixSrv,
      h('div', { class: 'filters' }, chips)),
    codesBox,
    list);
  draw();
  const t = setInterval(() => { if (list.isConnected) draw(); }, 60_000);
  cleanups.push(() => clearInterval(t));
}

/**
 * Codes utilisateur du compte : un par serveur TV. Un seul serveur → un simple champ ; plusieurs → une ligne
 * par serveur (code enregistré, ou champ pour l'ajouter).
 */
function tvCodeForm(etat, done) {
  const serveurs = etat.serveurs || [];
  const wrap = h('div', { class: 'setting', style: 'margin:0 var(--gouttiere);max-width:560px;gap:14px' },
    h('span', { class: 'lbl' }, serveurs.length > 1 ? 'Tes codes utilisateur' : 'Ton code utilisateur'),
    h('span', { class: 'hint' }, serveurs.length > 1 ? 'Un code par serveur TV : entre ceux qu’on t’a donnés.' : 'Entre le code utilisateur qu’on t’a donné. Tu ne le tapes qu’une fois.'));
  let first = null;
  for (const sv of serveurs) {
    const msg = h('p', { class: 'msg', hidden: true });
    const titre = serveurs.length > 1 ? h('b', null, sv.nom) : null;
    if (sv.code) {
      const rm = pill('Retirer', null, async () => {
        rm.disabled = true;
        try { await tvApi('DELETE', '/code?serveur=' + encodeURIComponent(sv.id)); await tvEtat(true); done(); }
        catch (err) { msg.textContent = err.message; msg.className = 'msg bad'; msg.hidden = false; rm.disabled = false; }
      });
      wrap.append(h('div', { style: 'display:flex;align-items:center;gap:12px;flex-wrap:wrap' }, titre, h('span', { class: 'muted' }, `Code ${sv.code}`), rm), msg);
      continue;
    }
    const input = h('input', { autocomplete: 'off', autocapitalize: 'none', spellcheck: 'false', placeholder: sv.motDePasse ? 'Code utilisateur (ou lien M3U complet)' : 'Code utilisateur', maxlength: 512, 'aria-label': `Code utilisateur ${sv.nom}` });
    const pass = h('input', { type: 'password', autocomplete: 'off', placeholder: 'Mot de passe', maxlength: 128, 'aria-label': `Mot de passe ${sv.nom}` });
    first = first || input;
    const btn = pill('Valider', 'check', null, 'primary'); btn.type = 'submit';
    wrap.append(h('form', { style: 'display:grid;gap:8px', onsubmit: async (e) => {
      e.preventDefault();
      btn.disabled = true; msg.hidden = true;
      try { await tvApi('POST', '/code', { code: input.value, password: sv.motDePasse ? pass.value : undefined, serveur: sv.id }); await tvEtat(true); done(); }
      catch (err) { msg.textContent = err.message; msg.className = 'msg bad'; msg.hidden = false; }
      btn.disabled = false;
    } }, titre, h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' }, h('div', { class: 'input', style: 'flex:1 1 220px;min-width:0' }, input),
      sv.motDePasse ? h('div', { class: 'input', style: 'flex:1 1 160px;min-width:0' }, pass) : null, btn), msg));
  }
  if (first) setTimeout(() => first.focus(), 50);
  return wrap;
}

// Chaînes de la catégorie « Français », dans l'ordre donné par le NAS
function listeFr() {
  const par = new Map(TV.liste.chaines.map(c => [c.id, c]));
  return (TV.liste.francais || []).map(id => par.get(id)).filter(Boolean);
}

async function livePlayerPage(id) {
  id = Number(id);
  if (!TV.liste) TV.liste = await tvApi('GET', '/chaines');
  const all = TV.liste.chaines;
  const f = tvFavs.get();
  // Zapping : dans la catégorie ouverte, et seulement le serveur choisi
  let srv = 'all'; try { srv = localStorage.getItem('tvServeur') || 'all'; } catch {}
  const ordre = TV.cat === 'fr' ? listeFr() : all.filter(c => (srv === 'all' || String(c.src) === srv) && (TV.cat === 'all' || !TV.cat || (TV.cat === 'fav' ? f.has(c.id) : c.cat === TV.cat)));
  const zap = ordre.some(c => c.id === id) ? ordre : all;
  const ch = all.find(c => c.id === id);
  if (!ch) return go('#/direct');
  document.title = `${ch.name} · Flexin`;
  const video = h('video', { playsinline: true, autoplay: true, preload: 'auto' });
  const root = h('div', { class: 'player live' });
  const centerState = h('div', { class: 'center-state' }, h('div', { class: 'spinner' }));
  const nowEl = h('small'), nextEl = h('small', { class: 'nxt' });
  const playBtn = h('button', { class: 'cbtn big', type: 'button', 'aria-label': 'Lecture/Pause', onclick: () => toggle() }, icon('pause'));
  const muteBtn = h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Couper le son', onclick: () => { video.muted = !video.muted; } }, icon('audio'));
  const vol = h('input', { class: 'vol', type: 'range', min: 0, max: 1, step: .05, value: store.get('volume', 1), 'aria-label': 'Volume', oninput: (e) => { video.volume = +e.target.value; video.muted = false; store.set('volume', video.volume); } });
  const fullBtn = h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Plein écran', onclick: () => fullscreen() }, icon('full'));
  const step = (d) => { const i = zap.findIndex(c => c.id === id); const n = zap[(i + d + zap.length) % zap.length]; if (n && n.id !== id) location.replace(`#/direct/${n.id}`); };
  const ui = h('div', { class: 'ui' },
    h('div', { class: 'top' }, h('button', { class: 'back', type: 'button', 'aria-label': 'Quitter', onclick: () => leave() }, icon('back')),
      ch.logo ? h('img', { class: 'live-plogo', src: ch.logo, alt: '' }) : null,
      h('div', { class: 't' }, h('b', null, (ch.num ? ch.num + ' · ' : '') + ch.name), nowEl, nextEl)),
    h('div', { class: 'bottom' }, h('div', { class: 'controls' },
      playBtn,
      h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Chaîne précédente', title: 'Chaîne précédente', onclick: () => step(-1) }, icon('left')),
      h('button', { class: 'cbtn', type: 'button', 'aria-label': 'Chaîne suivante', title: 'Chaîne suivante', onclick: () => step(1) }, icon('right')),
      muteBtn, vol, h('span', { class: 'live-dot' }, 'EN DIRECT'), h('span', { class: 'grow' }), fullBtn)));
  root.append(video, centerState, ui);
  mount(root);
  video.volume = store.get('volume', 1);

  const paintGuide = () => {
    const g = TV.guide.get(id)?.l, n = enCours(g), x = ensuite(g);
    nowEl.textContent = n ? `${hm(n.debut)} – ${hm(n.fin)} · ${n.titre}` : '';
    nextEl.textContent = x ? `Ensuite ${hm(x.debut)} · ${x.titre}` : '';
  };
  paintGuide();
  tvGuide([id]).then(paintGuide).catch(() => {});
  const gt = setInterval(() => tvGuide([id]).then(paintGuide).catch(() => {}), 60_000);

  let idleT = null;
  const wake = () => { root.classList.remove('idle'); clearTimeout(idleT); idleT = setTimeout(() => { if (!video.paused) root.classList.add('idle'); }, 3000); };
  root.addEventListener('mousemove', wake);
  root.addEventListener('touchstart', wake, { passive: true });
  video.addEventListener('click', () => { if (matchMedia('(hover: hover)').matches) toggle(); else wake(); });
  video.addEventListener('dblclick', () => fullscreen());
  video.addEventListener('play', () => { fill(playBtn, icon('pause')); wake(); });
  video.addEventListener('pause', () => { fill(playBtn, icon('play')); root.classList.remove('idle'); });
  video.addEventListener('waiting', () => fill(centerState, h('div', { class: 'spinner' })));
  video.addEventListener('playing', () => fill(centerState));
  video.addEventListener('volumechange', () => fill(muteBtn, icon(video.muted || video.volume === 0 ? 'mute' : 'audio')));
  wake();
  const fail = (m) => fill(centerState, h('div', { class: 'toast', style: 'position:static;transform:none' }, m));

  let hls = null;
  function toggle() {
    // Reprendre après une pause : on revient au direct
    if (video.paused) { if (hls && hls.liveSyncPosition) video.currentTime = hls.liveSyncPosition; video.play().catch(() => {}); }
    else video.pause();
    wake();
  }
  function fullscreen() {
    if (document.fullscreenElement) document.exitFullscreen?.();
    else if (root.requestFullscreen) root.requestFullscreen().catch(() => {});
    else if (video.webkitEnterFullscreen) video.webkitEnterFullscreen();
  }
  const onFs = () => fill(fullBtn, icon(document.fullscreenElement ? 'unfull' : 'full'));
  document.addEventListener('fullscreenchange', onFs);
  const onKey = (e) => {
    if (e.target.tagName === 'INPUT' && e.target.type !== 'range') return;
    const k = e.key;
    if (k === ' ' || k === 'k' || k === 'MediaPlayPause') { toggle(); e.preventDefault(); }
    else if (k === 'ArrowUp' || k === 'PageUp' || k === 'ChannelUp') { step(1); e.preventDefault(); }
    else if (k === 'ArrowDown' || k === 'PageDown' || k === 'ChannelDown') { step(-1); e.preventDefault(); }
    else if (k === 'f') fullscreen();
    else if (k === 'm') video.muted = !video.muted;
    else if (k === 'Escape' && !document.fullscreenElement) leave();
  };
  document.addEventListener('keydown', onKey);
  let left = false;
  function leave() { if (left) return; left = true; if (document.fullscreenElement) document.exitFullscreen?.().catch(() => {}); go('#/direct'); }
  cleanups.push(() => {
    clearInterval(gt); clearTimeout(idleT);
    document.removeEventListener('keydown', onKey);
    document.removeEventListener('fullscreenchange', onFs);
    if (hls) hls.destroy();
    video.removeAttribute('src'); try { video.load(); } catch {}
  });

  try {
    const { url } = await tvApi('POST', '/lecture', { id });
    if (window.Hls && Hls.isSupported()) {
      hls = new Hls({ liveSyncDurationCount: 3, maxBufferLength: 30, manifestLoadingMaxRetry: 4, levelLoadingMaxRetry: 6, fragLoadingMaxRetry: 6 });
      let essais = 0;
      hls.on(Hls.Events.ERROR, (_, d) => {
        if (!d.fatal) return;
        if (d.type === Hls.ErrorTypes.NETWORK_ERROR && essais++ < 5) setTimeout(() => hls.startLoad(), 1500);
        else if (d.type === Hls.ErrorTypes.MEDIA_ERROR) hls.recoverMediaError();
        else fail('Chaîne indisponible pour le moment.');
      });
      hls.on(Hls.Events.FRAG_LOADED, () => { essais = 0; });
      hls.loadSource(url);
      hls.attachMedia(video);
    } else if (can('application/vnd.apple.mpegurl')) video.src = url;
    else throw new Error('Ce navigateur ne sait pas lire la TV en direct.');
    try { await video.play(); } catch { fill(playBtn, icon('play')); fill(centerState); root.classList.remove('idle'); }
  } catch (e) { fail(e.message || 'Chaîne indisponible pour le moment.'); }
}

// Réglages admin : adresse du serveur, mot de passe, ouverture à tous, comptes reliés
/** Réglages admin : plusieurs serveurs Xtream, chacun avec son réseau de sortie (Livebox ou AirVPN). */
async function tvAdminBlock() {
  const box = h('div', { class: 'setting' }, h('span', { class: 'lbl' }, 'TV en direct (admin)'), h('p', { class: 'muted' }, 'Chargement…'));
  let a;
  try { a = await tvApi('GET', '/admin'); } catch (e) { fill(box, h('span', { class: 'lbl' }, 'TV en direct (admin)'), h('p', { class: 'msg bad' }, e.message)); return box; }
  const list = h('div', { style: 'display:grid;gap:14px' });
  const reload = async () => { TV.liste = null; TV.guide.clear(); await tvEtat(true); const nb = await tvAdminBlock(); box.replaceWith(nb); };

  function serveurForm(sv) {
    const neuf = !sv.id;
    let type = sv.type || 'xtream';
    const typeSeg = h('div', { class: 'seg', role: 'radiogroup', 'aria-label': 'Type de source' });
    const epgIn = h('input', { value: sv.epg || '', placeholder: 'facultatif : lien du guide XMLTV (sinon celui de la liste)', autocomplete: 'off', spellcheck: 'false', 'aria-label': 'Lien du guide' });
    const nom = h('input', { value: sv.nom || '', placeholder: 'ex. Maison, Charles…', maxlength: 40, autocomplete: 'off', 'aria-label': 'Nom du serveur' });
    const server = h('input', { value: sv.server || '', placeholder: 'http://serveur.exemple:8080', autocomplete: 'off', spellcheck: 'false', 'aria-label': 'Adresse du serveur' });
    const pw = h('input', { type: 'password', placeholder: sv.password ? 'inchangé' : 'vide : chaque compte entre le sien', autocomplete: 'new-password', 'aria-label': 'Mot de passe commun' });
    // Xtream standard : chaque ligne a son identifiant ET son mot de passe. Mot de passe commun seulement si le
    // fournisseur donne le même à tous (les comptes n'entrent alors que leur identifiant)
    const sansCommun = h('input', { type: 'checkbox' });
    const srvLbl = h('label', null), pwField = h('div', { class: 'field' }, h('label', null, 'Mot de passe commun (facultatif)'), h('div', { class: 'input' }, pw),
      sv.password ? h('label', { class: 'check' }, sansCommun, 'Retirer le mot de passe commun (chaque compte entre le sien)') : h('span', { class: 'hint' }, 'Laisse vide pour que chaque compte entre son identifiant et son mot de passe, comme dans une appli IPTV.'));
    const epgField = h('div', { class: 'field' }, h('label', null, 'Guide des programmes'), h('div', { class: 'input' }, epgIn));
    const drawType = () => {
      fill(typeSeg, [['xtream', 'Xtream (code utilisateur)'], ['m3u', 'Lien M3U']].map(([v, l]) => h('button', {
        type: 'button', role: 'radio', 'aria-checked': String(type === v), class: type === v ? 'on' : null, disabled: !neuf && type !== v,
        onclick: () => { type = v; drawType(); },
      }, l)));
      srvLbl.textContent = type === 'm3u' ? 'Lien de la liste M3U' : 'Adresse du serveur (Xtream)';
      server.placeholder = type === 'm3u' ? 'https://iptv-org.github.io/iptv/countries/fr.m3u' : 'http://serveur.exemple:8080';
      pwField.hidden = type === 'm3u'; epgField.hidden = type !== 'm3u';
    };
    const ouvert = h('input', { type: 'checkbox', checked: !!sv.ouvert });
    let reseau = sv.reseau || 'maison';
    const seg = h('div', { class: 'seg', role: 'radiogroup', 'aria-label': 'Réseau' });
    const dispo = { maison: true, vpn: a.vpn, mullvad: a.mullvad };
    const drawSeg = () => fill(seg, [['maison', 'Livebox (IP de la maison)'], ['vpn', 'AirVPN'], ['mullvad', 'Mullvad']].map(([v, l]) => h('button', {
      type: 'button', role: 'radio', 'aria-checked': String(reseau === v), class: reseau === v ? 'on' : null,
      disabled: !dispo[v], title: !dispo[v] ? `${l} n’est pas configuré sur le NAS` : null,
      onclick: () => { reseau = v; drawSeg(); },
    }, l)));
    const direct = h('input', { type: 'checkbox', checked: !!sv.direct });
    drawSeg();
    drawType();
    const msg = h('p', { class: 'msg', hidden: true });
    const say = (t, ok) => { msg.textContent = t; msg.className = 'msg ' + (ok ? 'good' : 'bad'); msg.hidden = false; };
    const btn = pill(neuf ? 'Ajouter' : 'Enregistrer', 'check', null, 'primary'); btn.type = 'submit';
    const testBtn = neuf ? null : pill('Tester la connexion', 'replay', async () => {
      testBtn.disabled = true; msg.hidden = false; msg.className = 'msg'; msg.textContent = 'Test en cours…';
      try { const r = await tvApi('POST', '/admin/test', { serveur: sv.id }); say(r.message, r.etat === 'ok'); } catch (err) { say(err.message); }
      testBtn.disabled = false;
    });
    // Suppression confirmée dans la page (pas de boîte de dialogue)
    const del = neuf ? null : pill('Supprimer', null, async () => {
      if (del.dataset.sure !== '1') { del.dataset.sure = '1'; del.lastChild.textContent = 'Confirmer la suppression'; return; }
      try { await tvApi('POST', '/admin', { action: 'supprimer', id: sv.id }); await reload(); } catch (err) { say(err.message); }
    });
    return h('form', { style: 'display:grid;gap:10px;padding:14px;border-radius:12px;background:rgba(255,255,255,.04)', onsubmit: async (e) => {
      e.preventDefault(); btn.disabled = true;
      try {
        await tvApi('POST', '/admin', { id: sv.id, type, nom: nom.value, server: server.value, password: type !== 'xtream' ? undefined : sansCommun.checked ? null : pw.value, epg: type === 'm3u' ? epgIn.value : undefined, reseau, ouvert: ouvert.checked, direct: direct.checked });
        await reload(); return;
      } catch (err) { say(err.message); }
      btn.disabled = false;
    } },
      h('b', null, neuf ? 'Nouvelle source' : `${sv.nom} · ${type === 'm3u' ? 'M3U' : 'Xtream'}`),
      h('div', { class: 'field' }, h('label', null, 'Type'), typeSeg),
      h('div', { class: 'field' }, h('label', null, 'Nom'), h('div', { class: 'input' }, nom)),
      h('div', { class: 'field' }, srvLbl, h('div', { class: 'input' }, server)),
      pwField, epgField,
      h('div', { class: 'field' }, h('label', null, 'Réseau utilisé pour joindre cette source'), seg,
        h('span', { class: 'hint' }, 'Liste, guide et logos passent toujours par ce réseau. Les flux aussi, sauf dans l’appli quand la lecture directe est cochée.')),
      h('label', { class: 'check' }, direct, 'Appli Android TV : lire les flux par la connexion de l’appareil (le site passe toujours par le NAS)'),
      h('span', { class: 'hint', style: 'margin-top:-6px' }, 'Soulage la connexion de la maison. Xtream : l’appareil reçoit alors l’adresse du flux avec le code et le mot de passe du compte.'),
      h('label', { class: 'check' }, ouvert, 'Visible pour tous les comptes (sinon seulement les admins)'),
      msg, h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap' }, btn, testBtn, del),
      sv.comptes?.length ? h('div', { class: 'muted' }, 'Comptes reliés : ', sv.comptes.map(c => `${c.name} (${c.code})`).join(', ')) : null);
  }

  fill(list, a.serveurs.map(serveurForm));
  const add = pill('Ajouter une source', 'add', () => { add.remove(); list.append(serveurForm({})); });
  fill(box,
    h('span', { class: 'lbl' }, 'TV en direct (admin)'),
    h('span', { class: 'hint' }, 'Xtream : chaque compte entre son code utilisateur. Lien M3U : liste commune, sans code (ex. chaînes gratuites d’iptv-org ; « fast:pluto » pour Pluto TV, « fast:samsung » pour Samsung TV Plus). Adresses et mots de passe restent sur le NAS.'),
    list, a.serveurs.length ? h('div', null, add) : (list.append(serveurForm({})), null));
  return box;
}

// ---------- Dashboard (les admins seulement ; le serveur refuse les autres) ----------
const ADMIN_IDS = []; // identifiants Jellyfin des admins;
const estAdmin = () => S.isDefault && !S.enfant && ADMIN_IDS.includes(S.compte?.id);
async function adApi(method, path, body) {
  let r;
  try {
    r = await fetch('/api/admin' + path, { method, headers: { Authorization: authHeader(), Accept: 'application/json', ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}) }, body: body !== undefined ? JSON.stringify(body) : undefined });
  } catch { throw new HttpError(0, 'Le serveur ne répond pas. Vérifie ta connexion.'); }
  const d = await r.json().catch(() => ({}));
  if (!r.ok) throw new HttpError(r.status, d.error || `Erreur serveur ${r.status}`);
  return d;
}
// Dates de Jellyfin : jusqu'à 7 décimales, que Safari ne sait pas toujours lire ; ramenées à 3
const dateJf = (iso) => new Date(String(iso).replace(/(\.\d{3})\d+/, '$1'));
const depuis = (iso) => {
  if (!iso) return 'jamais';
  const t = dateJf(iso).getTime();
  if (Number.isNaN(t)) return '—';
  const m = Math.round((Date.now() - t) / 60000);
  if (m < 2) return 'maintenant';
  if (m < 60) return `il y a ${m} min`;
  if (m < 24 * 60) return `il y a ${Math.round(m / 60)} h`;
  const j = Math.round(m / 1440);
  return j < 30 ? `il y a ${j} jour${j > 1 ? 's' : ''}` : dateJf(iso).toLocaleDateString('fr-FR');
};
const STATUTS = { regarde: ['Regarde', 'ok'], en_ligne: ['En ligne', 'bleu'], hors_ligne: ['Hors ligne', 'gris'], suspendu: ['Suspendu', 'rouge'] };
async function dashboardPage(onglet) {
  const bar = topbar('');
  const stats = h('div', { class: 'dsh-stats' }), live = h('div', { class: 'dsh-live' }), table = h('div', { class: 'dsh-table' });
  const msg = h('p', { class: 'dem-msg', hidden: true });
  // Onglets : vue d'ensemble, demandes d'ajout (à valider)
  const vueBox = h('div', { class: 'dsh-onglet' }, stats, live, table);
  const demBox = h('div', { class: 'dsh-onglet dsh-dems', hidden: true });
  const tabVue = h('button', { type: 'button', class: 'on', onclick: () => montrer('vue') }, 'Vue d’ensemble');
  const nbDem = h('span', { class: 'nb', hidden: true });
  const tabDem = h('button', { type: 'button', onclick: () => montrer('demandes') }, 'Demandes d’ajout', nbDem);
  function montrer(o) {
    tabVue.classList.toggle('on', o !== 'demandes'); tabDem.classList.toggle('on', o === 'demandes');
    vueBox.hidden = o === 'demandes'; demBox.hidden = o !== 'demandes';
    history.replaceState(null, '', o === 'demandes' ? '#/dashboard?onglet=demandes' : '#/dashboard'); currentHash = location.hash;
    if (o === 'demandes') chargerDemandes();
  }
  const compter = (n) => { nbDem.textContent = String(n); nbDem.hidden = !n; };
  async function chargerDemandes() {
    if (!demBox.children.length) fill(demBox, spinner());
    let l;
    try { l = (await adApi('GET', '/demandes')).demandes || []; } catch (e) { return fill(demBox, h('p', { class: 'err' }, e.message)); }
    compter(l.length);
    if (!l.length) return fill(demBox, h('p', { class: 'empty' }, 'Aucune demande en attente. Les nouvelles demandes de Flexin arrivent ici (et en notification sur l’iPhone de Ben).'));
    fill(demBox, ...l.map(r => {
      const carte = h('div', { class: 'dsh-dem' },
        h('div', { class: 'img' }, imgOr(r.affiche, r.titre)),
        h('div', { class: 't' },
          h('b', null, r.titre + (r.annee ? ` (${r.annee})` : '')),
          h('span', { class: 'm' }, [r.type === 'tv' ? `Série${r.saisons ? ` · ${r.saisons} saison${r.saisons > 1 ? 's' : ''}` : ''}` : 'Film', `demandé par ${r.qui}`, depuis(r.le)].join(' · ')),
          r.resume ? h('p', null, r.resume) : null),
        h('div', { class: 'vx' },
          h('button', { type: 'button', class: 'v', title: 'Accepter', 'aria-label': `Accepter ${r.titre}`, onclick: () => decider(true) }, icon('check')),
          h('button', { type: 'button', class: 'x', title: 'Refuser', 'aria-label': `Refuser ${r.titre}`, onclick: () => decider(false) }, icon('close'))));
      async function decider(ok) {
        carte.querySelectorAll('button').forEach(b => { b.disabled = true; });
        try {
          await adApi('POST', `/demandes/${r.id}`, { accepter: ok });
          carte.classList.add(ok ? 'acceptee' : 'refusee');
          toastG(ok ? `« ${r.titre} » accepté : le téléchargement démarre.` : `« ${r.titre} » refusé.`);
          setTimeout(() => { carte.remove(); compter(demBox.querySelectorAll('.dsh-dem').length); if (!demBox.querySelector('.dsh-dem')) chargerDemandes(); }, 600);
        } catch (e) { toastG(e.message); carte.querySelectorAll('button').forEach(b => { b.disabled = false; }); }
      }
      return carte;
    }));
  }
  const main = h('main', { class: 'dsh' },
    h('div', { class: 'dsh-head' },
      h('div', null, h('h1', null, 'Dashboard'), h('p', null, 'Comptes, appareils et lectures en cours · mis à jour toutes les 10 s')),
      h('div', { class: 'dsh-btns' }, pill('Code d’invitation', 'plus', () => codesSheet()), pill('TV en direct', null, () => tvAccesSheet(charger)), pill('Plantages', null, () => plantagesSheet()), pill('Journal d’activité', null, () => journalSheet()))),
    h('div', { class: 'dsh-tabs', role: 'tablist' }, tabVue, tabDem),
    msg, vueBox, demBox);
  mount(bar, main);
  document.title = 'Dashboard · Flexin';
  const tuile = (label, value, sub, cls = '') => h('div', { class: 'dsh-tuile' }, h('span', { class: 'l' }, label), h('b', { class: cls }, String(value)), h('span', { class: 's' }, sub));
  async function charger() {
    try { await dessiner(); } catch (e) { msg.textContent = `Affichage impossible : ${e.message}`; msg.hidden = false; }
  }
  async function dessiner() {
    let d;
    try { d = await adApi('GET', ''); } catch (e) { msg.textContent = e.message; msg.hidden = false; return; }
    msg.hidden = true;
    const st = d.stats;
    compter(st.demandes || 0);
    fill(stats,
      tuile('Comptes', st.comptes, `${st.admins} admins · ${st.suspendus} suspendu${st.suspendus > 1 ? 's' : ''}`),
      tuile('En lecture', st.lectures, `${st.en4k} en 4K · ${st.transcodages} transcodage${st.transcodages > 1 ? 's' : ''}`, st.lectures ? 'ok' : ''),
      tuile('Appareils', st.appareils, `${st.actifsAuj} actifs aujourd’hui`),
      tuile('Profils', st.profils, 'comptes principaux compris'),
      tuile('Alertes', st.alertes, st.alertes ? 'compte partagé ?' : 'rien à signaler', st.alertes ? 'or' : ''));
    fill(live, d.lectures.length ? [h('div', { class: 'dsh-titre' }, h('span', { class: 'pastille ok' }), 'En train de regarder'),
      h('div', { class: 'dsh-live-grid' }, ...d.lectures.map(l => h('div', { class: 'dsh-lect' },
        h('div', { class: 'img' }, imgOr(`${S.server}/Items/${l.item}/Images/Backdrop/0?maxWidth=240&quality=70`, '')),
        h('div', { class: 't' }, h('b', null, l.titre), h('span', null, `${l.qui} · ${l.appareil}`),
          h('div', { class: 'progress' }, h('i', { style: `width:${l.pct}%` }))),
        h('div', { class: 'm' }, h('span', null, [l.qualite, l.mode].filter(Boolean).join(' · ')), h('span', null, l.pause ? 'En pause' : l.reseau),
          l.pilotable ? h('div', { class: 'dsh-mini' },
            h('button', { type: 'button', onclick: () => messageSheet(l) }, 'Message'),
            h('button', { type: 'button', onclick: async () => { try { await adApi('POST', `/session/${l.session}/arret`); toastG('Lecture arrêtée'); setTimeout(charger, 1500); } catch (e) { toastG(e.message); } } }, 'Arrêter')) : null))))] : []);
    const lignes = (d.comptes || []).map(c => { try {
      const [lib, cls] = STATUTS[c.statut] || ['?', 'gris'];
      const inv = c.admin ? 'Admin' : c.invitation ? (c.invitation.par ? `Invité par ${c.invitation.par}` : c.invitation.note || 'Invité') : '';
      return h('div', { class: 'dsh-ligne' + (c.alerte ? ' alerte' : '') + (c.statut === 'regarde' ? ' lecture' : '') },
        h('div', { class: 'qui' }, h('span', { class: 'ini' }, c.nom.slice(0, 1).toUpperCase()), h('div', null, h('b', null, c.nom), h('small', null, inv), c.admin || !c.tv ? null : h('small', { class: 'dsh-note' }, `TV en direct : site ${c.tv.web ? '✓' : '✗'} · appli ${c.tv.app ? '✓' : '✗'}`), c.note ? h('small', { class: 'dsh-note' }, '📝 ' + c.note) : null)),
        h('span', null, String(c.profils)), h('span', null, String(c.appareils)),
        h('span', { class: 'st ' + (c.alerte ? 'or' : cls) }, h('span', { class: 'pastille ' + (c.alerte ? 'or' : cls) }), c.alerte ? `${lib} · alerte` : lib),
        h('span', { class: 'der' }, depuis(c.derniere)),
        h('div', { class: 'dsh-mini' }, h('button', { type: 'button', onclick: () => compteSheet(c.id, charger) }, 'Gérer')));
    } catch (e) { return h('div', { class: 'dsh-ligne' }, h('span', null, `${c?.nom || '?'} : ${e.message}`)); } });
    fill(table, h('div', { class: 'dsh-ligne tete' }, h('span', null, 'Compte'), h('span', null, 'Profils'), h('span', null, 'Appareils'), h('span', null, 'Statut'), h('span', null, 'Dernière activité'), h('span', null, '')), ...lignes);
  }
  await charger();
  if (onglet === 'demandes') montrer('demandes');
  const t = setInterval(() => { if (!document.hidden && !document.querySelector('.pwa-sheet') && !vueBox.hidden) charger(); }, 10000);
  cleanups.push(() => clearInterval(t));
}
// Petit message en bas de l'écran
function toastG(m) {
  const t = h('div', { class: 'toast-g', role: 'status' }, m); document.body.append(t);
  setTimeout(() => t.remove(), 3500);
}
// Feuille du bas (même style que l'installation et les demandes)
function feuille(titre, sous, contenu) {
  const voile = h('div', { class: 'pwa-voile', onclick: () => fermer() });
  const sheet = h('div', { class: 'pwa-sheet dsh-sheet', role: 'dialog', 'aria-modal': 'true', 'aria-label': titre },
    h('div', { class: 'pwa-poign', 'aria-hidden': 'true' }),
    h('div', null, h('div', { class: 'pwa-titre' }, titre), sous ? h('div', { class: 'pwa-txt' }, sous) : null),
    ...contenu, h('button', { class: 'pwa-tard', type: 'button', onclick: () => fermer() }, 'Fermer'));
  function fermer() { sheet.classList.add('sort'); voile.classList.add('sort'); setTimeout(() => { sheet.remove(); voile.remove(); }, 280); document.removeEventListener('keydown', esc); }
  const esc = (e) => { if (e.key === 'Escape') fermer(); };
  document.addEventListener('keydown', esc);
  cleanups.push(() => { sheet.remove(); voile.remove(); document.removeEventListener('keydown', esc); });
  document.body.append(voile, sheet);
  return { sheet, fermer };
}
// Bouton à confirmer d'un second appui (« Vraiment ? »)
function confirme(label, cls, action) {
  let arme = false, t = null;
  const b = h('button', { class: 'pill ' + cls, type: 'button', onclick: async () => {
    if (!arme) { arme = true; b.textContent = 'Confirmer : ' + label.toLowerCase(); clearTimeout(t); t = setTimeout(() => { arme = false; b.textContent = label; }, 4000); return; }
    b.disabled = true;
    try { await action(); } finally { b.disabled = false; arme = false; b.textContent = label; }
  } }, label);
  return b;
}
async function compteSheet(id, recharger) {
  let c;
  try { c = await adApi('GET', `/compte/${id}`); } catch (e) { return toastG(e.message); }
  const info = h('p', { class: 'dem-msg', hidden: true });
  const dire = (m) => { info.textContent = m; info.hidden = false; };
  const noteChamp = h('input', { type: 'text', maxlength: 200, placeholder: 'Ex. : ami de Ben, 2 TV au salon', class: 'dsh-input', value: c.note || '' });
  const sous = [c.admin ? 'Admin' : null, c.invitation ? `Invité${c.invitation.par ? ' par ' + c.invitation.par : ''} · code ${c.invitation.code}` : null, c.creeLe ? `créé le ${dateJf(c.creeLe).toLocaleDateString('fr-FR')}` : null].filter(Boolean).join(' · ');
  const apps = c.appareils.map(a => h('div', { class: 'dsh-app' },
    h('span', { class: 'pastille ' + (a.enLecture ? 'ok' : 'gris') }),
    h('div', null, h('b', null, a.nom + (a.tv ? ' · TV' : '')), h('small', null, [a.app, a.profil, a.reseau, depuis(a.derniere)].filter(Boolean).join(' · '))),
    c.admin ? null : h('button', { type: 'button', onclick: async (e) => { try { await adApi('POST', `/compte/${id}/deconnecter`, { appareil: a.id }); e.target.closest('.dsh-app').remove(); } catch (err) { dire(err.message); } } }, 'Déconnecter')));
  const { fermer } = feuille(c.nom, sous, [
    c.alerte ? h('div', { class: 'dsh-alerte' }, (c.alerte.niveau === 'probable' ? 'Partage probable : ' : 'À surveiller : ') + c.alerte.texte) : null,
    h('div', { class: 'dsh-sec' }, `Profils (${c.profils.length})`),
    h('div', { class: 'dsh-chips' }, ...c.profils.map(p => h('span', { class: p.enfant ? 'enfant' : '' }, p.nom + (p.enfant ? ' · enfant' : '') + (p.principal ? ' · principal' : '')))),
    h('div', { class: 'dsh-sec' }, `Appareils (${c.appareils.length})`),
    h('div', { class: 'dsh-apps' }, ...(apps.length ? apps : [h('p', { class: 'muted' }, 'Aucun appareil.')])),
    h('div', { class: 'dsh-sec' }, 'Note'),
    h('div', { class: 'input' }, noteChamp),
    h('div', { class: 'dem-actions' }, pill('Enregistrer la note', null, async () => { try { await adApi('POST', `/compte/${id}/note`, { note: noteChamp.value }); dire('Note enregistrée.'); recharger(); } catch (e) { dire(e.message); } })),
    info,
    c.admin ? h('p', { class: 'muted' }, 'Compte admin : pas d’action ici.') : h('div', { class: 'dem-actions' },
      pill('Nouveau mot de passe', null, async () => { try { const r = await adApi('POST', `/compte/${id}/motdepasse`); dire(`Mot de passe provisoire : ${r.motDePasse} (à transmettre à ${c.nom})`); } catch (e) { dire(e.message); } }),
      confirme('Tout déconnecter', '', async () => { try { const r = await adApi('POST', `/compte/${id}/deconnecter`, {}); dire(`${r.n} appareil(s) déconnecté(s).`); } catch (e) { dire(e.message); } }),
      confirme(c.suspendu ? 'Réactiver l’accès' : 'Suspendre l’accès', 'or', async () => { try { await adApi('POST', `/compte/${id}/suspendre`, { actif: c.suspendu }); fermer(); recharger(); toastG(c.suspendu ? 'Accès réactivé' : 'Accès suspendu'); } catch (e) { dire(e.message); } }),
      confirme('Supprimer le compte', 'rouge', async () => { try { await adApi('DELETE', `/compte/${id}`); fermer(); recharger(); toastG(`Compte ${c.nom} supprimé`); } catch (e) { dire(e.message); } })),
  ]);
}
// TV en direct : qui y a accès, sur le site et/ou dans l'appli TV (modification en masse). Les admins ont toujours tout.
async function tvAccesSheet(recharger) {
  let d;
  try { d = await adApi('GET', ''); } catch (e) { return toastG(e.message); }
  const comptes = (d.comptes || []).filter(c => !c.admin);
  const etat = new Map(comptes.map(c => [c.id, { web: !!c.tv?.web, app: c.tv?.app !== false, web0: !!c.tv?.web, app0: c.tv?.app !== false }]));
  const info = h('p', { class: 'dem-msg', hidden: true });
  const boites = [];
  const lignes = comptes.map(c => {
    const e = etat.get(c.id);
    const mk = (cle, label) => { const i = h('input', { type: 'checkbox', checked: e[cle], onchange: () => { e[cle] = i.checked; maj(); } }); boites.push({ i, cle, id: c.id }); return h('label', { class: 'check' }, i, label); };
    return h('div', { class: 'dsh-tvl', 'data-nom': c.nom.toLowerCase() }, h('b', null, c.nom), mk('web', 'Site'), mk('app', 'Appli TV'));
  });
  const maj = () => { const n = [...etat.values()].filter(e => e.web !== e.web0 || e.app !== e.app0).length; enreg.textContent = n ? `Enregistrer (${n})` : 'Enregistrer'; enreg.disabled = !n; };
  const tous = (cle, v) => () => { const q = filtre.value.trim().toLowerCase(); for (const b of boites) { const l = b.i.closest('.dsh-tvl'); if (q && !l.dataset.nom.includes(q)) continue; b.i.checked = b.cle === cle ? v : b.i.checked; if (b.cle === cle) etat.get(b.id)[cle] = v; } maj(); };
  const filtre = h('input', { type: 'search', placeholder: 'Filtrer par nom (les boutons « tous » suivent le filtre)', class: 'dsh-input', oninput: () => { const q = filtre.value.trim().toLowerCase(); for (const l of lignes) l.hidden = !!q && !l.dataset.nom.includes(q); } });
  const enreg = h('button', { class: 'pill primary', type: 'button', disabled: true, onclick: async () => {
    const l = [...etat.entries()].filter(([, e]) => e.web !== e.web0 || e.app !== e.app0).map(([id, e]) => ({ id, web: e.web, app: e.app }));
    enreg.disabled = true;
    try { const r = await adApi('POST', '/tv-acces', { comptes: l }); fermer(); recharger(); toastG(`TV en direct : ${r.n} compte${r.n > 1 ? 's' : ''} modifié${r.n > 1 ? 's' : ''}`); } catch (e) { info.textContent = e.message; info.hidden = false; enreg.disabled = false; }
  } }, 'Enregistrer');
  const { fermer } = feuille('TV en direct', 'Qui peut l’utiliser. Les admins ont toujours accès à tout. Les serveurs visibles restent réglés dans Paramètres.', [
    h('div', { class: 'input' }, filtre),
    h('div', { class: 'dem-actions' }, pill('Site : tous', null, tous('web', true)), pill('Site : aucun', null, tous('web', false)), pill('Appli : tous', null, tous('app', true)), pill('Appli : aucun', null, tous('app', false))),
    h('div', { class: 'dsh-tv' }, ...(lignes.length ? lignes : [h('p', { class: 'muted' }, 'Aucun compte.')])),
    info, h('div', { class: 'dem-actions' }, enreg)]);
}
function messageSheet(l) {
  const champ = h('input', { type: 'text', maxlength: 200, placeholder: 'Ex. : on coupe le serveur dans 10 min', class: 'dsh-input' });
  const info = h('p', { class: 'dem-msg', hidden: true });
  const { fermer } = feuille('Message sur l’écran', `${l.qui} · ${l.appareil}`, [h('div', { class: 'input' }, champ), info,
    h('div', { class: 'dem-actions' }, pill('Envoyer', null, async () => {
      try { await adApi('POST', `/session/${l.session}/message`, { texte: champ.value }); fermer(); toastG('Message envoyé'); } catch (e) { info.textContent = e.message; info.hidden = false; }
    }, 'primary'))]);
  setTimeout(() => champ.focus(), 50);
}
async function codesSheet() {
  const liste = h('div', { class: 'dsh-apps' });
  const info = h('p', { class: 'dem-msg', hidden: true });
  async function charger() {
    try {
      const d = await adApi('GET', '/codes');
      fill(liste, ...d.codes.slice(0, 12).map(c => h('div', { class: 'dsh-app' }, h('span', { class: 'pastille ' + (c.etat === 'actif' ? 'ok' : 'gris') }),
        h('div', null, h('b', { class: 'mono' }, c.code), h('small', null, [c.etat === 'actif' ? `valable jusqu’au ${new Date(c.expire).toLocaleDateString('fr-FR')}` : c.etat === 'utilise' ? `utilisé par ${c.comptes.join(', ')}` : 'expiré', c.note].filter(Boolean).join(' · '))))));
    } catch (e) { info.textContent = e.message; info.hidden = false; }
  }
  feuille('Codes d’invitation', 'Un code crée un seul compte.', [
    h('div', { class: 'dem-actions' }, pill('Nouveau code (1 mois)', 'plus', async () => {
      try { const r = await adApi('POST', '/codes', { jours: 30 }); info.textContent = `Nouveau code : ${r.code}`; info.hidden = false; charger(); } catch (e) { info.textContent = e.message; info.hidden = false; }
    }, 'primary')), info, liste]);
  charger();
}
async function plantagesSheet() {
  const liste = h('div', { class: 'dsh-journal' }, spinner());
  const { fermer } = feuille('Plantages de l’appli', 'Rapports envoyés par les TV au lancement suivant un plantage', [liste]);
  try {
    const d = await adApi('GET', '/plantages');
    const dessiner = (items) => fill(liste, ...(items.length ? [
      h('div', { class: 'dem-actions' }, pill('Vider la liste', null, async () => { try { await adApi('DELETE', '/plantages'); dessiner([]); } catch (e) { toastG(e.message); } })),
      ...items.map(e => h('details', { class: 'dsh-plantage' },
        h('summary', null, h('small', null, `${dateJf(e.date).toLocaleString('fr-FR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })} · ${e.qui} · v${e.version}${e.n > 1 ? ' · ×' + e.n : ''}`), h('span', null, String(e.trace).split('\n')[0])),
        h('pre', null, [e.appareil, 'Android ' + e.android, e.ecran ? 'écran : ' + e.ecran : null].filter(Boolean).join(' · ') + '\n\n' + e.trace)))]
      : [h('p', { class: 'muted' }, 'Aucun plantage enregistré.')]));
    dessiner(d.items);
  } catch (e) { fill(liste, h('p', { class: 'err' }, e.message)); }
}
async function journalSheet() {
  const liste = h('div', { class: 'dsh-journal' }, spinner());
  feuille('Journal d’activité', 'Connexions, créations de comptes, actions du Dashboard', [liste]);
  try {
    const d = await adApi('GET', '/journal');
    fill(liste, ...d.items.map(e => h('div', null, h('small', null, `${dateJf(e.date).toLocaleString('fr-FR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' })} · ${e.source}`), h('span', null, e.texte))));
  } catch (e) { fill(liste, h('p', { class: 'err' }, e.message)); }
}

// ---------- Guide de démarrage (comme dans l'appli TV) : à la première utilisation de chaque profil sur cet appareil, puis depuis le menu du profil ----------
const TUTO_PAGES = [
  ['Profils', 'Un profil pour chacun',
    ['Au lancement, **« Qui regarde ? »** te laisse choisir ton profil. Chaque personne de la maison a le sien : sa liste, ses suggestions, sa progression.',
     'Un **profil enfant** (badge ENFANT) ne montre que des dessins animés adaptés aux plus petits.'],
    'Dans **Paramètres**, rubrique Profil : « Lancer ce profil à l’ouverture » évite de choisir à chaque fois sur cet appareil.'],
  ['Accueil', 'Reprendre où tu t’es arrêté',
    ['La rangée **« Continuer à regarder »** te ramène exactement là où tu en étais, sur tous tes écrans (site et appli TV).',
     'Un titre ne t’intéresse plus ? Le **bouton de retrait** sur l’affiche l’enlève de la rangée.'],
    'Retirer de « Continuer à regarder » ne supprime ni le film ni la série, il disparaît juste de cette rangée.'],
  ['Tops et tendances', 'Les tops et les tendances',
    ['**Top 10** : les titres les plus regardés sur le serveur, numérotés de 1 à 10.',
     '**Tendances** : le carrousel en haut de chaque rubrique met en avant ce qui monte en ce moment.'],
    'Chaque rubrique (Films, Séries, Animation) a ses propres tops et tendances.'],
  ['Pour toi', 'Des idées pour ce soir',
    ['**« Vous pourriez aimer… »** s’appuie sur ce que tu as regardé ces derniers mois.',
     '**« Ce soir on regarde… »** te tire 20 titres au hasard chaque jour à 9 h, sans rien que tu aies vu récemment.'],
    'Une nouvelle sélection chaque matin : reviens demain pour d’autres idées.'],
  ['Parcourir', 'Trouver exactement ce que tu veux',
    ['Choisis **« Tous les films »** pour voir toute la bibliothèque, ou un **genre** dans le menu déroulant.',
     'Le menu **« Qualité »** se coche : **IMAX**, **4K**, **1080p**, seuls ou ensemble. « Trier par » range par titre, date ou note.'],
    'La Recherche accepte un titre, un acteur ou un genre.'],
  ['Demandes', 'Un film manque ? Demande-le',
    ['Dans la **Recherche**, si un titre n’est pas dans la bibliothèque, tu peux le **demander** d’un clic.',
     'Il est **ajouté** à la bibliothèque dès que possible. **Tu es prévenu** quand ta demande est ajoutée, et tu retrouves toutes tes demandes dans la section « Demandes ».'],
    'Les demandes ne sont pas disponibles sur les profils enfants.'],
  ['Fiche', 'Ma liste, bandes-annonces et plus',
    ['Sur la fiche d’un titre : **Lecture**, **Bande-annonce**, **Ma liste** (pour le retrouver vite) et les versions disponibles.',
     'Choisis la **langue** et les **sous-titres** avant de lancer, ou pendant la lecture.'],
    'Ajoute à « Ma liste » ce que tu veux voir plus tard : une rubrique dédiée t’attend dans le menu.'],
  ['Fin', 'Ce guide reste à portée de main',
    ['Tu peux le revoir quand tu veux : ouvre le **menu de ton profil** (en haut à droite), puis choisis **« Tutoriel »**.',
     '**Profite bien et bon visionnage !** 🍿'],
    'Le guide s’affiche une seule fois par profil, à la première utilisation.'],
];
const tutoCle = () => 'tuto.' + S.uid;
const tutoVu = () => !!store.get(tutoCle());
// Texte avec **gras**, sans HTML injecté
function gras(txt) { return txt.split('**').map((p, i) => i % 2 ? h('b', null, p) : p); }
function tutoriel() {
  if (document.querySelector('.tuto-sheet')) return;
  const peutDemander = S.isDefault && !S.enfant;
  const pages = TUTO_PAGES.filter(p => p[0] !== 'Demandes' || peutDemander);
  let i = 0;
  const voile = h('div', { class: 'pwa-voile' });
  const sheet = h('div', { class: 'pwa-sheet tuto-sheet', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Guide de démarrage' });
  const fermer = () => {
    store.set(tutoCle(), 1);
    sheet.classList.add('sort'); voile.classList.add('sort');
    setTimeout(() => { sheet.remove(); voile.remove(); }, 280);
    document.removeEventListener('keydown', touche);
  };
  const touche = (e) => { if (e.key === 'Escape') fermer(); else if (e.key === 'ArrowRight') aller(1); else if (e.key === 'ArrowLeft') aller(-1); };
  const aller = (d) => { const n = i + d; if (n < 0) return; if (n >= pages.length) return fermer(); i = n; dessiner(); };
  voile.onclick = fermer;
  function dessiner() {
    const [etape, titre, paras, astuce] = pages[i];
    const dernier = i === pages.length - 1;
    const suivant = h('button', { class: 'pill primary', type: 'button', onclick: () => aller(1) }, dernier ? 'Terminer' : 'Suivant');
    fill(sheet,
      h('div', { class: 'pwa-poign', 'aria-hidden': 'true' }),
      h('div', { class: 'tuto-etape' }, `${i + 1} / ${pages.length} · ${etape}`),
      h('div', { class: 'pwa-titre' }, titre),
      ...paras.map(p => h('p', { class: 'pwa-txt' }, ...gras(p))),
      h('p', { class: 'tuto-astuce' }, '💡 ', ...gras(astuce)),
      h('div', { class: 'tuto-points', 'aria-hidden': 'true' }, ...pages.map((_, k) => h('i', { class: k === i ? 'on' : '' }))),
      h('div', { class: 'tuto-btns' },
        i > 0 ? h('button', { class: 'pill', type: 'button', onclick: () => aller(-1) }, 'Précédent') : h('button', { class: 'pwa-tard', type: 'button', onclick: fermer }, 'Passer'),
        suivant));
    suivant.focus();
  }
  dessiner();
  document.addEventListener('keydown', touche);
  cleanups.push(() => { sheet.remove(); voile.remove(); document.removeEventListener('keydown', touche); });
  document.body.append(voile, sheet);
}
// Première fois sur ce profil : le guide s'ouvre sur l'accueil, une fois les annonces de demandes fermées
function tutoSiPremiere() {
  if (!S.token || !S.uid || tutoVu()) return;
  const page = location.hash;
  let essais = 0;
  const t = setInterval(() => {
    if (location.hash !== page || ++essais > 30 || tutoVu()) return clearInterval(t);
    if (document.querySelector('.pwa-sheet')) return;
    clearInterval(t); tutoriel();
  }, 1200);
  cleanups.push(() => clearInterval(t));
}

// ---------- Connecter un appareil (TV) avec un code : la TV affiche un code, on le valide ici (Quick Connect de Jellyfin) ----------
async function lienPage(codeInitial) {
  const msg = h('p', { class: 'msg', hidden: true });
  const dire = (m, bon) => { msg.textContent = m; msg.className = 'msg ' + (bon ? 'good' : 'bad'); msg.hidden = false; };
  const code = h('input', { id: 'lien-code', inputmode: 'numeric', autocomplete: 'off', maxlength: 6, placeholder: '123456', value: (codeInitial || '').replace(/\D/g, '').slice(0, 6), 'aria-label': 'Code affiché sur la TV' });
  const btn = pill('Autoriser cet appareil', 'check', null, 'primary'); btn.type = 'submit';
  const form = h('form', { class: 'setting', onsubmit: async (e) => {
    e.preventDefault();
    const c = code.value.replace(/\D/g, '');
    if (c.length !== 6) return dire('Entre les 6 chiffres affichés sur la TV.');
    btn.disabled = true; msg.hidden = true;
    try {
      // Le code autorise l'appareil à se connecter au COMPTE principal (pas à un profil enfant)
      const r = await fetch(`${S.server}/QuickConnect/Authorize?code=${enc(c)}`, { method: 'POST', headers: { Authorization: authHeader(S.compte?.token || S.token), Accept: 'application/json' } });
      if (r.ok) { code.value = ''; dire('C’est fait : la TV se connecte à ton compte.', true); }
      else if (r.status === 404) dire('Code introuvable ou expiré. Vérifie les chiffres, ou demande un nouveau code sur la TV.');
      else if (r.status === 401 || r.status === 403) dire('Ce compte ne peut pas autoriser d’appareil.');
      else dire(`Impossible d’autoriser (erreur ${r.status}).`);
    } catch { dire('Le serveur ne répond pas. Vérifie ta connexion.'); }
    btn.disabled = false;
  } },
    h('span', { class: 'lbl' }, 'Code affiché sur la TV'),
    h('span', { class: 'hint' }, 'Sur la TV : Flexin, page de connexion, « Se connecter avec un code ». Tu peux aussi scanner le QR code avec ton téléphone.'),
    h('div', { class: 'field' }, h('div', { class: 'input' }, code)),
    msg, h('div', null, btn));
  mount(topbar(''), h('main', { class: 'form-page' },
    h('div', null, h('button', { class: 'back', type: 'button', 'aria-label': 'Retour', onclick: () => history.length > 1 ? history.back() : go('#/') }, icon('back'))),
    h('h1', null, 'Connecter une TV'),
    S.enfant ? h('p', { class: 'muted' }, 'Un profil enfant ne peut pas connecter d’appareil. Choisis ton profil principal.') : form,
    h('p', { class: 'muted' }, 'N’autorise qu’un code que tu vois sur TON écran : celui qui l’a sous les yeux aura accès à ton compte.')));
  document.title = 'Connecter une TV · Flexin';
  if (!S.enfant) code.focus();
}

// ---------- Paramètres ----------
function settingsPage() {
  const seg = (key, def, opts) => {
    const box = h('div', { class: 'seg', role: 'radiogroup' });
    const draw = () => fill(box, ...opts.map(([v, l]) => h('button', { type: 'button', role: 'radio', 'aria-checked': String(S.pref(key, def) === v), class: S.pref(key, def) === v ? 'on' : null, onclick: () => { S.setPref(key, v); draw(); } }, l)));
    draw();
    return box;
  };
  const reglage = (lbl, hint, ...contenu) => h('div', { class: 'setting' }, h('span', { class: 'lbl' }, lbl), hint ? h('span', { class: 'hint' }, hint) : null, ...contenu);
  // Rubriques : menu à gauche (en haut sur téléphone), réglages à droite. « TV en direct » et « Administration » : admins seulement.
  const panes = {
    lecture: h('div', { class: 'rg-pane' },
      reglage('Langue audio', 'La piste choisie au lancement d’un film.', seg('audio', 'fr', [['fr', 'Français'], ['en', 'Anglais'], ['orig', 'Version originale']])),
      reglage('Sous-titres', '« Auto » affiche seulement les sous-titres forcés (passages dans une autre langue).', seg('subs', 'auto', [['auto', 'Auto'], ['fr', 'Toujours en français'], ['off', 'Désactivés']])),
      reglage('Qualité', 'Le navigateur lit en 1080p ; 720p économise la connexion (4G, Wi-Fi faible).', seg('quality', 'auto', [['auto', 'Auto (1080p)'], ['2160', '4K'], ['720', '720p']]))),
    profil: h('div', { class: 'rg-pane' },
      S.isDefault ? (() => {
        // Ce profil se lance tout seul à l'ouverture sur cet appareil (case de « Qui regarde ? »)
        const box = h('div', { class: 'seg', role: 'radiogroup' });
        const draw = () => { const on = store.get('autoProfil') === S.uid; fill(box, [[false, 'Non, demander « Qui regarde ? »'], [true, 'Oui, sur cet appareil']].map(([v, l]) =>
          h('button', { type: 'button', role: 'radio', 'aria-checked': String(on === v), class: on === v ? 'on' : null, onclick: () => { store.set('autoProfil', v ? S.uid : null); draw(); } }, l))); };
        draw();
        return reglage('Lancer ce profil à l’ouverture', 'Passe directement sur ce profil sans afficher « Qui regarde ? ».', box);
      })() : null,
      S.isDefault ? reglage('Profils', 'Changer de profil ou en gérer.', h('div', null, pill('Changer de profil', 'user', () => go('#/profils')))) : null,
      reglage('Compte', `Connecté en tant que ${S.userName}. Mot de passe et déconnexion.`, h('div', { class: 'rg-btns' }, pill('Mon compte', 'user', () => go('#/compte')), S.enfant ? null : pill('Connecter une TV', 'cast', () => go('#/lien')), pill('Se déconnecter', 'logout', logout)))),
    appareil: h('div', { class: 'rg-pane' },
      reglage('Ce navigateur', `Flexin web ${VERSION} · serveur ${S.server.replace(/^https?:\/\//, '')}`),
      reglage('Appli TV', 'Flexin existe aussi en appli Android TV, avec la TV en direct.')),
    tv: h('div', { class: 'rg-pane' }, h('p', { class: 'muted' }, 'Chargement…')),
    admin: h('div', { class: 'rg-pane' },
      reglage('Dashboard', 'Comptes, appareils, lectures en cours, demandes d’ajout, plantages.', h('div', null, pill('Ouvrir le Dashboard', 'dash', () => go('#/dashboard')))),
      reglage('TV en direct par compte', 'Choisir qui y a accès (site et/ou appli TV), compte par compte ou en masse.', h('div', null, pill('Ouvrir', null, () => go('#/dashboard'))))),
  };
  let rubriques = [['lecture', 'Lecture'], ['profil', 'Profil'], ['appareil', 'Cet appareil']];
  let courante = tab.get('reglages.onglet');
  const rail = h('div', { class: 'rg-rail', role: 'tablist' });
  const zone = h('div', { class: 'rg-zone' });
  const dessiner = () => {
    if (!rubriques.some(([k]) => k === courante)) courante = 'lecture';
    fill(rail, rubriques.map(([k, l]) => h('button', { class: 'rg-item' + (courante === k ? ' on' : ''), type: 'button', role: 'tab', 'aria-selected': String(courante === k), onclick: () => { courante = k; tab.set('reglages.onglet', k); dessiner(); } }, l)));
    fill(zone, h('h2', { class: 'rg-titre' }, rubriques.find(([k]) => k === courante)[1]), panes[courante]);
  };
  mount(topbar(''), h('main', { class: 'form-page rg-page' },
    h('div', null, h('button', { class: 'back', type: 'button', 'aria-label': 'Retour', onclick: () => history.length > 1 ? history.back() : go('#/') }, icon('back'))),
    h('h1', null, 'Paramètres'),
    h('div', { class: 'rg' }, rail, zone),
    h('p', { class: 'muted' }, `Flexin web ${VERSION}`)));
  document.title = 'Paramètres · Flexin';
  dessiner();
  tvEtat().then(e => {
    if (!e?.admin || !zone.isConnected) return;
    rubriques = [['lecture', 'Lecture'], ['profil', 'Profil'], ['appareil', 'Cet appareil'], ['tv', 'TV en direct'], ['admin', 'Administration']];
    dessiner();
    tvAdminBlock().then(b => fill(panes.tv, b));
  });
}

// ---------- Compte ----------
function accountPage() {
  const msg = h('p', { class: 'msg', hidden: true });
  const fields = {};
  const field = (key, label, auto) => { const i = h('input', { type: 'password', autocomplete: auto, id: 'f-' + key }); fields[key] = i; return h('div', { class: 'field' }, h('label', { for: 'f-' + key }, label), h('div', { class: 'input' }, i)); };
  const btn = pill('Changer le mot de passe', 'check', null, 'primary');
  const form = h('form', { class: 'setting', onsubmit: async (e) => {
    e.preventDefault();
    const say = (m, ok) => { msg.textContent = m; msg.className = 'msg ' + (ok ? 'good' : 'bad'); msg.hidden = false; };
    const { cur, nw, conf } = Object.fromEntries(Object.entries(fields).map(([k, v]) => [k, v.value]));
    if (!cur) return say('Entre ton mot de passe actuel.');
    if (nw.length < 6) return say('Le nouveau mot de passe doit faire au moins 6 caractères.');
    if (nw !== conf) return say('Les deux nouveaux mots de passe ne sont pas identiques.');
    btn.disabled = true;
    try { await api('POST', `/Users/${S.uid}/Password`, { CurrentPw: cur, NewPw: nw }, { noLogout: true }); Object.values(fields).forEach(f => { f.value = ''; }); say('Mot de passe changé.', true); }
    catch (err) { say([401, 403].includes(err.status) ? 'Le mot de passe actuel est incorrect.' : err.message); }
    btn.disabled = false;
  } }, h('span', { class: 'lbl' }, 'Changer de mot de passe'), field('cur', 'Mot de passe actuel', 'current-password'), field('nw', 'Nouveau mot de passe', 'new-password'), field('conf', 'Confirme le nouveau mot de passe', 'new-password'), msg, h('div', null, btn));
  btn.type = 'submit';
  mount(topbar(''), h('main', { class: 'form-page' },
    h('div', null, h('button', { class: 'back', type: 'button', 'aria-label': 'Retour', onclick: () => history.length > 1 ? history.back() : go('#/') }, icon('back'))),
    h('h1', null, 'Compte'),
    h('div', { class: 'setting who-card' }, h('span', { class: 'avatar' }, (S.userName || '?').slice(0, 1).toUpperCase()),
      h('div', null, h('b', null, S.userName), h('div', { class: 'muted' }, `Serveur : ${S.server.replace(/^https?:\/\//, '')}`))),
    form,
    h('div', null, pill('Se déconnecter', 'logout', logout))));
  document.title = 'Compte · Flexin';
}

// ---------- Connexion et inscription ----------
function authShell(panel) {
  const bg = bgLayer();
  const side = h('div', { class: 'side', 'aria-hidden': 'true' }, h('div', { class: 'glow' }), bg);
  let ids = S.isDefault ? store.get('loginBackdrops', []) : [];
  let k = 0, timer = null;
  const cycle = () => { if (!ids.length) return; bg.show(img(ids[k % ids.length], 'Backdrop/0', 1600)); k++; timer = setTimeout(cycle, 9000); };
  if (ids.length) cycle();
  else if (S.isDefault) fetch('/api/fonds').then(r => r.json()).then(d => { ids = d.ids || []; cycle(); }).catch(() => {});
  cleanups.push(() => clearTimeout(timer));
  return h('div', { class: 'auth' }, h('div', { class: 'panel' }, panel), side);
}
function passwordInput(id, auto) {
  const i = h('input', { type: 'password', id, autocomplete: auto, required: true });
  const eye = h('button', { type: 'button', 'aria-label': 'Afficher le mot de passe', onclick: () => { const show = i.type === 'password'; i.type = show ? 'text' : 'password'; fill(eye, icon(show ? 'eyeoff' : 'eye')); } }, icon('eye'));
  return [i, h('div', { class: 'input' }, i, eye)];
}
function loginPage() {
  const user = h('input', { id: 'u', autocomplete: 'username', value: store.get('lastUser', ''), required: true, autocapitalize: 'none', spellcheck: 'false' });
  const [pass, passBox] = passwordInput('p', 'current-password');
  const stay = h('input', { type: 'checkbox', checked: S.remember });
  const msg = h('p', { class: 'msg bad', hidden: true });
  const btn = pill('Se connecter', null, null, 'primary'); btn.type = 'submit';
  const serverInfo = h('p', { class: 'muted' });
  const drawServer = () => { serverInfo.textContent = S.isDefault ? '' : `Serveur : ${S.server.replace(/^https?:\/\//, '')}`; serverInfo.hidden = S.isDefault; };
  drawServer();
  const adv = h('div', { hidden: true, class: 'field' });
  const srv = h('input', { id: 's', value: S.server.replace(/^https?:\/\//, ''), autocapitalize: 'none', spellcheck: 'false' });
  const srvMsg = h('p', { class: 'msg', hidden: true });
  adv.append(h('label', { for: 's' }, 'Adresse du serveur Jellyfin'), h('div', { class: 'input' }, srv),
    h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' },
      pill('Utiliser ce serveur', null, async () => {
        srvMsg.hidden = false; srvMsg.className = 'msg'; srvMsg.textContent = 'Vérification…';
        try { const [url, name] = await probe(srv.value); S.server = url; drawServer(); srvMsg.className = 'msg good'; srvMsg.textContent = `Connecté à « ${name} ».`; }
        catch (e) { srvMsg.className = 'msg bad'; srvMsg.textContent = e.message; }
      }),
      S.isDefault ? null : pill('Serveur benplex', null, () => { S.server = DEFAULT_SERVER; srv.value = DEFAULT_SERVER.replace(/^https?:\/\//, ''); drawServer(); srvMsg.hidden = true; })),
    srvMsg);
  const form = h('form', { onsubmit: async (e) => {
    e.preventDefault();
    msg.hidden = true; btn.disabled = true; btn.textContent = 'Connexion…';
    try {
      S.remember = stay.checked;
      const r = await api('POST', '/Users/AuthenticateByName', { Username: user.value.trim(), Pw: pass.value }, { noLogout: true });
      store.set('lastUser', r.User.Name);
      S.auth = { token: r.AccessToken, userId: r.User.Id, userName: r.User.Name };
      S.compte = { id: r.User.Id, nom: r.User.Name, token: r.AccessToken };
      profilChoisi = false;
      cache.clear();
      let apres = null; try { apres = sessionStorage.getItem('flexin.apres'); sessionStorage.removeItem('flexin.apres'); } catch {}
      go(apres || (S.isDefault ? '#/profils?auto=1' : '#/'));
    } catch (err) {
      msg.textContent = err.status === 401 ? 'Nom d’utilisateur ou mot de passe incorrect.' : err.message; msg.hidden = false;
      btn.disabled = false; btn.textContent = 'Se connecter';
    }
  }, style: 'display:grid;gap:14px' },
    h('div', { class: 'field' }, h('label', { for: 'u' }, 'Nom d’utilisateur'), h('div', { class: 'input' }, user)),
    h('div', { class: 'field' }, h('label', { for: 'p' }, 'Mot de passe'), passBox),
    h('label', { class: 'check' }, stay, 'Rester connecté'),
    msg, btn);
  mount(authShell([
    logoMark(), h('h1', null, 'Connexion'), h('p', null, 'Tes films et séries, sur tous tes écrans.'), serverInfo, form,
    S.isDefault ? h('button', { class: 'linkbtn', type: 'button', onclick: () => go('#/inscription') }, 'J’ai un code d’invitation : créer un compte') : null,
    h('button', { class: 'linkbtn', type: 'button', style: 'color:var(--texte-discret);font-weight:500', onclick: () => { adv.hidden = !adv.hidden; } }, 'Options avancées'),
    adv,
  ]));
  document.title = 'Connexion · Flexin';
  (user.value ? pass : user).focus();
}
async function probe(input) {
  const raw = input.trim().replace(/\/+$/, '');
  if (!raw) throw new Error('Entre l’adresse du serveur.');
  const list = /^https?:\/\//.test(raw) ? [raw] : [`https://${raw}`, `http://${raw}`, `http://${raw}:8096`];
  for (const url of list) {
    try { const r = await fetch(url + '/System/Info/Public'); if (r.ok) { const j = await r.json(); if (j.ServerName) return [url, j.ServerName]; } } catch {}
  }
  throw new Error('Aucun serveur Jellyfin trouvé à cette adresse.');
}
function registerPage() {
  const code = h('input', { id: 'c', autocomplete: 'off', autocapitalize: 'characters', spellcheck: 'false', required: true, placeholder: 'XXXX-XXXX' });
  const user = h('input', { id: 'u', autocomplete: 'username', autocapitalize: 'none', spellcheck: 'false', required: true });
  const [pass, passBox] = passwordInput('p', 'new-password');
  const [conf, confBox] = passwordInput('p2', 'new-password');
  const msg = h('p', { class: 'msg bad', hidden: true });
  const btn = pill('Créer mon compte', null, null, 'primary'); btn.type = 'submit';
  const say = (m) => { msg.textContent = m; msg.hidden = false; };
  const form = h('form', { style: 'display:grid;gap:14px', onsubmit: async (e) => {
    e.preventDefault();
    msg.hidden = true;
    if (pass.value.length < 6) return say('Le mot de passe doit faire au moins 6 caractères.');
    if (pass.value !== conf.value) return say('Les deux mots de passe ne sont pas identiques.');
    btn.disabled = true; btn.textContent = 'Création…';
    try {
      const r = await fetch('/api/inscription', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ code: code.value, username: user.value.trim(), password: pass.value }) });
      const j = await r.json().catch(() => ({}));
      if (!r.ok) throw new Error(j.error || `Création du compte impossible (erreur ${r.status})`);
      S.server = DEFAULT_SERVER;
      const a = await api('POST', '/Users/AuthenticateByName', { Username: user.value.trim(), Pw: pass.value }, { noLogout: true });
      store.set('lastUser', a.User.Name);
      S.auth = { token: a.AccessToken, userId: a.User.Id, userName: a.User.Name };
      // Le nouveau compte est aussi le compte principal (sans lui, choisir un profil plantait : « c.token »)
      S.compte = { id: a.User.Id, nom: a.User.Name, token: a.AccessToken };
      profilChoisi = false;
      cache.clear();
      go('#/profils?auto=1');
    } catch (err) { say(err.message); btn.disabled = false; btn.textContent = 'Créer mon compte'; }
  } },
    h('div', { class: 'field' }, h('label', { for: 'c' }, 'Code d’invitation'), h('div', { class: 'input' }, code)),
    h('div', { class: 'field' }, h('label', { for: 'u' }, 'Nom d’utilisateur'), h('div', { class: 'input' }, user)),
    h('div', { class: 'field' }, h('label', { for: 'p' }, 'Mot de passe'), passBox),
    h('div', { class: 'field' }, h('label', { for: 'p2' }, 'Confirme le mot de passe'), confBox),
    msg, btn);
  mount(authShell([
    logoMark(), h('h1', null, 'Créer un compte'), h('p', null, 'Entre le code d’invitation que tu as reçu.'), form,
    h('button', { class: 'linkbtn', type: 'button', onclick: () => go('#/connexion') }, 'J’ai déjà un compte : me connecter'),
  ]));
  document.title = 'Créer un compte · Flexin';
  code.focus();
}

// ---------- Invitation à installer Flexin sur l'écran d'accueil (téléphones) ----------
// Feuille qui monte du bas, 2 s après l'arrivée sur l'accueil. iPhone : Safari n'installe pas en un bouton, la feuille
// donne les étapes. Android : bouton « Installer » (fenêtre de Chrome), sinon les étapes du menu ⋮.
// Jamais si Flexin est déjà installé, jamais sur ordinateur ; « Plus tard » la repousse d'une semaine.
let promptInstall = null;
window.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); promptInstall = e; });
window.addEventListener('appinstalled', () => { try { localStorage.setItem('flexin.installe', '1'); } catch {} });
let invitationVue = false;
function invitationInstall() {
  if (invitationVue || !S.token) return;
  const installe = matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
  const telephone = matchMedia('(pointer: coarse)').matches && Math.min(screen.width, screen.height) < 600;
  let plusTard = 0, deja = false;
  try { plusTard = Number(localStorage.getItem('flexin.installPlusTard')) || 0; deja = localStorage.getItem('flexin.installe') === '1'; } catch {}
  if (installe || deja || !telephone || Date.now() - plusTard < 7 * 86400_000) return;
  invitationVue = true;
  const page = location.hash;
  setTimeout(() => { if (location.hash === page && !document.querySelector('.pwa-sheet')) feuilleInstall(); }, 2000);
}
function feuilleInstall() {
  const ua = navigator.userAgent;
  const ios = /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1);
  const autreNavIos = ios && /CriOS|FxiOS|EdgiOS/.test(ua);
  const SVG = (d) => { const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg'); s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('fill', 'none'); s.setAttribute('stroke', 'currentColor'); s.setAttribute('stroke-width', '2'); s.setAttribute('stroke-linecap', 'round'); s.setAttribute('stroke-linejoin', 'round'); s.innerHTML = d; return s; };
  const PARTAGE = '<path d="M12 15V3M8 7l4-4 4 4"/><path d="M6 11H5a1 1 0 0 0-1 1v8a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-8a1 1 0 0 0-1-1h-1"/>';
  const AJOUT = '<rect x="3" y="3" width="18" height="18" rx="4"/><path d="M12 8v8M8 12h8"/>';
  const TELE = '<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>';
  const puce = (d, vif) => h('span', { class: 'pwa-puce' + (vif ? ' vif' : '') }, SVG(d));
  const etape = (n, ...c) => h('div', { class: 'pwa-etape' }, h('span', { class: 'n' }, String(n)), h('span', null, ...c));
  const voile = h('div', { class: 'pwa-voile' });
  const fermer = (tard) => {
    if (tard) try { localStorage.setItem('flexin.installPlusTard', String(Date.now())); } catch {}
    sheet.classList.add('sort'); voile.classList.add('sort');
    setTimeout(() => { sheet.remove(); voile.remove(); }, calme() ? 0 : 260);
  };
  voile.addEventListener('click', () => fermer(true));
  let corps;
  if (ios) {
    corps = [
      etape(1, 'Touche ', puce(PARTAGE, true), autreNavIos ? ' Partager (en haut de l’écran)' : ' Partager dans Safari (sous ⋯ selon ta version)'),
      etape(2, 'Choisis ', h('b', null, 'Sur l’écran d’accueil'), ' ', puce(AJOUT)),
      etape(3, 'Touche ', h('b', null, 'Ajouter'), ' en haut à droite'),
    ];
  } else if (promptInstall) {
    const btn = h('button', { class: 'pwa-btn', type: 'button', onclick: async () => {
      const ev = promptInstall; promptInstall = null;
      try { ev.prompt(); const r = await ev.userChoice; if (r?.outcome === 'accepted') { try { localStorage.setItem('flexin.installe', '1'); } catch {} return fermer(false); } } catch {}
      fermer(true);
    } }, SVG(TELE), 'Installer Flexin');
    corps = [h('div', { class: 'pwa-avant' }, h('span', null, 'Plein écran'), h('span', null, 'Lancement en un geste'), h('span', null, 'Rien à télécharger')), btn];
  } else {
    corps = [
      etape(1, 'Touche le menu ', h('b', null, '⋮'), ' de ton navigateur'),
      etape(2, 'Choisis ', h('b', null, 'Ajouter à l’écran d’accueil'), ' ou ', h('b', null, 'Installer l’application')),
    ];
  }
  const sheet = h('div', { class: 'pwa-sheet', role: 'dialog', 'aria-modal': 'true', 'aria-labelledby': 'pwa-titre' },
    h('div', { class: 'pwa-poign', 'aria-hidden': 'true' }),
    h('div', { class: 'pwa-tete' }, h('img', { src: 'icone-180.png', alt: '' }),
      h('div', null, h('div', { class: 'pwa-titre', id: 'pwa-titre' }, 'Flexin sur ton écran d’accueil'), h('div', { class: 'pwa-txt' }, 'Comme une vraie appli, en plein écran.'))),
    ...corps,
    h('button', { class: 'pwa-tard', type: 'button', onclick: () => fermer(true) }, 'Plus tard'));
  // Glisser la feuille vers le bas la ferme
  let y0 = null, dy = 0;
  sheet.addEventListener('touchstart', (e) => { y0 = e.touches[0].clientY; dy = 0; sheet.style.transition = 'none'; }, { passive: true });
  sheet.addEventListener('touchmove', (e) => { if (y0 == null) return; dy = Math.max(0, e.touches[0].clientY - y0); sheet.style.transform = `translateY(${dy}px)`; }, { passive: true });
  sheet.addEventListener('touchend', () => { sheet.style.transition = ''; if (dy > 90) fermer(true); else sheet.style.transform = ''; y0 = null; });
  document.body.append(voile, sheet);
}

route();
