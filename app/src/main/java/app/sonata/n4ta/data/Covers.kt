package app.sonata.n4ta.data

import android.content.Context
import android.graphics.Bitmap
import java.io.File

/** Custom covers live in the app's private storage as covers/<song key>.jpg. */
object Covers {
    fun dir(context: Context): File = File(context.filesDir, "covers").apply { mkdirs() }
    fun file(context: Context, key: String): File = File(dir(context), "${safe(key)}.jpg")
    fun safe(key: String): String = key.replace(Regex("[^A-Za-z0-9._-]"), "_")

    fun save(context: Context, key: String, bitmap: Bitmap) {
        val tmp = File(dir(context), "${safe(key)}.tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        tmp.renameTo(file(context, key))
    }

    fun delete(context: Context, key: String) {
        file(context, key).delete()
    }
}
