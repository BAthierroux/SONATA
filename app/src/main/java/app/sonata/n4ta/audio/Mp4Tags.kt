package app.sonata.n4ta.audio

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * Writes iTunes-style title / artist / album tags (moov/udta/meta/ilst) into an .m4a, the
 * form Android's media scanner and every other player read.
 *
 * Only files whose `moov` box is the last box are touched (which is what the export muxer
 * writes): the tags are appended at the end and `moov` grows, so no sample offsets move.
 * Anything else is left exactly as it was.
 */
object Mp4Tags {

    fun write(file: File, title: String, artist: String, album: String): Boolean {
        RandomAccessFile(file, "rw").use { raf ->
            val len = raf.length()
            var off = 0L
            var moovAt = -1L
            var moovSize = 0L
            while (off + 8 <= len) {
                raf.seek(off)
                var size = raf.readInt().toLong() and 0xffffffffL
                val type = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.ISO_8859_1)
                if (size == 1L) size = raf.readLong()
                if (size == 0L) size = len - off
                if (size < 8) return false
                if (type == "moov") { moovAt = off; moovSize = size }
                off += size
            }
            if (off != len || moovAt < 0 || moovAt + moovSize != len) return false
            raf.seek(moovAt)
            if ((raf.readInt().toLong() and 0xffffffffL) != moovSize) return false // 64-bit moov: leave it
            if (hasUdta(raf, moovAt + 8, moovAt + moovSize)) return false

            val udta = udta(title, artist, album)
            if (moovSize + udta.size > 0xffffffffL) return false
            raf.seek(len)
            raf.write(udta)
            raf.seek(moovAt)
            raf.writeInt((moovSize + udta.size).toInt())
            return true
        }
    }

    private fun hasUdta(raf: RandomAccessFile, from: Long, to: Long): Boolean {
        var off = from
        while (off + 8 <= to) {
            raf.seek(off)
            val size = raf.readInt().toLong() and 0xffffffffL
            val type = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.ISO_8859_1)
            if (type == "udta") return true
            if (size < 8) return false
            off += size
        }
        return false
    }

    fun udta(title: String, artist: String, album: String): ByteArray {
        val hdlr = box("hdlr") {
            writeInt(0) // version + flags
            writeInt(0) // pre_defined
            writeBytes("mdir")
            writeBytes("appl"); writeInt(0); writeInt(0)
            writeByte(0) // empty name
        }
        val ilst = box("ilst") {
            write(item("\u00A9nam", title))
            write(item("\u00A9ART", artist))
            write(item("\u00A9alb", album))
        }
        val meta = box("meta") {
            writeInt(0) // version + flags
            write(hdlr)
            write(ilst)
        }
        return box("udta") { write(meta) }
    }

    private fun item(type: String, text: String): ByteArray {
        val data = box("data") {
            writeInt(1) // well-known type 1 = UTF-8
            writeInt(0) // locale
            write(text.toByteArray(Charsets.UTF_8))
        }
        return box(type) { write(data) }
    }

    private fun box(type: String, body: DataOutputStream.() -> Unit): ByteArray {
        val content = ByteArrayOutputStream().also { DataOutputStream(it).body() }.toByteArray()
        val out = ByteArrayOutputStream(content.size + 8)
        DataOutputStream(out).apply {
            writeInt(content.size + 8)
            write(type.toByteArray(Charsets.ISO_8859_1))
            write(content)
        }
        return out.toByteArray()
    }
}
