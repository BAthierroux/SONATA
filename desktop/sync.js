// ソN4TA! desktop: keeps a local mirror of the phone's library.
// The phone is the source of truth. This finds it on the Wi-Fi (mDNS, or a typed address), pairs
// with a one-time code, downloads every song and cover into the app's data folder so the library
// plays offline, and holds a long poll open so new songs on the phone show up here within seconds.
'use strict';

const fs = require('fs');
const fsp = fs.promises;
const path = require('path');
const os = require('os');
const { EventEmitter } = require('events');
const { Readable, Transform } = require('stream');
const { pipeline } = require('stream/promises');

const DEFAULT_PORT = 47630;
const PARALLEL = 2;

const sleep = (ms, signal) => new Promise((resolve) => {
    const t = setTimeout(resolve, ms);
    if (signal) signal.addEventListener('abort', () => { clearTimeout(t); resolve(); }, { once: true });
});

class HttpError extends Error {
    constructor(status, message) { super(message || 'HTTP ' + status); this.status = status; }
}

function readJson(file, fallback) {
    try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch { return fallback; }
}

function writeJson(file, value) {
    const tmp = file + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(value));
    fs.renameSync(tmp, file);
}

const safeKey = (k) => String(k).replace(/[^0-9A-Za-z_-]/g, '_');

class Sync extends EventEmitter {
    /**
     * @param dir   folder for the mirror (userData/mirror)
     * @param vault {seal(str) -> str, open(str) -> str} to keep the token encrypted at rest
     */
    constructor(dir, vault) {
        super();
        this.dir = dir;
        this.vault = vault || { seal: (s) => s, open: (s) => s };
        this.songsDir = path.join(dir, 'songs');
        this.artDir = path.join(dir, 'art');
        fs.mkdirSync(this.songsDir, { recursive: true });
        fs.mkdirSync(this.artDir, { recursive: true });

        this.cfgFile = path.join(dir, 'link.json');
        this.libFile = path.join(dir, 'library.json');
        this.pendingFile = path.join(dir, 'pending.json');
        this.noArtFile = path.join(this.artDir, 'none.json');

        this.cfg = readJson(this.cfgFile, {});
        this.token = null;
        if (this.cfg.token) {
            try { this.token = this.vault.open(this.cfg.token); } catch { this.token = null; }
        }
        this.lib = readJson(this.libFile, null);
        this.pending = readJson(this.pendingFile, []);
        this.noArt = new Set(readJson(this.noArtFile, []));

        this.phones = new Map();
        this.state = this.token ? 'connecting' : 'unpaired';
        this.error = null;
        this.lastSync = this.cfg.lastSync || 0;

        this.queue = [];
        this.active = new Map();
        this.current = null;
        this.waiters = new Map();
        this.wake = new AbortController();
        this.loopRunning = false;
        this.stopped = false;
        this.haveCache = null;
    }

    // ------------------------------------------------------------------ public

    start() {
        this.discover();
        if (this.token) this.loop();
        this.emitStatus();
    }

    stop() {
        this.stopped = true;
        this.wake.abort();
        try { this.browser && this.browser.stop(); } catch {}
        try { this.bonjour && this.bonjour.destroy(); } catch {}
    }

    get paired() { return !!this.token; }

    library() { return this.lib; }

    status() {
        const songs = (this.lib && this.lib.songs) || [];
        const have = this.haveSet();
        let haveBytes = 0, totalBytes = 0, haveCount = 0;
        for (const s of songs) {
            totalBytes += s.size || 0;
            if (have.has(s.key)) { haveCount++; haveBytes += s.size || 0; }
        }
        return {
            paired: this.paired,
            state: this.state,
            error: this.error,
            phone: this.cfg.phone || null,
            host: this.cfg.host || null,
            port: this.cfg.port || null,
            lastSync: this.lastSync,
            mirror: { have: haveCount, total: songs.length, haveBytes, totalBytes, dir: this.dir },
            current: this.current,
            pending: this.pending.length,
            phones: [...this.phones.values()],
            computer: os.hostname(),
        };
    }

