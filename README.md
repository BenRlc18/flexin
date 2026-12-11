# Flexin

Client [Jellyfin](https://jellyfin.org) pour Android TV (Kotlin + Compose for TV), pensé pour la télécommande, avec une version web et un serveur compagnon (inscription par code, profils, TV en direct, demandes d'ajout, Dashboard des admins).

- Lecture directe d'abord (Media3 + décodeur FFmpeg pour DTS/TrueHD), transcodage HLS de Jellyfin en secours.
- Profils par compte (dont profils enfant), « Ce soir on regarde… », Top 10, tendances.

| Dossier | Contenu |
|---|---|
| `app/` | L'appli Android TV (Kotlin) |
| `nas/inscription/` | Le serveur compagnon (Node.js 18+, aucune dépendance) |
| `nas/inscription/web/` | Flexin web, servi par ce même serveur |

L'appli se connecte directement à ton Jellyfin. Le serveur compagnon est **facultatif** pour regarder des films, mais nécessaire pour l'inscription par code, les profils, la TV en direct, le Dashboard et la version web.

---

## 1. Installer le serveur compagnon

**Prérequis :** un serveur Jellyfin qui tourne, Node.js 18 ou plus (ou Docker), et un nom de domaine en HTTPS devant le serveur (reverse proxy comme Nginx Proxy Manager ou Caddy) si tu veux l'ouvrir hors de chez toi.

1. **Clé d'API Jellyfin :** Jellyfin, Tableau de bord, Clés d'API, nouvelle clé.
2. **Dossier de données**, par exemple `/srv/flexin/data`, avec dedans un fichier `jellyfin.key` contenant la clé d'API (une ligne, rien d'autre).
   ```bash
   mkdir -p /srv/flexin/data && echo "TA_CLE_API" > /srv/flexin/data/jellyfin.key && chmod 600 /srv/flexin/data/jellyfin.key
   ```
3. **Compte modèle :** crée dans Jellyfin un utilisateur (nom `modele` par défaut) avec les droits que tu veux donner aux nouveaux comptes (bibliothèques accessibles, pas admin). Les comptes créés par inscription copient ses réglages.
4. **Lancer**, au choix :
   ```bash
   # a) Node directement
   cd nas/inscription
   DATA_DIR=/srv/flexin/data JF_URL=http://localhost:8096 ADMINS=ID1,ID2 node server.js

   # b) Docker
   docker run -d --name flexin-inscription --restart unless-stopped -p 8425:8425 \
     -v "$PWD/nas/inscription:/app:ro" -v /srv/flexin/data:/data -w /app \
     -e JF_URL=http://IP_DE_JELLYFIN:8096 -e ADMINS=ID1,ID2 node:20-alpine node server.js
   ```
   Le serveur écoute sur le port 8425 (`PORT`). Le site web est servi sur la même adresse.
5. **Reverse proxy :** pointe ton domaine (ex. `flexin.mondomaine.fr`) vers le port 8425, en HTTPS. Le serveur doit aussi pouvoir être joint par l'appli à `https://flexin.mondomaine.fr/api/...`.

**Variables d'environnement**

| Variable | Rôle | Défaut |
|---|---|---|
| `DATA_DIR` | dossier des données (comptes, codes, journaux, réglages) | `/data` |
| `JF_URL` | adresse de Jellyfin vue par le serveur | `http://localhost:8096` |
| `ADMINS` | identifiants Jellyfin des admins, séparés par des virgules (Jellyfin, Utilisateurs, clique le compte : l'identifiant est dans l'adresse) | vide : personne n'est admin |
| `ADMIN_PRINCIPAL` | nom de l'admin dont les actions du Dashboard ne déclenchent pas de notification | vide |
| `TEMPLATE_USER` | compte modèle copié à l'inscription | `modele` |
| `PORT` | port d'écoute | `8425` |
| `SEERR_URL` | Seerr/Jellyseerr, pour les demandes d'ajout (facultatif ; clé dans `DATA_DIR/seerr.key`) | `http://localhost:5055` |
| `HA_URL` | Home Assistant, pour les notifications aux admins (facultatif ; identifiant du webhook dans `DATA_DIR/ha-webhook`) | `http://localhost:8123` |

**Premier démarrage :** le serveur crée ses autres fichiers dans `DATA_DIR` au fur et à mesure (codes, profils, TV en direct, journal, clé de chiffrement `tv.secret`). **Sauvegarde ce dossier** : il contient les comptes et les codes.

**Inviter quelqu'un :** connecte-toi à Flexin avec un compte admin, Dashboard, « Code d'invitation » ; la personne s'inscrit avec ce code. La **TV en direct** se configure ensuite dans Paramètres, TV en direct (ajoute tes propres sources légales).

**Mettre à jour le site :** après une modification de `web/app.js` ou `web/app.css`, monte le numéro `?v=` dans `web/index.html` (ces fichiers sont gardés une journée en cache). Pour un NAS distant : `FLEXIN_NAS=root@mon-nas nas/deployer.sh` (adapte le chemin `APP` dans le script).

---

## 2. Installer le client Android TV

**Prérequis :** JDK 17, Android SDK (plateforme 35, build-tools 35), Gradle 8.10 ou plus.

1. **Remplace les espaces réservés :**
   - `app/build.gradle.kts` : `DEFAULT_SERVER` (ton Jellyfin, ex. `https://jellyfin.mondomaine.fr`) et `REGISTER_URL` (ton serveur compagnon, ex. `https://flexin.mondomaine.fr/api/inscription`).
   - `app/src/main/java/fr/benplex/flexin/data/Admin.kt` et `nas/inscription/web/app.js` : identifiants Jellyfin des admins (le menu Dashboard n'apparaît que pour eux ; le serveur vérifie de toute façon avec `ADMINS`).
   - `app/src/main/java/fr/benplex/flexin/data/Updater.kt` : dépôt où tu publieras les APK (pour la mise à jour depuis l'appli).
2. **Compiler :**
   ```bash
   export JAVA_HOME=/chemin/jdk17 ANDROID_HOME=/chemin/android-sdk
   gradle assembleRelease
   ```
   Les APK sont dans `app/build/outputs/apk/release/` : `armeabi-v7a` (la plupart des sticks et TV, dont Fire TV Stick HD), `arm64-v8a` (appareils récents), `x86_64` (émulateur) et `universal`.
3. **Installer sur la TV :** active le mode développeur / « Applications de sources inconnues », puis `adb connect IP_DE_LA_TV` et `adb install -r app-armeabi-v7a-release.apk`, ou copie l'APK sur une clé USB.
4. **Première connexion :** l'appli demande l'adresse du serveur Jellyfin (celle de `DEFAULT_SERVER` est proposée), puis ton compte. Un code d'invitation permet de créer un compte depuis l'appli si le serveur compagnon est installé.

L'APK est signé avec la clé de debug par défaut. Pour diffuser, crée ta propre clé de signature et garde-la : changer de clé oblige à désinstaller l'appli avant de réinstaller.

**Tests :** `gradle testDebugUnitTest`.
