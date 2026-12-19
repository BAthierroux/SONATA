package app.sonata.n4ta.ui.screens

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sonata.n4ta.BuildConfig
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.AccentMode
import app.sonata.n4ta.data.ArtStyle
import app.sonata.n4ta.data.Settings
import app.sonata.n4ta.data.ThemeMode
import app.sonata.n4ta.ui.LocalActions
import app.sonata.n4ta.ui.LocalNav
import app.sonata.n4ta.ui.kit.AText
import app.sonata.n4ta.ui.kit.Accent
import app.sonata.n4ta.ui.kit.Chip
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.Logo
import app.sonata.n4ta.ui.kit.LocalLive
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.PosterButton
import app.sonata.n4ta.ui.kit.PosterDialog
import app.sonata.n4ta.ui.kit.Rule
import app.sonata.n4ta.ui.kit.RulerSlider
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.SectionHeader
import app.sonata.n4ta.ui.kit.Segmented
import app.sonata.n4ta.ui.kit.SettingRow
import app.sonata.n4ta.ui.kit.Squares
import app.sonata.n4ta.ui.kit.Toggle
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.fmtTotal
import app.sonata.n4ta.ui.kit.gridPaper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SystemScreen() {
    val app = SonataApp.instance
    val s by app.settings.collectAsState()
    val lib by app.library.view.collectAsState()
    val bk by app.backup.state.collectAsState()
    val actions = LocalActions.current
    val nav = LocalNav.current
    val pal = LocalPalette.current
    val set: ((Settings) -> Settings) -> Unit = { app.settingsStore.update(it) }
    var foldersOpen by remember { mutableStateOf(false) }
    var licenses by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
        item("head") {
            Column(Modifier.statusBarsPadding().padding(top = 14.dp)) {
                Row {
                    Squares()
                    Spacer(Modifier.weight(1f))
                    Label("SYSTEM / V${BuildConfig.VERSION_NAME}")
                }
                Spacer(Modifier.height(6.dp))
                SText("SYS", Type.hero, color = pal.ink)
                Rule(thickness = 2.dp)
            }
        }

        // -------------------------------------------------------------- backup
        item("backup") {
            Column {
                SectionHeader("01", "BACKUP")
                val folder = s.backupTree?.let { folderLabel(it) }
                Box(
                    Modifier.fillMaxWidth().gridPaper(12.dp).border(1.5.dp, pal.ink).padding(14.dp),
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(10.dp).height(10.dp).then(if (folder != null && app.backup.folderUsable()) Modifier.accentBg() else Modifier.border(1.dp, pal.grey)))
                            Spacer(Modifier.width(8.dp))
                            Label(if (folder == null) "NO BACKUP FOLDER" else "MIRRORING TO", bold = true, color = pal.ink)
                        }
                        Spacer(Modifier.height(4.dp))
                        SText(folder ?: "Pick a folder on an SD card, USB drive or a synced cloud folder.", if (folder == null) Type.body else Type.h3, color = pal.ink, maxLines = 2)
                        Spacer(Modifier.height(4.dp))
                        Label(if (s.lastBackupAt > 0) "LAST SYNC · ${stamp(s.lastBackupAt)}" else "NEVER BACKED UP")
                        if (bk.running) {
                            Spacer(Modifier.height(8.dp))
                            Progress(bk.progress)
                            Label(if (bk.total > 0) "${bk.task} · ${bk.done}/${bk.total}" else bk.task, Modifier.padding(top = 4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PosterButton(if (folder == null) "CHOOSE FOLDER" else "CHANGE", Modifier.weight(1f), G.FOLDER, filled = folder == null) { actions.pickBackupFolder() }
                    if (folder != null) PosterButton("SYNC NOW", Modifier.weight(1f), G.SAVE) { app.backup.mirror() }
                }
                SettingRow(
                    "Auto mirror",
                    "New songs are copied to the folder as soon as they show up. Nothing is ever removed from it unless you choose to.",
                ) { Toggle(s.autoMirror) { v -> set { it.copy(autoMirror = v) } } }
                Rule(color = pal.line)
                Spacer(Modifier.height(10.dp))
                PosterButton("EXPORT EVERYTHING AS ONE .ZIP", Modifier.fillMaxWidth(), G.EXPORT, filled = false) { actions.createArchive() }
                Spacer(Modifier.height(8.dp))
                SText("Songs, the app itself, favourites, play counts, playlists, builds and settings, in one file.", Type.small, color = pal.grey)
                Spacer(Modifier.height(14.dp))
                SText("NEW PHONE?", Type.h3, color = pal.ink)
                SText(
                    "Your backup also keeps the app itself (SONATA-install-….apk). On the new phone: open that file to install ソN4TA!, then restore from the folder or .zip. Songs go back into Music/SONATA, and every play count, favourite, playlist and build comes back with them.",
                    Type.small, color = pal.grey,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PosterButton("FROM FOLDER", Modifier.weight(1f), G.RESTORE, filled = false, small = true) { actions.pickRestoreFolder() }
                    PosterButton("FROM .ZIP", Modifier.weight(1f), G.RESTORE, filled = false, small = true) { actions.openArchive() }
                }
            }
        }

        // -------------------------------------------------------------- look
        // -------------------------------------------------------------- desktop link
        item("desktop") { DesktopLinkSection("02") }

        item("look") {
            Column {
                SectionHeader("03", "LOOK")
                Label("THEME")
                Spacer(Modifier.height(6.dp))
                Segmented(listOf(ThemeMode.PAPER to "PAPER", ThemeMode.INK to "INK", ThemeMode.AUTO to "AUTO"), s.theme) { v -> set { it.copy(theme = v) } }
                Spacer(Modifier.height(16.dp))
                Label("THE RED")
                Spacer(Modifier.height(6.dp))
                Segmented(
                    listOf(AccentMode.SPECTRUM to "DRIFT", AccentMode.WARM to "WARM", AccentMode.FIXED to "FIXED"),
                    s.accentMode,
                ) { v -> set { it.copy(accentMode = v) } }
                Spacer(Modifier.height(6.dp))
                SText(
                    when (s.accentMode) {
                        AccentMode.SPECTRUM -> "Slowly travels the whole colour wheel and comes back to red. Paper, grey and ink never change."
                        AccentMode.WARM -> "Wanders between crimson, red and orange only."
                        AccentMode.FIXED -> "Stays on the colour you pick below."
                    },
                    Type.small, color = pal.grey,
                )
                Spacer(Modifier.height(10.dp))
                if (s.accentMode == AccentMode.FIXED) {
                    HueStrip(s.fixedHue) { h -> set { it.copy(fixedHue = h) } }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("RED", kotlin.math.abs(s.fixedHue - Accent.BASE_HUE) < 1f) { set { it.copy(fixedHue = Accent.BASE_HUE.toFloat()) } }
                        Chip("ORANGE", kotlin.math.abs(s.fixedHue - 50f) < 1f) { set { it.copy(fixedHue = 50f) } }
                        Chip("BLUE", kotlin.math.abs(s.fixedHue - 262f) < 1f) { set { it.copy(fixedHue = 262f) } }
                        Chip("PINK", kotlin.math.abs(s.fixedHue - 350f) < 1f) { set { it.copy(fixedHue = 350f) } }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label("ONE CYCLE", Modifier.width(80.dp))
                        SText(cycle(s.driftPeriod), Type.monoB, color = pal.ink)
                    }
                    RulerSlider(s.driftPeriod.toFloat(), 60f..3600f, 900f, step = 60f) { v ->
                        set { it.copy(driftPeriod = v.roundToInt(), hueEpoch = Accent.epochFor(v.roundToInt(), System.currentTimeMillis(), it)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("PULSE", Modifier.width(80.dp))
                    AText(if (s.pulse <= 0.01f) "OFF" else "${(s.pulse * 100).roundToInt()}%", Type.monoB)
                }
                RulerSlider(s.pulse, 0f..1f, 0.6f) { v -> set { it.copy(pulse = v) } }
                SText("How hard the red hits with the kick and the loudness of the song. 60% already punches; 100% goes all out.", Type.small, color = pal.grey)
                Spacer(Modifier.height(16.dp))
                Label("ARTWORK")
                Spacer(Modifier.height(6.dp))
                Segmented(
                    listOf(ArtStyle.HALFTONE to "HALFTONE", ArtStyle.DUOTONE to "DUOTONE", ArtStyle.ORIGINAL to "ORIGINAL"),
                    s.artStyle,
                ) { v -> set { it.copy(artStyle = v) } }
                SettingRow("Film grain", "Subtle print texture over the app.") { Toggle(s.grain) { v -> set { it.copy(grain = v) } } }
                Rule(color = pal.line)
                SettingRow("Poster backdrops", "The moving scenes behind each tab: sun, graph paper, signal, tear, thermal.") {
                    Toggle(s.backdrops) { v -> set { it.copy(backdrops = v) } }
                }
                Rule(color = pal.line)
                SettingRow("Reduce motion", "Fewer animations, no scrolling titles.") { Toggle(s.reduceMotion) { v -> set { it.copy(reduceMotion = v) } } }
                Rule(color = pal.line)
                SettingRow("Pulse the widget", "The home-screen widget glows with the song while it plays (screen on only).") {
                    Toggle(s.widgetPulse) { v -> set { it.copy(widgetPulse = v) } }
                }
                Rule(color = pal.line)
                SettingRow("Poster art on lock screen", "Lock screen & quick settings show a halftone poster in the current red.") {
                    Toggle(s.lockArtPoster) { v -> set { it.copy(lockArtPoster = v) } }
                }
            }
        }

        // -------------------------------------------------------------- playback
        item("play") {
            Column {
                SectionHeader("04", "PLAYBACK")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("SMART SHUFFLE", Modifier.width(120.dp))
                    AText(biasName(s.smartBias), Type.monoB)
                }
                RulerSlider(s.smartBias, 0f..3f, 1.4f) { v -> set { it.copy(smartBias = v) } }
                SText("How much smart shuffle favours songs you've played the least. Songs heard in the last hours are pushed back too.", Type.small, color = pal.grey)
                SettingRow("Skip silence", "Jump over silent gaps inside tracks.") { Toggle(s.skipSilence) { v -> set { it.copy(skipSilence = v) } } }
            }
        }

        // -------------------------------------------------------------- library
        item("library") {
            Column {
                SectionHeader("05", "LIBRARY")
                Label("IGNORE TRACKS SHORTER THAN")
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 10, 30, 60, 90).forEach { sec ->
                        Chip(if (sec == 0) "KEEP ALL" else "${sec}S", s.minDurationSec == sec) { set { it.copy(minDurationSec = sec) } }
                    }
                }
                SettingRow("Include all audio", "Also list voice notes, recordings and ringtones.") {
                    Toggle(s.includeAllAudio) { v -> set { it.copy(includeAllAudio = v) } }
                }
                Rule(color = pal.line)
                SettingRow("Folders", "${lib.folders.size} folders · ${s.excludedFolders.size} skipped", onClick = { foldersOpen = true }) {
                    SText("EDIT", Type.labelB, color = pal.ink)
                }
                Rule(color = pal.line)
                Spacer(Modifier.height(10.dp))
                PosterButton("RESCAN PHONE", Modifier.fillMaxWidth(), G.RESTORE, filled = false, small = true) {
                    app.library.rescan(); nav.toast("SCANNING…")
                }
            }
        }

        // -------------------------------------------------------------- numbers
        item("numbers") {
            Column {
                SectionHeader("06", "NUMBERS")
                val plays = lib.user.stats.values.sumOf { it.plays }
                val never = lib.visible.count { lib.stat(it.key).plays == 0 }
                Box(Modifier.fillMaxWidth().border(1.dp, pal.ink).padding(14.dp)) {
                    Column {
                        Stat("SONGS", lib.visible.size.toString(), "${lib.hidden.size} hidden")
                        Stat("LIBRARY LENGTH", fmtTotal(lib.totalMs), "everything back to back")
                        Stat("TIME LISTENED", fmtTotal(lib.user.totalListenMs), "with ソN4TA!")
                        Stat("PLAYS", plays.toString(), "$never songs never played")
                        Stat("LISTS · BUILDS", "${lib.user.playlists.size} · ${lib.user.builds.size}", null)
                    }
                }
            }
        }

        // -------------------------------------------------------------- about
        item("about") {
            Column {
                SectionHeader("07", "ABOUT")
                Row(verticalAlignment = Alignment.Bottom) {
                    Logo(Modifier.weight(1f), maxSize = 40.sp)
                    Label("v${BuildConfig.VERSION_NAME}")
                }
                SText("Offline music player. No account, no ads, no tracking. Your songs never leave the phone unless you back them up.", Type.small, color = pal.grey)
                SettingRow("Licenses", "Fonts and libraries", onClick = { licenses = true })
            }
        }
    }

    if (foldersOpen) FoldersDialog { foldersOpen = false }
    if (licenses) {
        PosterDialog({ licenses = false }, "LICENSES") {
            SText(
                "Anton, Inter Tight, JetBrains Mono, Instrument Serif and Dela Gothic One are used under the SIL Open Font License 1.1.\n\n" +
                    "AndroidX, Jetpack Compose, Media3 / ExoPlayer, Kotlin and kotlinx libraries are used under the Apache License 2.0.",
                Type.small, color = pal.ink,
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String, sub: String?) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Label(label)
            if (sub != null) SText(sub, Type.small, color = pal.grey)
        }
        SText(value, Type.h2, color = pal.ink)
    }
}

