package app.sonata.n4ta.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.ui.Detail
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.SmartKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.Confirm
import app.sonata.n4ta.ui.kit.FitTitle
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterArt
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.TextPrompt
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.fmtTime
import app.sonata.n4ta.ui.kit.fmtTotal
import app.sonata.n4ta.ui.kit.gridPaper
import app.sonata.n4ta.ui.kit.pad3

@Composable
fun CollectionScreen(d: Detail) {
    val app = SonataApp.instance
    val lib by app.library.view.collectAsState()
    val st by app.engine.state.collectAsState()
    val nav = LocalNav.current
    val pal = LocalPalette.current
    var editing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    val playlist = (d as? Detail.PlaylistD)?.let { p -> lib.user.playlists.firstOrNull { it.id == p.id } }
    val (title, kicker, songs) = when (d) {
        is Detail.Album -> Triple(d.name, "ALBUM", lib.albums.firstOrNull { it.id == d.id && it.name == d.name }?.songs ?: emptyList())
        is Detail.Artist -> Triple(d.name, "ARTIST", lib.artists.firstOrNull { it.name == d.name }?.songs ?: emptyList())
        is Detail.PlaylistD -> Triple(playlist?.name ?: "LIST", "PLAYLIST", playlist?.let { lib.songsFor(it.keys) } ?: emptyList())
        is Detail.Smart -> Triple(d.kind.title, "SMART LIST", smartSongs(d.kind, lib))
    }
    val keys = songs.map { it.key }
    val total = songs.sumOf { it.durationMs }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("head") {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBox(G.BACK, size = 40.dp) { nav.back() }
                    Spacer(Modifier.width(6.dp))
                    AText("■ $kicker", Type.labelB)
                    Spacer(Modifier.weight(1f))
                    if (playlist != null) {
                        IconBox(G.PLUS, size = 40.dp) { nav.pickSongsFor = playlist.id }
                        IconBox(if (editing) G.CHECK else G.DRAG, size = 40.dp) { editing = !editing }
                        IconBox(G.MORE, size = 40.dp) { menu = true }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        FitTitle(title.uppercase(), Type.hero, color = pal.ink, maxLines = 3)
                        Spacer(Modifier.height(6.dp))
                        Squares()
                    }
                    if (songs.isNotEmpty()) {
                        Box(Modifier.size(92.dp).gridPaper(9.dp)) {
                            PosterArt(songs.first(), Modifier.fillMaxSize())
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Rule(thickness = 2.dp)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Label("TRACKS"); SText(pad3(songs.size), Type.h3, color = pal.ink) }
                    Column { Label("RUNNING TIME"); SText(fmtTime(total), Type.h3, color = pal.ink) }
                    Column(horizontalAlignment = Alignment.End) { Label("≈"); SText(fmtTotal(total), Type.h3, color = pal.ink) }
                }
                Rule()
                Spacer(Modifier.height(10.dp))
                if (d is Detail.Smart) Label(d.kind.sub)
                if (songs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    PlayButtons(keys, title.uppercase())
                }
            }
        }
        if (songs.isEmpty()) item("empty") {
            EmptyState("EMPTY", if (playlist != null) "tap + to add songs" else "nothing here yet")
        }
        itemsIndexed(songs, key = { _, s -> s.key }) { i, s ->
            val playing = s.key == st.current
            if (playlist != null && editing) {
                SongRow(s, i + 1, lib.stat(s.key), playing, Modifier.animateItem(), trailing = {
                    Row {
                        IconBox(G.ARROW_UR, size = 34.dp, iconSize = 14.dp, tint = pal.ink) { app.library.movePlaylistItem(playlist.id, i, (i - 1).coerceAtLeast(0)) }
                        IconBox(G.DOWN, size = 34.dp, iconSize = 14.dp, tint = pal.ink) { app.library.movePlaylistItem(playlist.id, i, (i + 1).coerceAtMost(songs.lastIndex)) }
                        IconBox(G.CLOSE, size = 34.dp, iconSize = 14.dp, tint = null) { app.library.removeFromPlaylist(playlist.id, s.key) }
                    }
                }) { app.engine.play(keys, i, null, title.uppercase()) }
            } else {
                HideableSongRow(s, i + 1, lib.stat(s.key), playing, Modifier.animateItem()) {
                    app.engine.play(keys, i, null, title.uppercase())
                }
            }
        }
    }

    if (menu && playlist != null) {
        PosterDialog({ menu = false }, playlist.name) {
            PosterButton("RENAME", Modifier.fillMaxWidth(), G.LIST, filled = false) { menu = false; renaming = true }
            Spacer(Modifier.height(8.dp))
            PosterButton("DELETE LIST", Modifier.fillMaxWidth(), G.TRASH) { menu = false; deleting = true }
        }
    }
    if (renaming && playlist != null) {
        TextPrompt("RENAME LIST", playlist.name, "RENAME", onDismiss = { renaming = false }) {
            app.library.renamePlaylist(playlist.id, it)
            renaming = false
        }
    }
    if (deleting && playlist != null) {
        Confirm("DELETE \"${playlist.name}\"?", "The songs stay in your library — only the list goes.", "DELETE", { deleting = false }) {
            app.library.deletePlaylist(playlist.id)
            deleting = false
            nav.back()
        }
    }
}

fun smartSongs(kind: SmartKind, lib: app.sonata.n4ta.data.LibraryView): List<Song> = when (kind) {
    SmartKind.FAVORITES -> lib.favorites
    SmartKind.MOST -> lib.visible.filter { lib.stat(it.key).plays > 0 }.sortedByDescending { lib.stat(it.key).plays }.take(100)
    SmartKind.LEAST -> lib.visible.sortedWith(compareBy<Song> { lib.stat(it.key).plays }.thenBy { lib.stat(it.key).lastPlayed }).take(100)
    SmartKind.RECENT -> lib.visible.sortedByDescending { it.dateAdded }.take(100)
}
