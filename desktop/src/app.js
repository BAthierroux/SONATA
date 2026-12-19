// ソN4TA! desktop — the page.
import { Player } from './player.js';
import { TABS, DEFAULT_FX, EQ_BANDS, normalize, isNeutral, speedOf, hz } from './fx.js';
import { live, onFrame, startLive, attachAnalyser, rgbCss } from './live.js';
import { Backdrop } from './scenes.js';

const api = window.sonata;
const player = new Player();
const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

// ------------------------------------------------------------------ tiny DOM helpers

function h(tag, props, ...kids) {
    const el = document.createElement(tag);
    if (props) {
        for (const [k, v] of Object.entries(props)) {
            if (v == null || v === false) continue;
            if (k === 'class') el.className = v;
            else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
            else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2).toLowerCase(), v);
            else if (k === 'dataset') Object.assign(el.dataset, v);
            else if (k === 'value') el.value = v;
            else if (k === 'html') el.innerHTML = v;
            else el.setAttribute(k, v === true ? '' : v);
        }
    }
    for (const kid of kids.flat(Infinity)) {
        if (kid == null || kid === false) continue;
        el.append(kid instanceof Node ? kid : document.createTextNode(String(kid)));
    }
    return el;
}

const ICONS = {
    play: '<path d="M7 4.5 20 12 7 19.5z" fill="currentColor" stroke="none"/>',
    pause: '<path d="M6 4.5h4.5v15H6zM13.5 4.5H18v15h-4.5z" fill="currentColor" stroke="none"/>',
    next: '<path d="M5 5l10 7-10 7z" fill="currentColor" stroke="none"/><path d="M17.5 5v14" stroke-width="3"/>',
    prev: '<path d="M19 5 9 12l10 7z" fill="currentColor" stroke="none"/><path d="M6.5 5v14" stroke-width="3"/>',
    shuffle: '<path d="M3 7h4l10 10h4M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3M18 14l3 3-3 3"/>',
    smart: '<path d="M3 7h4l10 10h4M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3M18 14l3 3-3 3"/><path d="M10 3h4v4h-4z" fill="currentColor" stroke="none"/>',
    random: '<path d="M4 4h16v16H4z"/><path d="M7.5 7.5h3v3h-3zM13.5 13.5h3v3h-3zM13.5 7.5h3v3h-3zM7.5 13.5h3v3h-3z" fill="currentColor" stroke="none"/>',
    repeat: '<path d="M4 11V7h14M15 4l3 3-3 3M20 13v4H6M9 20l-3-3 3-3"/>',
    repeat1: '<path d="M4 11V7h14M15 4l3 3-3 3M20 13v4H6M9 20l-3-3 3-3"/><path d="M11 10h2v5" stroke-width="2"/>',
    heart: '<path d="M12 20 4 12a4.6 4.6 0 0 1 8-5 4.6 4.6 0 0 1 8 5z"/>',
    heartOn: '<path d="M12 20 4 12a4.6 4.6 0 0 1 8-5 4.6 4.6 0 0 1 8 5z" fill="currentColor"/>',
    search: '<path d="M10.5 4a6.5 6.5 0 1 1 0 13 6.5 6.5 0 0 1 0-13zM15.5 15.5 21 21"/>',
    vol: '<path d="M4 9h4l5-4v14l-5-4H4z" fill="currentColor" stroke="none"/><path d="M16 9c1.5 1.5 1.5 4.5 0 6M18.5 6.5c3 3 3 8 0 11"/>',
    mute: '<path d="M4 9h4l5-4v14l-5-4H4z" fill="currentColor" stroke="none"/><path d="M16 9l5 6M21 9l-5 6"/>',
    fx: '<path d="M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12M20 18h0"/><path d="M14 3.5v5M8 9.5v5M16 15.5v5" stroke-width="2.6"/>',
    close: '<path d="M5 5l14 14M19 5 5 19"/>',
    phone: '<path d="M7 2.5h10v19H7z"/><path d="M10.5 18.5h3"/>',
    folder: '<path d="M3 6h7l2 2h9v11H3z"/>',
    plus: '<path d="M12 4v16M4 12h16"/>',
    expand: '<path d="M4 10V4h6M20 14v6h-6M4 4l6 6M20 20l-6-6"/>',
};

