package app.sonata.n4ta.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.AlbumGroup
import app.sonata.n4ta.data.LibraryView
import app.sonata.n4ta.data.ShuffleMode
import app.sonata.n4ta.data.SortMode
import app.sonata.n4ta.data.sortedByMode
import app.sonata.n4ta.ui.Detail
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.Chip
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.Logo
import app.sonata.n4ta.ui.kit.LocalLive
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.Thumb
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.fmtTotal
import app.sonata.n4ta.ui.kit.plural
import app.sonata.n4ta.ui.kit.pad3
import app.sonata.n4ta.ui.kit.press

private enum class LibTab(val label: String) { SONGS("SONGS"), ALBUMS("ALBUMS"), ARTISTS("ARTISTS"), FAVS("FAVS") }

@Composable
fun LibraryScreen() {
    val app = SonataApp.instance
    val lib by app.library.view.collectAsState()
    val st by app.engine.state.collectAsState()
    val settings by app.settings.collectAsState()
    val scanning by app.library.scanning.collectAsState()
    val nav = LocalNav.current
    val pal = LocalPalette.current
    var tab by rememberSaveable { mutableStateOf(LibTab.SONGS) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortOpen by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()

    val sorted = remember(lib, settings.sort) { lib.visible.sortedByMode(settings.sort, lib.user) }
    val q = query.trim().lowercase()
    val songs = remember(sorted, q) {
        if (q.isEmpty()) sorted else sorted.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        full("header") { Header(lib, scanning) }
        full("search") {
            if (nav.search) SearchBar(query, { query = it }) { nav.search = false; query = "" }
        }
        full("tabs") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibTab.entries.forEach { t -> Chip(t.label, tab == t) { tab = t } }
                Spacer(Modifier.weight(1f))
                IconBox(G.SEARCH, size = 36.dp, iconSize = 20.dp) { nav.search = !nav.search }
                IconBox(G.SORT, size = 36.dp, iconSize = 20.dp) { sortOpen = true }
            }
        }
        when (tab) {
            LibTab.SONGS -> {
                full("play") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PosterButton("SMART SHUFFLE", Modifier.weight(1.3f), G.SMART) {
                            app.engine.play(songs.map { it.key }, -1, ShuffleMode.SMART, "LIBRARY")
                            nav.burst(BurstKind.SHUFFLE, "SMART SHUFFLE", "LEAST PLAYED COME FIRST")
                        }
                        PosterButton("RANDOM", Modifier.weight(1f), G.DICE, filled = false) {
                            app.engine.playRandom()
                            nav.burst(BurstKind.SHUFFLE, "RANDOM", "ROLL THE DICE")
                        }
                    }
                }
                full("sortlabel") {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Label("SORT · ${settings.sort.label}")
                        Spacer(Modifier.weight(1f))
                        Label("${songs.size} SHOWN")
                    }
                }
                if (songs.isEmpty() && lib.loaded) full("empty") { EmptyState(if (q.isNotEmpty()) "NO MATCH" else "NO SONGS YET", if (q.isNotEmpty()) "try another word" else "download some music — it shows up here on its own") }
                val keys = songs.map { it.key }
                songItems(songs, lib, st.current) { i -> app.engine.play(keys, i, null, "LIBRARY") }
            }
            LibTab.ALBUMS -> {
                val albums = if (q.isEmpty()) lib.albums else lib.albums.filter { it.name.lowercase().contains(q) || it.artist.lowercase().contains(q) }
                items(albums.size, key = { "al" + albums[it].id + albums[it].name }) { i ->
                    AlbumCard(albums[i], i) { nav.open(Detail.Album(albums[i].id, albums[i].name)) }
                }
            }
            LibTab.ARTISTS -> {
                val artists = if (q.isEmpty()) lib.artists else lib.artists.filter { it.name.lowercase().contains(q) }
                items(artists.size, key = { "ar" + artists[it].name }, span = { GridItemSpan(maxLineSpan) }) { i ->
                    val a = artists[i]
                    Row(
                        Modifier.fillMaxWidth().press(scaleTo = 0.98f) { nav.open(Detail.Artist(a.name)) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SText(pad3(i + 1), Type.label, color = pal.grey, modifier = Modifier.width(34.dp))
                        Column(Modifier.weight(1f)) {
                            SText(a.name.uppercase(), Type.h3, color = pal.ink, maxLines = 1)
                            Label("${plural(a.songs.size, "TRACK")} · ${plural(a.albums, "ALBUM")} · ${fmtTotal(a.totalMs)}")
                        }
                        IconBox(G.PLAY, size = 38.dp, iconSize = 18.dp, tint = null) { app.engine.play(a.songs.map { it.key }, 0, null, a.name.uppercase()) }
                    }
                }
            }
            LibTab.FAVS -> {
                val favs = if (q.isEmpty()) lib.favorites else lib.favorites.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
                full("favhead") {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Label("${favs.size} FAVORITES · ${fmtTotal(favs.sumOf { it.durationMs })}")
                        Spacer(Modifier.height(8.dp))
                        PlayButtons(favs.map { it.key }, "FAVORITES")
                    }
                }
                if (favs.isEmpty()) full("nofav") { EmptyState("NO FAVORITES", "tap ♥ on the player or long-press a song") }
                val keys = favs.map { it.key }
                songItems(favs, lib, st.current) { i -> app.engine.play(keys, i, null, "FAVORITES") }
            }
        }
    }

    if (sortOpen) {
        PosterDialog({ sortOpen = false }, "SORT BY") {
            SortMode.entries.forEach { m ->
                Row(
                    Modifier.fillMaxWidth().press(scaleTo = 0.98f) {
                        app.settingsStore.update { it.copy(sort = m) }
                        sortOpen = false
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (settings.sort == m) AText("■ ", Type.monoB) else SText("□ ", Type.mono, color = pal.grey)
                    SText(m.label, Type.monoB, color = pal.ink)
                }
            }
        }
    }
}