@Composable
private fun Progress(p: Float) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        drawRect(pal.ink, style = Stroke(1.dp.toPx()))
        drawRect(live.accent, size = Size(size.width * p.coerceIn(0f, 1f), size.height))
    }
}

/** The colour wheel, as the app would actually render each hue, for FIXED mode. */
@Composable
private fun HueStrip(hue: Float, onPick: (Float) -> Unit) {
    val pal = LocalPalette.current
    val pick by rememberUpdatedState(onPick)
    val colors = remember(pal.isInk) { List(72) { Color(Accent.argb(it * 5f, pal.isInk)) } }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> pick((o.x / size.width * 360f).coerceIn(0f, 359.9f)) }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    pick((change.position.x / size.width * 360f).coerceIn(0f, 359.9f))
                }
            },
    ) {
        val w = size.width / colors.size
        colors.forEachIndexed { i, c -> drawRect(c, Offset(i * w, 0f), Size(w + 1f, size.height)) }
        val x = (((hue % 360f) + 360f) % 360f) / 360f * size.width
        drawRect(pal.paper, Offset(x - 3.dp.toPx(), -2f), Size(6.dp.toPx(), size.height + 4f))
        drawRect(pal.ink, Offset(x - 3.dp.toPx(), -2f), Size(6.dp.toPx(), size.height + 4f), style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
private fun FoldersDialog(onDismiss: () -> Unit) {
    val app = SonataApp.instance
    val lib by app.library.view.collectAsState()
    val pal = LocalPalette.current
    PosterDialog(onDismiss, "FOLDERS") {
        SText("Turn a folder off to keep its audio out of ソN4TA! (WhatsApp, recordings…).", Type.small, color = pal.grey)
        Spacer(Modifier.height(8.dp))
        if (lib.folders.isEmpty()) SText("No folders found yet.", Type.body, color = pal.ink)
        LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
            items(lib.folders.size) { i ->
                val f = lib.folders[i]
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SText(f.path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }, Type.bodyB, color = if (f.excluded) pal.grey else pal.ink, maxLines = 1)
                        Label("${f.path} · ${f.count}")
                    }
                    Toggle(!f.excluded) { on ->
                        app.settingsStore.update { s ->
                            s.copy(excludedFolders = if (on) s.excludedFolders - f.path else s.excludedFolders + f.path)
                        }
                    }
                }
                Rule(color = pal.line)
            }
        }
        Spacer(Modifier.height(10.dp))
        PosterButton("DONE", Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

private fun folderLabel(tree: String): String = try {
    val doc = Uri.decode(Uri.parse(tree).lastPathSegment ?: tree)
    val (vol, path) = doc.substringBefore(':') to doc.substringAfter(':', "")
    val volName = if (vol == "primary") "Phone" else vol
    if (path.isEmpty()) volName else "$volName / $path"
} catch (e: Exception) {
    tree
}

private fun stamp(t: Long): String = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()).format(Date(t)).uppercase()

private fun cycle(sec: Int): String = if (sec < 60) "${sec}S" else if (sec % 60 == 0) "${sec / 60} MIN" else "${sec / 60}M ${sec % 60}S"

private fun biasName(b: Float): String = when {
    b < 0.15f -> "PURE RANDOM"
    b < 0.8f -> "GENTLE"
    b < 1.8f -> "BALANCED"
    b < 2.5f -> "STRONG"
    else -> "FORGOTTEN FIRST"
}
