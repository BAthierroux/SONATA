package app.sonata.n4ta.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.sonata.n4ta.MainActivity
import app.sonata.n4ta.R
import app.sonata.n4ta.SonataApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Keeps the desktop link reachable while it's switched on, with a quiet notification. */
class LinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_link), NotificationManager.IMPORTANCE_MIN))
        }
        goForeground(notification("Opening…"))
        val link = SonataApp.instance.link
        Thread { link.start() }.start()
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sonata:link").apply { setReferenceCounted(false); acquire() }
        } catch (_: Exception) {
        }
        scope.launch {
            combine(link.state, link.store.flow) { st, data -> Triple(st.running, st.addresses.firstOrNull(), data.devices.size) }
                .distinctUntilChanged()
                .collect { (running, addr, n) ->
                    val text = when {
                        !running -> "Opening…"
                        addr == null -> "Waiting for Wi-Fi"
                        else -> "$addr · " + if (n == 0) "no computer paired yet" else "$n computer${if (n == 1) "" else "s"} paired"
                    }
                    nm.notify(NOTIFICATION_ID, notification(text))
                }
        }
    }

    private fun goForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LinkService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("DESKTOP LINK ON")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .addAction(0, "TURN OFF", stop)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            SonataApp.instance.settingsStore.update { it.copy(linkEnabled = false) }
            stopSelf()
            return START_NOT_STICKY
        }
        SonataApp.instance.link.refreshAddresses()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        Thread { SonataApp.instance.link.stop() }.start()
        try { wifiLock?.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "sonata_link"
        const val NOTIFICATION_ID = 4042
        const val ACTION_STOP = "sonata.LINK_STOP"

        fun start(context: Context) {
            val intent = Intent(context, LinkService::class.java)
            try {
                // from the foreground a plain start is allowed and has no 5-second startForeground()
                // deadline, so a slow cold start can't crash the app; onCreate goes foreground itself
                context.startService(intent)
            } catch (_: IllegalStateException) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (_: Exception) {
                    // not allowed from the background on newer Android: it starts next time the app opens
                }
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LinkService::class.java))
        }
    }
}
