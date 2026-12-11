#!/bin/bash
# Déploie le serveur et le site Flexin (nas/inscription) sur le NAS, puis redémarre le conteneur.
# Sauvegarde d'abord l'ancienne version sur le NAS (dossier app.sauvegarde, une seule génération).
# Usage : nas/deployer.sh          (tout)
#         nas/deployer.sh web      (site seulement : pas de redémarrage, penser à monter ?v= dans index.html)
set -e
ICI="$(cd "$(dirname "$0")/inscription" && pwd)"
NAS=${FLEXIN_NAS:?définir FLEXIN_NAS, ex. root@192.168.1.10}
APP=/mnt/user/appdata/flexin-inscription/app
ssh "$NAS" "rm -rf $APP.sauvegarde && cp -a $APP $APP.sauvegarde"
if [ "$1" = web ]; then
  tar cf - -C "$ICI" web | ssh "$NAS" "tar xf - -C $APP"
else
  tar cf - -C "$ICI" . | ssh "$NAS" "tar xf - -C $APP && cd $APP && for f in *.js; do node -c \$f || exit 1; done && docker restart flexin-inscription >/dev/null"
fi
echo "Déployé sur le NAS."
