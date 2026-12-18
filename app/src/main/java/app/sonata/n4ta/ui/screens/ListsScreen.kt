package app.sonata.n4ta.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.ui.Detail
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.SmartKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.Glyph
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.OnAccent
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.SectionHeader
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.TextPrompt
import app.sonata.n4ta.ui.kit.Thumb
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.fmtTotal
import app.sonata.n4ta.ui.kit.plural
import app.sonata.n4ta.ui.kit.gridPaper
import app.sonata.n4ta.ui.kit.pad3
import app.sonata.n4ta.ui.kit.press

@Composable
fun ListsScreen() {
    val app = SonataApp.instance
    val lib by app.library.view.collectAsState()
    val nav = LocalNav.current
    val pal = LocalPalette.current
    var creating by remember { mutableStateOf(false) }
    val lists = lib.user.playlists
    val listTotal = remember(lib) { lists.sumOf { p -> lib.songsFor(p.keys).sumOf { it.durationMs } } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("head") {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp).padding(top = 14.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Squares()
                        Spacer(Modifier.height(6.dp))
                        Label("Playlists            02")
                        Label("Primary / secondary")
                    }
                    Label("WHERE DO YOU END")
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    SText("LISTS", Type.hero, color = pal.ink)
                    Spacer(Modifier.width(10.dp))
                    AText("-0${lists.size.coerceAtMost(9)}", Type.h1)
                }
                Rule(thickness = 2.dp)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Label("PLAYLISTS"); SText(pad3(lists.size), Type.h3, color = pal.ink) }
                    Column { Label("IN LISTS"); SText(fmtTotal(listTotal), Type.h3, color = pal.ink) }
                    Column(horizontalAlignment = Alignment.End) { Label("WHOLE LIBRARY"); SText(fmtTotal(lib.totalMs), Type.h3, color = pal.ink) }
                }
                Rule()
            }
        }
        item("smart") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionHeader("A", "SMART LISTS")
                val kinds = SmartKind.entries
                for (row in kinds.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        row.forEachIndexed { i, k ->
                            val songs = remember(lib, k) { smartSongs(k, lib) }
                            SmartTile(k, songs.size, songs.sumOf { it.durationMs }, accent = k == SmartKind.FAVORITES || k == SmartKind.LEAST, modifier = Modifier.weight(1f)) {
                                nav.open(Detail.Smart(k))
                            }
                        }
                    }
                }
            }
        }
        item("yours") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SectionHeader("B", "YOUR LISTS") {
                    PosterButton("NEW", glyph = G.PLUS, small = true) { creating = true }
                }
                if (lists.isEmpty()) {
                    SText("No playlists yet. Make one, then long-press any song → ADD TO LIST.", Type.body, color = pal.grey, modifier = Modifier.padding(vertical = 12.dp))
                }
            }
        }
        itemsIndexed(lists, key = { _, p -> p.id }) { i, p ->
            val songs = lib.songsFor(p.keys)
            Row(
                Modifier
                    .fillMaxWidth()
                    .animateItem()
                    .press(scaleTo = 0.98f) { nav.open(Detail.PlaylistD(p.id)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(64.dp).gridPaper(8.dp)) {
                    songs.take(4).forEachIndexed { j, s ->
                        Thumb(s, Modifier.size(32.dp).padding(1.dp).align(when (j) { 0 -> Alignment.TopStart; 1 -> Alignment.TopEnd; 2 -> Alignment.BottomStart; else -> Alignment.BottomEnd }))
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Label("LIST ${pad3(i + 1)}")
                    SText(p.name.uppercase(), Type.h2, color = pal.ink, maxLines = 2)
                    Label("${plural(songs.size, "TRACK")} · ${fmtTotal(songs.sumOf { it.durationMs })}")
                }
                IconBox(G.PLAY, size = 44.dp, filled = true) { app.engine.play(songs.map { it.key }, 0, null, p.name.uppercase()) }
            }
        }
    }

    if (creating) {
        TextPrompt("NEW LIST", "", "CREATE", onDismiss = { creating = false }) { name ->
            val id = app.library.createPlaylist(name)
            creating = false
            nav.pickSongsFor = id
        }
    }
}

@Composable
private fun SmartTile(k: SmartKind, count: Int, total: Long, accent: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val m = modifier.aspectRatio(1.15f).press(scaleTo = 0.95f, onClick = onClick)
    Column((if (accent) m.accentBg() else m.border(1.5.dp, pal.ink)).padding(10.dp)) {
        val c = if (accent) OnAccent else pal.ink
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(
                when (k) {
                    SmartKind.FAVORITES -> G.HEART_FILL
                    SmartKind.MOST -> G.REPEAT
                    SmartKind.LEAST -> G.SMART
                    SmartKind.RECENT -> G.PLUS
                },
                size = 16.dp, tint = c,
            )
            Spacer(Modifier.weight(1f))
            SText(pad3(count), Type.labelB, color = c)
        }
        Spacer(Modifier.weight(1f))
        SText(k.title, Type.h2, color = c, maxLines = 2)
        SText(fmtTotal(total), Type.label, color = c)
    }
}
