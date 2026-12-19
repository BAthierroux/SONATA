package app.sonata.n4ta.link

import android.content.Context
import android.graphics.Bitmap
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Base64
import app.sonata.n4ta.BuildConfig
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.BuiltInBuilds
import app.sonata.n4ta.data.FxBuild
import app.sonata.n4ta.data.FxSettings
import app.sonata.n4ta.data.JsonStore
import app.sonata.n4ta.data.LibraryView
import app.sonata.n4ta.data.SonataJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom

@Serializable
data class PairedDevice(
    val id: String,
    val name: String,
    val tokenHash: String,
    val pairedAt: Long,
    val lastSeen: Long = 0,
)

@Serializable
data class LinkData(
    /** identifies this phone to the desktop across IP changes */
    val serverId: String = "",
    val devices: List<PairedDevice> = emptyList(),
)

data class LinkState(
    val running: Boolean = false,
    val port: Int = -1,
    val addresses: List<String> = emptyList(),
    val pairCode: String? = null,
    val pairUntil: Long = 0,
    /** name of the computer that paired while the code was showing */
    val justPaired: String? = null,
    val error: String? = null,
)

// ---- what the desktop sees ----

@Serializable
data class LinkSong(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val size: Long,
    val mime: String?,
    val ext: String,
    val added: Long,
    val track: Int,
    val fav: Boolean,
    val plays: Int,
    val lastPlayed: Long,
    val coverRev: Long,
    /** build pinned to this song on the phone, if any */
    val pin: String? = null,
)

@Serializable
data class LinkPlaylist(val id: String, val name: String, val keys: List<String>, val updatedAt: Long)

@Serializable
data class LinkLibrary(
    val rev: String,
    val phone: String,
    val serverId: String,
    val songs: List<LinkSong>,
    val playlists: List<LinkPlaylist>,
    val builds: List<FxBuild>,
    val fx: FxSettings,
    val activeBuild: String?,
    val look: LinkLook = LinkLook(),
)

/** The phone's colour settings, so the desktop drifts through the same accent at the same moment. */
@Serializable
data class LinkLook(
    val accentMode: String = "SPECTRUM",
    val driftPeriod: Int = 900,
    val hueEpoch: Long = 0,
    val fixedHue: Float = 26.5f,
    val pulse: Float = 0.6f,
    val theme: String = "PAPER",
)

/**
 * The desktop link: a small HTTP server on the phone that a paired computer syncs from over
 * Wi-Fi. The phone is the source of truth — the desktop mirrors the library (songs, edits,
 * covers, favourites, playlists, builds) and picks up new songs as soon as they show up here.
 *
 * Security: nothing but /api/hello answers without a token. A token is handed out only for
 * the 6-digit code shown on the phone, only while it's showing (5 minutes), and a few wrong
 * guesses close pairing. Tokens are stored hashed and can be revoked per computer.
 */
class Link(private val context: Context, scope: CoroutineScope) {
    companion object {
        const val PORT = 47630
        const val SERVICE_TYPE = "_sonata._tcp."
        private const val PAIR_MS = 5 * 60_000L
    }

    private val app get() = SonataApp.instance
    private val random = SecureRandom()
    val store = JsonStore(File(context.filesDir, "link.json"), LinkData.serializer(), LinkData(), scope)
    private val _state = MutableStateFlow(LinkState())
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private var http: MiniHttp? = null
    private var nsd: NsdManager? = null
    private var nsdListener: NsdManager.RegistrationListener? = null
    @Volatile private var wrongCodes = 0
    private val seenWrites = HashMap<String, Long>()

    init {
        if (store.value.serverId.isEmpty()) store.update { it.copy(serverId = randomId(12)) }
    }

    val phoneName: String get() = Build.MODEL ?: "Android"

    // ------------------------------------------------------------------ lifecycle

    @Synchronized
    fun start() {
        if (http?.running == true) return
        val server = MiniHttp(::handle)
        try {
            val port = server.start(PORT)
            http = server
            _state.update { it.copy(running = true, port = port, addresses = addresses(), error = null) }
            register(port)
        } catch (e: Exception) {
            _state.update { it.copy(running = false, error = "Couldn't open the link: ${e.message}") }
        }
    }