    /** pairs with the phone at host:port using the code shown on its screen */
    async pair(host, port, code) {
        host = String(host || '').trim().replace(/^https?:\/\//, '').replace(/\/.*$/, '');
        if (/:\d+$/.test(host)) { port = Number(host.split(':').pop()); host = host.replace(/:\d+$/, ''); }
        port = Number(port) || DEFAULT_PORT;
        if (!host) throw new Error('Type the address shown on the phone');
        const base = `http://${host}:${port}`;
        let hello;
        try {
            hello = await this.json(base + '/api/hello', { auth: false, timeout: 5000 });
        } catch (e) {
            throw new Error(`Can't reach ${host}:${port}. Is the phone on the same Wi-Fi with DESKTOP LINK on?`);
        }
        if (!hello || hello.app !== 'sonata') throw new Error('That address is not a ソN4TA! phone');
        const res = await this.json(base + '/api/pair', {
            auth: false, method: 'POST', timeout: 10000,
            body: { code: String(code || '').replace(/\D/g, ''), name: os.hostname() },
        }).catch((e) => {
            if (e.status === 403) throw new Error('Pairing is closed. On the phone: SYSTEM › DESKTOP LINK › PAIR A COMPUTER');
            if (e.status === 401) throw new Error('Wrong code. Check the six digits on the phone');
            throw e;
        });
        // a different phone than before: start the mirror from scratch
        if (this.cfg.serverId && this.cfg.serverId !== res.serverId) await this.wipe();
        this.token = res.token;
        this.cfg = {
            host, port, serverId: res.serverId, phone: res.phone, deviceId: res.deviceId,
            token: this.vault.seal(res.token), pairedAt: Date.now(), lastSync: this.lastSync,
        };
        this.saveCfg();
        this.state = 'connecting';
        this.error = null;
        this.emitStatus();
        this.loop();
        this.kick();
        return { phone: res.phone };
    }

    /** forgets the phone (the mirror stays until another phone is paired) */
    unpair() {
        this.token = null;
        this.cfg = { serverId: this.cfg.serverId, phone: this.cfg.phone, lastSync: this.lastSync };
        this.saveCfg();
        this.state = 'unpaired';
        this.error = null;
        this.queue = [];
        this.kick();
        this.emitStatus();
    }

    retry() { this.kick(); }

    songPath(key) {
        const s = this.song(key);
        return s ? path.join(this.songsDir, safeKey(key) + '.' + (s.ext || 'mp3')) : null;
    }

    artPath(key) {
        const s = this.song(key);
        if (!s) return null;
        return path.join(this.artDir, `${safeKey(key)}-${s.coverRev || 0}.jpg`);
    }

    hasArt(key) {
        const p = this.artPath(key);
        return !!p && fs.existsSync(p);
    }

    /** resolves with the local file of a song, downloading it first (ahead of the queue) if needed */
    async ensure(key) {
        const file = this.songPath(key);
        if (!file) throw new HttpError(404, 'not in the library');
        if (this.haveSet().has(key)) return file;
        if (this.state !== 'online') throw new HttpError(503, 'phone offline');
        this.queue = this.queue.filter((q) => !(q.kind === 'song' && q.key === key));
        if (!this.active.has('song:' + key)) this.run({ kind: 'song', key });
        return new Promise((resolve, reject) => {
            const list = this.waiters.get(key) || [];
            list.push({ resolve: () => resolve(file), reject });
            this.waiters.set(key, list);
        });
    }

    setFav(key, fav) {
        const s = this.song(key);
        if (!s) return;
        s.fav = !!fav;
        this.pending = this.pending.filter((p) => !(p.op === 'fav' && p.key === key));
        this.pending.push({ op: 'fav', key, fav: !!fav });
        this.savePending();
        this.saveLib();
        this.emit('library', this.lib);
        this.flush().catch(() => {});
    }

    played(key) {
        const s = this.song(key);
        if (!s) return;
        s.plays = (s.plays || 0) + 1;
        s.lastPlayed = Date.now();
        this.pending.push({ op: 'played', key, at: Date.now() });
        this.savePending();
        this.saveLib();
        this.emit('library', this.lib);
        this.flush().catch(() => {});
    }

    // ------------------------------------------------------------------ discovery

    discover() {
        if (this.bonjour) return;
        try {
            const { Bonjour } = require('bonjour-service');
            this.bonjour = new Bonjour();
            this.browser = this.bonjour.find({ type: 'sonata', protocol: 'tcp' });
            this.browser.on('up', (svc) => this.found(svc));
            this.browser.on('down', (svc) => {
                const id = (svc.txt && svc.txt.id) || svc.name;
                if (this.phones.delete(id)) this.emitStatus();
            });
            this.requery = setInterval(() => { try { this.browser.update(); } catch {} }, 20000);
            this.requery.unref && this.requery.unref();
        } catch (e) {
            this.bonjour = null;
        }
    }

    rescan() {
        try { this.browser && this.browser.update(); } catch {}
    }

    found(svc) {
        const v4 = (svc.addresses || []).filter((a) => /^\d+\.\d+\.\d+\.\d+$/.test(a) && !a.startsWith('169.254.'));
        const host = v4[0] || (svc.referer && svc.referer.address);
        if (!host) return;
        const id = (svc.txt && svc.txt.id) || svc.name;
        const name = String(svc.name || 'Phone').replace(/^SONATA\s*/, '') || 'Phone';
        this.phones.set(id, { id, name, host, port: svc.port || DEFAULT_PORT, paired: id === this.cfg.serverId });
        // the paired phone came back on another address (DHCP): follow it
        if (this.token && id === this.cfg.serverId && (this.cfg.host !== host || this.cfg.port !== svc.port)) {
            this.cfg.host = host;
            this.cfg.port = svc.port || DEFAULT_PORT;
            this.saveCfg();
            if (this.state !== 'online') this.kick();
        }
        this.emitStatus();
    }

    // ------------------------------------------------------------------ the sync loop

    kick() {
        const old = this.wake;
        this.wake = new AbortController();
        old.abort();
    }

    async loop() {
        if (this.loopRunning) return;
        this.loopRunning = true;
        let backoff = 1500;
        try {
            while (this.token && !this.stopped) {
                const signal = this.wake.signal;
                try {
                    if (!this.cfg.host) throw new Error('Looking for the phone…');
                    await this.flush();
                    let lib = await this.json(this.base() + '/api/library', { timeout: 30000 });
                    if (lib.serverId && this.cfg.serverId && lib.serverId !== this.cfg.serverId) {
                        throw new Error('A different phone answered at this address');
                    }
                    this.apply(lib);
                    this.setState('online');
                    backoff = 1500;
                    while (this.token && !this.stopped && !signal.aborted) {
                        const r = await this.json(this.base() + '/api/changes?rev=' + encodeURIComponent(this.lib.rev || ''), { timeout: 35000, signal });
                        await this.flush();
                        if (r.rev !== this.lib.rev) {
                            lib = await this.json(this.base() + '/api/library', { timeout: 30000 });
                            this.apply(lib);
                        }
                        this.lastSync = Date.now();
                        this.cfg.lastSync = this.lastSync;
                    }
                } catch (e) {
                    if (this.stopped || !this.token) break;
                    if (e.status === 401) {
                        // the phone forgot this computer
                        this.token = null;
                        this.cfg.token = undefined;
                        this.saveCfg();
                        this.state = 'unpaired';
                        this.error = 'The phone no longer knows this computer. Pair again.';
                        this.emitStatus();
                        break;
                    }
                    if (signal.aborted) continue;
                    this.setState('offline', e.name === 'TimeoutError' || e.name === 'AbortError' ? 'The phone did not answer' : (e.message || String(e)));
                    this.rescan();
                    await sleep(backoff, this.wake.signal);
                    backoff = Math.min(backoff * 2, 20000);
                }
            }
        } finally {
            this.loopRunning = false;
        }
    }

    setState(state, error = null) {
        const changed = this.state !== state || this.error !== error;
        this.state = state;
        this.error = error;
        if (state !== 'online') {
            for (const [, list] of this.waiters) list.forEach((w) => w.reject(new HttpError(503, 'phone offline')));
            this.waiters.clear();
        } else {
            this.pump();
        }
        if (changed) this.emitStatus();
    }

    /** takes a fresh library from the phone */
    apply(lib) {
        // keep what this computer changed but hasn't told the phone yet
        const favs = new Map(this.pending.filter((p) => p.op === 'fav').map((p) => [p.key, p.fav]));
        for (const s of lib.songs) if (favs.has(s.key)) s.fav = favs.get(s.key);
        const same = this.lib && this.lib.rev === lib.rev;
        this.lib = lib;
        this.index = null;
        this.haveCache = null;
        this.lastSync = Date.now();
        this.cfg.lastSync = this.lastSync;
        if (lib.phone && lib.phone !== this.cfg.phone) { this.cfg.phone = lib.phone; this.saveCfg(); }
        if (!same) {
            this.saveLib();
            this.emit('library', lib);
            this.cleanup().catch(() => {});
        }
        this.schedule();
        this.emitStatus();
    }

    // ------------------------------------------------------------------ mirror

    song(key) {
        if (!this.lib) return null;
        if (!this.index) this.index = new Map(this.lib.songs.map((s) => [s.key, s]));
        return this.index.get(key) || null;
    }

    haveSet() {
        if (this.haveCache) return this.haveCache;
        const set = new Set();
        if (this.lib) {
            let names;
            try { names = new Set(fs.readdirSync(this.songsDir)); } catch { names = new Set(); }
            for (const s of this.lib.songs) {
                if (names.has(safeKey(s.key) + '.' + (s.ext || 'mp3'))) set.add(s.key);
            }
        }
        this.haveCache = set;
        return set;
    }

    schedule() {
        if (!this.lib) return;
        const have = this.haveSet();
        const queued = new Set(this.queue.map((q) => q.kind + ':' + q.key));
        const add = (item) => {
            const id = item.kind + ':' + item.key;
            if (!queued.has(id) && !this.active.has(id)) { this.queue.push(item); queued.add(id); }
        };
        // covers first (small, and the library looks right straight away), then songs, newest first
        for (const s of this.lib.songs) {
            const tag = `${s.key}-${s.coverRev || 0}`;
            if (!this.noArt.has(tag) && !this.hasArt(s.key)) add({ kind: 'art', key: s.key });
        }
        const songs = this.lib.songs.filter((s) => !have.has(s.key)).sort((a, b) => (b.added || 0) - (a.added || 0));
        for (const s of songs) add({ kind: 'song', key: s.key });
        this.pump();
    }

    pump() {
        if (this.state !== 'online') return;
        while (this.active.size < PARALLEL && this.queue.length) {
            this.run(this.queue.shift());
        }
    }

    async run(item) {
        const id = item.kind + ':' + item.key;
        if (this.active.has(id)) return;
        this.active.set(id, item);
        try {
            if (item.kind === 'art') await this.fetchArt(item.key);
            else await this.fetchSong(item.key);
        } catch (e) {
            if (item.kind === 'song') {
                const list = this.waiters.get(item.key);
                if (list) { list.forEach((w) => w.reject(e)); this.waiters.delete(item.key); }
            }
        } finally {
            this.active.delete(id);
            this.pump();
        }
    }

    async fetchArt(key) {
        const s = this.song(key);
        if (!s) return;
        const tag = `${s.key}-${s.coverRev || 0}`;
        const res = await this.request(this.base() + '/api/art/' + encodeURIComponent(key) + '?s=600', { timeout: 20000 });
        if (res.status === 404) {
            this.noArt.add(tag);
            this.saveNoArt();
            return;
        }
        if (!res.ok) throw new HttpError(res.status);
        const buf = Buffer.from(await res.arrayBuffer());
        const file = this.artPath(key);
        await fsp.writeFile(file + '.part', buf);
        await fsp.rename(file + '.part', file);
        this.emit('art', { key, rev: s.coverRev || 0 });
    }

    async fetchSong(key) {
        const s = this.song(key);
        if (!s) return;
        const file = this.songPath(key);
        const part = file + '.part';
        let from = 0;
        try { from = (await fsp.stat(part)).size; } catch {}
        if (from >= s.size) from = 0;
        const headers = from > 0 ? { Range: `bytes=${from}-` } : {};
        const res = await this.request(this.base() + '/api/song/' + encodeURIComponent(key), { headers, timeout: 0 });
        if (!res.ok) throw new HttpError(res.status);
        const append = res.status === 206 && from > 0;
        if (!append) from = 0;
        const prog = { key, title: s.title, artist: s.artist, received: from, size: s.size };
        this.current = prog;
        let lastEmit = 0;
        const meter = new Transform({
            transform: (chunk, _enc, cb) => {
                prog.received += chunk.length;
                const now = Date.now();
                if (now - lastEmit > 400) { lastEmit = now; this.current = prog; this.emit('progress', prog); }
                cb(null, chunk);
            },
        });
        try {
            await pipeline(Readable.fromWeb(res.body), meter, fs.createWriteStream(part, { flags: append ? 'a' : 'w' }));
        } finally {
            if (this.current === prog) this.current = null;
        }
        const size = (await fsp.stat(part)).size;
        if (s.size && size !== s.size) {
            await fsp.rm(part, { force: true });
            throw new Error(`download of ${s.title} was cut short`);
        }
        await fsp.rename(part, file);
        if (this.haveCache) this.haveCache.add(key);
        const list = this.waiters.get(key);
        if (list) { list.forEach((w) => w.resolve()); this.waiters.delete(key); }
        this.emit('song', { key });
        this.emitStatus();
    }

    /** removes songs and covers the phone no longer lists (deleted or hidden there) */
    async cleanup() {
        if (!this.lib) return;
        const keepSongs = new Set(this.lib.songs.map((s) => safeKey(s.key) + '.' + (s.ext || 'mp3')));
        const keepArt = new Set(this.lib.songs.map((s) => `${safeKey(s.key)}-${s.coverRev || 0}.jpg`));
        for (const name of await fsp.readdir(this.songsDir)) {
            if (name.endsWith('.part')) {
                if (!keepSongs.has(name.slice(0, -5))) await fsp.rm(path.join(this.songsDir, name), { force: true });
                continue;
            }
            if (!keepSongs.has(name)) await fsp.rm(path.join(this.songsDir, name), { force: true });
        }
        for (const name of await fsp.readdir(this.artDir)) {
            if (name === 'none.json' || name.endsWith('.tmp')) continue;
            if (!keepArt.has(name)) await fsp.rm(path.join(this.artDir, name), { force: true });
        }
        this.haveCache = null;
    }

    async wipe() {
        for (const d of [this.songsDir, this.artDir]) {
            for (const name of await fsp.readdir(d)) await fsp.rm(path.join(d, name), { force: true });
        }
        this.noArt.clear();
        this.lib = null;
        this.index = null;
        this.haveCache = null;
        this.pending = [];
        this.savePending();
        try { fs.rmSync(this.libFile, { force: true }); } catch {}
        this.emit('library', null);
    }

    /** sends favourites and plays made here to the phone */
    async flush() {
        if (this.flushing || !this.token || !this.cfg.host || !this.pending.length) return;
        this.flushing = true;
        try {
            while (this.pending.length) {
                const p = this.pending[0];
                try {
                    if (p.op === 'fav') await this.json(this.base() + '/api/fav', { method: 'POST', body: { key: p.key, fav: p.fav }, timeout: 8000 });
                    else if (p.op === 'played') await this.json(this.base() + '/api/played', { method: 'POST', body: { key: p.key }, timeout: 8000 });
                } catch (e) {
                    if (e.status !== 404 && e.status !== 400) throw e; // keep it for later
                }
                this.pending.shift();
                this.savePending();
            }
        } finally {
            this.flushing = false;
        }
    }

    // ------------------------------------------------------------------ plumbing

    base() { return `http://${this.cfg.host}:${this.cfg.port || DEFAULT_PORT}`; }

    async request(url, { method = 'GET', headers = {}, body, auth = true, timeout = 15000, signal } = {}) {
        const h = { ...headers };
        if (auth && this.token) h.Authorization = 'Bearer ' + this.token;
        if (body !== undefined) h['Content-Type'] = 'application/json';
        const signals = [];
        if (timeout) signals.push(AbortSignal.timeout(timeout));
        if (signal) signals.push(signal);
        return fetch(url, {
            method, headers: h,
            body: body === undefined ? undefined : JSON.stringify(body),
            signal: signals.length ? AbortSignal.any(signals) : undefined,
        });
    }

    async json(url, opts = {}) {
        const res = await this.request(url, opts);
        const text = await res.text();
        let data = null;
        try { data = text ? JSON.parse(text) : null; } catch { data = null; }
        if (!res.ok) throw new HttpError(res.status, (data && data.error) || text || 'HTTP ' + res.status);
        return data;
    }

    saveCfg() { try { writeJson(this.cfgFile, this.cfg); } catch {} }
    saveLib() { if (this.lib) try { writeJson(this.libFile, this.lib); } catch {} }
    savePending() { try { writeJson(this.pendingFile, this.pending); } catch {} }
    saveNoArt() { try { writeJson(this.noArtFile, [...this.noArt]); } catch {} }

    emitStatus() {
        clearTimeout(this.statusTimer);
        this.statusTimer = setTimeout(() => this.emit('status', this.status()), 30);
    }
}

module.exports = { Sync, DEFAULT_PORT };
