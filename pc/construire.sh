#!/bin/bash
# Construit Flexin-PC-win64.zip (Windows 64 bits, portable : dézipper puis lancer Flexin.exe).
set -e
V=33.2.1
ICI="$(cd "$(dirname "$0")" && pwd)"
T="${TMPDIR:-/tmp}/flexin-pc-build"
rm -rf "$T"; mkdir -p "$T/Flexin"
Z="${TMPDIR:-/tmp}/electron-v$V-win32-x64.zip"
[ -f "$Z" ] || curl -sL -o "$Z" "https://github.com/electron/electron/releases/download/v$V/electron-v$V-win32-x64.zip"
unzip -q "$Z" -d "$T/Flexin"
mv "$T/Flexin/electron.exe" "$T/Flexin/Flexin.exe"
rm -f "$T/Flexin/resources/default_app.asar"
mkdir -p "$T/Flexin/resources/app"
cp "$ICI/package.json" "$ICI/main.js" "$ICI/tv-nav.js" "$T/Flexin/resources/app/"
cat > "$T/Flexin/LISEZ-MOI.txt" <<'TXT'
Flexin pour PC
1. Dézipper ce dossier où tu veux, puis lancer Flexin.exe.
2. Connecte-toi comme sur le site. L'appli s'ouvre en plein écran (F11 = fenêtre / plein écran).
3. Navigation comme sur la TV : flèches = déplacer, Entrée = valider, Retour arrière / Échap = retour.
   Manette : croix ou stick = déplacer, A = valider, B = retour.
   Pendant un film : Espace = pause, flèches gauche/droite = -10 s / +30 s, F = plein écran.
TXT
OUT="$ICI/Flexin-PC-win64.zip"; rm -f "$OUT"
( cd "$T" && "${JAR:-jar}" --create --no-manifest --file "$OUT" Flexin )
ls -la "$OUT"