function icon(name) {
    const t = document.createElement('template');
    t.innerHTML = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="square">${ICONS[name] || ''}</svg>`;
    return t.content.firstChild;
}

// ------------------------------------------------------------------ formatting

const pad3 = (n) => String(n).padStart(3, '0');
function fmtTime(sec) {
    sec = Math.max(0, Math.floor(sec || 0));
    const hh = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
    return hh ? `${hh}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
}
function fmtTotal(ms) {
    const sec = Math.round((ms || 0) / 1000);
    const d = Math.floor(sec / 86400), hh = Math.floor((sec % 86400) / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
    if (d) return `${d}D ${hh}H`;
    if (hh) return `${hh}H ${String(m).padStart(2, '0')}M`;
    return `${m}M ${String(s).padStart(2, '0')}S`;
}
function fmtBytes(b) {
    if (b >= 1e9) return (b / 1e9).toFixed(2) + ' GB';
    if (b >= 1e6) return (b / 1e6).toFixed(1) + ' MB';
    return Math.round(b / 1e3) + ' KB';
}
function ago(ms) {
    if (!ms) return 'never';
    const s = Math.round((Date.now() - ms) / 1000);
    if (s < 10) return 'just now';
    if (s < 60) return s + ' s ago';
    if (s < 3600) return Math.round(s / 60) + ' min ago';
    if (s < 86400) return Math.round(s / 3600) + ' h ago';
    return new Date(ms).toLocaleDateString();
}
const total = (songs) => songs.reduce((t, s) => t + (s.durationMs || 0), 0);
const artistOf = (s) => s.artist && s.artist !== '<unknown>' ? s.artist : 'Unknown artist';
const albumOf = (s) => s.album && s.album !== '<unknown>' ? s.album : 'Unknown album';
const addedMs = (s) => (s.added && s.added < 1e12 ? s.added * 1000 : s.added || 0);
const initial = (t) => (String(t || '?').trim().match(/[\p{L}\p{N}]/u) || ['?'])[0].toUpperCase();

// ------------------------------------------------------------------ state

const S = {
    lib: null,
    songs: [],
    byKey: new Map(),
    have: new Set(),
    status: null,
    local: {},
    view: { name: 'library' },
    back: [],
    sort: { by: 'title', dir: 1 },
    search: '',
    sel: null,
    queue: [], original: [], qi: -1, label: '',
    shuffle: 'off', repeat: 'off',
    fx: normalize({}), buildId: null, builds: [],
    fxTab: 'tempo',
    artMiss: new Set(),
    pairHost: '',
    errors: 0,
};

let backdrop = null;
const saveLocal = debounce((patch) => api.saveLocal(patch), 300);
function debounce(fn, ms) {
    let t = null, pending = {};
    return (patch) => { Object.assign(pending, patch); clearTimeout(t); t = setTimeout(() => { const p = pending; pending = {}; fn(p); }, ms); };
}
function persist(patch) { Object.assign(S.local, patch); saveLocal(patch); }

// ------------------------------------------------------------------ library

function setLibrary(lib) {
    S.lib = lib;
    S.songs = lib ? lib.songs.slice() : [];
    S.byKey = new Map(S.songs.map((s) => [s.key, s]));
    if (lib && lib.look) Object.assign(live.look, lib.look);
    // the queue keeps only songs that still exist
    if (S.queue.length) {
        const cur = S.queue[S.qi];
        S.queue = S.queue.filter((k) => S.byKey.has(k));
        S.original = S.original.filter((k) => S.byKey.has(k));
        S.qi = Math.max(0, S.queue.indexOf(cur));
    }
    S.builds = buildList();
}

function buildList() {
    const phone = ((S.lib && S.lib.builds) || []).map((b) => ({ ...b, source: 'phone' }));
    const mine = (S.local.builds || []).map((b) => ({ ...b, source: 'desktop' }));
    return [...phone, ...mine];
}
const buildById = (id) => S.builds.find((b) => b.id === id) || null;

function sorted(songs) {
    const { by, dir } = S.sort;
    const cmpStr = (a, b) => a.localeCompare(b, undefined, { sensitivity: 'base', numeric: true });
    const f = {
        title: (a, b) => cmpStr(a.title, b.title),
        artist: (a, b) => cmpStr(artistOf(a), artistOf(b)) || cmpStr(albumOf(a), albumOf(b)) || (a.track - b.track),
        album: (a, b) => cmpStr(albumOf(a), albumOf(b)) || (a.track - b.track),
        added: (a, b) => addedMs(b) - addedMs(a),
        plays: (a, b) => (b.plays || 0) - (a.plays || 0),
        time: (a, b) => (a.durationMs || 0) - (b.durationMs || 0),
    }[by] || (() => 0);
    return songs.slice().sort((a, b) => f(a, b) * dir);
}

function filtered(songs) {
    const q = S.search.trim().toLowerCase();
    if (!q) return songs;
    return songs.filter((s) => (s.title + ' ' + s.artist + ' ' + s.album).toLowerCase().includes(q));
}

function groups(kind) {
    const m = new Map();
    for (const s of S.songs) {
        const name = kind === 'album' ? albumOf(s) : artistOf(s);
        if (!m.has(name)) m.set(name, []);
        m.get(name).push(s);
    }
    return [...m.entries()].map(([name, songs]) => ({ name, songs: songs.sort((a, b) => (a.track || 0) - (b.track || 0) || a.title.localeCompare(b.title)) }))
        .sort((a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base' }));
}

// ------------------------------------------------------------------ shuffles (as on the phone)

function randomOrder(keys) {
    const a = keys.slice();
    for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; }
    return a;
}

/** weighted shuffle: songs played less come up more; songs heard in the last hours are damped */
function smartOrder(keys, bias = 1.4) {
    const now = Date.now();
    return keys.map((k) => {
        const s = S.byKey.get(k) || {};
        let w = 1 / Math.pow(1 + (s.plays || 0), bias);
        const since = now - (s.lastPlayed || 0);
        if (s.lastPlayed > 0 && since < 6 * 3600e3) w *= 0.35 + 0.65 * (since / (6 * 3600e3));
        const u = Math.max(1e-12, Math.random());
        return [k, Math.log(u) / Math.max(1e-9, w)];
    }).sort((a, b) => b[1] - a[1]).map((x) => x[0]);
}
const order = (keys) => (S.shuffle === 'smart' ? smartOrder(keys) : randomOrder(keys));

// ------------------------------------------------------------------ playback

const current = () => S.byKey.get(S.queue[S.qi]) || null;
let listened = 0, counted = false, lastPos = 0;

function effectiveFx(song) {
    if (song && song.pin && S.ignorePin !== song.key) {
        const b = buildById(song.pin);
        if (b) return { fx: normalize(b.fx), pinned: b };
    }
    return { fx: S.fx, pinned: null };
}

function applyFx() {
    const { fx } = effectiveFx(current());
    player.setFx(fx);
    updateBuildChip();
}

async function start(key, play = true, at = 0) {
    const song = S.byKey.get(key);
    if (!song) return;
    listened = 0; counted = false; lastPos = at;
    applyFxFor(song);
    updatePlayer();
    markPlaying();
    const ok = await player.load(song, { play, at });
    if (ok) {
        S.errors = 0;
        const nx = S.byKey.get(S.queue[S.qi + 1]);
        if (nx && S.have.has(nx.key)) player.preload(nx);
    }
    saveQueue();
}

function applyFxFor(song) {
    const { fx } = effectiveFx(song);
    player.setFx(fx);
    updateBuildChip();
}

function playList(list, index, label) {
    if (!list.length) return;
    const keys = list.map((s) => s.key);
    S.label = label;
    S.original = keys;
    if (S.shuffle !== 'off') {
        const first = keys[index];
        S.queue = [first, ...order(keys.filter((_, i) => i !== index))];
        S.qi = 0;
    } else {
        S.queue = keys.slice();
        S.qi = index;
    }
    start(S.queue[S.qi]);
}

function shufflePlay(list, mode, label) {
    if (!list.length) return;
    S.shuffle = mode;
    persist({ shuffle: mode });
    S.label = label;
    S.original = list.map((s) => s.key);
    S.queue = order(S.original);
    S.qi = 0;
    start(S.queue[0]);
    burstWipe(mode === 'smart' ? 'SMART SHUFFLE' : 'RANDOM', mode === 'smart' ? 'LEAST PLAYED FIRST' : S.original.length + ' SONGS');
}

function next(auto = false) {
    if (!S.queue.length) return;
    if (auto && S.repeat === 'one') { player.seek(0); player.play(); return; }
    if (S.qi + 1 < S.queue.length) { S.qi++; start(S.queue[S.qi]); return; }
    if (S.shuffle !== 'off') S.queue = order(S.original);
    S.qi = 0;
    // the end of the queue: carry on with repeat, otherwise stop on the first song
    start(S.queue[0], !auto || S.repeat === 'all');
}

function prev() {
    if (player.position > 3 || S.qi <= 0) { player.seek(0); return; }
    S.qi--;
    start(S.queue[S.qi]);
}

function toggle() {
    if (!current()) {
        const list = viewSongs();
        if (list.length) shufflePlay(list, 'smart', 'LIBRARY');
        return;
    }
    if (player.playing) player.pause(); else player.play();
}

function playNext(song) {
    if (!current()) { playList([song], 0, 'QUEUE'); return; }
    S.queue.splice(S.qi + 1, 0, song.key);
    toast('PLAYS NEXT', song.title);
}
function addToQueue(song) {
    if (!current()) { playList([song], 0, 'QUEUE'); return; }
    S.queue.push(song.key);
    toast('ADDED TO QUEUE', song.title);
}

function cycleShuffle() {
    const nextMode = { off: 'random', random: 'smart', smart: 'off' }[S.shuffle];
    S.shuffle = nextMode;
    persist({ shuffle: nextMode });
    const cur = S.queue[S.qi];
    if (cur) {
        if (nextMode === 'off') {
            S.queue = S.original.slice();
            S.qi = Math.max(0, S.queue.indexOf(cur));
        } else {
            S.queue = [cur, ...order(S.original.filter((k) => k !== cur))];
            S.qi = 0;
        }
    }
    updatePlayer();
    const label = { off: 'SHUFFLE OFF', random: 'RANDOM', smart: 'SMART SHUFFLE' }[nextMode];
    toast(label, nextMode === 'smart' ? 'songs you play less come up more' : nextMode === 'random' ? 'every song, equal odds' : 'in order');
    scramble($('.tbtn.shuf .mini'), { off: '', random: 'RND', smart: 'SMART' }[nextMode]);
}

function cycleRepeat() {
    S.repeat = { off: 'all', all: 'one', one: 'off' }[S.repeat];
    persist({ repeat: S.repeat });
    updatePlayer();
}

function saveQueue() {
    persist({ queue: S.queue, original: S.original, qi: S.qi, label: S.label, pos: player.position });
}

function toggleFav(song, el) {
    const fav = !song.fav;
    song.fav = fav;
    api.fav(song.key, fav);
    if (el) burstHearts(el, fav);
    toast(fav ? 'SAVED · FAVOURITE' : 'REMOVED · FAVOURITE', song.title);
    $$(`.heart[data-key="${CSS.escape(song.key)}"]`).forEach((b) => setHeart(b, fav));
    renderSidebar();
}

function setHeart(btn, on) {
    btn.classList.toggle('on', on);
    btn.replaceChildren(icon(on ? 'heartOn' : 'heart'));
}

// ------------------------------------------------------------------ FX

function setFx(patch, { silent = false } = {}) {
    S.fx = normalize({ ...S.fx, ...patch });
    const cur = current();
    if (cur && cur.pin) S.ignorePin = cur.key; // editing takes over from the pinned build for this song
    applyFx();
    persist({ fx: S.fx, buildId: S.buildId });
    if (!silent) refreshFxPanel();
}

function loadBuild(b) {
    S.fx = normalize(b.fx);
    S.buildId = b.id;
    const cur = current();
    if (cur && cur.pin) S.ignorePin = cur.key;
    applyFx();
    persist({ fx: S.fx, buildId: S.buildId });
    burstWipe(b.name, b.source === 'phone' ? 'BUILD FROM THE PHONE' : 'DESKTOP BUILD');
    if (S.view.name === 'fx') renderView();
}

function buildModified() {
    const b = buildById(S.buildId);
    if (!b) return false;
    const a = normalize(b.fx), f = S.fx;
    return Object.keys(DEFAULT_FX).some((k) => JSON.stringify(a[k]) !== JSON.stringify(f[k]));
}

function buildLabel() {
    const { pinned } = effectiveFx(current());
    if (pinned) return { text: 'PINNED · ' + pinned.name.toUpperCase(), active: true };
    if (S.fx.bypass) return { text: 'BYPASS · ORIGINAL', active: false };
    const b = buildById(S.buildId);
    if (b) return { text: b.name.toUpperCase() + (buildModified() ? ' *' : ''), active: !isNeutral(S.fx) };
    return { text: isNeutral(S.fx) ? 'NO FX' : 'CUSTOM FX', active: !isNeutral(S.fx) };
}

// ------------------------------------------------------------------ navigation

const SCENE_FOR = { library: 'solar', favs: 'redacted', albums: 'schematic', album: 'schematic', artists: 'schematic', artist: 'schematic', list: 'schematic', fx: 'signal', phone: 'thermal', now: 'stage' };

function go(name, extra = {}, { push = true } = {}) {
    if (push && S.view.name !== name) S.back.push(S.view);
    S.view = { name, ...extra };
    S.sel = null;
    persist({ view: S.view.name === 'now' ? S.back[S.back.length - 1] || { name: 'library' } : S.view });
    renderSidebar();
    renderView();
    if (backdrop) backdrop.show(SCENE_FOR[name] || 'solar');
    $('#view').scrollTop = 0;
}

function back() {
    const v = S.back.pop();
    if (v) go(v.name, v, { push: false }); else go('library', {}, { push: false });
}

function viewSongs() {
    const v = S.view;
    switch (v.name) {
        case 'favs': return sorted(S.songs.filter((s) => s.fav));
        case 'album': return (groups('album').find((g) => g.name === v.id) || { songs: [] }).songs;
        case 'artist': return sorted((groups('artist').find((g) => g.name === v.id) || { songs: [] }).songs);
        case 'list': {
            const l = ((S.lib && S.lib.playlists) || []).find((p) => p.id === v.id);
            return l ? l.keys.map((k) => S.byKey.get(k)).filter(Boolean) : [];
        }
        default: return sorted(S.songs);
    }
}

// ------------------------------------------------------------------ art

function thumb(song, extra = '') {
    const el = h('div', { class: 'thumb ' + extra, dataset: { key: song ? song.key : '' } });
    fillThumb(el, song);
    return el;
}

function fillThumb(el, song) {
    el.replaceChildren();
    if (!song) { el.append(h('span', { class: 'ini' }, 'ソ')); return; }
    const tag = song.key + '-' + (song.coverRev || 0);
    if (!S.artMiss.has(tag)) {
        const img = h('img', { src: `media/art/${encodeURIComponent(song.key)}?r=${song.coverRev || 0}`, alt: '', draggable: 'false', loading: 'lazy' });
        img.onerror = () => { S.artMiss.add(tag); img.replaceWith(h('span', { class: 'ini' }, initial(song.title))); };
        el.append(img);
    } else {
        el.append(h('span', { class: 'ini' }, initial(song.title)));
    }
}

// ------------------------------------------------------------------ sidebar

function renderSidebar() {
    const side = $('#sidebar');
    const lists = (S.lib && S.lib.playlists) || [];
    const favs = S.songs.filter((s) => s.fav).length;
    const v = S.view;
    const item = (n, label, name, count) => h('button', {
        class: 'nav-item' + (v.name === name || (name === 'albums' && v.name === 'album') || (name === 'artists' && v.name === 'artist') ? ' on' : ''),
        onclick: () => go(name),
    }, h('span', { class: 'n' }, n), label, h('span', { class: 'c' }, count ?? ''));
    const st = S.status || {};
    const m = st.mirror || { have: 0, total: 0 };
    const stateText = !st.paired ? 'NOT PAIRED' : st.state === 'online' ? 'LINK ON' : st.state === 'connecting' ? 'CONNECTING' : 'OFFLINE';
    const line2 = !st.paired ? 'pair your phone to sync'
        : st.current ? `↓ ${st.current.title}`
            : st.state === 'online' ? `${st.phone || 'phone'} · ${m.have}/${m.total} on this pc`
                : `playing from the mirror · ${m.have}/${m.total}`;
    const pct = st.current && st.current.size ? st.current.received / st.current.size : m.total ? m.have / m.total : 0;

    side.replaceChildren(
        h('div', { class: 'logo' },
            h('div', { class: 'word', id: 'logo-word' }, h('span', { class: 'so' }, 'ソ'), 'N4TA!'),
            h('div', { class: 'meta' }, h('span', null, 'DESKTOP'), h('span', null, 'VERSION 1.1'))),
        h('nav', { class: 'nav' },
            item('01', 'LIBRARY', 'library', S.songs.length || ''),
            item('02', 'FAVOURITES', 'favs', favs || ''),
            item('03', 'ALBUMS', 'albums', ''),
            item('04', 'ARTISTS', 'artists', ''),
            item('05', 'FX', 'fx', S.fx.bypass ? 'A/B' : isNeutral(S.fx) ? '' : '●'),
            item('06', 'PHONE', 'phone', '')),
        h('div', { class: 'side-h' }, h('span', null, 'LISTS · FROM THE PHONE'), h('span', null, lists.length || '')),
        h('div', { class: 'lists' },
            lists.length ? lists.map((l) => h('button', {
                class: 'list-item' + (v.name === 'list' && v.id === l.id ? ' on' : ''),
                onclick: () => go('list', { id: l.id }),
            }, h('span', null, l.name), h('span', null, l.keys.length))) : h('div', { class: 'list-empty' }, 'Playlists you make on the phone show up here.')),
        h('div', { class: 'syncbox', onclick: () => go('phone') },
            h('div', { class: 'row1' }, h('i', { class: 'dot ' + (st.state === 'online' ? 'on' : st.state === 'connecting' ? 'wait' : '') }), stateText),
            h('div', { class: 'row2' }, line2),
            st.paired ? h('div', { class: 'meter' }, h('i', { style: { width: Math.round(pct * 100) + '%' } })) : null),
    );
    renderTitleStatus();
}

function renderTitleStatus() {
    const st = S.status || {};
    const el = $('#tb-status');
    const m = st.mirror || { have: 0, total: 0 };
    const text = !st.paired ? 'NOT PAIRED — PAIR YOUR PHONE'
        : st.state === 'online' ? `LINK ON · ${(st.phone || '').toUpperCase()} · ${m.have}/${m.total}`
            : st.state === 'connecting' ? 'LOOKING FOR THE PHONE…' : 'OFFLINE · PLAYING FROM THE MIRROR';
    el.replaceChildren(h('i', { class: 'dot ' + (st.state === 'online' ? 'on' : st.state === 'connecting' ? 'wait' : '') }), text);
    el.onclick = () => go('phone');
}

// ------------------------------------------------------------------ views

function renderView() {
    const v = S.view;
    const root = $('#view');
    let page;
    switch (v.name) {
        case 'favs': page = songsPage({ kicker: ['SAVED', 'HEARTED', 'KEPT'], title: 'FAVOURITES', songs: viewSongs(), label: 'FAVOURITES', empty: 'NO FAVOURITES YET. <b>TAP THE HEART</b> ON ANY SONG — HERE OR ON THE PHONE.' }); break;
        case 'albums': page = albumsPage(); break;
        case 'album': page = groupPage('album'); break;
        case 'artists': page = artistsPage(); break;
        case 'artist': page = groupPage('artist'); break;
        case 'list': page = listPage(); break;
        case 'fx': page = fxPage(); break;
        case 'phone': page = phonePage(); break;
        case 'now': page = nowPage(); break;
        default: page = libraryPage();
    }
    root.replaceChildren(page);
    markPlaying();
}

function headline(text) {
    return h('h1', { class: 'headline' }, text);
}

function statsRow(items) {
    return h('div', { class: 'stats' }, items.map(([k, val]) => h('div', { class: 'stat' }, h('div', { class: 'k' }, k), h('div', { class: 'v' }, val))));
}

function noLibrary() {
    const st = S.status || {};
    return h('div', { class: 'empty' },
        h('div', { html: st.paired ? 'WAITING FOR THE FIRST SYNC… KEEP <b>DESKTOP LINK</b> ON, ON THE PHONE.' : 'NOTHING HERE YET. <b>PAIR YOUR PHONE</b> AND EVERY SONG ON IT SHOWS UP HERE — AND STAYS, EVEN OFFLINE.' }),
        h('div', { style: { marginTop: '22px' } }, h('button', { class: 'btn fill', onclick: () => go('phone') }, icon('phone'), st.paired ? 'LINK STATUS' : 'PAIR YOUR PHONE')));
}

function playButtons(list, label) {
    return [
        h('button', { class: 'btn fill', onclick: () => shufflePlay(list(), 'smart', label) }, icon('smart'), 'SMART SHUFFLE'),
        h('button', { class: 'btn', onclick: () => shufflePlay(list(), 'random', label) }, icon('random'), 'RANDOM'),
        h('button', { class: 'btn', onclick: () => { S.shuffle = 'off'; persist({ shuffle: 'off' }); playList(list(), 0, label); } }, icon('play'), 'PLAY'),
    ];
}

function libraryPage() {
    const page = h('div', { class: 'page' });
    page.append(
        h('div', { class: 'squares' }, h('i'), h('i'), h('i')),
        h('div', { class: 'kicker' }, h('span', null, 'CURATED SOUND 01'), h('span', null, 'CO-EXISTING FORMS 02'), h('span', null, 'EXISTENCE LOOP 03')),
        headline('LIBRARY'),
    );
    if (!S.lib) { page.append(noLibrary()); return page; }
    const favs = S.songs.filter((s) => s.fav).length;
    const plays = S.songs.reduce((t, s) => t + (s.plays || 0), 0);
    page.append(statsRow([['TRACKS', pad3(S.songs.length)], ['TOTAL TIME', fmtTotal(total(S.songs))], ['FAVS', pad3(favs)], ['PLAYS', pad3(plays)]]));
    const list = () => filtered(sorted(S.songs));
    const searchBox = h('label', { class: 'search' }, icon('search'), h('input', {
        id: 'search', placeholder: 'SEARCH TITLE, ARTIST, ALBUM', value: S.search, spellcheck: 'false',
        oninput: (e) => { S.search = e.target.value; refreshTable(); },
    }));
    page.append(h('div', { class: 'actions' }, playButtons(list, 'LIBRARY'), h('div', { class: 'spacer' }), searchBox));
    page.append(songTable(list(), 'LIBRARY', { sortable: true }));
    return page;
}

function refreshTable() {
    const old = $('.songtable');
    if (!old) return;
    const list = filtered(viewSongs());
    old.replaceWith(songTable(list, S.view.name === 'library' ? 'LIBRARY' : S.view.name.toUpperCase(), { sortable: S.view.name === 'library' || S.view.name === 'favs' }));
    markPlaying();
}

function songsPage({ kicker, title, songs, label, empty }) {
    const page = h('div', { class: 'page' });
    page.append(
        h('div', { class: 'squares' }, h('i'), h('i')),
        h('div', { class: 'kicker' }, kicker.map((k, i) => h('span', null, k + ' ' + String(i + 1).padStart(2, '0')))),
        headline(title),
    );
    if (!S.lib) { page.append(noLibrary()); return page; }
    page.append(statsRow([['TRACKS', pad3(songs.length)], ['TOTAL TIME', fmtTotal(total(songs))], ['PLAYS', pad3(songs.reduce((t, s) => t + (s.plays || 0), 0))], ['ON THIS PC', pad3(songs.filter((s) => S.have.has(s.key)).length)]]));
    if (!songs.length) { page.append(h('div', { class: 'empty', html: empty })); return page; }
    page.append(h('div', { class: 'actions' }, playButtons(() => viewSongs(), label)));
    page.append(songTable(songs, label, { sortable: true }));
    return page;
}

function listPage() {
    const l = ((S.lib && S.lib.playlists) || []).find((p) => p.id === S.view.id);
    if (!l) return h('div', { class: 'page' }, headline('GONE'), h('div', { class: 'empty' }, 'THIS LIST IS NO LONGER ON THE PHONE.'));
    return songsPage({ kicker: ['PLAYLIST', 'FROM THE PHONE', 'UPDATED ' + ago(l.updatedAt).toUpperCase()], title: l.name, songs: viewSongs(), label: l.name.toUpperCase(), empty: 'THIS LIST IS EMPTY. ADD SONGS TO IT ON THE PHONE.' });
}

function albumsPage() {
    const page = h('div', { class: 'page' });
    page.append(h('div', { class: 'kicker' }, h('span', null, 'RECORDS'), h('span', null, 'SIDE A / B')), headline('ALBUMS'));
    if (!S.lib) { page.append(noLibrary()); return page; }
    const gs = groups('album');
    page.append(statsRow([['ALBUMS', pad3(gs.length)], ['TRACKS', pad3(S.songs.length)], ['TOTAL TIME', fmtTotal(total(S.songs))], ['ARTISTS', pad3(groups('artist').length)]]));
    page.append(h('div', { class: 'grid' }, gs.map((g) => h('button', { class: 'card', onclick: () => go('album', { id: g.name }), ondblclick: () => playList(g.songs, 0, g.name.toUpperCase()) },
        thumb(g.songs.find((s) => !S.artMiss.has(s.key + '-' + (s.coverRev || 0))) || g.songs[0], 'cover'),
        h('div', { class: 'cn' }, g.name),
        h('div', { class: 'cs' }, artistOf(g.songs[0]) + ' · ' + g.songs.length + ' · ' + fmtTotal(total(g.songs)))))));
    return page;
}

function artistsPage() {
    const page = h('div', { class: 'page' });
    page.append(h('div', { class: 'kicker' }, h('span', null, 'VOICES'), h('span', null, 'HANDS'), h('span', null, 'NAMES')), headline('ARTISTS'));
    if (!S.lib) { page.append(noLibrary()); return page; }
    const gs = groups('artist').sort((a, b) => b.songs.length - a.songs.length || a.name.localeCompare(b.name));
    page.append(statsRow([['ARTISTS', pad3(gs.length)], ['TRACKS', pad3(S.songs.length)], ['TOTAL TIME', fmtTotal(total(S.songs))], ['ALBUMS', pad3(groups('album').length)]]));
    page.append(h('div', null, gs.map((g) => h('button', { class: 'artist-row', onclick: () => go('artist', { id: g.name }) },
        h('div', { class: 'badge' }, initial(g.name)),
        h('div', { class: 'an' }, g.name),
        h('div', { class: 'm' }, g.songs.length + ' SONGS'),
        h('div', { class: 'm' }, fmtTotal(total(g.songs)))))));
    return page;
}

function groupPage(kind) {
    const name = S.view.id;
    const g = groups(kind).find((x) => x.name === name);
    const page = h('div', { class: 'page' });
    if (!g) { page.append(headline('GONE')); return page; }
    const songs = kind === 'artist' ? sorted(g.songs) : g.songs;
    const cover = songs.find((s) => !S.artMiss.has(s.key + '-' + (s.coverRev || 0))) || songs[0];
    page.append(
        h('button', { class: 'btn small ghost', onclick: back, style: { marginBottom: '14px' } }, '← BACK'),
        h('div', { class: 'hero' }, thumb(cover),
            h('div', null,
                h('div', { class: 'kicker' }, h('span', null, kind === 'album' ? 'ALBUM' : 'ARTIST'), kind === 'album' ? h('span', null, artistOf(songs[0]).toUpperCase()) : null),
                headline(name))),
        statsRow([['TRACKS', pad3(songs.length)], ['TOTAL TIME', fmtTotal(total(songs))], ['FAVS', pad3(songs.filter((s) => s.fav).length)], ['PLAYS', pad3(songs.reduce((t, s) => t + (s.plays || 0), 0))]]),
        h('div', { class: 'actions' }, playButtons(() => songs, name.toUpperCase())),
        songTable(songs, name.toUpperCase(), { sortable: false }),
    );
    return page;
}

function songTable(songs, label, { sortable }) {
    const wrap = h('div', { class: 'songtable' });
    const col = (by, text, cls = '') => sortable ? h('button', {
        class: (S.sort.by === by ? 'on ' : '') + cls,
        onclick: () => {
            S.sort = S.sort.by === by ? { by, dir: -S.sort.dir } : { by, dir: 1 };
            persist({ sort: S.sort });
            refreshTable();
        },
    }, text + (S.sort.by === by ? (S.sort.dir > 0 ? ' ↓' : ' ↑') : '')) : h('span', { class: cls }, text);
    wrap.append(h('div', { class: 'thead' },
        h('span', null, '#'), h('span'), col('title', 'TITLE'), col('album', 'ALBUM'), col('added', 'ADDED'), col('plays', 'PLAYS', 'r'), col('time', 'TIME', 'r'), h('span')));
    if (!songs.length) {
        wrap.append(h('div', { class: 'empty' }, S.search ? 'NOTHING MATCHES “' + S.search.toUpperCase() + '”.' : 'NO SONGS.'));
        return wrap;
    }
    const rows = h('div', { class: 'rows' });
    const offline = (S.status || {}).state !== 'online';
    songs.forEach((s, i) => {
        const missing = !S.have.has(s.key);
        const heart = h('button', { class: 'heart' + (s.fav ? ' on' : ''), title: 'Favourite', dataset: { key: s.key } }, icon(s.fav ? 'heartOn' : 'heart'));
        heart.addEventListener('click', (e) => { e.stopPropagation(); toggleFav(s, heart); });
        heart.addEventListener('dblclick', (e) => e.stopPropagation());
        const row = h('div', {
            class: 'row' + (missing && offline ? ' missing' : ''),
            dataset: { key: s.key },
            onclick: () => { $$('.row.sel').forEach((r) => r.classList.remove('sel')); row.classList.add('sel'); S.sel = s.key; },
            ondblclick: () => playList(songs, i, label),
            oncontextmenu: (e) => { e.preventDefault(); songMenu(e, s, songs, i, label); },
        },
            h('div', { class: 'num' }, h('span', null, pad3(i + 1)), h('button', { class: 'pl', onclick: (e) => { e.stopPropagation(); playList(songs, i, label); } }, icon('play'))),
            thumb(s),
            h('div', { class: 't' }, h('div', { class: 'name' }, s.title), h('div', { class: 'by' }, artistOf(s))),
            h('div', { class: 'alb' }, albumOf(s)),
            h('div', { class: 'm' }, s.added ? new Date(addedMs(s)).toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: '2-digit' }).toUpperCase() : ''),
            h('div', { class: 'm r' }, '×' + (s.plays || 0)),
            h('div', { class: 'd r' }, fmtTime(s.durationMs / 1000), missing ? h('i', { class: 'dl', title: offline ? 'Not on this PC yet' : 'Downloading…' }) : null),
            heart,
        );
        rows.append(row);
    });
    wrap.append(rows);
    return wrap;
}

