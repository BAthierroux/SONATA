package app.sonata.n4ta.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import app.sonata.n4ta.MainActivity
import app.sonata.n4ta.R
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.data.ThemeMode
import app.sonata.n4ta.playback.PlaybackService
import app.sonata.n4ta.ui.kit.Accent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp

class PlayerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        (context.applicationContext as SonataApp).widgets.onPlayerState(force = true)
    }

    override fun onEnabled(context: Context) {
        (context.applicationContext as SonataApp).widgets.onPlayerState(force = true)
    }
}

/**
 * Keeps the home screen widget in sync with playback, and makes it breathe with the beat
 * (only while music plays, the screen is on and the app itself is not in front).
 */
class WidgetBridge(private val app: SonataApp, private val scope: CoroutineScope) {
    private val awm by lazy { AppWidgetManager.getInstance(app) }
    private val component by lazy { ComponentName(app, PlayerWidgetProvider::class.java) }
    private val power by lazy { app.getSystemService(PowerManager::class.java) }
    private var lastSig = ""
    private var artKey = ""
    private var art: Bitmap? = null
    private var artAt = 0L
    private var pulseJob: Job? = null
    private var renderJob: Job? = null

    @Volatile
    var appVisible = false

    private fun ids(): IntArray = try { awm.getAppWidgetIds(component) } catch (_: Exception) { IntArray(0) }

