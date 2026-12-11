// Flexin pour PC : une fenêtre plein écran sur https://flexin.example.com, avec la navigation « façon TV » (tv-nav.js).
const { app, BrowserWindow, Menu, shell } = require('electron');
const fs = require('fs');
const path = require('path');

const URL_FLEXIN = 'https://flexin.example.com/';
app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required');
if (!app.requestSingleInstanceLock()) app.quit();

let fen;
function ouvrir() {
  fen = new BrowserWindow({
    width: 1280, height: 720, backgroundColor: '#070B14', title: 'Flexin', fullscreen: true, autoHideMenuBar: true,
    webPreferences: { contextIsolation: true, sandbox: true, backgroundThrottling: false },
  });
  Menu.setApplicationMenu(null);
  const nav = fs.readFileSync(path.join(__dirname, 'tv-nav.js'), 'utf8');
  fen.webContents.on('did-finish-load', () => { fen.webContents.executeJavaScript(nav).catch(() => {}); });
  // Hors Flexin (liens externes) : navigateur par défaut ; page injoignable : on réessaie
  fen.webContents.setWindowOpenHandler(({ url }) => { if (!url.startsWith(URL_FLEXIN)) shell.openExternal(url); return { action: 'deny' }; });
  fen.webContents.on('will-navigate', (e, url) => { if (!url.startsWith(URL_FLEXIN)) { e.preventDefault(); shell.openExternal(url); } });
  fen.webContents.on('did-fail-load', (_e, code, _d, _u, principal) => {
    if (principal && code !== -3) setTimeout(() => fen && !fen.isDestroyed() && fen.loadURL(URL_FLEXIN), 4000);
  });
  fen.webContents.on('before-input-event', (e, i) => {
    if (i.type === 'keyDown' && i.key === 'F11') { fen.setFullScreen(!fen.isFullScreen()); e.preventDefault(); }
  });
  fen.loadURL(URL_FLEXIN);
}
app.on('second-instance', () => { if (fen) { if (fen.isMinimized()) fen.restore(); fen.focus(); } });
app.whenReady().then(ouvrir);
app.on('window-all-closed', () => app.quit());
