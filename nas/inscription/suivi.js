// Flexin — suivi dans Home Assistant : les événements importants partent vers un webhook local de HA
// (automatisation « flexin_suivi_ben »), qui les envoie en notification sur l'iPhone de Ben seulement.
// Identifiant secret du webhook dans /data/ha-webhook ; sans lui, rien n'est envoyé.
const fs = require('fs');

module.exports = function suivi({ DATA, log }) {
  const HA = process.env.HA_URL || 'http://localhost:8123';
  let id = null;
  try { id = fs.readFileSync(`${DATA}/ha-webhook`, 'utf8').trim(); } catch {}
  // niveau : 'active' (normal) ou 'time-sensitive' (passe le mode concentration)
  return function notifier(titre, message, { niveau = 'active', url } = {}) {
    if (!id) return;
    fetch(`${HA}/api/webhook/${encodeURIComponent(id)}`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ title: titre, message, niveau, ...(url ? { url } : {}) }),
      signal: AbortSignal.timeout(8000),
    }).catch(e => log(`suivi HA : ${e.message}`));
  };
};
