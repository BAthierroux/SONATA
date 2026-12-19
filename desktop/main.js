// ソN4TA! desktop — main process: window, the sonata:// protocol (app files, mirrored songs and
// covers), the phone sync, media keys and the taskbar buttons.
'use strict';

const { app, BrowserWindow, ipcMain, protocol, net, shell, safeStorage, globalShortcut, nativeImage, Menu, powerSaveBlocker } = require('electron');
const path = require('path');
const fs = require('fs');
const { pathToFileURL } = require('url');
const { Sync } = require('./sync');

app.setName('SONATA');
app.commandLine.appendSwitch('disable-component-update');
if (process.platform === 'win32') app.setAppUserModelId('app.sonata.n4ta.desktop');

protocol.registerSchemesAsPrivileged([
    { scheme: 'sonata', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, corsEnabled: false } },
]);

if (!app.requestSingleInstanceLock()) {
    app.quit();
    return;
}

const SRC = path.join(__dirname, 'src');
const PAPER = '#E8E5DF';
const INK = '#141414';

let win = null;
let sync = null;
let local = {};
let localFile = null;
let saveTimer = null;
let blocker = null;

const vault = {
    seal(s) {
        if (safeStorage.isEncryptionAvailable()) return 'enc:' + safeStorage.encryptString(s).toString('base64');
        return 'raw:' + Buffer.from(s, 'utf8').toString('base64');
    },
    open(s) {
        if (s.startsWith('enc:')) return safeStorage.decryptString(Buffer.from(s.slice(4), 'base64'));
        if (s.startsWith('raw:')) return Buffer.from(s.slice(4), 'base64').toString('utf8');
        return s;
    },
};

function send(channel, payload) {
    if (win && !win.isDestroyed()) win.webContents.send(channel, payload);
}

function loadLocal() {
    localFile = path.join(app.getPath('userData'), 'desktop.json');
    try { local = JSON.parse(fs.readFileSync(localFile, 'utf8')); } catch { local = {}; }
}

function saveLocal() {
    clearTimeout(saveTimer);
    saveTimer = setTimeout(() => {
        try {
            fs.writeFileSync(localFile + '.tmp', JSON.stringify(local));
            fs.renameSync(localFile + '.tmp', localFile);
        } catch {}
    }, 400);
}

// ------------------------------------------------------------------ sonata:// protocol

const TYPES = {
    '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
    '.wasm': 'application/wasm', '.ttf': 'font/ttf', '.png': 'image/png', '.svg': 'image/svg+xml', '.json': 'application/json',
    '.mp3': 'audio/mpeg', '.m4a': 'audio/mp4', '.aac': 'audio/aac', '.flac': 'audio/flac', '.ogg': 'audio/ogg', '.opus': 'audio/ogg',
    '.wav': 'audio/wav', '.jpg': 'image/jpeg',
};

async function serveFile(file) {
    const res = await net.fetch(pathToFileURL(file).toString());
    const type = TYPES[path.extname(file).toLowerCase()];
    if (!type) return res;
    const headers = new Headers(res.headers);
    headers.set('Content-Type', type);
    headers.set('Cache-Control', 'no-cache');
    return new Response(res.body, { status: res.status, headers });
}

function registerProtocol() {
    protocol.handle('sonata', async (req) => {
        const url = new URL(req.url);
        const parts = decodeURIComponent(url.pathname).split('/').filter(Boolean);
        try {
            if (url.host !== 'app') return new Response('not found', { status: 404 });
            // mirrored songs and covers, same origin as the page
            if (parts[0] === 'media' && parts[1] === 'song' && parts[2]) {
                const file = await sync.ensure(parts[2]);
                return await serveFile(file);
            }
            if (parts[0] === 'media' && parts[1] === 'art' && parts[2]) {
                if (!sync.hasArt(parts[2])) return new Response('', { status: 404 });
                return await serveFile(sync.artPath(parts[2]));
            }
            const file = path.normalize(path.join(SRC, ...parts));
            if (!file.startsWith(SRC + path.sep)) return new Response('no', { status: 403 });
            return await serveFile(file);
        } catch (e) {
            return new Response(String(e && e.message || e), { status: e && e.status || 500 });
        }
        return new Response('not found', { status: 404 });
    });
}

// ------------------------------------------------------------------ window

function icon(name) {
    const p = path.join(SRC, 'img', name);
    return fs.existsSync(p) ? nativeImage.createFromPath(p) : nativeImage.createEmpty();
}

