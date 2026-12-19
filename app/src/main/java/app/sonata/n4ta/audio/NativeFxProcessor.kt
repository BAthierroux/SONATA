@file:OptIn(UnstableApi::class)

package app.sonata.n4ta.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import app.sonata.n4ta.data.FxSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ExoPlayer / Transformer audio processor running the whole ソN4TA! chain natively:
 * time-stretch + pitch, vinyl rate, EQ, effects, reverb and limiter. Parameter changes are live
 * (no flush, no drain), which is what makes speed and pitch moves sound smooth.
 * Output is always stereo, in the input's sample format.
 */
class NativeFxProcessor(renderTail: Boolean = false) : AudioProcessor {

    private val engine = NativeEngine().apply { setRenderTail(renderTail) }
    private var pendingIn = AudioFormat.NOT_SET
    private var pendingOut = AudioFormat.NOT_SET
    private var inFormat = AudioFormat.NOT_SET
    private var outFormat = AudioFormat.NOT_SET
    private var configured: Triple<Int, Int, Int>? = null
    private var scratchIn: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var buffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var output: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false
    @Volatile private var params: FloatArray = FxParams.pack(FxSettings())
    @Volatile private var speed = 1f

    fun setFx(fx: FxSettings) {
        val p = FxParams.pack(fx)
        params = p
        speed = fx.speedFactor
        engine.setParams(p)
    }

    /** Media time that corresponds to [playoutUs] of output since the last flush. */
    fun mediaDurationUs(playoutUs: Long): Long {
        val rate = outFormat.sampleRate
        if (rate <= 0) return playoutUs
        val media = engine.mediaFramesAt(playoutUs * rate / 1_000_000.0)
        return (media * 1_000_000.0 / rate).toLong()
    }

    fun release() = engine.release()

    override fun configure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        if (inputAudioFormat.channelCount !in 1..8) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        pendingIn = inputAudioFormat
        pendingOut = AudioFormat(inputAudioFormat.sampleRate, 2, enc)
        return pendingOut
    }

    override fun isActive(): Boolean = pendingOut != AudioFormat.NOT_SET

    override fun getDurationAfterProcessorApplied(durationUs: Long): Long =
        if (durationUs == C.TIME_UNSET) durationUs else (durationUs / speed.coerceAtLeast(0.05f)).toLong()

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        if (inputBuffer.isDirect) {
            engine.write(inputBuffer, inputBuffer.position(), bytes)
        } else {
            if (scratchIn.capacity() < bytes) scratchIn = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
            scratchIn.clear()
            scratchIn.put(inputBuffer.duplicate())
            engine.write(scratchIn, 0, bytes)
        }
        inputBuffer.position(inputBuffer.limit())
    }

    override fun queueEndOfStream() {
        engine.endOfStream()
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        if (!output.hasRemaining()) {
            val frames = engine.available()
            if (frames > 0) {
                val frameBytes = 2 * (if (outFormat.encoding == C.ENCODING_PCM_FLOAT) 4 else 2)
                val need = frames * frameBytes
                if (buffer.capacity() < need) buffer = ByteBuffer.allocateDirect(need).order(ByteOrder.nativeOrder())
                buffer.clear()
                val got = engine.read(buffer, 0, frames)
                buffer.limit(got * frameBytes)
                output = buffer
            }
        }
        val out = output
        output = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && !output.hasRemaining() && engine.available() == 0 && engine.ended()

    override fun flush() {
        if (pendingIn != AudioFormat.NOT_SET) {
            inFormat = pendingIn
            outFormat = pendingOut
        }
        if (inFormat != AudioFormat.NOT_SET) {
            val key = Triple(inFormat.sampleRate, inFormat.channelCount, inFormat.encoding)
            if (key != configured) {
                engine.configure(inFormat.sampleRate, inFormat.channelCount, inFormat.encoding == C.ENCODING_PCM_FLOAT)
                engine.setParams(params)
                configured = key
            }
            engine.reset()
        }
        output = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
    }

    override fun reset() {
        flush()
        pendingIn = AudioFormat.NOT_SET
        pendingOut = AudioFormat.NOT_SET
        inFormat = AudioFormat.NOT_SET
        outFormat = AudioFormat.NOT_SET
        buffer = AudioProcessor.EMPTY_BUFFER
        scratchIn = AudioProcessor.EMPTY_BUFFER
    }
}
