@file:OptIn(UnstableApi::class)

package app.sonata.n4ta.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import app.sonata.n4ta.R
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.audio.NativeFxProcessor
import app.sonata.n4ta.audio.SonataChain
import app.sonata.n4ta.data.FxBuild
import app.sonata.n4ta.data.FxSettings
import app.sonata.n4ta.data.PlaybackSnapshot
import app.sonata.n4ta.data.ShuffleMode
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.data.SongStat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class PlayerUi(
    val current: String? = null,
    val index: Int = -1,
    val queue: List<String> = emptyList(),
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: ShuffleMode = ShuffleMode.OFF,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val label: String = "",
    val loopA: Long = -1,
    val loopB: Long = -1,
    val sleepAt: Long = 0,
    val sleepEndOfTrack: Boolean = false,
    val pinned: String? = null,
)

object SmartShuffle {
    /**
     * Weighted shuffle (Efraimidis–Spirakis): every song can come up, but songs you have
     * played less get proportionally better odds; songs heard in the last few hours are damped.
     */
    fun order(keys: List<String>, stat: (String) -> SongStat, bias: Float, now: Long = System.currentTimeMillis()): List<String> {
        if (keys.size < 2) return keys
        val b = bias.coerceIn(0f, 4f).toDouble()
        return keys.map { k ->
            val s = stat(k)
            var w = 1.0 / (1.0 + s.plays).pow(b)
            val since = now - s.lastPlayed
            if (s.lastPlayed > 0 && since < 6 * 3600_000L) w *= 0.35 + 0.65 * (since / (6 * 3600_000.0))
            val u = Math.random().coerceAtLeast(1e-12)
            k to ln(u) / w.coerceAtLeast(1e-9)
        }.sortedByDescending { it.second }.map { it.first }
    }
}

class SonataEngine(private val app: SonataApp, private val scope: CoroutineScope) {

    val fxProcessor = NativeFxProcessor()
    /** told when the effective speed changes (lock screen / notification progress) */
    var onSpeedChanged: (() -> Unit)? = null
    val player: ExoPlayer

    private val _state = MutableStateFlow(PlayerUi())
    val state: StateFlow<PlayerUi> = _state.asStateFlow()
    private val _fx = MutableStateFlow(FxSettings())
    val fx: StateFlow<FxSettings> = _fx.asStateFlow()

    private var shuffleMode = ShuffleMode.OFF
    private var original: List<String> = emptyList()
    private var label = ""
    private var queueCache: List<String> = emptyList()
    private var session: MediaSession? = null
    private var restored = false

    // pinned builds
    private var pinnedId: String? = null
    private var globalFx: FxSettings? = null

    // listening stats
    private var trackKey: String? = null
    private var listened = 0L
    private var counted = false
    private var lastPos = -1L
    private val pendingListen = HashMap<String, Long>()
    private var pendingTotal = 0L
    private var ticks = 0

    // A-B loop, sleep timer
    private var loopA = -1L
    private var loopB = -1L
    private var loopMsg: PlayerMessage? = null
    private var sleepJob: Job? = null
    private var sleepAt = 0L

