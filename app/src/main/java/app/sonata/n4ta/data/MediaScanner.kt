package app.sonata.n4ta.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import java.io.File

object MediaScanner {

    val collection: Uri
        get() = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

    /** Stable identity of a song: survives rescans, renames and moving to a new phone. */
    fun keyOf(size: Long, durationMs: Long): String = "$size-${durationMs / 1000}"

    fun scan(context: Context, settings: Settings): List<Song> {
        val out = ArrayList<Song>(512)
        val seen = HashSet<String>()
        val proj = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.YEAR)
            if (Build.VERSION.SDK_INT >= 29) add(MediaStore.Audio.Media.RELATIVE_PATH)
            @Suppress("DEPRECATION")
            add(MediaStore.Audio.Media.DATA)
        }.toTypedArray()

        val minMs = settings.minDurationSec * 1000L
        val sel = buildString {
            append("${MediaStore.Audio.Media.DURATION} >= ?")
            if (!settings.includeAllAudio) append(" AND ${MediaStore.Audio.Media.IS_MUSIC} != 0")
        }
        try {
            context.contentResolver.query(collection, proj, sel, arrayOf(minMs.toString()), null)?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val iRel = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH) else -1
                @Suppress("DEPRECATION")
                val iData = c.getColumnIndex(MediaStore.Audio.Media.DATA)

                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val size = c.getLong(iSize)
                    val dur = c.getLong(iDur)
                    if (size <= 0 || dur <= 0) continue
                    val key = keyOf(size, dur)
                    if (!seen.add(key)) continue // exact duplicate file, show it once
                    val name = c.getString(iName) ?: "unknown"
                    val folder = when {
                        iRel >= 0 && !c.isNull(iRel) -> c.getString(iRel).trimEnd('/')
                        iData >= 0 && !c.isNull(iData) -> File(c.getString(iData)).parent ?: ""
                        else -> ""
                    }
                    val rawTitle = c.getString(iTitle)
                    val title = if (rawTitle.isNullOrBlank()) name.substringBeforeLast('.') else rawTitle
                    val artist = c.getString(iArtist).let {
                        if (it.isNullOrBlank() || it == MediaStore.UNKNOWN_STRING) "Unknown artist" else it
                    }
                    val album = c.getString(iAlbum).let { if (it.isNullOrBlank()) "Unknown album" else it }
                    val track = c.getInt(iTrack).let { if (it >= 1000) it % 1000 else it }
                    out += Song(
                        key = key,
                        mediaId = id,
                        uri = ContentUris.withAppendedId(collection, id),
                        title = title,
                        artist = artist,
                        album = album,
                        albumId = c.getLong(iAlbumId),
                        durationMs = dur,
                        sizeBytes = size,
                        dateAdded = c.getLong(iAdded),
                        folder = folder,
                        displayName = name,
                        mime = c.getString(iMime),
                        track = track,
                        year = c.getInt(iYear),
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w("MediaScanner", "no permission", e)
        } catch (e: Exception) {
            Log.w("MediaScanner", "scan failed", e)
        }
        return out
    }
}