    private val ink: Boolean
        get() = when (app.settings.value.theme) {
            ThemeMode.INK -> true
            ThemeMode.PAPER -> false
            ThemeMode.AUTO -> (app.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }

    fun onPlayerState(force: Boolean = false) {
        if (!app.engineReady) return
        val ids = ids()
        if (ids.isEmpty()) {
            pulseJob?.cancel(); pulseJob = null
            return
        }
        val st = app.engine.state.value
        val fav = st.current?.let { app.library.view.value.stat(it).fav } ?: false
        val sig = "${st.current}|${st.isPlaying}|$fav|$ink|${st.index}/${st.queue.size}"
        if (force || sig != lastSig) {
            lastSig = sig
            render(ids)
        }
        if (st.isPlaying && app.settings.value.widgetPulse) startPulse() else {
            pulseJob?.cancel(); pulseJob = null
        }
    }

    private fun render(ids: IntArray) {
        renderJob?.cancel()
        renderJob = scope.launch(Dispatchers.Default) {
            val st = app.engine.state.value
            val song = st.current?.let { app.library.view.value.byKey[it] }
            val isInk = ink
            val accent = Accent.now(app.settings.value, isInk)
            val paper = ContextCompat.getColor(app, if (isInk) R.color.ink2 else R.color.paper)
            val inkC = ContextCompat.getColor(app, if (isInk) R.color.paper else R.color.ink)
            val now = System.currentTimeMillis()
            val key = "${song?.key}|$isInk"
            if (key != artKey || art == null || now - artAt > 45_000) {
                art = try { app.art.poster(song, 288, accent, paper, inkC) } catch (_: Exception) { null }
                artKey = key
                artAt = now
            }
            val views = build(song, st.isPlaying, accent, paper, inkC, isInk, art, if (st.queue.isNotEmpty()) "%03d/%03d".format(st.index + 1, st.queue.size) else "")
            withContext(Dispatchers.Main) {
                try { awm.updateAppWidget(ids, views) } catch (_: Exception) {}
            }
        }
    }

    private fun build(
        song: Song?, playing: Boolean, accent: Int, paper: Int, inkC: Int, isInk: Boolean, art: Bitmap?, count: String,
    ): RemoteViews {
        val v = RemoteViews(app.packageName, R.layout.widget_player)
        v.setInt(android.R.id.background, "setBackgroundResource", if (isInk) R.drawable.widget_bg_ink else R.drawable.widget_bg)
        v.setTextViewText(R.id.w_title, song?.title ?: "Tap random")
        v.setTextColor(R.id.w_title, inkC)
        v.setTextViewText(R.id.w_artist, song?.artist ?: "nothing playing")
        v.setTextViewText(R.id.w_label, if (playing) "ソN4TA! ■ NOW" else "ソN4TA! ■ PAUSED")
        v.setTextColor(R.id.w_label, accent)
        v.setTextViewText(R.id.w_count, count)
        v.setTextColor(R.id.w_random_text, inkC)
        if (art != null) v.setImageViewBitmap(R.id.w_art, art)
        v.setInt(R.id.w_glow, "setColorFilter", accent)
        v.setInt(R.id.w_glow, "setImageAlpha", if (playing) 70 else 34)
        v.setInt(R.id.w_bar, "setColorFilter", accent)
        v.setInt(R.id.w_play_bg, "setColorFilter", accent)
        v.setImageViewResource(R.id.w_play, if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        v.setInt(R.id.w_play, "setColorFilter", ContextCompat.getColor(app, R.color.paper))
        for (id in intArrayOf(R.id.w_prev, R.id.w_next, R.id.w_random_icon)) v.setInt(id, "setColorFilter", inkC)

        v.setOnClickPendingIntent(R.id.w_play_box, svc(if (playing) PlaybackService.ACTION_PAUSE else PlaybackService.ACTION_PLAY, !playing, 1))
        v.setOnClickPendingIntent(R.id.w_next, svc(PlaybackService.ACTION_NEXT, !playing, 2))
        v.setOnClickPendingIntent(R.id.w_prev, svc(PlaybackService.ACTION_PREV, !playing, 3))
        v.setOnClickPendingIntent(R.id.w_random, svc(PlaybackService.ACTION_RANDOM, !playing, 4))
        val open = PendingIntent.getActivity(
            app, 5, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.w_art, open)
        v.setOnClickPendingIntent(R.id.w_title, open)
        return v
    }

    private fun svc(action: String, foreground: Boolean, req: Int): PendingIntent {
        val i = Intent(app, PlaybackService::class.java).setAction(action).putExtra(PlaybackService.EXTRA_FG, foreground)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (foreground && Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(app, req, i, flags)
        else PendingIntent.getService(app, req, i, flags)
    }

    private fun startPulse() {
        if (pulseJob?.isActive == true) return
        pulseJob = scope.launch {
            var env = 0f
            var sent = -1f
            var lastAccent = 0
            while (isActive) {
                val engine = app.engine
                val visibleNow = power.isInteractive && !appVisible
                if (!visibleNow || !engine.player.isPlaying) {
                    delay(1000)
                    continue
                }
                val ids = ids()
                if (ids.isEmpty()) break
                val map = app.pulse.current.value
                val pos = engine.positionMs()
                val raw = map?.energyAt(pos + 60) ?: ((kotlin.math.sin(System.currentTimeMillis() / 420.0) * 0.5 + 0.5) * 0.35).toFloat()
                env = if (raw > env) env + (raw - env) * 0.7f else env * exp(-0.15f / 0.22f)
                val isInk = ink
                val p = env * app.settings.value.pulse.coerceIn(0f, 1f)
                val accent = Accent.now(app.settings.value, isInk, p * 0.7f)
                if (abs(p - sent) > 0.05f || accent != lastAccent) {
                    sent = p
                    lastAccent = accent
                    val v = RemoteViews(app.packageName, R.layout.widget_player)
                    v.setInt(R.id.w_glow, "setImageAlpha", (60 + 195 * p).toInt().coerceIn(0, 255))
                    v.setInt(R.id.w_glow, "setColorFilter", accent)
                    v.setInt(R.id.w_bar, "setColorFilter", accent)
                    v.setInt(R.id.w_play_bg, "setColorFilter", accent)
                    v.setTextColor(R.id.w_label, accent)
                    try { awm.partiallyUpdateAppWidget(ids, v) } catch (_: Exception) {}
                }
                delay(150)
            }
        }
    }
}
