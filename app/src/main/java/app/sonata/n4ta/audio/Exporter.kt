@file:OptIn(UnstableApi::class)

package app.sonata.n4ta.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import app.sonata.n4ta.data.FxSettings
import app.sonata.n4ta.data.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import kotlin.concurrent.thread

/**
 * Renders a song through the current build (speed, pitch, EQ, reverb...) into a new .m4a
 * saved in Music/SONATA/Exports, which then shows up in the library like any other song.
 */
class Exporter(private val context: Context) {

    data class State(
        val running: Boolean = false,
        val progress: Float = 0f,
        val title: String = "",
        val done: String? = null,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    private val main = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var engine: NativeFxProcessor? = null

    fun clear() {
        if (!_state.value.running) _state.value = State()
    }

    fun cancel() {
        transformer?.cancel()
        transformer = null
        engine?.release()
        engine = null
        _state.value = State()
    }

    /** Must be called on the main thread. */
    fun export(song: Song, fx: FxSettings, buildName: String) {
        if (_state.value.running) return
        val fxCopy = fx.copy(bypass = false)
        val suffix = buildName.ifBlank { "edit" }.lowercase().replace(Regex("[^a-z0-9+ ]"), "").trim().ifBlank { "edit" }
        val outName = "${song.title.take(60).replace(Regex("[\\\\/:*?\"<>|]"), "_")} ($suffix).m4a"
        val tmp = File(context.cacheDir, "render").apply { mkdirs() }.let { File(it, "render_${System.currentTimeMillis()}.m4a") }

        // the same native engine as playback, letting echoes and reverb ring out at the end
        val engine = NativeFxProcessor(renderTail = true).apply { setFx(fxCopy) }
        this.engine = engine
        val effects = Effects(listOf(engine), emptyList())
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(song.uri))
            .setRemoveVideo(true)
            .setEffects(effects)
            .build()

        _state.value = State(running = true, title = song.title)
        val t = Transformer.Builder(context)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    transformer = null
                    engine.release()
                    thread(name = "sonata-publish") {
                        try {
                            Mp4Tags.write(tmp, "${song.title} ($suffix)", song.artist, "SONATA EXPORTS")
                        } catch (_: Exception) {
                            // untagged is still a perfectly good file
                        }
                        val saved = publish(tmp, outName, song)
                        tmp.delete()
                        _state.value = if (saved != null) State(done = outName) else State(error = "Could not save the file")
                    }
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    transformer = null
                    engine.release()
                    tmp.delete()
                    _state.value = State(error = exportException.message ?: "Export failed")
                }
            })
            .build()
        transformer = t
        t.start(edited, tmp.absolutePath)
        pollProgress()
    }

    private fun pollProgress() {
        val holder = ProgressHolder()
        main.postDelayed(object : Runnable {
            override fun run() {
                val t = transformer ?: return
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    _state.value = _state.value.copy(progress = holder.progress / 100f)
                }
                main.postDelayed(this, 250)
            }
        }, 250)
    }

    private fun publish(file: File, name: String, song: Song): Uri? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/SONATA/Exports")
                put(MediaStore.Audio.Media.ARTIST, song.artist)
                put(MediaStore.Audio.Media.ALBUM, "SONATA EXPORTS")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "SONATA/Exports").apply { mkdirs() }
            val dest = File(dir, name)
            file.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("audio/mp4"), null)
            Uri.fromFile(dest)
        }
    } catch (e: Exception) {
        null
    }
}
