package app.sonata.n4ta

import android.app.Application
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import app.sonata.n4ta.art.ArtRepo
import app.sonata.n4ta.audio.Exporter
import app.sonata.n4ta.audio.PulseRepo
import app.sonata.n4ta.backup.BackupManager
import app.sonata.n4ta.data.ArtStyle
import app.sonata.n4ta.data.JsonStore
import app.sonata.n4ta.data.Library
import app.sonata.n4ta.data.PlaybackSnapshot
import app.sonata.n4ta.data.Settings
import app.sonata.n4ta.data.ThemeMode
import app.sonata.n4ta.data.UserData
import app.sonata.n4ta.playback.SonataEngine
import app.sonata.n4ta.ui.kit.Accent
import app.sonata.n4ta.widget.WidgetBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

class SonataApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var userStore: JsonStore<UserData>
    lateinit var settingsStore: JsonStore<Settings>
    lateinit var playbackStore: JsonStore<PlaybackSnapshot>
    val settings: StateFlow<Settings> get() = settingsStore.flow

    lateinit var library: Library
    lateinit var art: ArtRepo
    lateinit var pulse: PulseRepo
    lateinit var widgets: WidgetBridge
    lateinit var backup: BackupManager
    lateinit var exporter: Exporter
    lateinit var engine: SonataEngine
    lateinit var link: app.sonata.n4ta.link.Link

    @Volatile
    var engineReady = false
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        userStore = JsonStore(File(filesDir, "userdata.json"), UserData.serializer(), UserData(), ioScope)
        settingsStore = JsonStore(File(filesDir, "settings.json"), Settings.serializer(), Settings(), ioScope)
        playbackStore = JsonStore(File(filesDir, "playback.json"), PlaybackSnapshot.serializer(), PlaybackSnapshot(), ioScope)

        if (settingsStore.value.hueEpoch == 0L) {
            // the drift starts at red on the first launch
            settingsStore.update { it.copy(hueEpoch = System.currentTimeMillis()) }
        }

        library = Library(this, appScope, userStore, settingsStore)
        art = ArtRepo(this)
        pulse = PulseRepo(this, appScope)
        widgets = WidgetBridge(this, appScope)
        backup = BackupManager(this, appScope)
        exporter = Exporter(this)
        engine = SonataEngine(this, appScope)
        link = app.sonata.n4ta.link.Link(this, ioScope)
        engineReady = true

        library.onScanned = { backup.onLibraryScanned(it) }
        backup.start()
        appScope.launch {
            library.awaitLoaded()
            engine.restore()
            widgets.onPlayerState(force = true)
        }
        library.rescan()

        // the desktop link runs whenever it's switched on
        appScope.launch {
            settings.map { it.linkEnabled }.distinctUntilChanged().collect { on ->
                if (on) app.sonata.n4ta.link.LinkService.start(this@SonataApp) else app.sonata.n4ta.link.LinkService.stop(this@SonataApp)
            }
        }
        // settings that need to reach the player / library
        appScope.launch {
            settings.map { it.skipSilence }.distinctUntilChanged().collect { engine.setSkipSilence(it) }
        }
        appScope.launch {
            settings.map { it.minDurationSec to it.includeAllAudio }.distinctUntilChanged().drop(1).collect { library.rescan() }
        }
        appScope.launch {
            settings.map { Triple(it.theme, it.accentMode, it.widgetPulse) }.distinctUntilChanged().drop(1).collect {
                widgets.onPlayerState(force = true)
            }
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> widgets.appVisible = true
                    Lifecycle.Event.ON_STOP -> {
                        widgets.appVisible = false
                        engine.saveSnapshot()
                        userStore.saveNow()
                        settingsStore.saveNow()
                        widgets.onPlayerState(force = true)
                    }
                    else -> Unit
                }
            },
        )
    }

    fun isInkTheme(): Boolean = when (settings.value.theme) {
        ThemeMode.INK -> true
        ThemeMode.PAPER -> false
        ThemeMode.AUTO -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /** Artwork handed to the system media controls (lock screen, quick settings, notification). */
    fun sessionArt(key: String): Bitmap {
        val song = library.view.value.byKey[key]
        val s = settings.value
        val ink = isInkTheme()
        val paper = ContextCompat.getColor(this, if (ink) R.color.ink2 else R.color.paper)
        val inkC = ContextCompat.getColor(this, if (ink) R.color.paper else R.color.ink)
        val original = s.artStyle == ArtStyle.ORIGINAL || !s.lockArtPoster
        return art.poster(song, 512, Accent.now(s, ink), paper, inkC, original)
    }

    companion object {
        lateinit var instance: SonataApp
            private set
    }
}