function markPlaying() {
    const cur = current();
    $$('.row.playing').forEach((r) => r.classList.remove('playing'));
    $$('.thumb.playing').forEach((r) => r.classList.remove('playing'));
    if (!cur) return;
    $$(`.row[data-key="${CSS.escape(cur.key)}"]`).forEach((r) => {
        r.classList.add('playing');
        const t = $('.thumb', r);
        if (t) t.classList.add('playing');
    });
}

function songMenu(e, s, list, i, label) {
    const items = [
        ['PLAY', () => playList(list, i, label)],
        ['PLAY NEXT', () => playNext(s)],
        ['ADD TO QUEUE', () => addToQueue(s)],
        null,
        [s.fav ? 'UNFAVOURITE' : 'FAVOURITE', () => toggleFav(s, null)],
        null,
        ['GO TO ALBUM', () => go('album', { id: albumOf(s) })],
        ['GO TO ARTIST', () => go('artist', { id: artistOf(s) })],
    ];
    menu(e.clientX, e.clientY, items);
}

function menu(x, y, items) {
    closeMenu();
    const m = h('div', { class: 'menu', id: 'menu' }, items.map((it) => it ? h('button', { onclick: () => { closeMenu(); it[1](); } }, it[0]) : h('hr')));
    document.body.append(m);
    const r = m.getBoundingClientRect();
    m.style.left = Math.min(x, innerWidth - r.width - 8) + 'px';
    m.style.top = Math.min(y, innerHeight - r.height - 8) + 'px';
    setTimeout(() => document.addEventListener('mousedown', onDocDown), 0);
}
function onDocDown(e) { if (!e.target.closest('#menu')) closeMenu(); }
function closeMenu() { const m = $('#menu'); if (m) m.remove(); document.removeEventListener('mousedown', onDocDown); }

