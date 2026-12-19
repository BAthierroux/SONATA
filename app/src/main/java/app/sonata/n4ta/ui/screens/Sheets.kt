package app.sonata.n4ta.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.BuiltInBuilds
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.ui.LocalActions
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.Chip
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.Glyph
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.Logo
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.TextPrompt
import app.sonata.n4ta.ui.kit.Thumb
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.fmtTime
import app.sonata.n4ta.ui.kit.fmtTotal
import app.sonata.n4ta.ui.kit.pad3
import app.sonata.n4ta.ui.kit.press
import kotlin.math.roundToInt

/** Generic bottom sheet: scrim + slide-up panel. */
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val pal = LocalPalette.current
    val y = remember { Animatable(600f) }
    LaunchedEffect(Unit) { y.animateTo(0f, spring(0.82f, 420f)) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .press(haptic = false, scaleTo = 1f, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, y.value.roundToInt()) }
                .background(pal.paper)
                .press(haptic = false, scaleTo = 1f) { }
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(4.dp).accentBg())
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SheetAction(g: G, text: String, sub: String? = null, accent: Boolean = false, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().press(scaleTo = 0.98f, onClick = onClick).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(g, size = 20.dp, tint = if (accent) null else pal.ink)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            SText(text, Type.monoB, color = pal.ink)
            if (sub != null) SText(sub, Type.small, color = pal.grey)
        }
    }
}

