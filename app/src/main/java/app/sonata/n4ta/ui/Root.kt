package app.sonata.n4ta.ui

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import app.sonata.n4ta.ui.kit.Backdrop
import app.sonata.n4ta.ui.kit.BurstHost
import app.sonata.n4ta.ui.kit.BurstKind
import app.sonata.n4ta.ui.kit.Scene
import app.sonata.n4ta.ui.kit.beatFrame
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.backup.BackupManager
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.ui.kit.G
import app.sonata.n4ta.ui.kit.IconBox
import app.sonata.n4ta.ui.kit.Label
import app.sonata.n4ta.ui.kit.LocalLive
import app.sonata.n4ta.ui.kit.LocalPalette
import app.sonata.n4ta.ui.kit.Marquee
import app.sonata.n4ta.ui.kit.OnAccent
import app.sonata.n4ta.ui.kit.SText
import app.sonata.n4ta.ui.kit.SonataTheme
import app.sonata.n4ta.ui.kit.Thumb
import app.sonata.n4ta.ui.kit.Type
import app.sonata.n4ta.ui.kit.accentBg
import app.sonata.n4ta.ui.kit.grain
import app.sonata.n4ta.ui.kit.press
import app.sonata.n4ta.ui.screens.AddToPlaylistDialog
import app.sonata.n4ta.ui.screens.CollectionScreen
import app.sonata.n4ta.ui.screens.FxScreen
import app.sonata.n4ta.ui.screens.LibraryScreen
import app.sonata.n4ta.ui.screens.ListsScreen
import app.sonata.n4ta.ui.screens.NowPlaying
import app.sonata.n4ta.ui.screens.PermissionScreen
import app.sonata.n4ta.ui.screens.QueueSheet
import app.sonata.n4ta.ui.screens.SongPickerDialog
import app.sonata.n4ta.ui.screens.SongSheet
import app.sonata.n4ta.ui.screens.CoverEditor
import app.sonata.n4ta.ui.screens.SystemScreen
import app.sonata.n4ta.ui.screens.VaultScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Things that need the Activity: system pickers and permission prompts. */
@Stable
class Actions(
    val requestPermission: () -> Unit,
    val pickBackupFolder: () -> Unit,
    val createArchive: () -> Unit,
    val openArchive: () -> Unit,
    val pickRestoreFolder: () -> Unit,
    val deleteSongs: (List<Song>, Boolean) -> Unit,
    val share: (Song) -> Unit,
)

val LocalActions = staticCompositionLocalOf<Actions> { error("no actions") }

private fun audioPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
}

/** Asks Android to delete files; returns a confirmation prompt to show, or null when done. */
private fun deleteRequest(context: Context, songs: List<Song>): IntentSender? {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 30) {
        return MediaStore.createDeleteRequest(resolver, songs.map { it.uri }).intentSender
    }
    for (s in songs) {
        try {
            resolver.delete(s.uri, null, null)
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) return e.userAction.actionIntent.intentSender
        }
    }
    return null
}

