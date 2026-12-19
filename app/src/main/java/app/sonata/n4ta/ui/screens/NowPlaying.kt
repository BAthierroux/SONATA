package app.sonata.n4ta.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.ShuffleMode
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.Tab
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.Glyph
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.Backdrop
import app.sonata.n4ta.ui.kit.LocalSettings
import app.sonata.n4ta.ui.kit.Scene
import app.sonata.n4ta.ui.kit.beatFrame
import androidx.compose.ui.graphics.drawscope.Stroke
import app.sonata.n4ta.ui.kit.LocalLive
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.Marquee
import app.sonata.n4ta.ui.kit.OnAccent
import app.sonata.n4ta.ui.kit.PosterArt
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.VerticalTitle
import app.sonata.n4ta.ui.kit.WaveSeek
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.cropMarks
import app.sonata.n4ta.ui.kit.detectBox
import app.sonata.n4ta.ui.kit.fmtTime
import app.sonata.n4ta.ui.kit.gridPaper
import app.sonata.n4ta.ui.kit.pad3
import app.sonata.n4ta.ui.kit.press
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun NowPlaying() {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val live = LocalLive.current
    val st by app.engine.state.collectAsState()
    val lib by app.library.view.collectAsState()
    val fx by app.engine.fx.collectAsState()
    val song = st.current?.let { lib.byKey[it] }
    val stat = song?.let { lib.stat(it.key) }
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    var sleepOpen by remember { mutableStateOf(false) }
    val seconds by remember { derivedStateOf { live.positionMs / 1000 } }
    val buildName = (st.pinned ?: lib.user.activeBuild)?.let { app.library.buildById(it)?.name }

    Box(
        Modifier
            .fillMaxSize()
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .background(pal.paper)
            .beatFrame(live)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (drag.value > 160f) {
                                nav.nowPlaying = false
                                drag.snapTo(0f)
                            } else drag.animateTo(0f, spring(0.7f, 500f))
                        }
                    },
                ) { change, dy ->
                    if (drag.value + dy >= 0f) {
                        change.consume()
                        scope.launch { drag.snapTo((drag.value + dy).coerceAtLeast(0f)) }
                    }
                }
            },
    ) {
        // poster furniture: halftone ground + pill, graph paper strip on the right, red rule on the left
        if (LocalSettings.current.backdrops) Backdrop(Scene.STAGE)
        Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().width(118.dp).gridPaper(16.dp))
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxHeight(0.62f).width(3.dp)
                .graphicsLayer { scaleX = 1f + live.kick * 2.5f; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
                .accentBg(),
        )

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // header
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBox(G.DOWN, size = 42.dp) { nav.nowPlaying = false }
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Squares(3, 5.dp, 4.dp)
                        Spacer(Modifier.width(8.dp))
                        Label("NOW PLAYING", bold = true, color = pal.ink)
                    }
                    Label(st.label.ifBlank { "ソN4TA!" } + "  ·  " + when (st.shuffle) {
                        ShuffleMode.OFF -> "IN ORDER"
                        ShuffleMode.RANDOM -> "SHUFFLE"
                        ShuffleMode.SMART -> "SMART SHUFFLE"
                    })
                }
                Column(horizontalAlignment = Alignment.End) {
                    AText("ITER", Type.h3)
                    AText("-${pad3(st.index + 1)}", Type.h3)
                }
            }
            Spacer(Modifier.height(8.dp))

            // poster: art + vertical title
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val titleW = 98.dp
                val artSize = minOf(maxWidth - titleW, maxHeight - 92.dp).coerceAtLeast(120.dp)
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f)) {
                        AnimatedContent(
                            targetState = song,
                            transitionSpec = {
                                (fadeIn(tween(260)) + scaleIn(tween(320), initialScale = 0.94f)) togetherWith fadeOut(tween(160))
                            },
                            label = "art",
                        ) { s ->
                            Box(
                                Modifier
                                    .padding(top = 12.dp)
                                    .size(artSize)
                                    // square shock-waves leave the poster on every beat
                                    .drawBehind {
                                        val t = if (live.beatAt == 0L) 1f else ((System.currentTimeMillis() - live.beatAt) / 650f).coerceIn(0f, 1f)
                                        if (t < 1f && live.kick > 0f) {
                                            for (i in 0..1) {
                                                val g = (t * (1f + i * 0.6f)) * 26.dp.toPx() + i * 10.dp.toPx()
                                                drawRect(
                                                    live.accent.copy(alpha = (1f - t) * (0.9f - i * 0.4f)),
                                                    Offset(-g, -g), Size(size.width + 2 * g, size.height + 2 * g),
                                                    style = Stroke((1f - t) * 4.dp.toPx() + 1f),
                                                )
                                            }
                                        }
                                    }
                                    .graphicsLayer {
                                        val k = 1f + live.kick * 0.045f + live.pulse * 0.015f
                                        scaleX = k; scaleY = k
                                    }
                                    .cropMarks(12.dp, (-6).dp)
                                    .detectBox("TRACK_${pad3(st.index + 1)}  ·  ×${stat?.plays ?: 0}")
                                    // hold the poster to edit its portrait (cover + credits)
                                    .pointerInput(s?.key) { detectTapGestures(onLongPress = { s?.let { nav.editSong = it } }) },
                            ) {
                                PosterArt(s, Modifier.fillMaxSize())
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        SText((song?.artist ?: "—").uppercase(), Type.h2, color = pal.ink, maxLines = 1)
                        Label((song?.album ?: "") + if (buildName != null) "   ■ $buildName" else "")
                    }
                    AnimatedContent(
                        targetState = song?.title ?: "Nothing playing",
                        transitionSpec = { slideInVertically(tween(380)) { it / 3 } + fadeIn(tween(300)) togetherWith fadeOut(tween(150)) },
                        label = "title",
                        modifier = Modifier.width(titleW).fillMaxHeight(),
                    ) { t ->
                        VerticalTitle(t, Modifier.fillMaxSize().padding(start = 6.dp))
                    }
                }
            }

            // seek
            Spacer(Modifier.height(6.dp))
            WaveSeek(st.durationMs, Modifier.fillMaxWidth().height(54.dp)) { app.engine.seekTo(it) }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                SText(fmtTime(seconds * 1000), Type.monoB, color = pal.ink)
                if (st.loopA >= 0) {
                    Spacer(Modifier.width(10.dp))
                    AText(if (st.loopB >= 0) "LOOP ${fmtTime(st.loopA)}–${fmtTime(st.loopB)}" else "A ${fmtTime(st.loopA)} → set B", Type.labelB)
                }
                Spacer(Modifier.weight(1f))
                SText("-" + fmtTime((st.durationMs - seconds * 1000).coerceAtLeast(0)), Type.mono, color = pal.grey)
                SText(" / " + fmtTime(st.durationMs), Type.mono, color = pal.grey)
            }

            // transport
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconBox(
                    when (st.shuffle) { ShuffleMode.OFF -> G.ORDER; ShuffleMode.RANDOM -> G.SHUFFLE; ShuffleMode.SMART -> G.SMART },
                    size = 48.dp, tint = if (st.shuffle == ShuffleMode.OFF) pal.grey else null,
                ) {
                    app.engine.cycleShuffle()
                    when (app.engine.shuffle) {
                        ShuffleMode.OFF -> nav.burst(BurstKind.SHUFFLE, "IN ORDER", "ONE AFTER ANOTHER")
                        ShuffleMode.RANDOM -> nav.burst(BurstKind.SHUFFLE, "SHUFFLE", "PURE RANDOM")
                        ShuffleMode.SMART -> nav.burst(BurstKind.SHUFFLE, "SMART", "LEAST PLAYED COME FIRST")
                    }
                }
                IconBox(G.PREV, size = 56.dp, iconSize = 30.dp) { app.engine.previous() }
                Box(
                    Modifier
                        .size(84.dp)
                        .graphicsLayer {
                            val s = 1f + live.pulse * 0.08f + live.kick * 0.1f
                            scaleX = s; scaleY = s
                        }
                        .accentBg()
                        .press(scaleTo = 0.9f) { app.engine.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(if (st.playWhenReady) G.PAUSE else G.PLAY, size = 38.dp, tint = OnAccent)
                }
                IconBox(G.NEXT, size = 56.dp, iconSize = 30.dp) { app.engine.next() }
                IconBox(
                    if (st.repeat == Player.REPEAT_MODE_ONE) G.REPEAT_ONE else G.REPEAT,
                    size = 48.dp, tint = if (st.repeat == Player.REPEAT_MODE_OFF) pal.grey else null,
                ) { app.engine.cycleRepeat() }
            }

            // extras
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconBox(if (stat?.fav == true) G.HEART_FILL else G.HEART, size = 44.dp, tint = if (stat?.fav == true) null else pal.ink) {
                    song?.let {
                        app.engine.toggleFavoriteCurrent()
                        if (stat?.fav == true) nav.burst(BurstKind.UNFAV, "REMOVED FROM FAVS") else nav.burst(BurstKind.FAV, "SAVED · FAVOURITE", it.title.uppercase())
                    }
                }
                IconBox(G.LOOP, size = 44.dp, tint = if (st.loopA >= 0) null else pal.ink) { app.engine.loopStep() }
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .border(1.5.dp, pal.ink)
                        .press(scaleTo = 0.96f) { nav.nowPlaying = false; nav.go(Tab.FX) }
                        .drawBehind {
                            if (!fx.isNeutral && !fx.bypass) drawRect(live.accent, Offset.Zero, Size(6.dp.toPx(), size.height))
                        }
                        .padding(start = 12.dp, end = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val tempo = "%.2f×".format(fx.speedFactor)
                    val pitch = (if (fx.pitch + 12 * log2(fx.rate) >= 0) "+" else "") + "%.1fst".format(fx.pitch + 12 * log2(fx.rate))
                    Marquee(if (fx.bypass) "FX BYPASSED · ORIGINAL" else "FX  $tempo  $pitch" + (buildName?.let { "  ·  $it" } ?: ""), Type.labelB)
                }
                IconBox(G.TIMER, size = 44.dp, tint = if (st.sleepAt > 0 || st.sleepEndOfTrack) null else pal.ink) { sleepOpen = true }
                IconBox(G.QUEUE, size = 44.dp) { nav.queue = true }
            }
            if (song != null) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Fade into you — where do you end", Modifier.weight(1f))
                    IconBox(G.MORE, size = 34.dp, iconSize = 16.dp, tint = pal.grey) { nav.songMenu = song }
                }
            }
        }
    }

    if (sleepOpen) {
        PosterDialog({ sleepOpen = false }, "SLEEP TIMER") {
            if (st.sleepAt > 0) Label("STOPS AT ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(st.sleepAt))}")
            if (st.sleepEndOfTrack) Label("STOPS AFTER THIS SONG")
            Spacer(Modifier.height(8.dp))
            val opts = listOf(10, 20, 30, 45, 60, 90)
            for (row in opts.chunked(3)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    row.forEach { m ->
                        PosterButton("$m MIN", Modifier.weight(1f), filled = false, small = true) {
                            app.engine.sleepIn(m); sleepOpen = false; nav.toast("SLEEP IN $m MIN")
                        }
                    }
                }
            }
            PosterButton("END OF THIS SONG", Modifier.fillMaxWidth(), G.TIMER, filled = false) {
                app.engine.sleepAtEndOfTrack(true); sleepOpen = false; nav.toast("STOPS AFTER THIS SONG")
            }
            Spacer(Modifier.height(8.dp))
            PosterButton("OFF", Modifier.fillMaxWidth(), G.CLOSE) {
                app.engine.sleepIn(0); app.engine.sleepAtEndOfTrack(false); sleepOpen = false
            }
        }
    }
}

private fun log2(x: Float): Float = (Math.log(x.toDouble()) / Math.log(2.0)).toFloat()