function createWindow() {
    const b = local.bounds || {};
    win = new BrowserWindow({
        width: b.width || 1320,
        height: b.height || 860,
        x: b.x, y: b.y,
        minWidth: 980,
        minHeight: 640,
        backgroundColor: PAPER,
        title: 'ソN4TA!',
        icon: icon('icon.png'),
        show: false,
        titleBarStyle: 'hidden',
        titleBarOverlay: process.platform === 'darwin' ? undefined : { color: PAPER, symbolColor: INK, height: 38 },
        trafficLightPosition: { x: 16, y: 12 },
        webPreferences: {
            preload: path.join(__dirname, 'preload.js'),
            contextIsolation: true,
            sandbox: true,
            nodeIntegration: false,
            autoplayPolicy: 'no-user-gesture-required',
            backgroundThrottling: false,
            spellcheck: false,
        },
    });
    if (local.maximized) win.maximize();
    win.once('ready-to-show', () => win.show());
    win.loadURL('sonata://app/index.html');

    const remember = () => {
        if (!win || win.isDestroyed()) return;
        local.maximized = win.isMaximized();
        if (!local.maximized && !win.isMinimized()) local.bounds = win.getBounds();
        saveLocal();
    };
    win.on('resize', remember);
    win.on('move', remember);
    win.on('closed', () => { win = null; });

    // links open in the browser, never inside the app
    win.webContents.setWindowOpenHandler(({ url }) => {
        if (/^https?:/.test(url)) shell.openExternal(url);
        return { action: 'deny' };
    });
    win.webContents.on('will-navigate', (e, url) => { if (!url.startsWith('sonata://app/')) e.preventDefault(); });
    thumbar(false);
}

/** prev / play / next buttons on the Windows taskbar preview — the desktop's widget */
function thumbar(playing) {
    if (!win || process.platform !== 'win32') return;
    try {
        win.setThumbarButtons([
            { tooltip: 'Previous', icon: icon('tb-prev.png'), click: () => send('media-key', 'prev') },
            { tooltip: playing ? 'Pause' : 'Play', icon: icon(playing ? 'tb-pause.png' : 'tb-play.png'), click: () => send('media-key', 'toggle') },
            { tooltip: 'Next', icon: icon('tb-next.png'), click: () => send('media-key', 'next') },
        ]);
    } catch {}
}

function mediaKeys() {
    const keys = { MediaPlayPause: 'toggle', MediaNextTrack: 'next', MediaPreviousTrack: 'prev', MediaStop: 'pause' };
    for (const [accel, action] of Object.entries(keys)) {
        try { globalShortcut.register(accel, () => send('media-key', action)); } catch {}
    }
}

// ------------------------------------------------------------------ IPC

function wire() {
    ipcMain.handle('init', () => ({
        library: sync.library(),
        have: [...sync.haveSet()],
        status: sync.status(),
        local,
        platform: process.platform,
        version: app.getVersion(),
    }));
    ipcMain.handle('pair', async (_e, { host, port, code }) => {
        try { return { ok: true, ...(await sync.pair(host, port, code)) }; } catch (e) { return { ok: false, error: e.message || String(e) }; }
    });
    ipcMain.handle('have', () => [...sync.haveSet()]);
    ipcMain.handle('unpair', () => { sync.unpair(); return true; });
    ipcMain.handle('retry', () => { sync.retry(); sync.rescan(); return true; });
    ipcMain.handle('fav', (_e, { key, fav }) => { sync.setFav(key, fav); return true; });
    ipcMain.handle('played', (_e, key) => { sync.played(key); return true; });
    ipcMain.handle('local', (_e, patch) => { Object.assign(local, patch || {}); saveLocal(); return true; });
    ipcMain.handle('open-mirror', () => shell.openPath(sync.dir));
    ipcMain.on('playing', (_e, { playing, title }) => {
        thumbar(playing);
        if (win) win.setTitle(title ? `${title} — ソN4TA!` : 'ソN4TA!');
        // keep the machine from sleeping mid-song, like any music player
        if (playing && blocker == null) blocker = powerSaveBlocker.start('prevent-app-suspension');
        if (!playing && blocker != null) { powerSaveBlocker.stop(blocker); blocker = null; }
    });
    ipcMain.on('progress-bar', (_e, v) => { if (win) win.setProgressBar(v < 0 ? -1 : v, { mode: v < 0 ? 'none' : 'normal' }); });

    sync.on('library', (lib) => send('library', lib));
    sync.on('status', (st) => send('status', st));
    sync.on('progress', (p) => send('progress', p));
    sync.on('art', (a) => send('art', a));
    sync.on('song', (s) => send('song', s));
}

// ------------------------------------------------------------------ lifecycle

app.on('second-instance', () => {
    if (!win) return;
    if (win.isMinimized()) win.restore();
    win.focus();
});

app.whenReady().then(() => {
    Menu.setApplicationMenu(process.platform === 'darwin' ? Menu.buildFromTemplate([
        { role: 'appMenu' }, { role: 'editMenu' }, { role: 'windowMenu' },
    ]) : null);
    loadLocal();
    sync = new Sync(path.join(app.getPath('userData'), 'mirror'), vault);
    registerProtocol();
    wire();
    createWindow();
    mediaKeys();
    sync.start();
    app.on('activate', () => { if (!win) createWindow(); });
});

app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') app.quit();
});

app.on('will-quit', () => {
    globalShortcut.unregisterAll();
    if (sync) sync.stop();
    clearTimeout(saveTimer);
    try { fs.writeFileSync(localFile, JSON.stringify(local)); } catch {}
});