@Composable
fun SonataRoot() {
    val app = SonataApp.instance
    val settings by app.settings.collectAsState()
    SonataTheme(settings) {
        val nav = remember { Nav() }
        val pal = LocalPalette.current
        val live = LocalLive.current
        val context = LocalContext.current
        val view = LocalView.current
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !pal.isInk
                isAppearanceLightNavigationBars = !pal.isInk
            }
        }

        var granted by remember { mutableStateOf(app.library.hasPermission()) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            val now = app.library.hasPermission()
            if (now && !granted) app.library.rescan()
            granted = now
        }

        val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            granted = app.library.hasPermission()
            if (granted) app.library.rescan()
        }
        val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) app.backup.setFolder(uri)
        }
        val archiveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) app.backup.exportArchive(uri)
        }
        val openArchiveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) app.backup.restoreFromArchive(uri)
        }
        val restoreFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) app.backup.restoreFromFolder(uri)
        }

        var pendingDelete by remember { mutableStateOf<Pair<List<Song>, Boolean>?>(null) }
        fun finishDelete(songs: List<Song>, alsoBackup: Boolean) {
            val keys = songs.map { it.key }
            app.engine.onHidden(keys)
            app.library.forget(keys)
            if (alsoBackup) app.backup.removeFromBackup(keys)
            nav.burst(BurstKind.DELETE, "DELETED", "${songs.size} SONG${if (songs.size == 1) "" else "S"} · GONE FROM THE PHONE")
            app.library.rescan()
        }
        val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            val p = pendingDelete
            pendingDelete = null
            if (res.resultCode == Activity.RESULT_OK && p != null) finishDelete(p.first, p.second)
        }

        val actions = remember {
            Actions(
                requestPermission = { permLauncher.launch(audioPermissions()) },
                pickBackupFolder = { folderLauncher.launch(null) },
                createArchive = { archiveLauncher.launch(BackupManager.archiveName()) },
                openArchive = { openArchiveLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                pickRestoreFolder = { restoreFolderLauncher.launch(null) },
                deleteSongs = { songs, alsoBackup ->
                    if (songs.isNotEmpty()) {
                        val sender = try { deleteRequest(context, songs) } catch (e: Exception) { null }
                        if (sender != null) {
                            pendingDelete = songs to alsoBackup
                            deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        } else {
                            finishDelete(songs, alsoBackup)
                        }
                    }
                },
                share = { song ->
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = song.mime ?: "audio/*"
                        putExtra(Intent.EXTRA_STREAM, song.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, song.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
            )
        }

        CompositionLocalProvider(LocalNav provides nav, LocalActions provides actions) {
            BackHandler(enabled = nav.songMenu != null || nav.addToPlaylist != null || nav.pickSongsFor != null || nav.queue || nav.nowPlaying || nav.search || nav.stack.isNotEmpty() || nav.tab != Tab.LIB) {
                nav.back()
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(pal.paper)
                    .grain(settings.grain),
            ) {
                if (!granted) {
                    PermissionScreen()
                } else {
                    Column(Modifier.fillMaxSize().graphicsLayer { translationX = nav.bursts.shake * density }) {
                        Box(Modifier.weight(1f).fillMaxWidth().beatFrame(live)) {
                            if (settings.backdrops) SceneBackdrop(nav)
                            Content(nav)
                        }
                        ToastHost(nav)
                        StatusStrip()
                        MiniPlayer(nav)
                        NavBar(nav)
                    }
                    AnimatedVisibility(
                        visible = nav.nowPlaying,
                        enter = slideInVertically(spring(0.85f, 380f)) { it } + fadeIn(),
                        exit = slideOutVertically(tween(260)) { it } + fadeOut(),
                    ) {
                        NowPlaying()
                    }
                    if (nav.queue) QueueSheet()
                    nav.songMenu?.let { SongSheet(it) }
                    nav.editSong?.let { s -> CoverEditor(SonataApp.instance.library.view.collectAsState().value.byKey[s.key] ?: s) }
                    nav.addToPlaylist?.let { AddToPlaylistDialog(it) }
                    nav.pickSongsFor?.let { SongPickerDialog(it) }
                    BurstHost(nav.bursts)
                }
            }
        }
    }
}

private fun sceneFor(target: Any): Scene = when (target) {
    Tab.LIB -> Scene.SOLAR
    Tab.LISTS -> Scene.SCHEMATIC
    Tab.FX -> Scene.SIGNAL
    Tab.VAULT -> Scene.REDACTED
    Tab.SYS -> Scene.THERMAL
    else -> Scene.SCHEMATIC
}

/** The poster behind the current tab; cross-fades when you switch. */
@Composable
private fun SceneBackdrop(nav: Nav) {
    val target: Any = nav.stack.lastOrNull() ?: nav.tab
    Crossfade(sceneFor(target), animationSpec = tween(450), label = "scene") { sc ->
        Backdrop(sc)
    }
}

@Composable
private fun Content(nav: Nav) {
    val target: Any = nav.stack.lastOrNull() ?: nav.tab
    val live = LocalLive.current
    val sweep = remember { Animatable(1f) }
    LaunchedEffect(target) {
        sweep.snapTo(0f)
        sweep.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    AnimatedContent(
        modifier = Modifier.drawWithContent {
            drawContent()
            val v = sweep.value
            if (v < 1f) {
                // an accent bar scans across on every switch
                val x = size.width * v
                val bw = 14.dp.toPx() * (1f - v * 0.6f)
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, live.accent.copy(alpha = 0.35f * (1 - v))), x - 120.dp.toPx(), x),
                    Offset(x - 120.dp.toPx(), 0f), Size(120.dp.toPx(), size.height),
                )
                drawRect(live.accent, Offset(x, 0f), Size(bw, size.height), alpha = 1f - v * v)
            }
        },
        targetState = target,
        transitionSpec = {
            (fadeIn(tween(220, delayMillis = 40)) + slideInHorizontally(tween(260)) { it / 10 }) togetherWith fadeOut(tween(120))
        },
        label = "content",
    ) { t ->
        when (t) {
            Tab.LIB -> LibraryScreen()
            Tab.LISTS -> ListsScreen()
            Tab.FX -> FxScreen()
            Tab.VAULT -> VaultScreen()
            Tab.SYS -> SystemScreen()
            is Detail -> CollectionScreen(t)
            else -> Unit
        }
    }
}

