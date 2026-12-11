// Flexin — qui a la TV en direct : par compte, sur le site et/ou dans l'appli TV.
// Fichier data/tv-acces.json : { "<idCompte>": { "web": true|false, "app": true|false } }.
// Sans entrée : site fermé, appli ouverte (comme avant). Les admins ont toujours tout (géré par l'appelant).
const fs = require('fs');
module.exports = function acces(DATA) {
  const F = `${DATA}/tv-acces.json`;
  const lire = () => { try { return JSON.parse(fs.readFileSync(F, 'utf8')); } catch { return {}; } };
  const ecrire = (all) => { fs.writeFileSync(F + '.tmp', JSON.stringify(all, null, 1), { mode: 0o600 }); fs.renameSync(F + '.tmp', F); };
  return {
    de: (id) => { const e = lire()[id] || {}; return { web: e.web === true, app: e.app !== false }; },
    // changes : [{ id, web?, app? }]
    appliquer: (changes) => {
      const all = lire();
      for (const c of changes) {
        const e = all[c.id] || {};
        if (typeof c.web === 'boolean') e.web = c.web;
        if (typeof c.app === 'boolean') e.app = c.app;
        all[c.id] = e;
      }
      ecrire(all);
    },
    oublier: (id) => { const all = lire(); if (all[id]) { delete all[id]; ecrire(all); } },
  };
};
