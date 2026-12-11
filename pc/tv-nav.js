// Navigation « façon TV » pour Flexin web : flèches / manette = déplacer la sélection, Entrée / A = valider,
// Échap / Retour / B = retour. Sans effet pendant la lecture (le lecteur a ses propres touches).
(() => {
  if (window.__tvNav) return; window.__tvNav = true;
  const st = document.createElement('style');
  st.textContent = '.tvfocus{outline:3px solid #4FA3FF !important;outline-offset:3px;border-radius:8px;transition:transform .12s;transform:scale(1.04);z-index:5;position:relative}';
  document.head.appendChild(st);

  const enLecture = () => { const v = document.querySelector('video'); return !!(v && v.offsetParent !== null && v.getBoundingClientRect().width > 300); };
  const saisie = (el) => el && (el.tagName === 'TEXTAREA' || (el.tagName === 'INPUT' && !['range', 'button', 'checkbox', 'radio', 'submit'].includes(el.type)) || el.isContentEditable);
  const natif = 'a[href],button,input,select,textarea,summary,[tabindex]:not([tabindex="-1"])';
  const visible = (el) => { const r = el.getBoundingClientRect(); const cs = getComputedStyle(el); return r.width > 4 && r.height > 4 && cs.visibility !== 'hidden' && cs.display !== 'none' && r.bottom > 0 && r.right > 0 && r.top < innerHeight && r.left < innerWidth; };

  function candidats() {
    // fenêtre ouverte (aria-modal) : on reste dedans
    const modal = [...document.querySelectorAll('[aria-modal="true"]')].pop();
    const racine = modal || document;
    const out = [];
    racine.querySelectorAll('*').forEach((el) => {
      if (el.disabled || !visible(el)) return;
      const ok = el.matches(natif) || (getComputedStyle(el).cursor === 'pointer' && !(el.parentElement && getComputedStyle(el.parentElement).cursor === 'pointer'));
      if (ok) out.push(el);
    });
    return out;
  }
  let cur = null;
  function marquer(el) {
    if (cur) cur.classList.remove('tvfocus');
    cur = el; if (!el) return;
    el.classList.add('tvfocus');
    el.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' });
    if (el.matches('input,textarea,select,button,a[href]')) el.focus({ preventScroll: true });
  }
  function bouger(dir) {
    const l = candidats(); if (!l.length) return;
    if (!cur || !document.contains(cur) || !visible(cur)) { marquer(l.find((e) => e.getBoundingClientRect().top >= 0) || l[0]); return; }
    const a = cur.getBoundingClientRect(), ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    let best = null, bs = Infinity;
    for (const el of l) {
      if (el === cur || cur.contains(el) || el.contains(cur)) continue;
      const r = el.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2, dx = x - ax, dy = y - ay;
      const avant = dir === 'ArrowRight' ? dx > 4 : dir === 'ArrowLeft' ? dx < -4 : dir === 'ArrowDown' ? dy > 4 : dy < -4;
      if (!avant) continue;
      const droit = dir === 'ArrowLeft' || dir === 'ArrowRight';
      const s = (droit ? Math.abs(dx) + Math.abs(dy) * 3 : Math.abs(dy) + Math.abs(dx) * 3);
      if (s < bs) { bs = s; best = el; }
    }
    if (best) marquer(best);
  }
  function valider() {
    if (!cur || !document.contains(cur)) return;
    if (cur.tagName === 'INPUT' && !['button', 'checkbox', 'radio', 'submit'].includes(cur.type)) { cur.focus(); return; }
    cur.click();
  }
  function retour() {
    if (document.fullscreenElement) { document.exitFullscreen(); return; }
    if (document.querySelector('[aria-modal="true"]')) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); return; }
    history.length > 1 ? history.back() : null;
  }
  const FL = ['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'];
  document.addEventListener('keydown', (e) => {
    if (e.isTrusted === false || e.ctrlKey || e.altKey || e.metaKey) return;
    const k = e.key;
    if (enLecture()) return;
    if (saisie(e.target)) { if (k === 'ArrowDown' || k === 'ArrowUp') { e.target.blur(); } else return; }
    if (FL.includes(k)) { e.preventDefault(); bouger(k); }
    else if (k === 'Enter' || k === ' ') { if (cur && !(e.target !== document.body && e.target.matches && e.target.matches('button,a[href]') && e.target === cur)) { e.preventDefault(); valider(); } }
    else if (k === 'Backspace' || k === 'BrowserBack') { e.preventDefault(); retour(); }
  }, true);
  document.addEventListener('mousemove', () => { if (cur) { cur.classList.remove('tvfocus'); cur = null; } }, { passive: true });

  // Manette (croix / stick = déplacer, A = valider, B = retour ; en lecture : touches simulées)
  const prec = {}; let dernier = 0;
  const clavier = (key) => document.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
  function boucle() {
    const gp = (navigator.getGamepads && [...navigator.getGamepads()].find(Boolean)) || null;
    if (gp) {
      const b = (i) => !!(gp.buttons[i] && gp.buttons[i].pressed);
      const ax = gp.axes[0] || 0, ay = gp.axes[1] || 0;
      const etat = { ArrowUp: b(12) || ay < -.6, ArrowDown: b(13) || ay > .6, ArrowLeft: b(14) || ax < -.6, ArrowRight: b(15) || ax > .6, A: b(0), B: b(1), Play: b(9) };
      const now = performance.now();
      for (const [k, on] of Object.entries(etat)) {
        const fl = FL.includes(k), repete = fl && on && prec[k] && now - dernier > 180;
        if (on && (!prec[k] || repete)) {
          dernier = now;
          if (enLecture()) clavier(k === 'A' || k === 'Play' ? ' ' : k === 'B' ? 'Escape' : k);
          else if (fl) bouger(k); else if (k === 'A') valider(); else if (k === 'B') retour();
        }
        prec[k] = on;
      }
    }
    requestAnimationFrame(boucle);
  }
  requestAnimationFrame(boucle);
})();
