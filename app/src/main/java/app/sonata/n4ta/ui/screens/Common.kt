package app.sonata.n4ta.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.ShuffleMode
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.data.SongStat
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.Glyph
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalLive
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.SwipeToHide
import app.sonata.n4ta.ui.kit.Thumb
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.detectBox
import app.sonata.n4ta.ui.kit.fmtTime
import app.sonata.n4ta.ui.kit.pad3
import app.sonata.n4ta.ui.kit.press
import kotlin.math.sin

/** Three little bars that jump with the beat. */
@Composable
fun PulseBars(modifier: Modifier = Modifier) {
    val live = LocalLive.current
    Canvas(modifier.size(14.dp)) {
        val p = live.pulse
        val t = live.positionMs / 180.0
        val w = size.width / 4.2f
        for (i in 0..2) {
            val wob = (sin(t + i * 1.7) * 0.5 + 0.5).toFloat()
            val h = size.height * (0.25f + 0.75f * (p * 0.7f + wob * 0.3f) * (if (i == 1) 1f else 0.8f))
            drawRect(live.accent, Offset(i * w * 1.6f, size.height - h), Size(w, h))
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    index: Int,
    stat: SongStat,
    playing: Boolean,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val pal = LocalPalette.current
    val nav = LocalNav.current
    Row(
        modifier
            .fillMaxWidth()
            .press(scaleTo = 0.985f, onLongClick = { nav.songMenu = song }, onClick = onClick)
            .padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(30.dp)) {
            if (playing) PulseBars() else SText(pad3(index), Type.label, color = pal.grey)
        }
        Thumb(song, Modifier.size(44.dp).detectBox("NOW", playing), playing)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            if (playing) AText(song.title, Type.title, maxLines = 1) else SText(song.title, Type.title, color = pal.ink, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (stat.fav) {
                    Glyph(G.HEART_FILL, size = 10.dp)
                    Spacer(Modifier.width(4.dp))
                }
                if (stat.pin != null) {
                    Glyph(G.PIN, size = 10.dp, tint = pal.grey)
                    Spacer(Modifier.width(4.dp))
                }
                Label(song.artist, Modifier.weight(1f, fill = false))
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            SText(fmtTime(song.durationMs), Type.label, color = pal.ink)
            if (stat.plays > 0) SText("×${stat.plays}", Type.label, color = pal.grey)
        }
        if (trailing != null) trailing() else IconBox(G.MORE, size = 38.dp, iconSize = 18.dp, tint = pal.grey) { nav.songMenu = song }
    }
}

/** A song row that hides itself when swiped all the way left. */
@Composable
fun HideableSongRow(song: Song, index: Int, stat: SongStat, playing: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    SwipeToHide(modifier, onHide = {
        app.library.hide(listOf(song.key))
        app.engine.onHidden(listOf(song.key))
        nav.burst(BurstKind.HIDE, song.title)
        nav.toast("HIDDEN · ${song.title.uppercase()}", "UNDO") { app.library.unhide(listOf(song.key)) }
    }) {
        SongRow(song, index, stat, playing, onClick = onClick)
    }
}

/** PLAY / SHUFFLE / SMART row used on collection headers. */
@Composable
fun PlayButtons(keys: List<String>, label: String, modifier: Modifier = Modifier) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PosterButton("PLAY", Modifier.weight(1f), G.PLAY) { app.engine.play(keys, 0, ShuffleMode.OFF, label) }
        PosterButton("SHUFFLE", Modifier.weight(1f), G.SHUFFLE, filled = false) {
            app.engine.play(keys, -1, ShuffleMode.RANDOM, label)
            nav.burst(BurstKind.SHUFFLE, "SHUFFLE", "${keys.size} SONGS · PURE RANDOM")
        }
        PosterButton("SMART", Modifier.weight(1f), G.SMART, filled = false) {
            app.engine.play(keys, -1, ShuffleMode.SMART, label)
            nav.burst(BurstKind.SHUFFLE, "SMART", "LEAST PLAYED COME FIRST")
        }
    }
}