@Composable
fun SongSheet(song: Song) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val actions = LocalActions.current
    val pal = LocalPalette.current
    val lib by app.library.view.collectAsState()
    val stat = lib.stat(song.key)
    var info by remember { mutableStateOf(false) }
    var pinPick by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val close = { nav.songMenu = null }

    Sheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(song, Modifier.size(54.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                SText(song.title, Type.title, color = pal.ink, maxLines = 2)
                Label("${song.artist} · ${fmtTime(song.durationMs)} · ×${stat.plays}")
            }
        }
        Spacer(Modifier.height(10.dp))
        Rule()
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            SheetAction(G.NEXT, "PLAY NEXT") { app.engine.playNext(listOf(song.key)); nav.toast("PLAYS NEXT"); close() }
            SheetAction(G.QUEUE, "ADD TO QUEUE") { app.engine.addToQueue(listOf(song.key)); nav.toast("ADDED TO QUEUE"); close() }
            SheetAction(G.LIST, "ADD TO LIST…") { nav.addToPlaylist = listOf(song.key); close() }
            SheetAction(if (stat.fav) G.HEART_FILL else G.HEART, if (stat.fav) "UNFAVORITE" else "FAVORITE", accent = true) {
                app.library.toggleFavorite(song.key)
                if (stat.fav) nav.burst(BurstKind.UNFAV, "REMOVED FROM FAVS") else nav.burst(BurstKind.FAV, "SAVED · FAVOURITE", song.title.uppercase())
                close()
            }
            SheetAction(G.PIN, if (stat.pin != null) "CHANGE PINNED BUILD" else "PIN A BUILD", sub = stat.pin?.let { app.library.buildById(it)?.name }?.let { "auto-loads: $it" } ?: "auto-load an FX build whenever this song plays") {
                pinPick = true
            }
            SheetAction(G.EXPORT, "RENDER WITH CURRENT FX", sub = "saves a new file in Music/SONATA/Exports") {
                val b = lib.user.activeBuild?.let { app.library.buildById(it)?.name } ?: "edit"
                app.exporter.export(song, app.engine.fx.value, b)
                close()
            }
            SheetAction(G.DISC, "EDIT PORTRAIT", sub = "your own cover, title, artist and album") { nav.editSong = song; close() }
            SheetAction(G.SHARE, "SHARE") { actions.share(song); close() }
            SheetAction(G.INFO, "INFO") { info = true }
            if (stat.hidden) {
                SheetAction(G.EYE, "UNHIDE") { app.library.unhide(listOf(song.key)); nav.burst(BurstKind.UNHIDE, song.title); close() }
            } else {
                SheetAction(G.HIDE, "HIDE", sub = "or swipe the song all the way left") {
                    app.library.hide(listOf(song.key)); app.engine.onHidden(listOf(song.key))
                    nav.burst(BurstKind.HIDE, song.title)
                    nav.toast("HIDDEN · ${song.title.uppercase()}", "UNDO") { app.library.unhide(listOf(song.key)) }
                    close()
                }
            }
            SheetAction(G.TRASH, "DELETE FROM PHONE") { confirmDelete = true }
        }
    }

    if (info) {
        PosterDialog({ info = false }, "INFO") {
            @Composable fun line(k: String, v: String) {
                Row(Modifier.padding(vertical = 3.dp)) {
                    Label(k, Modifier.width(96.dp))
                    SText(v, Type.small, color = pal.ink)
                }
            }
            line("TITLE", song.title)
            line("ARTIST", song.artist)
            line("ALBUM", song.album)
            line("LENGTH", fmtTime(song.durationMs))
            line("SIZE", "%.1f MB".format(song.sizeBytes / 1_048_576.0))
            line("FORMAT", song.mime ?: "?")
            line("FOLDER", song.folder)
            line("FILE", song.displayName)
            line("PLAYS", stat.plays.toString())
            line("SKIPS", stat.skips.toString())
            line("LISTENED", fmtTotal(stat.listenMs))
        }
    }
    if (pinPick) {
        PosterDialog({ pinPick = false }, "PIN A BUILD") {
            val builds = BuiltInBuilds.all.drop(1) + lib.user.builds
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (stat.pin != null) PosterButton("UNPIN", Modifier.fillMaxWidth(), G.CLOSE, filled = false) {
                    app.library.pinBuild(song.key, null); app.engine.refreshPin(); pinPick = false; close()
                }
                builds.forEach { b ->
                    Row(
                        Modifier.fillMaxWidth().press(scaleTo = 0.98f) {
                            app.library.pinBuild(song.key, b.id); app.engine.refreshPin()
                            nav.toast("PINNED ${b.name}"); pinPick = false; close()
                        }.padding(vertical = 10.dp),
                    ) {
                        if (stat.pin == b.id) AText("■ ", Type.monoB) else SText("□ ", Type.mono, color = pal.grey)
                        SText(b.name, Type.monoB, color = pal.ink)
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        var alsoBackup by remember { mutableStateOf(true) }
        PosterDialog({ confirmDelete = false }, "DELETE FILE?") {
            SText("\"${song.title}\" will be removed from your phone. Android will ask you to confirm.", Type.body, color = pal.ink)
            Spacer(Modifier.height(10.dp))
            if (app.settings.value.backupTree != null) {
                Row(Modifier.press(scaleTo = 0.98f) { alsoBackup = !alsoBackup }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (alsoBackup) AText("■ ", Type.monoB) else SText("□ ", Type.mono, color = pal.grey)
                    SText("ALSO DELETE THE BACKUP COPY", Type.labelB, color = pal.ink)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosterButton("CANCEL", Modifier.weight(1f), filled = false) { confirmDelete = false }
                PosterButton("DELETE", Modifier.weight(1f), G.TRASH) {
                    confirmDelete = false
                    close()
                    actions.deleteSongs(listOf(song), alsoBackup)
                }
            }
        }
    }
}

@Composable
fun AddToPlaylistDialog(keys: List<String>) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val lib by app.library.view.collectAsState()
    var creating by remember { mutableStateOf(false) }
    PosterDialog({ nav.addToPlaylist = null }, "ADD TO LIST") {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            PosterButton("NEW LIST", Modifier.fillMaxWidth(), G.PLUS) { creating = true }
            Spacer(Modifier.height(8.dp))
            lib.user.playlists.forEach { p ->
                val has = keys.all { it in p.keys }
                Row(
                    Modifier.fillMaxWidth().press(scaleTo = 0.98f) {
                        app.library.addToPlaylist(p.id, keys)
                        nav.burst(BurstKind.STAMP, "ADDED", "→ ${p.name}")
                        nav.addToPlaylist = null
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (has) AText("■ ", Type.monoB) else SText("□ ", Type.mono, color = pal.grey)
                    SText(p.name.uppercase(), Type.monoB, color = pal.ink, modifier = Modifier.weight(1f))
                    Label("${p.keys.size}")
                }
            }
        }
    }
    if (creating) {
        TextPrompt("NEW LIST", "", "CREATE", onDismiss = { creating = false }) { name ->
            app.library.createPlaylist(name, keys)
            nav.burst(BurstKind.STAMP, "NEW LIST", name)
            creating = false
            nav.addToPlaylist = null
        }
    }
}

/** Pick many songs to add to a playlist. */
@Composable
fun SongPickerDialog(playlistId: String) {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val lib by app.library.view.collectAsState()
    val list = lib.user.playlists.firstOrNull { it.id == playlistId }
    var query by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<String>() }
    if (list == null) {
        nav.pickSongsFor = null
        return
    }
    val q = query.trim().lowercase()
    val songs = remember(lib, q) {
        lib.visible.sortedBy { it.title.lowercase() }.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
    }
    PosterDialog({ nav.pickSongsFor = null }, "ADD TO ${list.name}") {
        BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = Type.title.copy(color = pal.ink), cursorBrush = SolidColor(pal.ink),
            decorationBox = { inner -> Box { if (query.isEmpty()) SText("search…", Type.title, color = pal.grey); inner() } },
            modifier = Modifier.fillMaxWidth().border(1.dp, pal.ink).padding(10.dp),
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.heightIn(max = 380.dp), state = rememberLazyListState()) {
            itemsIndexed(songs, key = { _, s -> s.key }) { _, s ->
                val inList = s.key in list.keys
                val on = s.key in picked
                Row(
                    Modifier.fillMaxWidth().press(scaleTo = 0.98f) { if (!inList) { if (on) picked.remove(s.key) else picked.add(s.key) } }.padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        inList -> SText("✓ ", Type.monoB, color = pal.grey)
                        on -> AText("■ ", Type.monoB)
                        else -> SText("□ ", Type.mono, color = pal.grey)
                    }
                    Column(Modifier.weight(1f)) {
                        SText(s.title, Type.bodyB, color = if (inList) pal.grey else pal.ink, maxLines = 1)
                        Label(s.artist)
                    }
                    Label(fmtTime(s.durationMs))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        PosterButton(if (picked.isEmpty()) "DONE" else "ADD ${picked.size}", Modifier.fillMaxWidth(), G.CHECK) {
            if (picked.isNotEmpty()) {
                app.library.addToPlaylist(playlistId, picked.toList())
                nav.burst(BurstKind.STAMP, "+${picked.size} ADDED", "→ ${list.name}")
            }
            nav.pickSongsFor = null
        }
    }
}

@Composable
fun QueueSheet() {
    val app = SonataApp.instance
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val st by app.engine.state.collectAsState()
    val lib by app.library.view.collectAsState()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (st.index - 1).coerceAtLeast(0))
    val upcomingMs = st.queue.drop(st.index + 1).sumOf { lib.byKey[it]?.durationMs ?: 0L }
    Sheet({ nav.queue = false }) {
        Row(verticalAlignment = Alignment.Bottom) {
            SText("QUEUE", Type.h1, color = pal.ink)
            Spacer(Modifier.width(10.dp))
            AText("${pad3(st.index + 1)}/${pad3(st.queue.size)}", Type.labelB)
            Spacer(Modifier.weight(1f))
            PosterButton("CLEAR NEXT", small = true, filled = false) { app.engine.clearUpcoming() }
        }
        Label("UP NEXT · ${fmtTotal(upcomingMs)} · ${st.label}")
        Spacer(Modifier.height(8.dp))
        Rule()
        LazyColumn(Modifier.heightIn(max = 460.dp), state = listState) {
            itemsIndexed(st.queue, key = { i, k -> "$i/$k" }) { i, k ->
                val s = lib.byKey[k] ?: return@itemsIndexed
                val cur = i == st.index
                Row(
                    Modifier.fillMaxWidth().press(scaleTo = 0.98f) { app.engine.jumpTo(i) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(34.dp)) {
                        if (cur) PulseBars() else SText(pad3(i + 1), Type.label, color = if (i < st.index) pal.grey.copy(alpha = 0.5f) else pal.grey)
                    }
                    Column(Modifier.weight(1f)) {
                        if (cur) AText(s.title, Type.title, maxLines = 1) else SText(s.title, Type.title, color = if (i < st.index) pal.grey else pal.ink, maxLines = 1)
                        Label(s.artist)
                    }
                    if (!cur) {
                        IconBox(G.ARROW_UR, size = 32.dp, iconSize = 13.dp, tint = pal.grey) { app.engine.moveInQueue(i, (i - 1).coerceAtLeast(st.index + 1)) }
                        IconBox(G.CLOSE, size = 32.dp, iconSize = 13.dp, tint = pal.grey) { app.engine.removeAt(i) }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionScreen() {
    val actions = LocalActions.current
    val pal = LocalPalette.current
    Column(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 64.dp, bottom = 24.dp),
    ) {
        Logo(Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Rule(thickness = 2.dp)
        Spacer(Modifier.height(16.dp))
        Label("ACCESS REQUIRED · 01")
        Spacer(Modifier.height(6.dp))
        SText("LET ME READ YOUR MUSIC", Type.h1, color = pal.ink)
        Spacer(Modifier.height(10.dp))
        SText(
            "ソN4TA! plays the songs stored on this phone. It only reads audio files — nothing leaves your device unless you make a backup.",
            Type.body, color = pal.grey,
        )
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip("01 READ AUDIO", true) {}
            if (android.os.Build.VERSION.SDK_INT >= 33) Chip("02 NOTIFY", false) {}
        }
        Spacer(Modifier.height(12.dp))
        PosterButton("ALLOW", Modifier.fillMaxWidth().height(58.dp), G.ARROW_DL) { actions.requestPermission() }
    }
}