@Composable
private fun NavBar(nav: Nav) {
    val pal = LocalPalette.current
    val live = LocalLive.current
    val hidden = SonataApp.instance.library.view.collectAsState().value.hidden.size
    Row(
        Modifier
            .fillMaxWidth()
            .background(pal.paper)
            .drawWithContent {
                drawContent()
                drawLine(pal.ink, Offset(0f, 0f), Offset(size.width, 0f), 2f)
            }
            .navigationBarsPadding()
            .height(58.dp),
    ) {
        Tab.entries.forEach { t ->
            val sel = nav.tab == t && nav.stack.isEmpty() || (nav.tab == t)
            val fill by animateFloatAsState(if (sel) 1f else 0f, spring(0.75f, 420f), label = "nav")
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .press(scaleTo = 0.9f) { nav.go(t) }
                    .drawBehind {
                        if (fill > 0.001f) {
                            // the lit tab jumps up past the bar on every beat
                            val h = size.height * fill + (live.kick * 10f + live.pulse * 4f).dp.toPx() * fill
                            drawRect(live.accent, Offset(0f, size.height - h), Size(size.width, h))
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 9.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SText(t.n, Type.label, color = if (fill > 0.5f) OnAccent else pal.grey)
                    if (t == Tab.VAULT && hidden > 0) {
                        Spacer(Modifier.width(4.dp))
                        SText("·$hidden", Type.label, color = if (fill > 0.5f) OnAccent else pal.grey)
                    }
                }
                Spacer(Modifier.weight(1f))
                SText(t.label, Type.labelB, color = if (fill > 0.5f) OnAccent else pal.ink, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MiniPlayer(nav: Nav) {
    val app = SonataApp.instance
    val st by app.engine.state.collectAsState()
    val lib by app.library.view.collectAsState()
    val song = st.current?.let { lib.byKey[it] }
    val pal = LocalPalette.current
    val live = LocalLive.current
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    AnimatedVisibility(visible = song != null, enter = slideInVertically { it } + fadeIn(), exit = fadeOut()) {
        val s = song ?: return@AnimatedVisibility
        val dur = st.durationMs.coerceAtLeast(1)
        Box(
            Modifier
                .fillMaxWidth()
                .height(68.dp)
                .background(pal.paper2)
                .drawBehind {
                    val f = (live.positionMs.toFloat() / dur).coerceIn(0f, 1f)
                    val th = 3.dp.toPx() * (1f + live.pulse * 1.2f + live.kick * 1.5f)
                    drawRect(live.accent, Offset.Zero, Size(size.width * f, th))
                    drawRect(live.accent.copy(alpha = 0.25f * live.kick), Offset.Zero, Size(size.width, size.height))
                }
                .pointerInput(Unit) {
                    var tx = 0f
                    var ty = 0f
                    detectDragGestures(
                        onDragStart = { tx = 0f; ty = 0f },
                        onDragEnd = {
                            scope.launch {
                                when {
                                    abs(ty) > abs(tx) && ty < -40f -> { nav.nowPlaying = true; dx.snapTo(0f) }
                                    tx < -120f -> { dx.animateTo(-size.width.toFloat(), tween(140)); app.engine.next(); dx.snapTo(size.width * 0.4f); dx.animateTo(0f, spring(0.7f, 500f)) }
                                    tx > 120f -> { dx.animateTo(size.width.toFloat(), tween(140)); app.engine.previous(); dx.snapTo(-size.width * 0.4f); dx.animateTo(0f, spring(0.7f, 500f)) }
                                    else -> dx.animateTo(0f, spring(0.7f, 500f))
                                }
                            }
                        },
                        onDragCancel = { scope.launch { dx.animateTo(0f) } },
                    ) { change, drag ->
                        change.consume()
                        tx += drag.x
                        ty += drag.y
                        if (abs(tx) > abs(ty)) scope.launch { dx.snapTo(tx * 0.8f) }
                    }
                }
                .press(scaleTo = 0.985f, haptic = false) { nav.nowPlaying = true },
        ) {
            Row(
                Modifier
                    .fillMaxSize()
                    .offset { IntOffset(dx.value.roundToInt(), 0) }
                    .padding(start = 10.dp, end = 6.dp, top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumb(s, Modifier.size(48.dp).graphicsLayer { val k = 1f + live.kick * 0.1f; scaleX = k; scaleY = k }, playing = true)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Marquee(s.title, Type.title)
                    Label(s.artist + if (st.label.isNotBlank()) "  ·  ${st.label}" else "")
                }
                IconBox(if (st.playWhenReady) G.PAUSE else G.PLAY, size = 46.dp, filled = true) { app.engine.toggle() }
                IconBox(G.NEXT, size = 44.dp) { app.engine.next() }
            }
        }
    }
}

@Composable
private fun ToastHost(nav: Nav) {
    val t = nav.toast
    val pal = LocalPalette.current
    LaunchedEffect(t?.id) {
        if (t != null) {
            delay(3600)
            if (nav.toast?.id == t.id) nav.toast = null
        }
    }
    AnimatedVisibility(visible = t != null, enter = slideInVertically { it } + fadeIn(), exit = fadeOut()) {
        val shown = t ?: return@AnimatedVisibility
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .background(pal.ink)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SText(shown.text, Type.monoB, color = pal.paper, modifier = Modifier.weight(1f).padding(vertical = 12.dp), maxLines = 2)
            if (shown.action != null) {
                Box(
                    Modifier
                        .accentBg()
                        .press { shown.onAction?.invoke(); nav.toast = null }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    SText(shown.action, Type.labelB, color = OnAccent)
                }
            }
        }
    }
}

/** Backup / export / render progress, always visible while running. */
@Composable
private fun StatusStrip() {
    val app = SonataApp.instance
    val b by app.backup.state.collectAsState()
    val e by app.exporter.state.collectAsState()
    val pal = LocalPalette.current
    val live = LocalLive.current
    val nav = LocalNav.current
    LaunchedEffect(b.message) {
        b.message?.let {
            nav.toast(it)
            app.backup.dismissMessage()
        }
    }
    LaunchedEffect(e.done, e.error) {
        e.done?.let { nav.burst(BurstKind.STAMP, "RENDERED", it); app.exporter.clear() }
        e.error?.let { nav.toast("RENDER FAILED · $it"); app.exporter.clear() }
    }
    val text: String
    val progress: Float
    when {
        e.running -> { text = "RENDERING ${e.title.uppercase()}"; progress = e.progress }
        b.running -> { text = if (b.total > 0) "${b.task} ${b.done}/${b.total}" else b.task; progress = b.progress }
        else -> return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .background(pal.ink)
            .drawBehind { drawRect(live.accent, Offset.Zero, Size(size.width * progress, size.height)) }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        SText(text, Type.labelB, color = OnAccent, maxLines = 1)
    }
}