// ------------------------------------------------------------------ FX page

function fxPage() {
    const page = h('div', { class: 'page' });
    const label = buildLabel();
    page.append(
        h('div', { class: 'kicker' }, h('span', null, 'SPEED'), h('span', null, 'TONE'), h('span', null, 'DIRT'), h('span', null, 'MOTION'), h('span', null, 'SPACE')),
        h('div', { class: 'fx-top' },
            headline('FX'),
            h('div', { style: { paddingBottom: '14px' } },
                h('div', { class: 'readout', id: 'fx-readout' }, label.text + ' · ' + speedOf(S.fx).toFixed(2) + '× SPEED'),
                h('div', { class: 'toggle-row' },
                    h('div', null, h('div', { class: 'tt' }, 'EFFECTS ON'), h('div', { class: 'ts' }, 'off = hear the original (A/B)')),
                    h('button', { class: 'switch' + (!S.fx.bypass ? ' on' : ''), onclick: (e) => { setFx({ bypass: !S.fx.bypass }); e.currentTarget.classList.toggle('on', !S.fx.bypass); renderSidebar(); } })))),
    );
    const cur = current();
    if (cur && cur.pin && S.ignorePin !== cur.key && buildById(cur.pin)) {
        page.append(h('div', { class: 'note', style: { color: 'var(--ink)' } }, `“${cur.title}” is pinned to the build “${buildById(cur.pin).name}” on the phone, so it plays with that. Change anything here to take over for this song.`));
    }

    // builds
    const phone = S.builds.filter((b) => b.source === 'phone');
    const mine = S.builds.filter((b) => b.source === 'desktop');
    const chip = (b) => h('button', { class: 'chip acc' + (S.buildId === b.id ? ' on' : ''), onclick: () => loadBuild(b) }, b.name, b.builtIn ? null : h('span', { class: 'tag' }, b.source === 'phone' ? 'PHONE' : 'PC'));
    page.append(h('div', { class: 'fx-section' },
        h('div', { class: 'fx-h' }, 'BUILDS'),
        h('div', { class: 'builds' }, phone.map(chip), mine.map(chip))));

    // the strip
    const groupsOrder = ['SPEED', 'TONE', 'DIRT', 'MOTION', 'SPACE'];
    const strip = h('div', { class: 'strip', id: 'strip' }, groupsOrder.map((g) => h('div', { class: 'strip-group' },
        h('div', { class: 'gl' }, g),
        h('div', { class: 'gt' }, TABS.filter((t) => t.group === g).map((t) => h('button', {
            class: 'tab' + (S.fxTab === t.id ? ' on' : '') + (t.active(S.fx) ? ' active' : ''),
            dataset: { tab: t.id },
            onclick: () => {
                S.fxTab = t.id;
                persist({ fxTab: t.id });
                $$('.tab.on').forEach((x) => x.classList.remove('on'));
                $(`.tab[data-tab="${t.id}"]`).classList.add('on');
                $('#fxpanel').replaceWith(fxPanel());
                $('#fxpanel').animate([{ opacity: 0, transform: 'translateY(8px)' }, { opacity: 1, transform: 'none' }], { duration: 220, easing: 'cubic-bezier(.2,.8,.2,1)' });
            },
        }, h('i', { class: 'lit' }), h('span', { class: 'tl' }, t.label), h('span', { class: 'tr' }, t.readout(S.fx))))))));
    page.append(h('div', { class: 'fx-section' }, h('div', { class: 'fx-h' }, 'EFFECTS · ' + TABS.filter((t) => t.active(S.fx)).length + ' ON'), strip));

    page.append(fxPanel());

    // build actions
    const nameIn = h('input', { class: 'name-input', placeholder: 'NAME THIS BUILD', maxlength: '28' });
    const b = buildById(S.buildId);
    const save = () => {
        const name = nameIn.value.trim() || 'BUILD ' + ((S.local.builds || []).length + 1);
        const nb = { id: 'pc-' + Date.now().toString(36), name, fx: S.fx, createdAt: Date.now() };
        const builds = [...(S.local.builds || []), nb];
        S.buildId = nb.id;
        persist({ builds, buildId: nb.id });
        S.builds = buildList();
        burstStamp('SAVED', name.toUpperCase());
        renderView();
    };
    nameIn.addEventListener('keydown', (e) => { if (e.key === 'Enter') save(); });
    page.append(h('div', { class: 'fx-foot' },
        nameIn,
        h('button', { class: 'btn fill', onclick: save }, icon('plus'), 'SAVE AS BUILD'),
        b && b.source === 'desktop' && buildModified() ? h('button', {
            class: 'btn', onclick: () => {
                const builds = (S.local.builds || []).map((x) => (x.id === b.id ? { ...x, fx: S.fx } : x));
                persist({ builds });
                S.builds = buildList();
                burstStamp('UPDATED', b.name.toUpperCase());
                renderView();
            },
        }, 'UPDATE “' + b.name.toUpperCase() + '”') : null,
        b && b.source === 'desktop' ? h('button', {
            class: 'btn', onclick: () => {
                const builds = (S.local.builds || []).filter((x) => x.id !== b.id);
                S.buildId = null;
                persist({ builds, buildId: null });
                S.builds = buildList();
                toast('DELETED', b.name);
                renderView();
            },
        }, 'DELETE BUILD') : null,
        h('div', { class: 'spacer' }),
        h('button', { class: 'btn', onclick: () => { S.buildId = null; setFx({ ...DEFAULT_FX }); burstWipe('ORIGINAL', 'EVERYTHING RESET'); renderView(); } }, 'RESET ALL'),
    ));
    page.append(h('div', { class: 'note' }, 'Builds from the phone are read-only here — load one, tweak it, and save it as a PC build. The sound engine is the same one the phone runs, so a build sounds the same on both.'));
    return page;
}

