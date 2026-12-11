// Gestion des codes d'invitation Flexin (à lancer sur le NAS)
//   node codes.js nouveau [jours=7] [utilisations=1] [note…]   crée un code
//   node codes.js liste                                        liste les codes et leurs comptes
//   node codes.js supprimer CODE                               supprime un code
const fs = require('fs');
const crypto = require('crypto');
const CODES = `${process.env.DATA_DIR || '/mnt/user/appdata/flexin-inscription/data'}/codes.json`;
const read = () => (fs.existsSync(CODES) ? JSON.parse(fs.readFileSync(CODES, 'utf8')) : {});
const write = (c) => { fs.writeFileSync(CODES + '.tmp', JSON.stringify(c, null, 2)); fs.renameSync(CODES + '.tmp', CODES); };
// Sans 0/O/1/I pour éviter les confusions à la télécommande
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const make = () => Array.from(crypto.randomBytes(8), b => ALPHABET[b % ALPHABET.length]).join('');
const pretty = (c) => `FLX-${c.slice(0, 4)}-${c.slice(4)}`;

const [cmd, ...args] = process.argv.slice(2);
const codes = read();
if (cmd === 'nouveau') {
  const days = parseInt(args[0] || '7', 10), uses = parseInt(args[1] || '1', 10);
  let c; do { c = make(); } while (codes['FLX' + c]);
  codes['FLX' + c] = { createdAt: new Date().toISOString(), expiresAt: Date.now() + days * 86400000, maxUses: uses, note: args.slice(2).join(' '), used: [] };
  write(codes);
  console.log(`${pretty(c)}  (valable ${days} j, ${uses} utilisation${uses > 1 ? 's' : ''})`);
} else if (cmd === 'liste') {
  for (const [k, v] of Object.entries(codes)) {
    const state = v.used.length >= v.maxUses ? 'épuisé' : Date.now() > v.expiresAt ? 'expiré' : 'actif';
    console.log(`${pretty(k.slice(3))}  ${state}  ${v.used.length}/${v.maxUses}  expire ${new Date(v.expiresAt).toLocaleDateString('fr-FR')}  ${v.note || ''}  ${v.used.map(u => u.username).join(', ')}`);
  }
} else if (cmd === 'supprimer') {
  const k = String(args[0] || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (!codes[k]) { console.log('code introuvable'); process.exit(1); }
  delete codes[k]; write(codes); console.log('supprimé');
} else {
  console.log('usage : node codes.js nouveau [jours] [utilisations] [note] | liste | supprimer CODE');
}
