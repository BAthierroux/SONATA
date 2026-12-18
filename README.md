# ソN4TA!

An offline music player for Android: halftone posters, grid paper, one red that drifts and
breathes with whatever is playing. It plays the audio files already on your phone. No account,
no ads, nothing sent anywhere.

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

**FX rack** (applies live, and to exports)
- Tempo (speed without pitch), fluid pitch (±12 semitones, cent steps), vinyl-style rate
- 10-band graphic EQ you drag directly, presets, preamp, bass boost
- Reverb (mix, size, damping), stereo width, 8D orbit, karaoke (vocal reduction)
- A/B bypass, saveable **builds**, 10 built-in ones (Slowed + Reverb, Nightcore, 8D…)
- Pin a build to a song: it loads every time that song plays
- Render the playing song with the current sound to a new file (`Music/SONATA/Exports`)

**Colour**
- Only the red changes: it drifts around the colour wheel (or stays warm, or stays fixed), and
  pulses with the kick and loudness of the song, read from the actual audio.
- Paper and ink themes; the paper, greys and black never change.

**Widget**: play/pause, previous, next, **random**; pulses with the song while it plays.

**Lock screen / quick settings / notification**: full controls plus favourite and shuffle mode
buttons. Android colours those controls from the artwork, so the artwork is a halftone poster
drawn in the current red. It is recoloured on every track change; Android does not let apps
animate those system controls live.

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

Requires JDK 17+ and the Android SDK (platform 35).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/
./gradlew assembleRelease      # signed if the variables below are set
```

Release signing reads `SONATA_KEYSTORE`, `SONATA_KEYSTORE_PASSWORD`, `SONATA_KEY_ALIAS` and
`SONATA_KEY_PASSWORD` from the environment. Keystores are never committed (see `.gitignore`).
Updates must be signed with the same key to install over an existing copy.

Android 8.0 (API 26) or newer.

## Licences

Fonts (Anton, Inter Tight, JetBrains Mono, Instrument Serif, Dela Gothic One) are used under
the SIL Open Font License 1.1. AndroidX, Jetpack Compose and Media3 are Apache 2.0.
