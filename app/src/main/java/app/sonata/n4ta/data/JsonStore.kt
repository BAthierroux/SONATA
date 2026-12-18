package app.sonata.n4ta.data

import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

val SonataJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
    explicitNulls = false
}

/**
 * A tiny persistent state holder: the value lives in a StateFlow and is written to a JSON
 * file (atomically, debounced) whenever it changes.
 */
class JsonStore<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    default: T,
    private val scope: CoroutineScope,
) {
    private val state = MutableStateFlow(load() ?: default)
    val flow: StateFlow<T> = state.asStateFlow()
    val value: T get() = state.value
    private var saveJob: Job? = null
    private val lock = Any()

    private fun load(): T? = try {
        if (file.exists()) SonataJson.decodeFromString(serializer, AtomicFile(file).readFully().decodeToString()) else null
    } catch (e: Exception) {
        Log.w("JsonStore", "could not read ${file.name}", e)
        null
    }

    fun update(fn: (T) -> T) {
        state.update(fn)
        scheduleSave()
    }

    fun set(value: T) {
        state.value = value
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            delay(350)
            saveNow()
        }
    }

    fun saveNow() {
        synchronized(lock) {
            val af = AtomicFile(file)
            val out = try { af.startWrite() } catch (e: Exception) { return }
            try {
                out.write(SonataJson.encodeToString(serializer, state.value).toByteArray())
                af.finishWrite(out)
            } catch (e: Exception) {
                af.failWrite(out)
                Log.w("JsonStore", "could not write ${file.name}", e)
            }
        }
    }

    fun encode(): String = SonataJson.encodeToString(serializer, state.value)
}
