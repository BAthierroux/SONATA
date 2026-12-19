package app.sonata.n4ta.backup

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import app.sonata.n4ta.SonataApp
import app.sonata.n4ta.data.Covers
import app.sonata.n4ta.data.FxBuild
import app.sonata.n4ta.data.Playlist
import app.sonata.n4ta.data.Settings
import app.sonata.n4ta.data.SonataJson
import app.sonata.n4ta.data.Song
import app.sonata.n4ta.data.SongStat
import app.sonata.n4ta.data.UserData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.InputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs

@Serializable
data class BackupSong(
    val key: String,
    val file: String,
    val title: String,
    val artist: String,
    val album: String,
    val size: Long,
    val durationMs: Long,
)

@Serializable
data class BackupManifest(
    val app: String = "SONATA",
    val version: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val user: UserData = UserData(),
    val settings: Settings = Settings(),
    val songs: List<BackupSong> = emptyList(),
)

class BackupManager(private val app: SonataApp, private val scope: CoroutineScope) {

    data class State(
        val running: Boolean = false,
        val task: String = "",
        val done: Int = 0,
        val total: Int = 0,
        val message: String? = null,
    ) {
        val progress: Float get() = if (total <= 0) 0f else done.toFloat() / total
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private var job: Job? = null
    private val resolver: ContentResolver get() = app.contentResolver

    fun dismissMessage() {
        if (!_state.value.running) _state.value = State()
    }

    // ------------------------------------------------------------ folder

    fun setFolder(tree: Uri) {
        try {
            resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: Exception) {
            Log.w(TAG, "could not persist permission", e)
        }
        scope.launch(Dispatchers.IO) {
            // A folder that already holds a backup (a new phone, a reinstall): merge it in first,
            // and attach the folder only after that. Mirroring straight away would overwrite its
            // favourites, counts and playlists with this phone's.
            val holdsBackup = try {
                existingDoc(tree, DocumentsContract.getTreeDocumentId(tree), MANIFEST) != null
            } catch (_: Exception) {
                false
            }
            job?.join()
            if (holdsBackup) {
                restoreFromFolder(tree)
            } else {
                lastManifest = null
                app.settingsStore.update { it.copy(backupTree = tree.toString()) }
                mirror()
            }
        }
    }

    /**
     * Keeps sonata-backup.json in step with favourites, play counts, playlists, builds and
     * settings, so a broken phone loses at most about a minute of them. New songs are copied by
     * [onLibraryScanned].
     */
    fun start() {
        scope.launch {
            combine(app.userStore.flow, app.settingsStore.flow) { u, s -> u to s }
                .drop(1)
                .conflate()
                .collect {
                    delay(5_000)
                    job?.join() // a mirror or restore first; this change still gets written after it
                    syncManifest()
                    delay(55_000)
                }
        }
    }

    private fun syncManifest() {
        val s = app.settings.value
        val treeStr = s.backupTree ?: return
        if (!s.autoMirror || job?.isActive == true || !folderUsable()) return
        job = scope.launch(Dispatchers.IO) {
            try {
                val tree = Uri.parse(treeStr)
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                mirrorCovers(tree, rootId)
                if (writeManifest(tree, rootId, manifest(app.userStore.value.backupNames))) {
                    app.settingsStore.update { it.copy(lastBackupAt = System.currentTimeMillis()) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "manifest sync failed", e)
            }
        }
    }

    fun folderUsable(): Boolean {
        val t = app.settings.value.backupTree ?: return false
        return resolver.persistedUriPermissions.any { it.uri.toString() == t && it.isWritePermission }
    }

    /** Called after every library scan: quietly copies any new song into the backup folder. */
    fun onLibraryScanned(songs: List<Song>) {
        val s = app.settings.value
        if (!s.autoMirror || s.backupTree == null || job?.isActive == true) return
        if (!folderUsable()) return
        val names = app.userStore.value.backupNames
        if (songs.all { it.key in names }) return
        scope.launch {
            delay(4000)
            mirror(quiet = true)
        }
    }

    fun mirror(quiet: Boolean = false) {
        if (job?.isActive == true) return
        val treeStr = app.settings.value.backupTree ?: return
        job = scope.launch(Dispatchers.IO) {
            val tree = Uri.parse(treeStr)
            try {
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                val songsDir = findOrCreate(tree, rootId, "songs", DocumentsContract.Document.MIME_TYPE_DIR)
                    ?: error("Cannot create the songs folder")
                val songsDirId = DocumentsContract.getDocumentId(songsDir)
                val existing = children(tree, songsDirId)
                if (".nomedia" !in existing) {
                    try { DocumentsContract.createDocument(resolver, songsDir, "application/octet-stream", ".nomedia") } catch (_: Exception) {}
                }
                val all = app.library.view.value.all
                val names = app.userStore.value.backupNames.toMutableMap()
                val taken = existing.keys.toHashSet()
                val todo = all.filter { s -> names[s.key]?.let { existing[it] } != s.sizeBytes }
                if (!quiet || todo.isNotEmpty()) _state.value = State(true, "MIRRORING", 0, todo.size)
                var done = 0
                for (s in todo) {
                    val name = names[s.key]?.takeIf { it in existing } ?: unique(s.displayName, taken)
                    try {
                        val doc = existingDoc(tree, songsDirId, name)
                            ?: DocumentsContract.createDocument(resolver, songsDir, "application/octet-stream", name)
                            ?: continue
                        resolver.openInputStream(s.uri)?.use { inp ->
                            resolver.openOutputStream(doc, "wt")?.use { out -> inp.copyTo(out, 256 * 1024) }
                        }
                        val actual = displayName(doc) ?: name
                        taken += actual
                        names[s.key] = actual
                    } catch (e: Exception) {
                        Log.w(TAG, "mirror failed for ${s.displayName}", e)
                    }
                    done++
                    if (!quiet || todo.isNotEmpty()) _state.value = State(true, "MIRRORING", done, todo.size)
                }
                app.userStore.update { it.copy(backupNames = names) }
                mirrorCovers(tree, rootId)
                lastManifest = null // an explicit sync always rewrites it
                writeManifest(tree, rootId, manifest(names))
                copyInstaller(tree, rootId)
                app.settingsStore.update { it.copy(lastBackupAt = System.currentTimeMillis()) }
                _state.value = if (quiet && todo.isEmpty()) State() else State(message = "BACKED UP ${all.size} SONGS")
            } catch (e: Exception) {
                Log.w(TAG, "mirror failed", e)
                _state.value = State(message = "BACKUP FAILED: ${e.message ?: "folder not reachable"}")
            }
        }
    }

    private fun manifest(names: Map<String, String>): BackupManifest {
        val all = app.library.view.value.all
        return BackupManifest(
            user = app.userStore.value.copy(backupNames = names),
            settings = app.settings.value.copy(backupTree = null, lastBackupAt = 0),
            songs = all.mapNotNull { s ->
                val f = names[s.key] ?: return@mapNotNull null
                BackupSong(s.key, f, s.title, s.artist, s.album, s.sizeBytes, s.durationMs)
            },
        )
    }

    @Volatile
    private var lastManifest: String? = null

    /** Writes the manifest unless the folder already has this exact text. True if written. */
    private fun writeManifest(tree: Uri, rootId: String, m: BackupManifest): Boolean {
        val text = SonataJson.encodeToString(BackupManifest.serializer(), m)
        if (text == lastManifest) return false
        val doc = existingDoc(tree, rootId, MANIFEST)
            ?: DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, rootId), "application/octet-stream", MANIFEST)
            ?: return false
        resolver.openOutputStream(doc, "wt")?.use { it.write(text.toByteArray()) } ?: return false
        lastManifest = text
        return true
    }

