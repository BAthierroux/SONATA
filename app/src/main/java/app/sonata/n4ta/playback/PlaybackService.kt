@file:OptIn(UnstableApi::class)

package app.sonata.n4ta.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.sonata.n4ta.MainActivity
import app.sonata.n4ta.R
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.ShuffleMode
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Routes "shuffle" from Bluetooth / car / system controls into our own shuffle modes. */
private class SessionPlayer(private val engine: SonataEngine, player: Player) : ForwardingPlayer(player) {
    private val listeners = mutableListOf<Player.Listener>()

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        engine.setShuffle(if (shuffleModeEnabled) ShuffleMode.SMART else ShuffleMode.OFF)
    }

    // The sink always runs at 1.0 (speed lives in the native engine), so report the real speed:
    // the lock screen and notification then move their progress bars at the right pace.
    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters(engine.fx.value.speedFactor.coerceIn(0.1f, 8f))

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        engine.editFx { it.copy(tempo = (playbackParameters.speed / it.rate).coerceIn(0.25f, 3f)) }
    }

    override fun setPlaybackSpeed(speed: Float) = setPlaybackParameters(PlaybackParameters(speed))

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        listeners += listener
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        listeners -= listener
    }

    fun notifySpeed() {
        val params = playbackParameters
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED).build())
        for (l in listeners.toList()) {
            l.onPlaybackParametersChanged(params)
            l.onEvents(this, events)
        }
    }
}

/** Lock screen / notification / quick settings artwork: the ソN4TA! poster in the live accent. */
private class PosterBitmapLoader(context: Context, private val app: SonataApp) : BitmapLoader {
    private val fallback = DataSourceBitmapLoader(context)
    private val exec = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String): Boolean = fallback.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = fallback.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        if (uri.scheme != "sonata") return fallback.loadBitmap(uri)
        val key = uri.lastPathSegment ?: ""
        return exec.submit(Callable { app.sessionArt(key) })
    }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    private val app get() = application as SonataApp

    override fun onCreate() {
        super.onCreate()
        val engine = app.engine
        val provider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL)
            .setChannelName(R.string.channel_playback)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        provider.setSmallIcon(R.drawable.ic_notif)
        setMediaNotificationProvider(provider)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val sessionPlayer = SessionPlayer(engine, engine.player)
        engine.onSpeedChanged = { sessionPlayer.notifySpeed() }
        val s = MediaSession.Builder(this, sessionPlayer)
            .setId("sonata")
            .setSessionActivity(open)
            .setBitmapLoader(CacheBitmapLoader(PosterBitmapLoader(this, app)))
            .setCustomLayout(engine.sessionButtons())
            .setCallback(Callback())
            .build()
        session = s
        addSession(s)
        engine.attachSession(s)
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(SonataEngine.CMD_FAV, Bundle.EMPTY))
                .add(SessionCommand(SonataEngine.CMD_SHUFFLE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.accept(cmds, MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
        }

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
            session.setCustomLayout(controller, app.engine.sessionButtons())
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                SonataEngine.CMD_FAV -> app.engine.toggleFavoriteCurrent()
                SonataEngine.CMD_SHUFFLE -> app.engine.cycleShuffle()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.mapNotNull { mi ->
                app.engine.itemFor(mi.mediaId) ?: mi.takeIf { it.localConfiguration != null }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val (items, pos) = app.engine.resumptionItems()
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, pos.first, pos.second))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != null && action.startsWith("sonata.")) {
            val asForeground = intent.getBooleanExtra(EXTRA_FG, false)
            if (asForeground) placeholderForeground()
            app.appScope.launch {
                app.library.awaitLoaded()
                app.engine.restore()
                val e = app.engine
                when (action) {
                    ACTION_PLAY -> e.play()
                    ACTION_PAUSE -> e.pause()
                    ACTION_NEXT -> { e.next(); e.play() }
                    ACTION_PREV -> { e.previous(); e.play() }
                    ACTION_RANDOM -> e.playRandom()
                }
                if (asForeground) {
                    delay(1500)
                    if (!e.player.playWhenReady) {
                        ServiceCompat.stopForeground(this@PlaybackService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    }
                }
            }
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /** Satisfies the "start foreground in time" rule while the library loads. */
    private fun placeholderForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_playback), NotificationManager.IMPORTANCE_LOW))
        }
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("…")
            .setSilent(true)
            .build()
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, n,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
            )
        } catch (_: Exception) {
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            app.engine.saveSnapshot()
            stopSelf()
        }
    }

    override fun onDestroy() {
        app.engine.saveSnapshot()
        app.engine.attachSession(null)
        app.engine.onSpeedChanged = null
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "sonata_playback"
        const val NOTIFICATION_ID = 4041
        const val EXTRA_FG = "fg"
        const val ACTION_PLAY = "sonata.PLAY"
        const val ACTION_PAUSE = "sonata.PAUSE"
        const val ACTION_NEXT = "sonata.NEXT"
        const val ACTION_PREV = "sonata.PREV"
        const val ACTION_RANDOM = "sonata.RANDOM"
    }
}