function fxPanel() {
    const t = TABS.find((x) => x.id === S.fxTab) || TABS[0];
    const f = S.fx;
    const panel = h('div', { class: 'panel', id: 'fxpanel' });
    panel.append(h('div', { class: 'panel-h' },
        h('div', { class: 'pt' }, t.label),
        h('div', { class: 'ps' }, t.sub),
        h('button', { class: 'btn small', onclick: () => { setFx({ ...t.reset }); renderView(); } }, 'RESET')));
    for (const c of t.controls) {
        if (c.kind === 'slider' || c.kind === 'log') panel.append(sliderCtl(c));
        else if (c.kind === 'toggle') {
            panel.append(h('div', { class: 'toggle-row' },
                h('div', null, h('div', { class: 'tt' }, c.label), c.sub ? h('div', { class: 'ts' }, c.sub) : null),
                h('button', { class: 'switch' + (f[c.key] ? ' on' : ''), onclick: (e) => { setFx({ [c.key]: !S.fx[c.key] }, { silent: true }); e.currentTarget.classList.toggle('on', !!S.fx[c.key]); refreshFxPanel(); } })));
        } else if (c.kind === 'steps') {
            panel.append(h('div', { class: 'chips' }, c.values.map((v) => h('button', {
                class: 'chip' + (Math.abs(f[c.key] - v) < 0.001 ? ' on' : ''),
                onclick: () => { setFx({ [c.key]: v }); renderView(); },
            }, c.fmt(v)))));
        } else if (c.kind === 'presets') {
            panel.append(h('div', { class: 'chips' }, c.items.map(([name, fn, isOn]) => h('button', {
                class: 'chip' + (isOn && isOn(f) ? ' on' : ''),
                onclick: () => { setFx(fn(S.fx)); renderView(); },
            }, name))));
        } else if (c.kind === 'eq') {
            panel.append(eqCtl());
        }
    }
    return panel;
}

/** cheap refresh while dragging: readouts, tab lights, the build chip */
function refreshFxPanel() {
    if (S.view.name !== 'fx') return;
    for (const t of TABS) {
        const el = $(`.tab[data-tab="${t.id}"]`);
        if (!el) continue;
        el.classList.toggle('active', t.active(S.fx));
        $('.tr', el).textContent = t.readout(S.fx);
    }
    const r = $('#fx-readout');
    if (r) r.textContent = buildLabel().text + ' · ' + speedOf(S.fx).toFixed(2) + '× SPEED';
}

function sliderCtl(c) {
    const isLog = c.kind === 'log';
    const inv = c.invert || 0;
    const toPos = (v) => {
        if (inv) v = inv - v;
        const lo = inv ? inv - c.max : c.min, hi = inv ? inv - c.min : c.max;
        if (isLog) return Math.log(v / c.min) / Math.log(c.max / c.min);
        return (v - lo) / (hi - lo);
    };
    const fromPos = (p) => {
        p = Math.min(1, Math.max(0, p));
        let v;
        if (isLog) v = c.min * Math.pow(c.max / c.min, p);
        else {
            const lo = inv ? inv - c.max : c.min, hi = inv ? inv - c.min : c.max;
            v = lo + p * (hi - lo);
            if (inv) v = inv - v;
        }
        if (c.step) v = Math.round(v / c.step) * c.step;
        if (c.snapZero && v < c.snapZero) v = 0;
        // magnet to the default
        const d = toPos(c.def);
        if (Math.abs(toPos(v) - d) < 0.012) v = c.def;
        return Math.min(c.max, Math.max(c.min, Number(v.toFixed(4))));
    };
    const val = h('span', { class: 'v' });
    const knob = h('div', { class: 'knob' });
    const fill = h('div', { class: 'fillbar' });
    const ruler = h('div', { class: 'ruler', title: 'Double-click to reset' },
        h('div', { class: 'ticks' }), h('div', { class: 'base' }), fill, h('div', { class: 'def', style: { left: toPos(c.def) * 100 + '%' } }), knob);
    const paint = () => {
        const v = S.fx[c.key];
        const p = Math.min(1, Math.max(0, toPos(v)));
        const d = Math.min(1, Math.max(0, toPos(c.def)));
        knob.style.left = p * 100 + '%';
        fill.style.left = Math.min(p, d) * 100 + '%';
        fill.style.width = Math.abs(p - d) * 100 + '%';
        val.textContent = c.fmt(v);
        val.classList.toggle('acc', Math.abs(v - c.def) > 1e-6);
    };
    let raf = 0;
    const set = (e) => {
        const r = ruler.getBoundingClientRect();
        const v = fromPos((e.clientX - r.left) / r.width);
        if (v === S.fx[c.key]) return;
        S.fx = normalize({ ...S.fx, [c.key]: v });
        paint();
        if (!raf) raf = requestAnimationFrame(() => { raf = 0; setFx({}, { silent: true }); refreshFxPanel(); });
    };
    ruler.addEventListener('pointerdown', (e) => { ruler.setPointerCapture(e.pointerId); set(e); });
    ruler.addEventListener('pointermove', (e) => { if (ruler.hasPointerCapture(e.pointerId)) set(e); });
    ruler.addEventListener('pointerup', () => renderChipsOnly());
    ruler.addEventListener('dblclick', () => { setFx({ [c.key]: c.def }); paint(); });
    ruler.addEventListener('wheel', (e) => {
        e.preventDefault();
        const p = toPos(S.fx[c.key]) + (e.deltaY < 0 ? 0.01 : -0.01);
        setFx({ [c.key]: fromPos(p) }, { silent: true });
        paint();
        refreshFxPanel();
    }, { passive: false });
    paint();
    return h('div', { class: 'ctl' }, h('div', { class: 'ctl-h' }, h('span', null, c.label), val), ruler);
}

function renderChipsOnly() {
    // presets / steps light up to match the sliders
    const panel = $('#fxpanel');
    if (panel) panel.replaceWith(fxPanel());
}

function eqCtl() {
    const wrap = h('div', { class: 'eq' + (S.fx.eqOn ? '' : ' off') });
    EQ_BANDS.forEach((fq, i) => {
        const bv = h('div', { class: 'bv' });
        const bar = h('div', { class: 'bar' });
        const k = h('div', { class: 'k' });
        const vs = h('div', { class: 'vs', title: 'Double-click to reset' }, h('div', { class: 'rail' }), h('div', { class: 'zero' }), bar, k);
        const paint = () => {
            const v = S.fx.eq[i];
            const p = (12 - v) / 24; // 0 top .. 1 bottom
            k.style.top = p * 100 + '%';
            bar.style.top = Math.min(p, 0.5) * 100 + '%';
            bar.style.height = Math.abs(p - 0.5) * 100 + '%';
            bv.textContent = (v > 0 ? '+' : '') + v.toFixed(1);
        };
        const set = (e) => {
            const r = vs.getBoundingClientRect();
            let v = 12 - ((e.clientY - r.top) / r.height) * 24;
            v = Math.max(-12, Math.min(12, Math.round(v * 2) / 2));
            if (Math.abs(v) < 0.6) v = 0;
            const eq = S.fx.eq.slice();
            eq[i] = v;
            setFx({ eq }, { silent: true });
            paint();
            refreshFxPanel();
        };
        vs.addEventListener('pointerdown', (e) => { vs.setPointerCapture(e.pointerId); set(e); });
        vs.addEventListener('pointermove', (e) => { if (vs.hasPointerCapture(e.pointerId)) set(e); });
        vs.addEventListener('pointerup', () => renderChipsOnly());
        vs.addEventListener('dblclick', () => { const eq = S.fx.eq.slice(); eq[i] = 0; setFx({ eq }, { silent: true }); paint(); refreshFxPanel(); });
        paint();
        wrap.append(h('div', { class: 'band' }, bv, vs, h('div', { class: 'bf' }, hz(fq))));
    });
    return wrap;
}

// ------------------------------------------------------------------ phone page

