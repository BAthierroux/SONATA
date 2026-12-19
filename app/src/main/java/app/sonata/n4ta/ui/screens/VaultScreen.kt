package app.sonata.n4ta.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import app.sonata.n4ta.data.totalMs
import app.sonata.n4ta.ui.LocalActions
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.Glyph
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.Toggle
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.detectBox
import app.sonata.n4ta.ui.kit.fmtTotal
import app.sonata.n4ta.ui.kit.gridPaper
import app.sonata.n4ta.ui.kit.pad3

/**
 * The vault: songs swiped away from the library. They never come up in shuffle, random,
 * albums or lists. They play only from here, and can be let back out or deleted for good.
 */
@Composable
fun VaultScreen() {
    val app = SonataApp.instance
    val lib by app.library.view.collectAsState()
    val st by app.engine.state.collectAsState()
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val hidden = remember(lib.hidden, lib.user) { lib.hidden.sortedByDescending { lib.stat(it.key).hiddenAt } }
    var deleting by remember { mutableStateOf<List<Song>?>(null) }
    var unhideAll by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item("head") {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp).padding(top = 14.dp)) {
                Row {
                    Squares()
                    Spacer(Modifier.weight(1f))
                    Label("RESTRICTED / 05")
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    SText("VAULT", Type.hero, color = pal.ink)
                    Spacer(Modifier.width(8.dp))
                    AText(".", Type.hero)
                }
                Rule(thickness = 2.dp)
                Row(Modifier.padding(vertical = 10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Label("HIDDEN")
                        AText(pad3(hidden.size), Type.h1)
                    }
                    Column(Modifier.weight(1f)) {
                        Label("RUNNING TIME")
                        SText(fmtTotal(lib.hiddenMs), Type.h1, color = pal.ink)
                    }
                }
                Rule()
                Spacer(Modifier.height(12.dp))
                if (hidden.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PosterButton("PLAY VAULT", Modifier.weight(1f), G.PLAY) {
                            app.engine.play(hidden.map { it.key }, 0, null, "VAULT")
                        }
                        PosterButton("UNHIDE ALL", Modifier.weight(1f), G.EYE, filled = false) { unhideAll = true }
                    }
                    Spacer(Modifier.height(8.dp))
                    PosterButton("DELETE ALL FROM PHONE", Modifier.fillMaxWidth(), G.TRASH, filled = false, small = true) {
                        deleting = hidden
                    }
                    Spacer(Modifier.height(14.dp))
                    Label("These never play in shuffle, random, albums or lists.")
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
        if (hidden.isEmpty()) {
            item("empty") { VaultEmpty() }
        }
        itemsIndexed(hidden, key = { _, s -> s.key }) { i, song ->
            val stat = lib.stat(song.key)
            Column(Modifier.animateItem()) {
                SongRow(
                    song, i + 1, stat, st.current == song.key,
                    trailing = {
                        IconBox(G.EYE, size = 40.dp, iconSize = 18.dp, tint = pal.ink) {
                            app.library.unhide(listOf(song.key))
                            nav.burst(BurstKind.UNHIDE, song.title)
                            nav.toast("BACK IN LIBRARY · ${song.title.uppercase()}", "UNDO") { app.library.hide(listOf(song.key)) }
                        }
                        IconBox(G.TRASH, size = 40.dp, iconSize = 18.dp, tint = pal.grey) { deleting = listOf(song) }
                    },
                ) {
                    app.engine.play(hidden.map { it.key }, i, null, "VAULT")
                }
                Rule(Modifier.padding(start = 44.dp), color = pal.line)
            }
        }
    }

    if (unhideAll) {
        PosterDialog({ unhideAll = false }, "UNHIDE ${hidden.size}?") {
            SText("Every song in the vault goes back to the library.", Type.body, color = pal.ink)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PosterButton("CANCEL", Modifier.weight(1f), filled = false) { unhideAll = false }
                PosterButton("UNHIDE", Modifier.weight(1f), G.EYE) {
                    app.library.unhide(hidden.map { it.key })
                    nav.toast("${hidden.size} BACK IN LIBRARY")
                    unhideAll = false
                }
            }
        }
    }
    deleting?.let { list -> DeleteDialog(list) { deleting = null } }
}

@Composable
private fun DeleteDialog(songs: List<Song>, onDismiss: () -> Unit) {
    val pal = LocalPalette.current
    val actions = LocalActions.current
    val backup = SonataApp.instance.backup
    var alsoBackup by remember { mutableStateOf(false) }
    val title = if (songs.size == 1) "DELETE FILE?" else "DELETE ${songs.size} FILES?"
    PosterDialog(onDismiss, title) {
        if (songs.size == 1) SText(songs[0].title, Type.h3, color = pal.ink, maxLines = 2)
        else SText("${songs.size} songs · ${fmtTotal(songs.totalMs())}", Type.h3, color = pal.ink)
        Spacer(Modifier.height(6.dp))
        SText("They are removed from the phone's storage. Android will ask you to confirm.", Type.small, color = pal.grey)
        if (backup.folderUsable()) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SText("ALSO DELETE THE BACKUP COPY", Type.labelB, color = pal.ink)
                    SText(if (alsoBackup) "gone everywhere" else "stays in your backup folder, restorable", Type.small, color = pal.grey)
                }
                Toggle(alsoBackup) { alsoBackup = it }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PosterButton("CANCEL", Modifier.weight(1f), filled = false, onClick = onDismiss)
            PosterButton("DELETE", Modifier.weight(1f), G.TRASH) {
                actions.deleteSongs(songs, alsoBackup)
                onDismiss()
            }
        }
    }
}

@Composable
private fun VaultEmpty() {
    val pal = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Box(
            Modifier.fillMaxWidth().height(220.dp).gridPaper(14.dp).border(1.dp, pal.ink),
            contentAlignment = Alignment.Center,
        ) {
            // A ghost row being swiped away: the gesture explained as a figure.
            Row(
                Modifier
                    .padding(start = 60.dp)
                    .fillMaxWidth(0.8f)
                    .height(56.dp)
                    .background(pal.paper)
                    .border(1.dp, pal.ink)
                    .detectBox("PERSON_07XX → VAULT")
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(32.dp).background(pal.ink))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(0.7f).height(8.dp).background(pal.ink))
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth(0.4f).height(6.dp).background(pal.grey))
                }
                Glyph(G.ARROW_DL, size = 20.dp)
            }
        }
        Spacer(Modifier.height(16.dp))
        SText("NOTHING HIDDEN.", Type.h2, color = pal.ink)
        Spacer(Modifier.height(4.dp))
        SText(
            "Swipe a song left, all the way, anywhere in the library to lock it in here. " +
                "Hidden songs never come up in shuffle or random. Play, unhide or delete them from this tab.",
            Type.body, color = pal.grey,
        )
    }
}
