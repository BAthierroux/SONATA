# ソN4TA!

An offline music player for Android — and its desktop twin: halftone posters, grid paper, one
red that drifts and breathes with whatever is playing. It plays the audio files already on your
phone. No account, no ads, nothing sent anywhere.

## Features

**Library**
- Songs, albums, artists, favourites, search, sort
- Total running time for the whole library, for every playlist, album and artist
- Playlists: create, rename, reorder, remove, add from any song
- Smart lists: Favourites, Most played, Forgotten (least played), Recently played
- **Swipe a song left, all the way, to hide it.** Hidden songs live in the **Vault** tab: they
  never come up in shuffle, random, albums or lists. Play, unhide or delete them from there.

**Playback**
- Queue (play next, add to queue, reorder, remove), repeat, A-B loop, sleep timer, skip silence
- **Smart shuffle**: every song can come up, but the less you have played a song the better its
  odds. Songs heard in the last hours are pushed back. Strength is adjustable in SYS.
- Play counts, skip counts, listening time

**FX rack** (applies live, and to exports) — one sound engine in C++, shared with the desktop app
- Tempo (speed without pitch) through a phase-vocoder time-stretch, so slowing down and
  speeding up stay smooth and natural; fluid pitch (±12 semitones, cent steps) with an optional
  natural-voice (formant) mode; vinyl-style rate through a sinc resampler
- 19 effects in a swipeable strip, each with its own panel: EQ (10 bands, presets, preamp),
  bass, filter, distortion, **bitcrush**, **earrape**, lo-fi, chorus, flanger, phaser, tremolo,
  8D, reverb, echo, width, karaoke
- Reverb rebuilt as a dense feedback-delay network (rooms, plate, hall, slowed, cathedral,
  space) with pre-delay and low cut, so it stays clean on any song
- A/B bypass, saveable **builds**, 19 built-in ones (Slowed + Reverb, Nightcore, 8D, 8-bit…)
- Pin a build to a song: it loads every time that song plays
- Render the playing song with the current sound to a new file (`Music/SONATA/Exports`)

**Portrait editor**: give any song a cover from your gallery — frame, zoom and rotate it, adjust
brightness / contrast / saturation, or turn it into a duotone or halftone poster — and edit its
title, artist and album. Edits are backed up with the songs.

**Colour**
- Only the red changes: it drifts around the colour wheel (or stays warm, or stays fixed), and
  pulses with the kick and loudness of the song, read from the actual audio.
- Paper and ink themes; the paper, greys and black never change.
- Every tab has its own poster backdrop (pixel sun, schematic grid, signal field, redacted
  file, thermal camera), and actions get their own animation: favourite, hide, shuffle, build
  loaded, saved.

**Widget**: play/pause, previous, next, **random**; pulses with the song while it plays.

**Lock screen / quick settings / notification**: full controls plus favourite and shuffle mode
buttons. Android colours those controls from the artwork, so the artwork is a halftone poster
drawn in the current red. It is recoloured on every track change; Android does not let apps
animate those system controls live.

## Desktop: every song on your phone, on your PC

`desktop/` is ソN4TA! for Windows (and macOS / Linux): a Spotify-style player for the library on
your phone. Install `SONATA-Setup-….exe`, then:

1. On the phone: SYS → **Desktop link** → switch it on (PC and phone on the same Wi-Fi).
2. Tap **Pair a computer**: a six-digit code appears.
3. In SONATA on the PC, pick the phone (it is found on the Wi-Fi automatically, or type the
   address the phone shows) and type the code.

The installer isn't code-signed, so Windows SmartScreen will say it "protected your PC": click
**More info → Run anyway**. It installs for your user only (no admin prompt). If Windows asks
whether SONATA may use the network, allow **private networks**: that is how it finds the phone.
The mirror lives in `%APPDATA%\SONATA` and is kept if you uninstall.

From then on the PC keeps a full copy of the library — songs, covers, edits, favourites,
playlists and builds — so it plays offline too. A song added on the phone shows up on the PC
within seconds; one deleted or hidden on the phone disappears there. Favourites and plays made on
the PC go back to the phone, so smart shuffle knows what you heard on either. The phone is the
source: nothing is uploaded from the PC.

Same sound engine (compiled to WebAssembly), same builds, same FX strip, same drifting red — in
step with the phone's. Media keys and Windows taskbar buttons control playback.

The link is a small HTTP server on the phone (port 47630) that only paired computers can read:
pairing needs the code shown on the phone, tokens are stored hashed, and any computer can be
signed out from the phone. It runs only while the switch is on, with a notification showing.

## Backup: getting everything back on a new phone

SYS → Backup → choose a folder (SD card, USB drive, or a folder your cloud app syncs). ソN4TA!
mirrors every song there, plus a `sonata-backup.json` with favourites, play counts, hidden
songs, playlists, builds and settings, plus a copy of the app's own installer
(`SONATA-install-v….apk`). New songs are copied automatically, and the data file follows
every favourite, play count and playlist change within about a minute.

Or SYS → **Export everything as one .zip**.

On a new phone: open the `SONATA-install` APK from the backup, then SYS → Restore → from
folder / from .zip. Songs go back into `Music/SONATA` and all your data is matched back to them.
Picking an old backup folder with "choose folder" is safe too: it is merged in first, never
overwritten.

Favourites, playlists and settings are also included in Android's own device backup.

## Building

**Android** — JDK 17+ and the Android SDK (platform 35, NDK 28, CMake 3.22+).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/
./gradlew assembleRelease      # signed if the variables below are set
```

Release signing reads `SONATA_KEYSTORE`, `SONATA_KEYSTORE_PASSWORD`, `SONATA_KEY_ALIAS` and
`SONATA_KEY_PASSWORD` from the environment. Keystores are never committed (see `.gitignore`).
Updates must be signed with the same key to install over an existing copy.

Android 8.0 (API 26) or newer.

**Sound engine** — `core/` (C++17). `core/tests/run.sh` builds and runs its tests.

**Desktop** — Node 20+.

```sh
cd desktop
npm install
npm start                      # run it
npm test                       # the WebAssembly engine, outside the browser
npm run wasm                   # rebuild src/engine.wasm from core/ (needs Emscripten)
npm run dist:win               # dist/SONATA-Setup-<version>.exe, from any OS
```

## Licences

Fonts (Anton, Inter Tight, JetBrains Mono, Instrument Serif, Dela Gothic One) are used under
the SIL Open Font License 1.1. AndroidX, Jetpack Compose and Media3 are Apache 2.0.
Signalsmith Stretch and Signalsmith Linear (time-stretch), Electron and bonjour-service are MIT.