    @Synchronized
    fun stop() {
        unregister()
        http?.stop()
        http = null
        _state.update { LinkState() }
    }

    fun refreshAddresses() = _state.update { it.copy(addresses = addresses()) }

    private fun register(port: Int) {
        try {
            val mgr = context.getSystemService(Context.NSD_SERVICE) as NsdManager
            val info = NsdServiceInfo().apply {
                serviceName = "SONATA ${phoneName}".take(60)
                serviceType = SERVICE_TYPE
                setPort(port)
                setAttribute("id", store.value.serverId)
                setAttribute("v", BuildConfig.VERSION_NAME)
            }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
            }
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            nsd = mgr
            nsdListener = l
        } catch (_: Exception) {
            // discovery is a convenience: the desktop can still connect by address
        }
    }

    private fun unregister() {
        try { nsdListener?.let { nsd?.unregisterService(it) } } catch (_: Exception) {}
        nsdListener = null
    }

    private fun addresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("ap") || it.name.startsWith("swlan")) 1 else 2 }
            .flatMap { ni -> ni.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { !it.isLoopbackAddress } }
            .map { it.hostAddress ?: "" }
            .filter { it.isNotEmpty() }
            .distinct()
    } catch (_: Exception) {
        emptyList()
    }

    // ------------------------------------------------------------------ pairing

    fun openPairing(): String {
        val code = (random.nextInt(900_000) + 100_000).toString()
        wrongCodes = 0
        _state.update { it.copy(pairCode = code, pairUntil = System.currentTimeMillis() + PAIR_MS, justPaired = null, error = null) }
        return code
    }

    fun closePairing() = _state.update { it.copy(pairCode = null, pairUntil = 0) }

    fun forget(id: String) = store.update { d -> d.copy(devices = d.devices.filterNot { it.id == id }) }

    private fun randomId(bytes: Int): String {
        val b = ByteArray(bytes)
        random.nextBytes(b)
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun pair(req: MiniHttp.Req): MiniHttp.Resp {
        val st = _state.value
        val code = st.pairCode
        if (code == null || System.currentTimeMillis() > st.pairUntil) {
            return MiniHttp.Resp.json("""{"error":"pairing is closed — open SYSTEM › DESKTOP LINK › PAIR on the phone"}""", 403)
        }
        val obj = try { SonataJson.parseToJsonElement(String(req.body)).jsonObject } catch (_: Exception) { null }
            ?: return MiniHttp.Resp.json("""{"error":"bad request"}""", 400)
        val given = obj["code"]?.jsonPrimitive?.content?.filter { it.isDigit() } ?: ""
        val name = (obj["name"]?.jsonPrimitive?.content ?: "Computer").take(40).ifBlank { "Computer" }
        val ok = MessageDigest.isEqual(given.toByteArray(), code.toByteArray())
        if (!ok) {
            Thread.sleep(600)
            if (++wrongCodes >= 5) {
                _state.update { it.copy(pairCode = null, pairUntil = 0, error = "Too many wrong codes — pairing closed. Open it again to retry.") }
            }
            return MiniHttp.Resp.json("""{"error":"wrong code"}""", 401)
        }
        val token = randomId(32)
        val dev = PairedDevice(randomId(8), name, sha256(token), System.currentTimeMillis(), System.currentTimeMillis())
        store.update { d -> d.copy(devices = d.devices + dev) }
        store.saveNow()
        _state.update { it.copy(pairCode = null, pairUntil = 0, justPaired = name) }
        return MiniHttp.Resp.json(
            buildJsonObject {
                put("token", JsonPrimitive(token))
                put("deviceId", JsonPrimitive(dev.id))
                put("serverId", JsonPrimitive(store.value.serverId))
                put("phone", JsonPrimitive(phoneName))
            }.toString(),
        )
    }

    private fun authorized(req: MiniHttp.Req): PairedDevice? {
        val token = req.header("authorization")?.removePrefix("Bearer ")?.trim() ?: req.query["t"] ?: return null
        if (token.length < 20) return null
        val h = sha256(token)
        val dev = store.value.devices.firstOrNull { MessageDigest.isEqual(it.tokenHash.toByteArray(), h.toByteArray()) } ?: return null
        val now = System.currentTimeMillis()
        synchronized(seenWrites) {
            if (now - (seenWrites[dev.id] ?: 0L) > 60_000) {
                seenWrites[dev.id] = now
                store.update { d -> d.copy(devices = d.devices.map { if (it.id == dev.id) it.copy(lastSeen = now) else it }) }
            }
        }
        return dev
    }

    // ------------------------------------------------------------------ library

    private class Snapshot(val view: LibraryView, val look: LinkLook, val json: String, val rev: String)

    @Volatile private var snap: Snapshot? = null

    private fun snapshot(): Snapshot {
        val view = app.library.view.value
        val cfg = app.settings.value
        val look = LinkLook(cfg.accentMode.name, cfg.driftPeriod, cfg.hueEpoch, cfg.fixedHue, cfg.pulse, cfg.theme.name)
        snap?.let { if (it.view === view && it.look == look) return it }
        val songs = view.visible.map { s ->
            val st = view.stat(s.key)
            LinkSong(
                key = s.key, title = s.title, artist = s.artist, album = s.album,
                durationMs = s.durationMs, size = s.sizeBytes, mime = s.mime,
                ext = s.displayName.substringAfterLast('.', "mp3").lowercase().take(5),
                added = s.dateAdded, track = s.track, fav = st.fav, plays = st.plays,
                lastPlayed = st.lastPlayed, coverRev = s.coverRev, pin = st.pin,
            )
        }
        val visibleKeys = view.visible.mapTo(HashSet()) { it.key }
        val lists = view.user.playlists.map { p -> LinkPlaylist(p.id, p.name, p.keys.filter { it in visibleKeys }, p.updatedAt) }
        val base = LinkLibrary("", phoneName, store.value.serverId, songs, lists, BuiltInBuilds.all + view.user.builds, view.user.fx, view.user.activeBuild, look)
        val body = SonataJson.encodeToString(LinkLibrary.serializer(), base)
        val rev = sha256(body).take(16)
        val json = SonataJson.encodeToString(LinkLibrary.serializer(), base.copy(rev = rev))
        return Snapshot(view, look, json, rev).also { snap = it }
    }

    // ------------------------------------------------------------------ routes

    private fun handle(req: MiniHttp.Req): MiniHttp.Resp {
        val path = req.path
        if (path == "/api/hello") {
            val st = _state.value
            return MiniHttp.Resp.json(
                buildJsonObject {
                    put("app", JsonPrimitive("sonata"))
                    put("phone", JsonPrimitive(phoneName))
                    put("serverId", JsonPrimitive(store.value.serverId))
                    put("version", JsonPrimitive(BuildConfig.VERSION_NAME))
                    put("pairing", JsonPrimitive(st.pairCode != null))
                }.toString(),
            )
        }
        if (path == "/api/pair") {
            if (req.method != "POST") return MiniHttp.Resp.text("POST only", 405)
            return pair(req)
        }
        authorized(req) ?: return MiniHttp.Resp.json("""{"error":"not paired"}""", 401)
        return when {
            path == "/api/library" -> MiniHttp.Resp.json(snapshot().json)
            path == "/api/changes" -> changes(req.query["rev"] ?: "")
            path.startsWith("/api/song/") -> song(req, path.removePrefix("/api/song/"))
            path.startsWith("/api/art/") -> art(path.removePrefix("/api/art/"), req.query["s"]?.toIntOrNull() ?: 600)
            path == "/api/fav" || path == "/api/played" -> if (req.method == "POST") write(path, req) else MiniHttp.Resp.text("POST only", 405)
            else -> MiniHttp.Resp.json("""{"error":"no such thing"}""", 404)
        }
    }

    /**
     * The only things a computer may change: a favourite, and a play counted on the desktop
     * (so smart shuffle on the phone knows what was heard there too). Hidden songs stay off-limits.
     */
    private fun write(path: String, req: MiniHttp.Req): MiniHttp.Resp {
        val obj = try { SonataJson.parseToJsonElement(String(req.body)).jsonObject } catch (_: Exception) { null }
            ?: return MiniHttp.Resp.json("""{"error":"bad request"}""", 400)
        val key = obj["key"]?.jsonPrimitive?.content ?: return MiniHttp.Resp.json("""{"error":"no key"}""", 400)
        val view = app.library.view.value
        if (view.visible.none { it.key == key }) return MiniHttp.Resp.json("""{"error":"no such song"}""", 404)
        when (path) {
            "/api/fav" -> app.library.setFavorite(key, obj["fav"]?.jsonPrimitive?.content == "true")
            "/api/played" -> app.library.countPlay(key)
        }
        return MiniHttp.Resp.json("""{"ok":true}""")
    }

    /** Long poll: answers as soon as the library differs from [rev], or after 25 s. */
    private fun changes(rev: String): MiniHttp.Resp {
        val until = System.currentTimeMillis() + 25_000
        var s = snapshot()
        while (s.rev == rev && System.currentTimeMillis() < until && http?.running == true) {
            Thread.sleep(700)
            s = snapshot()
        }
        return MiniHttp.Resp.json("""{"rev":"${s.rev}"}""")
    }

    private fun song(req: MiniHttp.Req, key: String): MiniHttp.Resp {
        val view = app.library.view.value
        val s = view.byKey[key]?.takeIf { !view.stat(key).hidden } ?: return MiniHttp.Resp.json("""{"error":"no such song"}""", 404)
        val total = try {
            context.contentResolver.openFileDescriptor(s.uri, "r")?.use { it.statSize }
        } catch (_: Exception) { null }?.takeIf { it > 0 } ?: s.sizeBytes
        if (total <= 0) return MiniHttp.Resp.json("""{"error":"can't read the file"}""", 404)
        var start = 0L
        var end = total - 1
        var partial = false
        req.header("range")?.let { r ->
            val m = Regex("bytes=(\\d*)-(\\d*)").find(r) ?: return@let
            val a = m.groupValues[1]
            val b = m.groupValues[2]
            when {
                a.isNotEmpty() -> { start = a.toLong(); if (b.isNotEmpty()) end = minOf(b.toLong(), total - 1) }
                b.isNotEmpty() -> { start = maxOf(0L, total - b.toLong()) }
            }
            if (start > end || start >= total) {
                return MiniHttp.Resp(416, headers = mapOf("Content-Range" to "bytes */$total"))
            }
            partial = true
        }
        val len = end - start + 1
        val headers = buildMap {
            put("Accept-Ranges", "bytes")
            put("ETag", "\"$key\"")
            if (partial) put("Content-Range", "bytes $start-$end/$total")
        }
        return MiniHttp.Resp(
            if (partial) 206 else 200,
            type = s.mime ?: "audio/mpeg",
            length = len,
            headers = headers,
            writer = { out ->
                context.contentResolver.openFileDescriptor(s.uri, "r")?.use { pfd ->
                    FileInputStream(pfd.fileDescriptor).use { fis ->
                        fis.channel.position(start)
                        val buf = ByteArray(64 * 1024)
                        var left = len
                        while (left > 0) {
                            val n = fis.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                            if (n < 0) break
                            out.write(buf, 0, n)
                            left -= n
                        }
                    }
                }
            },
        )
    }

    private fun art(key: String, size: Int): MiniHttp.Resp {
        val view = app.library.view.value
        val s = view.byKey[key]?.takeIf { !view.stat(key).hidden } ?: return MiniHttp.Resp.json("""{"error":"no such song"}""", 404)
        val bmp = app.art.source(s, size.coerceIn(64, 1200)) ?: return MiniHttp.Resp.json("""{"error":"no art"}""", 404)
        val bytes = ByteArrayOutputStream().use { o ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, o)
            o.toByteArray()
        }
        return MiniHttp.Resp(200, "image/jpeg", bytes, headers = mapOf("ETag" to "\"$key-${s.coverRev}\""))
    }
}