function phonePage() {
    const st = S.status || {};
    const page = h('div', { class: 'page' });
    page.append(h('div', { class: 'kicker' }, h('span', null, 'DESKTOP LINK'), h('span', null, 'WI-FI'), h('span', null, 'PORT 47630')));
    if (st.paired) {
        const m = st.mirror || { have: 0, total: 0, haveBytes: 0, totalBytes: 0 };
        const online = st.state === 'online';
        page.append(
            h('div', { class: 'bigstate' }, online ? h('span', { class: 'acc' }, 'LINKED') : st.state === 'connecting' ? 'LOOKING' : 'OFFLINE'),
            h('div', { class: 'subline' }, online ? 'new songs on the phone show up here within seconds' : 'everything already copied still plays — it reconnects by itself'),
            h('div', { class: 'pair' },
                h('div', { class: 'box' },
                    h('h3', null, 'THE PHONE'),
                    h('div', { class: 'kv' },
                        h('span', { class: 'k' }, 'PHONE'), h('span', { class: 'v' }, st.phone || '—'),
                        h('span', { class: 'k' }, 'ADDRESS'), h('span', { class: 'v' }, st.host ? `${st.host}:${st.port}` : '—'),
                        h('span', { class: 'k' }, 'STATE'), h('span', { class: 'v' }, (st.state || '').toUpperCase() + (st.error && !online ? ' · ' + st.error : '')),
                        h('span', { class: 'k' }, 'LAST SYNC'), h('span', { class: 'v' }, ago(st.lastSync)),
                        h('span', { class: 'k' }, 'TO SEND'), h('span', { class: 'v' }, st.pending ? st.pending + ' change(s) waiting for the phone' : 'nothing — all in sync'),
                        h('span', { class: 'k' }, 'THIS PC'), h('span', { class: 'v' }, st.computer || '—')),
                    h('div', { class: 'fx-foot' },
                        h('button', { class: 'btn small', onclick: () => { api.retry(); toast('RECONNECTING', ''); } }, 'RECONNECT'),
                        h('button', { class: 'btn small', onclick: () => { if (confirm('Forget this phone? Songs already copied stay until you pair a different phone.')) api.unpair(); } }, 'FORGET PHONE'))),
                h('div', { class: 'box' },
                    h('h3', null, 'THE MIRROR · ON THIS PC'),
                    h('div', { class: 'bigstate', style: { fontSize: '64px' } }, m.have + ' / ' + m.total),
                    h('div', { class: 'meter', style: { height: '8px', margin: '12px 0' } }, h('i', { style: { width: (m.total ? (m.have / m.total) * 100 : 0) + '%' } })),
                    h('div', { class: 'kv' },
                        h('span', { class: 'k' }, 'SIZE'), h('span', { class: 'v' }, fmtBytes(m.haveBytes) + ' of ' + fmtBytes(m.totalBytes)),
                        h('span', { class: 'k' }, 'NOW'), h('span', { class: 'v', id: 'dl-now' }, st.current ? `↓ ${st.current.title} · ${Math.round((st.current.received / st.current.size) * 100)}%` : m.have === m.total ? 'every song is here' : online ? 'queued' : 'waiting for the phone'),
                        h('span', { class: 'k' }, 'FOLDER'), h('span', { class: 'v' }, m.dir || '')),
                    h('div', { class: 'fx-foot' }, h('button', { class: 'btn small', onclick: () => api.openMirror() }, icon('folder'), 'OPEN FOLDER')))),
            h('div', { class: 'note' }, 'The phone is the source: songs added there are copied here automatically, songs deleted or hidden there disappear here too. Favourites and plays you make on this PC are sent back to the phone, so smart shuffle knows what you heard on either.'),
        );
        return page;
    }

    // not paired: the pairing flow
    page.append(headline('PAIR'), h('div', { class: 'subline' }, 'one time · then it syncs on its own'));
    const found = (st.phones || []);
    if (!S.pairHost && found.length) S.pairHost = `${found[0].host}:${found[0].port}`;
    const hostIn = h('input', { placeholder: '192.168.1.23', value: S.pairHost, spellcheck: 'false', oninput: (e) => { S.pairHost = e.target.value; $$('.phone-card').forEach((c) => c.classList.toggle('on', c.dataset.addr === S.pairHost)); } });
    const boxes = [];
    const codeRow = h('div', { class: 'code' });
    for (let i = 0; i < 6; i++) {
        const b = h('input', { maxlength: '1', inputmode: 'numeric' });
        b.addEventListener('input', () => {
            b.value = b.value.replace(/\D/g, '').slice(-1);
            if (b.value && i < 5) boxes[i + 1].focus();
            if (boxes.every((x) => x.value)) doPair();
        });
        b.addEventListener('keydown', (e) => { if (e.key === 'Backspace' && !b.value && i > 0) boxes[i - 1].focus(); });
        b.addEventListener('paste', (e) => {
            const digits = (e.clipboardData.getData('text') || '').replace(/\D/g, '').slice(0, 6);
            if (!digits) return;
            e.preventDefault();
            digits.split('').forEach((d, j) => { if (boxes[j]) boxes[j].value = d; });
            (boxes[digits.length] || boxes[5]).focus();
            if (digits.length === 6) doPair();
        });
        boxes.push(b);
        codeRow.append(b);
        if (i === 2) codeRow.append(h('span', { class: 'gap' }));
    }
    const err = h('div', { class: 'err' }, st.error || '');
    const btn = h('button', { class: 'btn fill', onclick: () => doPair() }, 'PAIR');
    let busy = false;
    async function doPair() {
        if (busy) return;
        const code = boxes.map((b) => b.value).join('');
        if (!S.pairHost.trim()) { err.textContent = 'Type the address shown on the phone (SYSTEM › DESKTOP LINK).'; hostIn.focus(); return; }
        if (code.length !== 6) { err.textContent = 'Type the six digits shown on the phone.'; boxes[code.length].focus(); return; }
        busy = true;
        btn.textContent = 'PAIRING…';
        err.textContent = '';
        const r = await api.pair(S.pairHost.trim(), 0, code);
        busy = false;
        btn.textContent = 'PAIR';
        if (r.ok) {
            burstStamp('PAIRED', (r.phone || 'PHONE').toUpperCase());
            setTimeout(() => go('library'), 900);
        } else {
            err.textContent = r.error;
            $('#main').classList.remove('shake'); void $('#main').offsetWidth; $('#main').classList.add('shake');
            boxes.forEach((b) => (b.value = ''));
            boxes[0].focus();
        }
    }
    page.append(h('div', { class: 'pair' },
        h('div', { class: 'steps' },
            h('div', { class: 'step' }, h('div', { class: 'sn' }, '1'), h('div', null, h('div', { class: 'st' }, 'Same Wi-Fi'), h('div', { class: 'sd' }, 'This PC and the phone need to be on the same network.'))),
            h('div', { class: 'step' }, h('div', { class: 'sn' }, '2'), h('div', null, h('div', { class: 'st' }, 'Turn on DESKTOP LINK'), h('div', { class: 'sd' }, 'On the phone: SYSTEM › DESKTOP LINK, flip the switch. Its address appears in big type.'))),
            h('div', { class: 'step' }, h('div', { class: 'sn' }, '3'), h('div', null, h('div', { class: 'st' }, 'Tap PAIR A COMPUTER'), h('div', { class: 'sd' }, 'A six-digit code shows up. Type it here — that\'s it. Songs start copying straight away.'))),
        ),
        h('div', { class: 'box' },
            h('h3', null, found.length ? 'FOUND ON THIS WI-FI' : 'SEARCHING THE WI-FI…'),
            found.length ? h('div', { class: 'found' }, found.map((p) => h('button', {
                class: 'phone-card' + (S.pairHost === `${p.host}:${p.port}` ? ' on' : ''),
                dataset: { addr: `${p.host}:${p.port}` },
                onclick: () => { S.pairHost = `${p.host}:${p.port}`; hostIn.value = S.pairHost; $$('.phone-card').forEach((c) => c.classList.toggle('on', c.dataset.addr === S.pairHost)); boxes[0].focus(); },
            }, icon('phone'), h('div', null, h('div', { class: 'pn' }, p.name), h('div', { class: 'pa' }, `${p.host}:${p.port}`))))) : h('div', { class: 'note', style: { marginTop: 0, marginBottom: '14px' } }, 'Not showing up? Type the address from the phone screen instead.'),
            h('div', { class: 'field' }, h('label', null, 'PHONE ADDRESS'), hostIn),
            h('div', { class: 'field' }, h('label', null, 'CODE FROM THE PHONE'), codeRow),
            err,
            h('div', { class: 'fx-foot' }, btn, h('button', { class: 'btn small ghost', onclick: () => { api.retry(); toast('SEARCHING', 'looking for phones on this Wi-Fi'); } }, 'SEARCH AGAIN')))));
    setTimeout(() => (S.pairHost ? boxes[0] : hostIn).focus(), 50);
    return page;
}

// ------------------------------------------------------------------ now playing