fun LazyGridScope.full(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

fun LazyGridScope.songItems(
    songs: List<app.sonata.n4ta.data.Song>,
    lib: LibraryView,
    current: String?,
    onPlay: (Int) -> Unit,
) {
    itemsIndexed(songs, key = { _, s -> s.key }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { i, s ->
        HideableSongRow(s, i + 1, lib.stat(s.key), s.key == current, Modifier.animateItem()) { onPlay(i) }
    }
}

@Composable
private fun Header(lib: LibraryView, scanning: Boolean) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp).padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Squares()
                Spacer(Modifier.height(6.dp))
                Label("Curated sound        01")
                Label("Co-existing forms    02")
                Label(if (scanning) "Scanning…            03" else "Existence loop       03")
            }
            Column(horizontalAlignment = Alignment.End) {
                // these sit on the halftone sun, so they're ink, not grey
                Label("VERSION 1.1", bold = true, color = pal.ink)
                Label("WHERE DO I BEGIN", bold = true, color = pal.ink)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.width(10.dp).height(34.dp).background(pal.ink))
            }
        }
        Spacer(Modifier.height(10.dp))
        // the logo: ソ in the live accent, N4TA! in ink, breathing with the beat
        Logo(
            Modifier.fillMaxWidth(0.94f).graphicsLayer {
                val s = 1f + live.pulse * 0.05f + live.kick * 0.06f
                scaleX = s; scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            },
            maxSize = 66.sp,
        )
        Spacer(Modifier.height(10.dp))
        Rule(thickness = 2.dp)
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("TRACKS", pad3(lib.visible.size))
            Stat("TOTAL TIME", fmtTotal(lib.totalMs))
            Stat("FAVS", pad3(lib.favorites.size))
            Stat("LISTENED", fmtTotal(lib.user.totalListenMs))
        }
        Rule()
    }
}

@Composable
private fun Stat(label: String, value: String) {
    val pal = LocalPalette.current
    Column {
        Label(label)
        SText(value, Type.h3, color = pal.ink)
    }
}

@Composable
private fun SearchBar(query: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val pal = LocalPalette.current
    val focus = remember { FocusRequester() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).border(1.5.dp, pal.ink).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AText("■ FIND", Type.labelB)
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = query,
            onValueChange = onChange,
            singleLine = true,
            textStyle = Type.title.copy(color = pal.ink),
            cursorBrush = SolidColor(pal.ink),
            modifier = Modifier.weight(1f).padding(vertical = 12.dp).focusRequester(focus),
        )
        IconBox(G.CLOSE, size = 42.dp, iconSize = 18.dp, onClick = onClose)
    }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
}

@Composable
private fun AlbumCard(a: AlbumGroup, index: Int, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Column(
        Modifier
            .padding(start = if (index % 2 == 0) 14.dp else 6.dp, end = if (index % 2 == 0) 6.dp else 14.dp, top = 8.dp, bottom = 8.dp)
            .press(scaleTo = 0.96f, onClick = onClick),
    ) {
        Box {
            Thumb(a.songs.first(), Modifier.fillMaxWidth().aspectRatio(1f))
            Box(Modifier.align(Alignment.TopStart).background(pal.paper).padding(horizontal = 5.dp, vertical = 2.dp)) {
                AText(pad3(index + 1), Type.labelB)
            }
        }
        Spacer(Modifier.height(6.dp))
        SText(a.name.uppercase(), Type.h3, color = pal.ink, maxLines = 2)
        Label(a.artist)
        Label("${a.songs.size} TRK · ${fmtTotal(a.totalMs)}")
    }
}

@Composable
fun EmptyState(title: String, sub: String) {
    val pal = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 40.dp)) {
        Squares()
        Spacer(Modifier.height(10.dp))
        SText(title, Type.h1, color = pal.ink)
        SText(sub, Type.body, color = pal.grey)
    }
}
