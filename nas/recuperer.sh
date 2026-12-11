#!/bin/bash
# Copie l'état actuel du serveur et du site depuis le NAS vers nas/inscription (sans les *.bak), pour les commiter.
set -e
ICI="$(cd "$(dirname "$0")/inscription" && pwd)"
ssh ${FLEXIN_NAS:?définir FLEXIN_NAS} 'cd /mnt/user/appdata/flexin-inscription/app && tar cf - --exclude="*.bak*" .' | tar xf - -C "$ICI"
echo "Récupéré depuis le NAS."