function nowPage() {
    const s = current();
    const page = h('div', { class: 'page' });
    page.append(h('div', { class: 'actions', style: { marginBottom: '10px' } },
        h('button', { class: 'btn small ghost', onclick: back }, '← BACK'),
        h('div', { class: 'spacer' }),
        h('div', { class: 'kicker' }, h('span', null, 'NOW PLAYING'), h('span', null, (S.label || '').toUpperCase()))));
    if (!s) { page.append(headline('SILENCE'), h('div', { class: 'empty' }, 'NOTHING PLAYING. PICK A SONG OR HIT SMART SHUFFLE.')); return page; }
    const upnext = S.queue.slice(S.qi + 1, S.qi + 7).map((k) => S.byKey.get(k)).filter(Boolean);
    page.append(h('div', { class: 'stage' },
        h('div', { class: 'art', id: 'np-art' }, thumb(s), h('div', { class: 'shock', id: 'np-shock' })),
        h('div', null,
            h('div', { class: 'kicker' }, h('span', null, pad3(S.qi + 1) + ' / ' + pad3(S.queue.length)), h('span', null, buildLabel().text)),
            h('div', { class: 'np-title' }, s.title),
            h('div', { class: 'np-by' }, artistOf(s), h('span', null, '  ·  ' + albumOf(s))),
            h('div', { class: 'np-bar' }, progressBar(true), h('div', { class: 'np-times' }, h('span', { dataset: { pos: '1' } }, '0:00'), h('span', { dataset: { dur: '1' } }, fmtTime(player.duration)))),
            h('div', { class: 'actions', style: { marginTop: '24px' } },
                h('button', { class: 'btn fill', onclick: toggle }, icon(player.playing ? 'pause' : 'play'), player.playing ? 'PAUSE' : 'PLAY'),
                h('button', { class: 'btn', onclick: () => toggleFav(s, $('#np-heart')) , id: 'np-heart' }, icon(s.fav ? 'heartOn' : 'heart'), s.fav ? 'FAVOURITE' : 'ADD TO FAVOURITES'),
                h('button', { class: 'btn', onclick: () => go('fx') }, icon('fx'), 'FX')),
            upnext.length ? h('div', { class: 'upnext' },
                h('div', { class: 'fx-h' }, 'UP NEXT'),
                upnext.map((u, i) => h('button', { class: 'un', onclick: () => { S.qi = S.qi + 1 + i; start(S.queue[S.qi]); } },
                    h('span', { class: 'm' }, pad3(S.qi + 2 + i)), thumb(u), h('span', { class: 't' }, u.title + ' — ' + artistOf(u)), h('span', { class: 'm' }, fmtTime(u.durationMs / 1000))))) : null)));
    return page;
}

// ------------------------------------------------------------------ player bar

function progressBar(big) {
    const tr = h('div', { class: 'tr' }), fl = h('div', { class: 'fl', dataset: { fill: '1' } }), th = h('div', { class: 'th', dataset: { thumb: '1' } });
    const bar = h('div', { class: 'bar', style: big ? { height: '22px' } : null }, tr, fl, th);
    let dragging = false;
    const at = (e) => { const r = bar.getBoundingClientRect(); return Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)); };
    bar.addEventListener('pointerdown', (e) => { dragging = true; bar.setPointerCapture(e.pointerId); bar.dataset.drag = at(e); });
    bar.addEventListener('pointermove', (e) => { if (dragging) bar.dataset.drag = at(e); });
    bar.addEventListener('pointerup', (e) => { if (!dragging) return; dragging = false; player.seek(at(e) * player.duration); delete bar.dataset.drag; lastPos = player.position; });
    return bar;
}

function renderPlayer() {
    const vol = h('div', { class: 'bar', id: 'volbar' }, h('div', { class: 'tr' }), h('div', { class: 'fl', id: 'volfill' }), h('div', { class: 'th', id: 'volthumb' }));
    const setVol = (e) => {
        const r = vol.getBoundingClientRect();
        const v = Math.min(1, Math.max(0, (e.clientX - r.left) / r.width));
        player.setVolume(v);
        persist({ volume: v });
        paintVol();
    };
    vol.addEventListener('pointerdown', (e) => { vol.setPointerCapture(e.pointerId); setVol(e); });
    vol.addEventListener('pointermove', (e) => { if (vol.hasPointerCapture(e.pointerId)) setVol(e); });
    $('#player').replaceChildren(
        h('div', { class: 'pl-song' },
            h('div', { id: 'pl-thumb', onclick: () => current() && go('now') }),
            h('div', { class: 'meta', onclick: () => current() && go('now') }, h('div', { class: 'name', id: 'pl-name' }, '—'), h('div', { class: 'by', id: 'pl-by' }, 'nothing playing')),
            h('button', { class: 'heart', id: 'pl-heart', onclick: (e) => { const s = current(); if (s) toggleFav(s, e.currentTarget); } }, icon('heart'))),
        h('div', { class: 'pl-mid' },
            h('div', { class: 'transport' },
                h('button', { class: 'tbtn shuf', title: 'Shuffle: off / random / smart', onclick: cycleShuffle }, h('span', { id: 'shuf-icon' }), h('span', { class: 'mini' })),
                h('button', { class: 'tbtn', title: 'Previous (Ctrl+←)', onclick: prev }, icon('prev')),
                h('button', { class: 'playbtn', id: 'playbtn', title: 'Play / pause (Space)', onclick: toggle }, icon('play')),
                h('button', { class: 'tbtn', title: 'Next (Ctrl+→)', onclick: () => next(false) }, icon('next')),
                h('button', { class: 'tbtn rep', title: 'Repeat: off / all / one', onclick: cycleRepeat }, h('span', { id: 'rep-icon' }))),
            h('div', { class: 'seek' }, h('span', { dataset: { pos: '1' } }, '0:00'), progressBar(false), h('span', { class: 'r', dataset: { dur: '1' } }, '0:00'))),
        h('div', { class: 'pl-right' },
            h('button', { class: 'build-chip', id: 'build-chip', title: 'Effects', onclick: () => go('fx') }, icon('fx'), h('span', null, 'NO FX')),
            h('div', { class: 'vol' }, h('button', { onclick: () => { const v = player.volume > 0 ? 0 : (S.local.volumeBefore || 0.85); if (player.volume > 0) persist({ volumeBefore: player.volume }); player.setVolume(v); persist({ volume: v }); paintVol(); } }, icon('vol')), vol),
            h('button', { class: 'tbtn', title: 'Now playing', onclick: () => current() && go('now') }, icon('expand'))),
    );
    paintVol();
    updatePlayer();
}

function paintVol() {
    const v = player.volume;
    const f = $('#volfill'), t = $('#volthumb');
    if (f) f.style.width = v * 100 + '%';
    if (t) t.style.left = v * 100 + '%';
}

function updateBuildChip() {
    const c = $('#build-chip');
    if (!c) return;
    const l = buildLabel();
    c.classList.toggle('active', l.active);
    $('span', c).textContent = l.text;
}

function updatePlayer() {
    const s = current();
    const th = $('#pl-thumb');
    if (th) {
        const want = s ? s.key + ':' + (s.coverRev || 0) : '';
        if (th.dataset.want !== want) { th.dataset.want = want; th.replaceChildren(thumb(s, 'playing')); }
    }
    $('#pl-name') && ($('#pl-name').textContent = s ? s.title : '—');
    $('#pl-by') && ($('#pl-by').textContent = s ? artistOf(s) + (S.label ? ' · ' + S.label : '') : 'nothing playing');
    const heart = $('#pl-heart');
    if (heart) { setHeart(heart, !!(s && s.fav)); heart.dataset.key = s ? s.key : ''; }
    const pb = $('#playbtn');
    if (pb) pb.replaceChildren(icon(player.playing ? 'pause' : 'play'));
    const sh = $('#shuf-icon');
    if (sh) {
        sh.replaceChildren(icon(S.shuffle === 'smart' ? 'smart' : 'shuffle'));
        sh.parentElement.classList.toggle('on', S.shuffle !== 'off');
        const mini = $('.tbtn.shuf .mini');
        if (mini && !mini.dataset.busy) mini.textContent = { off: '', random: 'RND', smart: 'SMART' }[S.shuffle];
    }
    const rp = $('#rep-icon');
    if (rp) { rp.replaceChildren(icon(S.repeat === 'one' ? 'repeat1' : 'repeat')); rp.parentElement.classList.toggle('on', S.repeat !== 'off'); }
    $$('[data-dur]').forEach((el) => (el.textContent = fmtTime(player.duration)));
    updateBuildChip();
    api.playing(player.playing, s ? s.title : null);
    if ('mediaSession' in navigator) {
        navigator.mediaSession.playbackState = player.playing ? 'playing' : s ? 'paused' : 'none';
        if (s && navigator.mediaSession.metadata?.title !== s.title) {
            navigator.mediaSession.metadata = new MediaMetadata({ title: s.title, artist: artistOf(s), album: albumOf(s) });
        }
    }
}

// ------------------------------------------------------------------ bursts & toasts

function toast(title, text) {
    const box = $('#toasts');
    const t = h('div', { class: 'toast' }, h('b', null, title), text ? h('span', null, text) : null);
    box.append(t);
    while (box.children.length > 3) box.firstChild.remove();
    setTimeout(() => { t.style.transition = 'opacity .3s'; t.style.opacity = '0'; setTimeout(() => t.remove(), 300); }, 2600);
}

function burstStamp(text, sub) {
    const el = h('div', { class: 'stamp' }, text, sub ? h('small', null, sub) : null);
    $('#overlay').append(el);
    const main = $('#main');
    main.classList.remove('shake'); void main.offsetWidth; main.classList.add('shake');
    setTimeout(() => el.remove(), 1400);
}

function burstWipe(text, sub) {
    const r = $('#main').getBoundingClientRect();
    const box = h('div', { style: { position: 'absolute', left: r.left + 'px', top: r.top + 'px', width: r.width + 'px', height: r.height + 'px', overflow: 'hidden' } },
        h('div', { class: 'wipe' }, h('span', null, text), sub ? h('small', null, sub) : null));
    $('#overlay').append(box);
    setTimeout(() => box.remove(), 1100);
}

function burstHearts(el, on) {
    const r = el.getBoundingClientRect();
    const cx = r.left + r.width / 2, cy = r.top + r.height / 2;
    const n = on ? 16 : 8;
    for (let i = 0; i < n; i++) {
        const a = (i / n) * Math.PI * 2 + Math.random() * 0.3;
        const d = (on ? 46 : 24) + Math.random() * 30;
        const p = h('div', { class: 'px', style: { left: cx - 4 + 'px', top: cy - 4 + 'px', background: on ? 'var(--accent)' : 'var(--ink)' } });
        $('#overlay').append(p);
        p.animate([
            { transform: 'translate(0,0) scale(1)', opacity: 1 },
            { transform: `translate(${Math.cos(a) * d}px, ${Math.sin(a) * d + (on ? 0 : 20)}px) scale(${on ? 0.4 : 0.8})`, opacity: 0 },
        ], { duration: on ? 700 : 600, easing: 'cubic-bezier(.2,.8,.2,1)' }).onfinish = () => p.remove();
    }
    el.animate([{ transform: 'scale(1)' }, { transform: 'scale(1.5)' }, { transform: 'scale(1)' }], { duration: 380, easing: 'cubic-bezier(.2,.8,.2,1)' });
}