    init {
        val ctx = app
        val renderers = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessorChain(SonataChain(fxProcessor))
                .build()
        }
        player = ExoPlayer.Builder(ctx, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.skipSilenceEnabled = app.settings.value.skipSilence
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                    queueCache = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
                }
                sync()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                onTransition(mediaItem?.mediaId, reason)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    flushListening()
                    saveSnapshot()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // a broken or missing file: move on instead of stopping the music
                if (player.mediaItemCount > 1 && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })

        val u = app.userStore.value
        setFx(u.fx, persist = false)

        scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
        // portrait edits (title, artist, cover) reach the lock screen, notification and widget at once
        scope.launch {
            app.library.view.map { it.user.meta }.distinctUntilChanged().drop(1).collect { refreshMetadata() }
        }
    }

    private fun refreshMetadata() {
        val byKey = app.library.view.value.byKey
        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            val s = byKey[item.mediaId] ?: continue
            val fresh = itemFor(s)
            val md = item.mediaMetadata
            if (md.title != s.title || md.artist != s.artist || md.albumTitle != s.album || md.artworkUri != fresh.mediaMetadata.artworkUri) {
                player.replaceMediaItem(i, fresh)
            }
        }
        sync()
    }

    // ------------------------------------------------------------------ state

    val currentKey: String? get() = player.currentMediaItem?.mediaId
    val shuffle: ShuffleMode get() = shuffleMode

    private fun sync() {
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: (currentSong()?.durationMs ?: 0L)
        _state.value = PlayerUi(
            current = currentKey,
            index = player.currentMediaItemIndex,
            queue = queueCache,
            isPlaying = player.isPlaying,
            playWhenReady = player.playWhenReady,
            durationMs = max(0L, dur),
            shuffle = shuffleMode,
            repeat = player.repeatMode,
            label = label,
            loopA = loopA,
            loopB = loopB,
            sleepAt = sleepAt,
            sleepEndOfTrack = player.pauseAtEndOfMediaItems,
            pinned = pinnedId,
        )
        app.widgets.onPlayerState()
        refreshSessionButtons()
    }

    fun currentSong(): Song? = currentKey?.let { app.library.view.value.byKey[it] }

    fun positionMs(): Long = player.currentPosition

    fun durationMs(): Long = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (currentSong()?.durationMs ?: 0L)

    // ------------------------------------------------------------------ items

    fun itemFor(key: String): MediaItem? {
        val s = app.library.view.value.byKey[key] ?: return null
        return itemFor(s)
    }

    fun itemFor(s: Song): MediaItem = MediaItem.Builder()
        .setMediaId(s.key)
        .setUri(s.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(s.title)
                .setArtist(s.artist)
                .setAlbumTitle(s.album)
                .setDisplayTitle(s.title)
                .setArtworkUri(Uri.parse("sonata://art/${Uri.encode(s.key)}" + if (s.coverRev > 0) "?v=${s.coverRev}" else ""))
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build(),
        )
        .build()

    private fun items(keys: List<String>): List<MediaItem> = keys.mapNotNull { itemFor(it) }

    private fun shuffled(keys: List<String>, mode: ShuffleMode): List<String> = when (mode) {
        ShuffleMode.OFF -> keys
        ShuffleMode.RANDOM -> keys.shuffled()
        ShuffleMode.SMART -> {
            val view = app.library.view.value
            SmartShuffle.order(keys, { view.stat(it) }, app.settings.value.smartBias)
        }
    }

    // ------------------------------------------------------------------ playing

    /**
     * Play [keys]. [start] is the index to begin with, or -1 to start anywhere (random).
     * [mode] overrides the current shuffle mode.
     */
    fun play(keys: List<String>, start: Int = 0, mode: ShuffleMode? = null, label: String = "") {
        val byKey = app.library.view.value.byKey
        val list = keys.filter { it in byKey }
        if (list.isEmpty()) return
        val m = mode ?: shuffleMode
        val startKey = if (start in keys.indices) keys[start].takeIf { it in byKey } else null
        original = list
        this.label = label
        val order: List<String>
        val index: Int
        if (m == ShuffleMode.OFF) {
            order = list
            index = startKey?.let { list.indexOf(it) }?.coerceAtLeast(0) ?: (0 until list.size).random()
        } else {
            order = if (startKey != null) listOf(startKey) + shuffled(list - startKey, m) else shuffled(list, m)
            index = 0
        }
        shuffleMode = m
        clearLoop()
        player.setMediaItems(items(order), index, 0L)
        player.prepare()
        player.play()
        saveSnapshot()
    }

    fun playRandom() {
        val visible = app.library.view.value.visible.map { it.key }
        if (visible.isEmpty()) return
        val mode = if (shuffleMode == ShuffleMode.OFF) ShuffleMode.SMART else shuffleMode
        play(visible, -1, mode, "RANDOM")
    }

    fun toggle() {
        if (player.mediaItemCount == 0) {
            playRandom()
            return
        }
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition(0)
            player.play()
        }
    }

    fun play() {
        if (player.mediaItemCount == 0) playRandom() else {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun pause() = player.pause()

    fun next() {
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
        else if (player.mediaItemCount > 0 && player.repeatMode == Player.REPEAT_MODE_OFF) player.seekTo(0, 0)
    }

    fun previous() {
        if (player.currentPosition > 3500 || !player.hasPreviousMediaItem()) player.seekTo(0) else player.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) = player.seekTo(ms.coerceAtLeast(0))

    fun setShuffle(mode: ShuffleMode) {
        if (mode == shuffleMode) return
        val count = player.mediaItemCount
        val cur = currentKey
        if (count == 0 || cur == null) {
            shuffleMode = mode
            sync()
            return
        }
        if (mode == ShuffleMode.OFF) {
            val orig = original.ifEmpty { queueCache }
            val pos = orig.indexOf(cur)
            if (pos >= 0) rebuildAround(orig, pos)
        } else {
            if (shuffleMode == ShuffleMode.OFF) original = queueCache
            val rest = queueCache.filterIndexed { i, _ -> i != player.currentMediaItemIndex }
            rebuildAround(listOf(cur) + shuffled(rest, mode), 0)
        }
        shuffleMode = mode
        sync()
        saveSnapshot()
    }

    fun cycleShuffle() = setShuffle(
        when (shuffleMode) {
            ShuffleMode.OFF -> ShuffleMode.RANDOM
            ShuffleMode.RANDOM -> ShuffleMode.SMART
            ShuffleMode.SMART -> ShuffleMode.OFF
        },
    )

    fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        saveSnapshot()
    }

    /** Keep the current item playing, replace everything around it with [keys]. */
    private fun rebuildAround(keys: List<String>, newIndex: Int) {
        val cur = player.currentMediaItemIndex
        val count = player.mediaItemCount
        if (cur + 1 < count) player.removeMediaItems(cur + 1, count)
        if (cur > 0) player.removeMediaItems(0, cur)
        val before = items(keys.subList(0, newIndex))
        val after = items(keys.subList(min(newIndex + 1, keys.size), keys.size))
        if (before.isNotEmpty()) player.addMediaItems(0, before)
        if (after.isNotEmpty()) player.addMediaItems(after)
    }

    // ------------------------------------------------------------------ queue

    fun playNext(keys: List<String>) {
        val its = items(keys)
        if (its.isEmpty()) return
        if (player.mediaItemCount == 0) {
            play(keys, 0, ShuffleMode.OFF, "QUEUE")
            return
        }
        player.addMediaItems(player.currentMediaItemIndex + 1, its)
        val ci = original.indexOf(currentKey)
        if (ci >= 0) original = original.toMutableList().apply { addAll(ci + 1, keys) }
        saveSnapshot()
    }

    fun addToQueue(keys: List<String>) {
        val its = items(keys)
        if (its.isEmpty()) return
        if (player.mediaItemCount == 0) {
            play(keys, 0, ShuffleMode.OFF, "QUEUE")
            return
        }
        player.addMediaItems(its)
        original = original + keys
        saveSnapshot()
    }

    fun jumpTo(index: Int) {
        if (index in 0 until player.mediaItemCount) {
            player.seekTo(index, 0)
            player.play()
        }
    }

    fun removeAt(index: Int) {
        if (index !in 0 until player.mediaItemCount) return
        val key = player.getMediaItemAt(index).mediaId
        player.removeMediaItem(index)
        original = original - key
        saveSnapshot()
    }

    fun moveInQueue(from: Int, to: Int) {
        val n = player.mediaItemCount
        if (from in 0 until n && to in 0 until n && from != to) player.moveMediaItem(from, to)
    }

    fun clearUpcoming() {
        val cur = player.currentMediaItemIndex
        val n = player.mediaItemCount
        if (cur + 1 < n) player.removeMediaItems(cur + 1, n)
        saveSnapshot()
    }

    /** Hidden songs leave every queue immediately. */
    fun onHidden(keys: Collection<String>) {
        val set = keys.toHashSet()
        original = original.filterNot { it in set }
        val cur = currentKey
        for (i in player.mediaItemCount - 1 downTo 0) {
            val k = player.getMediaItemAt(i).mediaId
            if (k in set && k != cur) player.removeMediaItem(i)
        }
        if (cur != null && cur in set) {
            if (player.mediaItemCount > 1) {
                val idx = player.currentMediaItemIndex
                val wasPlaying = player.playWhenReady
                if (player.hasNextMediaItem()) player.seekToNextMediaItem() else player.seekTo(0, 0)
                player.removeMediaItem(idx)
                player.playWhenReady = wasPlaying
            } else {
                player.stop()
                player.clearMediaItems()
            }
        }
        saveSnapshot()
    }

    // ------------------------------------------------------------------ FX

    fun setFx(f: FxSettings, persist: Boolean = true) {
        val speedBefore = _fx.value.speedFactor
        _fx.value = f
        // live: the native engine glides to the new settings without interrupting playback
        fxProcessor.setFx(f)
        if (f.speedFactor != speedBefore) onSpeedChanged?.invoke()
        if (persist && pinnedId == null) app.userStore.update { it.copy(fx = f) }
    }

    fun editFx(fn: (FxSettings) -> FxSettings) {
        setFx(fn(_fx.value))
        if (pinnedId == null) app.userStore.update { it.copy(activeBuild = null) }
    }

    fun applyBuild(b: FxBuild) {
        if (pinnedId != null) {
            setFx(b.fx, persist = false)
            return
        }
        setFx(b.fx)
        app.userStore.update { it.copy(activeBuild = b.id) }
    }

    private fun applyPinFor(key: String?) {
        val pin = key?.let { app.library.view.value.stat(it).pin }?.let { app.library.buildById(it) }
        if (pin != null) {
            if (pinnedId == null) globalFx = _fx.value
            pinnedId = pin.id
            setFx(pin.fx, persist = false)
        } else if (pinnedId != null) {
            pinnedId = null
            globalFx?.let { setFx(it, persist = true) }
            globalFx = null
        }
    }

    /** Re-evaluate the pin of the playing song (after pin/unpin from the UI). */
    fun refreshPin() = applyPinFor(currentKey).also { sync() }

    fun setSkipSilence(on: Boolean) {
        player.skipSilenceEnabled = on
    }

    // ------------------------------------------------------------------ A-B loop, sleep

    fun loopStep() {
        val pos = player.currentPosition
        when {
            loopA < 0 -> loopA = pos
            loopB < 0 -> {
                if (pos > loopA + 300) loopB = pos else { loopB = loopA; loopA = pos }
                installLoop()
            }
            else -> clearLoop()
        }
        sync()
    }

    private fun installLoop() {
        loopMsg?.cancel()
        if (loopA < 0 || loopB <= loopA) return
        loopMsg = player.createMessage { _, _ -> if (loopB > 0) player.seekTo(loopA) }
            .setLooper(Looper.getMainLooper())
            .setPosition(player.currentMediaItemIndex, loopB)
            .setDeleteAfterDelivery(false)
            .send()
    }

    fun clearLoop() {
        loopMsg?.cancel()
        loopMsg = null
        loopA = -1
        loopB = -1
    }

    fun sleepIn(minutes: Int) {
        sleepJob?.cancel()
        player.pauseAtEndOfMediaItems = false
        if (minutes <= 0) {
            sleepAt = 0
            sync()
            return
        }
        sleepAt = System.currentTimeMillis() + minutes * 60_000L
        sleepJob = scope.launch {
            delay(minutes * 60_000L - 6000)
            // gentle fade out
            for (i in 30 downTo 0) {
                player.volume = i / 30f
                delay(200)
            }
            player.pause()
            player.volume = 1f
            sleepAt = 0
            sync()
        }
        sync()
    }

    fun sleepAtEndOfTrack(on: Boolean) {
        sleepJob?.cancel()
        sleepAt = 0
        player.pauseAtEndOfMediaItems = on
        sync()
    }

    // ------------------------------------------------------------------ transitions & stats

    private fun onTransition(key: String?, reason: Int) {
        // the previous track: skipped early?
        val prev = trackKey
        if (prev != null && prev != key && !counted && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && listened in 1..30_000) {
            app.library.countSkip(prev)
        }
        if (player.pauseAtEndOfMediaItems && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            player.pauseAtEndOfMediaItems = false
        }
        trackKey = key
        listened = 0
        counted = false
        lastPos = -1
        clearLoop()
        applyPinFor(key)
        val view = app.library.view.value
        app.pulse.setCurrent(key?.let { view.byKey[it] })
        // warm up the next song's pulse map
        val nextIdx = player.nextMediaItemIndex
        if (nextIdx != C.INDEX_UNSET) view.byKey[player.getMediaItemAt(nextIdx).mediaId]?.let { app.pulse.request(it) }
        saveSnapshot()
    }

    private fun tick() {
        if (!player.isPlaying) return
        val key = currentKey ?: return
        if (key != trackKey) {
            trackKey = key; listened = 0; counted = false; lastPos = -1
        }
        val pos = player.currentPosition
        val delta = pos - lastPos
        if (lastPos >= 0 && delta in 1..5000) listened += delta
        lastPos = pos
        pendingTotal += 1000
        pendingListen[key] = (pendingListen[key] ?: 0L) + 1000
        val dur = durationMs()
        if (!counted && dur > 0 && listened >= min(dur / 2, 240_000L)) {
            counted = true
            app.library.countPlay(key)
        }
        if (++ticks % 30 == 0) flushListening()
        if (ticks % 5 == 0) saveSnapshot()
    }

    private fun flushListening() {
        if (pendingTotal == 0L) return
        app.library.addListening(HashMap(pendingListen), pendingTotal)
        pendingListen.clear()
        pendingTotal = 0
    }

    // ------------------------------------------------------------------ persistence

    fun saveSnapshot() {
        if (!restored) return
        // read the queue from the player itself: the cache can lag one event behind
        val queue = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }
        app.playbackStore.set(
            PlaybackSnapshot(
                queue = queue,
                original = original,
                index = player.currentMediaItemIndex.coerceAtLeast(0),
                positionMs = player.currentPosition.coerceAtLeast(0),
                shuffle = shuffleMode,
                repeat = player.repeatMode,
                label = label,
            ),
        )
    }

    /** Put the last queue back (paused) once the library is known. */
    fun restore() {
        if (restored) return
        restored = true
        if (player.mediaItemCount > 0) return
        val snap = app.playbackStore.value
        val byKey = app.library.view.value.byKey
        // older snapshots could hold an empty queue next to a full play order: use the order then
        val saved = snap.queue.ifEmpty { snap.original }
        val q = saved.filter { it in byKey && !app.library.view.value.stat(it).hidden }
        shuffleMode = snap.shuffle
        original = snap.original.filter { it in byKey }
        label = snap.label
        player.repeatMode = snap.repeat
        if (q.isEmpty()) {
            sync()
            return
        }
        val curKey = saved.getOrNull(snap.index)
        val idx = q.indexOf(curKey).let { if (it < 0) 0 else it }
        player.setMediaItems(items(q), idx, if (q.getOrNull(idx) == curKey) snap.positionMs else 0L)
        player.prepare()
        sync()
    }

    fun resumptionItems(): Pair<List<MediaItem>, Pair<Int, Long>> {
        val snap = app.playbackStore.value
        val its = items(snap.queue.ifEmpty { snap.original })
        return its to (snap.index.coerceIn(0, max(0, its.size - 1)) to snap.positionMs)
    }

    // ------------------------------------------------------------------ session buttons

    fun attachSession(s: MediaSession?) {
        session = s
        refreshSessionButtons()
    }

    fun sessionButtons(): List<CommandButton> {
        val fav = currentKey?.let { app.library.view.value.stat(it).fav } ?: false
        return listOf(
            CommandButton.Builder()
                .setDisplayName(app.getString(if (fav) R.string.unfavorite else R.string.favorite))
                .setIconResId(if (fav) R.drawable.ic_heart_filled else R.drawable.ic_heart)
                .setSessionCommand(SessionCommand(CMD_FAV, Bundle.EMPTY))
                .build(),
            CommandButton.Builder()
                .setDisplayName(app.getString(R.string.shuffle_mode))
                .setIconResId(
                    when (shuffleMode) {
                        ShuffleMode.OFF -> R.drawable.ic_repeat
                        ShuffleMode.RANDOM -> R.drawable.ic_shuffle
                        ShuffleMode.SMART -> R.drawable.ic_smart_shuffle
                    },
                )
                .setSessionCommand(SessionCommand(CMD_SHUFFLE, Bundle.EMPTY))
                .build(),
        )
    }

    private var lastButtonsSig = ""

    fun refreshSessionButtons() {
        val s = session ?: return
        val fav = currentKey?.let { app.library.view.value.stat(it).fav } ?: false
        val sig = "$fav/$shuffleMode"
        if (sig == lastButtonsSig) return
        lastButtonsSig = sig
        s.setCustomLayout(sessionButtons())
    }

    fun toggleFavoriteCurrent() {
        val k = currentKey ?: return
        app.library.toggleFavorite(k)
        lastButtonsSig = ""
        scope.launch {
            delay(50)
            refreshSessionButtons()
            app.widgets.onPlayerState(force = true)
        }
    }

    companion object {
        const val CMD_FAV = "sonata.FAV"
        const val CMD_SHUFFLE = "sonata.SHUFFLE"
    }
}
