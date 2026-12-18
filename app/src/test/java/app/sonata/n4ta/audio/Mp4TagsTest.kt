package app.sonata.n4ta.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer

class Mp4TagsTest {

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply { writeInt(payload.size + 8); writeBytes(type); write(payload) }
        return out.toByteArray()
    }

    private fun file(vararg parts: ByteArray): File =
        File.createTempFile("tags", ".m4a").apply { deleteOnExit(); writeBytes(parts.reduce { a, b -> a + b }) }

    private val ftyp = box("ftyp", "M4A \u0000\u0000\u0000\u0000isomM4A ".toByteArray(Charsets.ISO_8859_1))
    private val mdat = box("mdat", ByteArray(64) { it.toByte() })
    private val moov = box("moov", box("mvhd", ByteArray(100)))

    /** Top-level and moov-level boxes as (type, size). */
    private fun layout(b: ByteArray): List<Pair<String, Int>> {
        val res = ArrayList<Pair<String, Int>>()
        var off = 0
        while (off + 8 <= b.size) {
            val size = ByteBuffer.wrap(b, off, 4).int
            val type = String(b, off + 4, 4, Charsets.ISO_8859_1)
            res += type to size
            if (type == "moov") {
                var o = off + 8
                while (o + 8 <= off + size) {
                    val s = ByteBuffer.wrap(b, o, 4).int
                    res += "moov/" + String(b, o + 4, 4, Charsets.ISO_8859_1) to s
                    o += s
                }
            }
            off += size
        }
        return res
    }

    @Test
    fun appendsTagsInsideMoovWithoutMovingSamples() {
        val f = file(ftyp, mdat, moov)
        assertTrue(Mp4Tags.write(f, "Severe (slowed + reverb)", "Shark Week", "SONATA EXPORTS"))
        val b = f.readBytes()
        // everything before moov is byte-identical: sample offsets are untouched
        assertArrayEquals(ftyp + mdat, b.copyOfRange(0, ftyp.size + mdat.size))
        val l = layout(b)
        assertEquals(listOf("ftyp", "mdat", "moov", "moov/mvhd", "moov/udta"), l.map { it.first })
        val moovSize = l.first { it.first == "moov" }.second
        assertEquals(b.size - ftyp.size - mdat.size, moovSize)
        val text = String(b, Charsets.ISO_8859_1)
        assertTrue(text.contains("\u00A9ART"))
        assertTrue(String(b, Charsets.UTF_8).contains("Shark Week"))
        assertTrue(text.contains("mdir"))
    }

    @Test
    fun handlesUnicode() {
        val f = file(ftyp, mdat, moov)
        assertTrue(Mp4Tags.write(f, "ソN4TA! テスト", "アーティスト", "SONATA EXPORTS"))
        assertTrue(String(f.readBytes(), Charsets.UTF_8).contains("アーティスト"))
    }

    @Test
    fun leavesFastStartFilesAlone() {
        val original = ftyp + moov + mdat // moov before mdat: appending would break offsets
        val f = file(original)
        assertFalse(Mp4Tags.write(f, "t", "a", "b"))
        assertArrayEquals(original, f.readBytes())
    }

    @Test
    fun doesNotTagTwice() {
        val f = file(ftyp, mdat, moov)
        assertTrue(Mp4Tags.write(f, "t", "a", "b"))
        val once = f.readBytes()
        assertFalse(Mp4Tags.write(f, "t2", "a2", "b2"))
        assertArrayEquals(once, f.readBytes())
    }

    @Test
    fun ignoresGarbage() {
        val f = file(ByteArray(40) { 0x7f })
        assertFalse(Mp4Tags.write(f, "t", "a", "b"))
    }
}
