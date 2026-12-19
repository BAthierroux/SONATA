// The only bridge between the page and the main process.
'use strict';
const { contextBridge, ipcRenderer } = require('electron');

const on = (channel) => (cb) => {
    const fn = (_e, payload) => cb(payload);
    ipcRenderer.on(channel, fn);
    return () => ipcRenderer.removeListener(channel, fn);
};

contextBridge.exposeInMainWorld('sonata', {
    init: () => ipcRenderer.invoke('init'),
    pair: (host, port, code) => ipcRenderer.invoke('pair', { host, port, code }),
    unpair: () => ipcRenderer.invoke('unpair'),
    have: () => ipcRenderer.invoke('have'),
    retry: () => ipcRenderer.invoke('retry'),
    fav: (key, fav) => ipcRenderer.invoke('fav', { key, fav }),
    played: (key) => ipcRenderer.invoke('played', key),
    saveLocal: (patch) => ipcRenderer.invoke('local', patch),
    openMirror: () => ipcRenderer.invoke('open-mirror'),
    playing: (playing, title) => ipcRenderer.send('playing', { playing, title }),
    progressBar: (v) => ipcRenderer.send('progress-bar', v),
    onLibrary: on('library'),
    onStatus: on('status'),
    onProgress: on('progress'),
    onArt: on('art'),
    onSong: on('song'),
    onMediaKey: on('media-key'),
});