    // ------------------------------------------------------------ archive

    fun exportArchive(dest: Uri) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            try {
                val all = app.library.view.value.all
                _state.value = State(true, "EXPORTING", 0, all.size)
                val taken = HashSet<String>()
                val names = all.associate { it.key to unique(it.displayName, taken) }
                resolver.openOutputStream(dest)?.use { raw ->
                    ZipOutputStream(raw.buffered(256 * 1024)).use { zip ->
                        zip.setLevel(Deflater.NO_COMPRESSION)
                        zip.putNextEntry(ZipEntry(MANIFEST))
                        zip.write(SonataJson.encodeToString(BackupManifest.serializer(), manifest(names)).toByteArray())
                        zip.closeEntry()
                        try {
                            File(app.applicationInfo.sourceDir).inputStream().use { inp ->
                                zip.putNextEntry(ZipEntry(installerName()))
                                inp.copyTo(zip, 256 * 1024)
                                zip.closeEntry()
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "installer not added", e)
                        }
                        for ((key, meta) in app.userStore.value.meta) {
                            val f = Covers.file(app, key)
                            if (meta.coverAt > 0 && f.exists()) {
                                zip.putNextEntry(ZipEntry("covers/${Covers.safe(key)}.jpg"))
                                f.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                            }
                        }
                        all.forEachIndexed { i, s ->
                            try {
                                resolver.openInputStream(s.uri)?.use { inp ->
                                    zip.putNextEntry(ZipEntry("songs/" + names.getValue(s.key)))
                                    inp.copyTo(zip, 256 * 1024)
                                    zip.closeEntry()
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "skip ${s.displayName}", e)
                            }
                            _state.value = State(true, "EXPORTING", i + 1, all.size)
                        }
                    }
                } ?: error("Cannot open the destination")
                app.settingsStore.update { it.copy(lastBackupAt = System.currentTimeMillis()) }
                _state.value = State(message = "ARCHIVE SAVED · ${all.size} SONGS")
            } catch (e: Exception) {
                Log.w(TAG, "export failed", e)
                _state.value = State(message = "EXPORT FAILED: ${e.message}")
            }
        }
    }

    // ------------------------------------------------------------ restore

    fun restoreFromFolder(tree: Uri) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            try {
                try {
                    resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } catch (_: Exception) {
                }
                _state.value = State(true, "READING BACKUP")
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                val manDoc = existingDoc(tree, rootId, MANIFEST) ?: error("No $MANIFEST in that folder")
                val m = resolver.openInputStream(manDoc)?.use { SonataJson.decodeFromString(BackupManifest.serializer(), it.readBytes().decodeToString()) }
                    ?: error("Cannot read the backup")
                val songsDirId = existingDoc(tree, rootId, "songs")?.let { DocumentsContract.getDocumentId(it) }
                val coversDirId = existingDoc(tree, rootId, "covers")?.let { DocumentsContract.getDocumentId(it) }
                if (coversDirId != null) {
                    for ((key, meta) in m.user.meta) {
                        if (meta.coverAt <= 0) continue
                        try {
                            existingDoc(tree, coversDirId, "${Covers.safe(key)}.jpg")?.let { doc ->
                                resolver.openInputStream(doc)?.use { inp -> stagedCover(key).outputStream().use { inp.copyTo(it) } }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "cover not restored $key", e)
                        }
                    }
                }
                restore(m) { file ->
                    songsDirId?.let { id -> existingDoc(tree, id, file)?.let { resolver.openInputStream(it) } }
                }
                // keep mirroring into the same folder from now on
                lastManifest = null
                app.settingsStore.update { it.copy(backupTree = tree.toString()) }
            } catch (e: Exception) {
                Log.w(TAG, "restore failed", e)
                _state.value = State(message = "RESTORE FAILED: ${e.message}")
            }
        }
    }

    fun restoreFromArchive(zip: Uri) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            try {
                _state.value = State(true, "READING ARCHIVE")
                // pass 1: the manifest
                val m = resolver.openInputStream(zip)?.use { raw ->
                    ZipInputStream(raw.buffered()).use { z ->
                        var e = z.nextEntry
                        var found: BackupManifest? = null
                        while (e != null && found == null) {
                            if (e.name == MANIFEST) found = SonataJson.decodeFromString(BackupManifest.serializer(), z.readBytes().decodeToString())
                            e = z.nextEntry
                        }
                        found
                    }
                } ?: error("That file is not a ソN4TA! backup")
                // pass 2: songs, streamed
                val wanted = plan(m)
                _state.value = State(true, "RESTORING SONGS", 0, wanted.size)
                var done = 0
                resolver.openInputStream(zip)?.use { raw ->
                    ZipInputStream(raw.buffered(256 * 1024)).use { z ->
                        var e = z.nextEntry
                        while (e != null) {
                            val name = e.name.removePrefix("songs/")
                            val bs = wanted[name]
                            if (e.name.startsWith("covers/") && e.name.endsWith(".jpg")) {
                                val safe = e.name.removePrefix("covers/").removeSuffix(".jpg")
                                m.user.meta.keys.firstOrNull { Covers.safe(it) == safe }?.let { key ->
                                    stagedCover(key).outputStream().use { z.copyTo(it) }
                                }
                            } else if (e.name.startsWith("songs/") && bs != null) {
                                writeSong(bs, z)
                                done++
                                _state.value = State(true, "RESTORING SONGS", done, wanted.size)
                            }
                            e = z.nextEntry
                        }
                    }
                }
                finishRestore(m)
            } catch (e: Exception) {
                Log.w(TAG, "restore failed", e)
                _state.value = State(message = "RESTORE FAILED: ${e.message}")
            }
        }
    }

    /** Songs from the backup that this phone doesn't have yet (file name -> song). */
    private fun plan(m: BackupManifest): Map<String, BackupSong> {
        val have = app.library.view.value.all
        return m.songs.filter { bs -> have.none { matches(it, bs) } }.associateBy { it.file }
    }

    private fun matches(s: Song, b: BackupSong) = s.sizeBytes == b.size && abs(s.durationMs - b.durationMs) < 2500

    private suspend fun restore(m: BackupManifest, open: (String) -> InputStream?) {
        val wanted = plan(m)
        _state.value = State(true, "RESTORING SONGS", 0, wanted.size)
        var done = 0
        for ((file, bs) in wanted) {
            try {
                open(file)?.use { writeSong(bs, it) }
            } catch (e: Exception) {
                Log.w(TAG, "restore song failed $file", e)
            }
            done++
            _state.value = State(true, "RESTORING SONGS", done, wanted.size)
        }
        finishRestore(m)
    }

    private fun writeSong(bs: BackupSong, input: InputStream) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, bs.file)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/SONATA")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return
            resolver.openOutputStream(uri)?.use { out -> input.copyTo(out, 256 * 1024) }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SONATA").apply { mkdirs() }
            var f = File(dir, bs.file)
            var n = 2
            while (f.exists()) f = File(dir, "${bs.file.substringBeforeLast('.')} ($n).${bs.file.substringAfterLast('.', "mp3")}").also { n++ }
            f.outputStream().use { input.copyTo(it, 256 * 1024) }
            MediaScannerConnection.scanFile(app, arrayOf(f.absolutePath), null, null)
        }
    }

    private suspend fun finishRestore(m: BackupManifest) {
        _state.value = State(true, "MATCHING LIBRARY")
        // let MediaStore index the new files, then rescan
        delay(2500)
        val view = app.library.scanNow()
        val remap = HashMap<String, String>()
        for (bs in m.songs) {
            view.all.firstOrNull { matches(it, bs) }?.let { remap[bs.key] = it.key }
        }
        mergeUser(m.user, remap)
        app.settingsStore.update { cur -> m.settings.copy(backupTree = cur.backupTree, lastBackupAt = cur.lastBackupAt) }
        // the restored sound applies right away, not after the next launch
        withContext(Dispatchers.Main) {
            if (app.engine.state.value.pinned == null) app.engine.setFx(app.userStore.value.fx, persist = false)
        }
        app.library.rescan()
        _state.value = State(message = "RESTORED · ${remap.size} SONGS MATCHED")
    }

    private fun mergeUser(b: UserData, remap: Map<String, String>) {
        fun k(old: String) = remap[old] ?: old
        app.userStore.update { cur ->
            val stats = cur.stats.toMutableMap()
            for ((oldKey, bs) in b.stats) {
                val key = k(oldKey)
                val c = stats[key]
                stats[key] = if (c == null) bs else SongStat(
                    plays = maxOf(c.plays, bs.plays),
                    lastPlayed = maxOf(c.lastPlayed, bs.lastPlayed),
                    skips = maxOf(c.skips, bs.skips),
                    fav = c.fav || bs.fav,
                    favAt = maxOf(c.favAt, bs.favAt),
                    hidden = c.hidden || bs.hidden,
                    hiddenAt = maxOf(c.hiddenAt, bs.hiddenAt),
                    listenMs = maxOf(c.listenMs, bs.listenMs),
                    pin = c.pin ?: bs.pin,
                )
            }
            val lists = cur.playlists.associateBy { it.id }.toMutableMap()
            for (p in b.playlists) {
                val mapped: Playlist = p.copy(keys = p.keys.map(::k).distinct())
                val existing = lists[p.id]
                if (existing == null || existing.updatedAt < p.updatedAt) lists[p.id] = mapped
            }
            val builds = (cur.builds + b.builds.filter { nb -> cur.builds.none { it.id == nb.id } })
            // your title / artist / album edits and covers: what's already on this phone wins
            val meta = cur.meta.toMutableMap()
            for ((oldKey, bm) in b.meta) {
                val key = k(oldKey)
                if (key in meta) continue
                val staged = stagedCover(oldKey)
                val restoredCover = bm.coverAt > 0 && staged.exists() && staged.renameTo(Covers.file(app, key))
                meta[key] = bm.copy(coverAt = if (restoredCover) System.currentTimeMillis() else 0)
            }
            stagingDir().deleteRecursively()
            cur.copy(
                stats = stats,
                playlists = lists.values.sortedBy { it.createdAt },
                builds = builds.distinctBy(FxBuild::id),
                fx = if (cur.fx.isNeutral) b.fx else cur.fx,
                activeBuild = if (cur.fx.isNeutral) b.activeBuild else cur.activeBuild,
                totalListenMs = maxOf(cur.totalListenMs, b.totalListenMs),
                backupNames = cur.backupNames + b.backupNames.mapKeys { k(it.key) },
                meta = meta.filterValues { !it.isEmpty },
            )
        }
    }

    // ------------------------------------------------------------ covers

    private fun stagingDir() = File(app.cacheDir, "restore-covers").apply { mkdirs() }
    private fun stagedCover(key: String) = File(stagingDir(), "${Covers.safe(key)}.jpg")

    /** Copies your custom covers into covers/ next to the songs. */
    private fun mirrorCovers(tree: Uri, rootId: String) {
        val metas = app.userStore.value.meta.filter { it.value.coverAt > 0 }
        if (metas.isEmpty()) return
        try {
            val dir = findOrCreate(tree, rootId, "covers", DocumentsContract.Document.MIME_TYPE_DIR) ?: return
            val dirId = DocumentsContract.getDocumentId(dir)
            val existing = children(tree, dirId)
            if (".nomedia" !in existing) {
                try { DocumentsContract.createDocument(resolver, dir, "application/octet-stream", ".nomedia") } catch (_: Exception) {}
            }
            for (key in metas.keys) {
                val f = Covers.file(app, key)
                val name = "${Covers.safe(key)}.jpg"
                if (!f.exists() || existing[name] == f.length()) continue
                val doc = existingDoc(tree, dirId, name)
                    ?: DocumentsContract.createDocument(resolver, dir, "application/octet-stream", name)
                    ?: continue
                resolver.openOutputStream(doc, "wt")?.use { out -> f.inputStream().use { it.copyTo(out) } }
            }
        } catch (e: Exception) {
            Log.w(TAG, "covers not mirrored", e)
        }
    }

    // ------------------------------------------------------------ SAF helpers

    /**
     * Keeps a copy of this app's own installer in the backup, so a new phone needs nothing
     * but the backup: install the APK, open it, restore. Older copies are replaced.
     */
    private fun copyInstaller(tree: Uri, rootId: String) {
        try {
            val name = installerName()
            val apk = File(app.applicationInfo.sourceDir)
            val existing = children(tree, rootId)
            if (existing[name] == apk.length()) return
            for (old in existing.keys) {
                if (old != name && old.startsWith("SONATA-install") && old.endsWith(".apk")) {
                    existingDoc(tree, rootId, old)?.let { try { DocumentsContract.deleteDocument(resolver, it) } catch (_: Exception) {} }
                }
            }
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
            val doc = existingDoc(tree, rootId, name)
                ?: DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name)
                ?: return
            apk.inputStream().use { inp -> resolver.openOutputStream(doc, "wt")?.use { out -> inp.copyTo(out, 256 * 1024) } }
        } catch (e: Exception) {
            Log.w(TAG, "installer copy failed", e)
        }
    }

    private fun installerName(): String {
        val v = try { app.packageManager.getPackageInfo(app.packageName, 0).versionName } catch (_: Exception) { null } ?: "1"
        return "SONATA-install-v$v.apk"
    }

    private fun children(tree: Uri, parentId: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
            while (c.moveToNext()) out[c.getString(0)] = if (c.isNull(1)) -1 else c.getLong(1)
        }
        return out
    }

    private fun existingDoc(tree: Uri, parentId: String, name: String): Uri? {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        return null
    }

    private fun findOrCreate(tree: Uri, parentId: String, name: String, mime: String): Uri? =
        existingDoc(tree, parentId, name)
            ?: DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parentId), mime, name)

    private fun displayName(doc: Uri): String? = try {
        resolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun unique(name: String, taken: MutableSet<String>): String {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "song.mp3" }
        if (taken.add(clean)) return clean
        val base = clean.substringBeforeLast('.')
        val ext = clean.substringAfterLast('.', "")
        var i = 2
        while (true) {
            val n = if (ext.isEmpty()) "$base ($i)" else "$base ($i).$ext"
            if (taken.add(n)) return n
            i++
        }
    }

    /** Removes the backup copies of songs that were deleted from the phone. */
    fun removeFromBackup(keys: Collection<String>) {
        val treeStr = app.settings.value.backupTree ?: return
        if (!folderUsable()) return
        scope.launch(Dispatchers.IO) {
            try {
                val tree = Uri.parse(treeStr)
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                val songsId = existingDoc(tree, rootId, "songs")?.let { DocumentsContract.getDocumentId(it) } ?: return@launch
                val names = app.userStore.value.backupNames
                for (k in keys) {
                    val n = names[k] ?: continue
                    existingDoc(tree, songsId, n)?.let { DocumentsContract.deleteDocument(resolver, it) }
                }
                app.userStore.update { it.copy(backupNames = it.backupNames - keys.toSet()) }
                writeManifest(tree, rootId, manifest(app.userStore.value.backupNames))
            } catch (e: Exception) {
                Log.w(TAG, "remove from backup failed", e)
            }
        }
    }

    companion object {
        private const val TAG = "Backup"
        const val MANIFEST = "sonata-backup.json"

        fun archiveName(): String {
            val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            return "SONATA-backup-$d.zip"
        }
    }
}
