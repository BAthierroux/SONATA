package app.sonata.n4ta.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

class Library(
    private val context: Context,
    private val scope: CoroutineScope,
    val user: JsonStore<UserData>,
    val settings: JsonStore<Settings>,
) {
    private val songs = MutableStateFlow<List<Song>>(emptyList())
    private val loaded = MutableStateFlow(false)
    val scanning = MutableStateFlow(false)
    private var scanJob: Job? = null
    private var observer: ContentObserver? = null

    /** Called after every scan with the fresh list (used by the auto backup mirror). */
    var onScanned: ((List<Song>) -> Unit)? = null

    val view: StateFlow<LibraryView> = combine(
        songs,
        user.flow,
        settings.flow.map { it.excludedFolders }.distinctUntilChanged(),
        loaded,
    ) { all, u, excluded, isLoaded ->
        build(all, u, excluded, isLoaded)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, LibraryView())

    fun hasPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun rescan() {
        if (!hasPermission()) {
            loaded.value = true
            return
        }
        scanJob?.cancel()
        scanJob = scope.launch(Dispatchers.IO) {
            scanning.value = true
            val list = MediaScanner.scan(context, settings.value)
            songs.value = list
            loaded.value = true
            scanning.value = false
            onScanned?.invoke(list)
        }
        watch()
    }

    /** Scan right now and return the fresh view (used by restore). */
    suspend fun scanNow(): LibraryView {
        val list = withContext(Dispatchers.IO) { MediaScanner.scan(context, settings.value) }
        songs.value = list
        loaded.value = true
        onScanned?.invoke(list)
        // equality, not identity: an unchanged scan is an equal list, and StateFlow skips it.
        // Keys, because the view carries your title / cover edits on top of the scan.
        val keys = list.map { it.key }
        return withTimeoutOrNull(20_000) { view.first { v -> v.loaded && v.all.size == keys.size && v.all.map { it.key } == keys } } ?: view.value
    }

    suspend fun awaitLoaded(): LibraryView {
        if (!loaded.value) rescan()
        loaded.first { it }
        return view.first { it.loaded }
    }

    private fun watch() {
        if (observer != null) return
        val handler = Handler(Looper.getMainLooper())
        var pending: Job? = null
        observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                pending?.cancel()
                pending = scope.launch {
                    delay(1500)
                    rescan()
                }
            }
        }.also {
            try {
                context.contentResolver.registerContentObserver(MediaScanner.collection, true, it)
            } catch (_: Exception) {
            }
        }
    }

    private fun build(all: List<Song>, u: UserData, excluded: Set<String>, isLoaded: Boolean): LibraryView {
        val byKey = HashMap<String, Song>(all.size * 2)
        val visible = ArrayList<Song>(all.size)
        val hidden = ArrayList<Song>()
        val favs = ArrayList<Song>()
        val folderCounts = HashMap<String, Int>()
        val edited = if (u.meta.isEmpty()) all else all.map { s ->
            val m = u.meta[s.key] ?: return@map s
            s.copy(
                title = m.title ?: s.title,
                artist = m.artist ?: s.artist,
                album = m.album ?: s.album,
                coverRev = m.coverAt,
            )
        }
        for (s in edited) {
            folderCounts[s.folder] = (folderCounts[s.folder] ?: 0) + 1
            if (s.folder in excluded) continue
            byKey[s.key] = s
            val st = u.stat(s.key)
            if (st.hidden) hidden += s else {
                visible += s
                if (st.fav) favs += s
            }
        }
        favs.sortByDescending { u.stat(it.key).favAt }
        hidden.sortByDescending { u.stat(it.key).hiddenAt }

        val albums = visible.groupBy { it.albumId to it.album }.map { (k, list) ->
            val sorted = list.sortedWith(compareBy({ it.track }, { it.title.lowercase() }))
            AlbumGroup(
                id = k.first,
                name = k.second,
                artist = list.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }?.key ?: "",
                songs = sorted,
                totalMs = list.totalMs(),
            )
        }.sortedBy { it.name.lowercase() }

        val artists = visible.groupBy { it.artist }.map { (name, list) ->
            ArtistGroup(
                name = name,
                songs = list.sortedWith(compareBy({ it.album.lowercase() }, { it.track })),
                totalMs = list.totalMs(),
                albums = list.map { it.album }.distinct().size,
            )
        }.sortedBy { it.name.lowercase() }

        val folders = folderCounts.map { (p, n) -> FolderInfo(p, n, p in excluded) }.sortedBy { it.path.lowercase() }

        return LibraryView(
            all = edited,
            byKey = byKey,
            visible = visible,
            hidden = hidden,
            favorites = favs,
            user = u,
            totalMs = visible.totalMs(),
            hiddenMs = hidden.totalMs(),
            favMs = favs.totalMs(),
            albums = albums,
            artists = artists,
            folders = folders,
            loaded = isLoaded,
        )
    }

    // ---------- user actions ----------

    /** Title / artist / album edits. Blank or equal-to-the-file values go back to the file's tags. */
    fun setInfo(song: Song, original: Song, title: String, artist: String, album: String) {
        fun norm(v: String, orig: String) = v.trim().takeIf { it.isNotEmpty() && it != orig }
        editMeta(song.key) { it.copy(title = norm(title, original.title), artist = norm(artist, original.artist), album = norm(album, original.album)) }
    }

    fun setCover(key: String, bitmap: android.graphics.Bitmap) {
        Covers.save(context, key, bitmap)
        editMeta(key) { it.copy(coverAt = System.currentTimeMillis()) }
    }

    fun clearCover(key: String) {
        Covers.delete(context, key)
        editMeta(key) { it.copy(coverAt = 0) }
    }

    /** The song as the file tags describe it, without your edits. */
    fun original(key: String): Song? = songs.value.firstOrNull { it.key == key }

    private fun editMeta(key: String, fn: (SongMeta) -> SongMeta) {
        user.update { u ->
            val m = fn(u.meta[key] ?: SongMeta())
            u.copy(meta = if (m.isEmpty) u.meta - key else u.meta + (key to m))
        }
    }

    private fun editStat(key: String, fn: (SongStat) -> SongStat) {
        user.update { u -> u.copy(stats = u.stats + (key to fn(u.stat(key)))) }
    }

    fun toggleFavorite(key: String) = editStat(key) {
        if (it.fav) it.copy(fav = false) else it.copy(fav = true, favAt = System.currentTimeMillis())
    }

    fun setFavorite(key: String, fav: Boolean) = editStat(key) {
        it.copy(fav = fav, favAt = if (fav) System.currentTimeMillis() else it.favAt)
    }

    fun hide(keys: Collection<String>) {
        val now = System.currentTimeMillis()
        user.update { u ->
            val m = u.stats.toMutableMap()
            keys.forEach { k -> m[k] = u.stat(k).copy(hidden = true, hiddenAt = now) }
            u.copy(stats = m)
        }
    }

    fun unhide(keys: Collection<String>) {
        user.update { u ->
            val m = u.stats.toMutableMap()
            keys.forEach { k -> m[k] = u.stat(k).copy(hidden = false) }
            u.copy(stats = m)
        }
    }

    fun pinBuild(key: String, buildId: String?) = editStat(key) { it.copy(pin = buildId) }

    fun countPlay(key: String) = editStat(key) {
        it.copy(plays = it.plays + 1, lastPlayed = System.currentTimeMillis())
    }

    fun countSkip(key: String) = editStat(key) { it.copy(skips = it.skips + 1) }

    fun addListening(perSong: Map<String, Long>, total: Long) {
        if (total <= 0 && perSong.isEmpty()) return
        user.update { u ->
            val m = u.stats.toMutableMap()
            perSong.forEach { (k, ms) -> m[k] = u.stat(k).let { it.copy(listenMs = it.listenMs + ms) } }
            u.copy(stats = m, totalListenMs = u.totalListenMs + total)
        }
    }

    fun forget(keys: Collection<String>) {
        user.update { u ->
            u.copy(
                stats = u.stats - keys.toSet(),
                playlists = u.playlists.map { p -> p.copy(keys = p.keys.filterNot { it in keys }) },
                meta = u.meta - keys.toSet(),
            )
        }
        keys.forEach { Covers.delete(context, it) }
        songs.value = songs.value.filterNot { it.key in keys }
    }

    // ---------- playlists ----------

    fun createPlaylist(name: String, keys: List<String> = emptyList()): String {
        val id = UUID.randomUUID().toString()
        user.update { it.copy(playlists = it.playlists + Playlist(id = id, name = name.ifBlank { "UNTITLED" }, keys = keys.distinct())) }
        return id
    }

    fun renamePlaylist(id: String, name: String) = editPlaylist(id) { it.copy(name = name) }

    fun deletePlaylist(id: String) {
        user.update { u -> u.copy(playlists = u.playlists.filterNot { it.id == id }) }
    }

    fun addToPlaylist(id: String, keys: List<String>) = editPlaylist(id) { p ->
        p.copy(keys = (p.keys + keys.filterNot { it in p.keys }))
    }

    fun removeFromPlaylist(id: String, key: String) = editPlaylist(id) { p -> p.copy(keys = p.keys - key) }

    fun movePlaylistItem(id: String, from: Int, to: Int) = editPlaylist(id) { p ->
        if (from !in p.keys.indices || to !in p.keys.indices) p else {
            val l = p.keys.toMutableList()
            l.add(to, l.removeAt(from))
            p.copy(keys = l)
        }
    }

    private fun editPlaylist(id: String, fn: (Playlist) -> Playlist) {
        user.update { u ->
            u.copy(playlists = u.playlists.map { if (it.id == id) fn(it).copy(updatedAt = System.currentTimeMillis()) else it })
        }
    }

    // ---------- builds ----------

    fun saveBuild(name: String, fx: FxSettings): String {
        val id = UUID.randomUUID().toString()
        user.update { it.copy(builds = it.builds + FxBuild(id = id, name = name.ifBlank { "BUILD" }, fx = fx.copy(bypass = false)), activeBuild = id) }
        return id
    }

    fun overwriteBuild(id: String, fx: FxSettings) {
        user.update { u -> u.copy(builds = u.builds.map { if (it.id == id) it.copy(fx = fx.copy(bypass = false)) else it }) }
    }

    fun renameBuild(id: String, name: String) {
        user.update { u -> u.copy(builds = u.builds.map { if (it.id == id) it.copy(name = name) else it }) }
    }

    fun deleteBuild(id: String) {
        user.update { u ->
            u.copy(
                builds = u.builds.filterNot { it.id == id },
                activeBuild = u.activeBuild.takeIf { it != id },
                stats = u.stats.mapValues { (_, s) -> if (s.pin == id) s.copy(pin = null) else s },
            )
        }
    }

    fun buildById(id: String?): FxBuild? = id?.let { i -> (BuiltInBuilds.all + user.value.builds).firstOrNull { it.id == i } }
}