function scramble(el, text) {
    if (!el) return;
    const glyphs = 'ソN4TA!#%&/XZ0123456789';
    let n = 0;
    el.dataset.busy = '1';
    const id = setInterval(() => {
        n++;
        el.textContent = text.split('').map((ch, i) => (n > 6 + i * 2 ? ch : glyphs[Math.floor(Math.random() * glyphs.length)])).join('') || (n < 8 ? glyphs[n % glyphs.length] : '');
        if (n > 8 + text.length * 2) { clearInterval(id); el.textContent = text; delete el.dataset.busy; }
    }, 40);
}

// ------------------------------------------------------------------ the frame loop

let lastSave = 0;
function frameUi(lv, dt, now) {
    const pos = player.position, dur = player.duration;
    // progress bars
    $$('.bar:not(#volbar)').forEach((bar) => {
        const fl = bar.querySelector('[data-fill]');
        if (!fl) return;
        const p = bar.dataset.drag != null ? Number(bar.dataset.drag) : dur ? pos / dur : 0;
        fl.style.width = p * 100 + '%';
        fl.style.background = lv.accentCss;
        const th = bar.querySelector('[data-thumb]');
        if (th) th.style.left = p * 100 + '%';
    });
    $$('[data-pos]').forEach((el) => (el.textContent = fmtTime(pos)));

    // the pulse
    const k = lv.kick, p = lv.pulse;
    const pb = $('#playbtn');
    if (pb) { pb.style.transform = `scale(${1 + p * 0.08 + k * 0.1})`; pb.style.background = lv.accentCss; }
    const logo = $('#logo-word');
    if (logo) logo.style.transform = `scale(${1 + p * 0.05 + k * 0.06})`;
    const bf = $('#beatframe');
    if (bf) { bf.style.boxShadow = k > 0.02 || p > 0.05 ? `inset 0 0 0 ${2 + k * 6}px ${rgbCss(lv.accent, Math.min(1, k * 0.9 + p * 0.15))}` : 'none'; }
    const navOn = $('.nav-item.on');
    if (navOn) { navOn.style.background = lv.accentCss; navOn.style.transform = `translateX(${k * 6}px)`; }
    const art = $('#np-art');
    if (art) art.style.transform = `scale(${1 + k * 0.045 + p * 0.015})`;
    const shock = $('#np-shock');
    if (shock) {
        const age = (now - lv.beatAt) / 1000;
        const a = Math.max(0, 1 - age / 0.5);
        shock.style.opacity = a;
        shock.style.transform = `scale(${1 + (1 - a) * 0.12})`;
        shock.style.borderColor = lv.accentCss;
    }
    const tbs = $('.so', $('#titlebar'));
    if (tbs) tbs.style.color = lv.accentCss;

    if (backdrop) backdrop.draw(now, dt);

    // count a play the way the phone does: half the song, or 4 minutes
    const cur = current();
    if (cur && player.playing && !player.loading) {
        const d = pos - lastPos;
        if (d > 0 && d < 5) listened += d;
        lastPos = pos;
        if (!counted && dur > 0 && listened >= Math.min(dur / 2, 240)) {
            counted = true;
            api.played(cur.key);
        }
        api.progressBar(dur ? pos / dur : 0);
        if (now - lastSave > 5000) { lastSave = now; persist({ pos }); }
    }
}

// ------------------------------------------------------------------ keyboard

document.addEventListener('keydown', (e) => {
    const typing = e.target.closest('input, textarea');
    if (e.key === 'Escape') { closeMenu(); if (S.view.name === 'now') back(); if (typing) e.target.blur(); return; }
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'f') {
        e.preventDefault();
        if (S.view.name !== 'library') go('library');
        setTimeout(() => { const s = $('#search'); if (s) { s.focus(); s.select(); } }, 30);
        return;
    }
    if (typing) return;
    if (e.code === 'Space') { e.preventDefault(); toggle(); }
    else if (e.key === 'ArrowRight' && (e.ctrlKey || e.metaKey)) next(false);
    else if (e.key === 'ArrowLeft' && (e.ctrlKey || e.metaKey)) prev();
    else if (e.key === 'ArrowRight') player.seek(player.position + 5);
    else if (e.key === 'ArrowLeft') player.seek(player.position - 5);
    else if (e.key === 'ArrowUp') { player.setVolume(player.volume + 0.05); persist({ volume: player.volume }); paintVol(); e.preventDefault(); }
    else if (e.key === 'ArrowDown') { player.setVolume(player.volume - 0.05); persist({ volume: player.volume }); paintVol(); e.preventDefault(); }
    else if (e.key.toLowerCase() === 'l' && current()) toggleFav(current(), $('#pl-heart'));
    else if (e.key === 'Enter' && S.sel) {
        const list = filtered(viewSongs());
        const i = list.findIndex((s) => s.key === S.sel);
        if (i >= 0) playList(list, i, S.view.name.toUpperCase());
    }
});

// ------------------------------------------------------------------ boot

async function boot() {
    const init = await api.init();
    document.body.classList.toggle('mac', init.platform === 'darwin');
    S.local = init.local || {};
    S.status = init.status;
    S.have = new Set(init.have || []);
    setLibrary(init.library);
    S.shuffle = S.local.shuffle || 'off';
    S.repeat = S.local.repeat || 'off';
    S.sort = S.local.sort || S.sort;
    S.fxTab = S.local.fxTab || 'tempo';
    if (S.local.fx) { S.fx = normalize(S.local.fx); S.buildId = S.local.buildId || null; }
    else if (S.lib) { S.fx = normalize(S.lib.fx); S.buildId = S.lib.activeBuild || null; }
    player.volume = S.local.volume ?? 0.85;

    backdrop = new Backdrop($('#backdrop'));
    renderSidebar();
    renderPlayer();
    const startView = S.local.view && S.local.view.name && S.local.view.name !== 'now' ? S.local.view : { name: S.status.paired ? 'library' : 'phone' };
    go(startView.name, startView, { push: false });
    startLive();
    onFrame(frameUi);

    try {
        await player.init();
        attachAnalyser(player.analyser);
        player.setVolume(player.volume);
        player.setFx(effectiveFx(null).fx);
    } catch (e) {
        toast('AUDIO ENGINE FAILED', e.message);
        console.error(e);
    }
    player.addEventListener('state', () => { live.playing = player.playing; updatePlayer(); if (S.view.name === 'now') { const b = $('.stage .btn.fill'); if (b) b.replaceChildren(icon(player.playing ? 'pause' : 'play'), player.playing ? 'PAUSE' : 'PLAY'); } });
    player.addEventListener('load', () => { updatePlayer(); if (S.view.name === 'now') renderView(); });
    player.addEventListener('ended', () => next(true));
    player.addEventListener('error', (e) => {
        const s = current();
        toast("CAN'T PLAY", (s ? s.title + ' — ' : '') + e.detail.message);
        S.errors++;
        if (S.errors < 4 && S.qi + 1 < S.queue.length) setTimeout(() => next(false), 900);
    });

    // restore the last song, paused where it was
    if (S.local.queue && S.local.queue.length && S.lib) {
        S.queue = S.local.queue.filter((k) => S.byKey.has(k));
        S.original = (S.local.original || S.local.queue).filter((k) => S.byKey.has(k));
        S.qi = Math.min(Math.max(0, S.local.qi || 0), S.queue.length - 1);
        S.label = S.local.label || '';
        if (S.queue.length && S.have.has(S.queue[S.qi])) start(S.queue[S.qi], false, S.local.pos || 0);
        else updatePlayer();
    }

    api.onLibrary(async (lib) => {
        const scroll = $('#view').scrollTop;
        setLibrary(lib);
        S.have = new Set(await api.have());
        renderSidebar();
        if (S.view.name !== 'fx' && S.view.name !== 'phone' && !document.activeElement.closest('input')) {
            renderView();
            $('#view').scrollTop = scroll;
        } else if (S.view.name !== 'phone') {
            refreshTable();
        }
        updatePlayer();
    });
    api.onStatus((st) => {
        const wasPaired = S.status && S.status.paired;
        const wasState = S.status && S.status.state;
        S.status = st;
        renderSidebar();
        if (S.view.name === 'phone' && (wasPaired !== st.paired || wasState !== st.state || !st.paired)) {
            if (!document.activeElement.closest('input')) renderView();
        } else if (S.view.name === 'phone') {
            const n = $('#dl-now');
            if (n && st.current) n.textContent = `↓ ${st.current.title} · ${Math.round((st.current.received / st.current.size) * 100)}%`;
        }
        if (wasState && wasState !== st.state) {
            if (st.state === 'online') toast('LINK ON', 'synced with ' + (st.phone || 'the phone'));
            else if (st.state === 'offline' && wasState === 'online') toast('PHONE OFFLINE', 'the mirror keeps playing');
        }
    });
    api.onProgress((p) => {
        if (S.status) S.status.current = p;
        const r2 = $('.syncbox .row2');
        if (r2) r2.textContent = `↓ ${p.title} · ${Math.round((p.received / p.size) * 100)}%`;
        const n = $('#dl-now');
        if (n) n.textContent = `↓ ${p.title} · ${Math.round((p.received / p.size) * 100)}%`;
    });
    api.onSong(({ key }) => {
        S.have.add(key);
        $$(`.row[data-key="${CSS.escape(key)}"]`).forEach((r) => { r.classList.remove('missing'); const dl = $('.dl', r); if (dl) dl.remove(); });
    });
    api.onArt(({ key, rev }) => {
        S.artMiss.delete(key + '-' + rev);
        const s = S.byKey.get(key);
        $$(`.thumb[data-key="${CSS.escape(key)}"]`).forEach((t) => fillThumb(t, s));
    });
    api.onMediaKey((k) => {
        if (k === 'toggle') toggle();
        else if (k === 'next') next(false);
        else if (k === 'prev') prev();
        else if (k === 'pause') player.pause();
    });
    if ('mediaSession' in navigator) {
        navigator.mediaSession.setActionHandler('play', () => player.play());
        navigator.mediaSession.setActionHandler('pause', () => player.pause());
        navigator.mediaSession.setActionHandler('nexttrack', () => next(false));
        navigator.mediaSession.setActionHandler('previoustrack', () => prev());
    }
    window.addEventListener('beforeunload', () => saveQueue());
}

boot();
