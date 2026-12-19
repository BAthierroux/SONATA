package app.sonata.n4ta.audio

import java.nio.ByteBuffer

/** Thin handle to the C++ sound engine (core/src/engine.cpp). Calls are serialised on this object. */
class NativeEngine {
    private var handle: Long = nCreate()

    @Synchronized fun configure(sampleRate: Int, channels: Int, isFloat: Boolean) { if (handle != 0L) nConfigure(handle, sampleRate, channels, isFloat) }
    @Synchronized fun setParams(p: FloatArray) { if (handle != 0L) nSetParams(handle, p) }
    @Synchronized fun setRenderTail(on: Boolean) { if (handle != 0L) nSetRenderTail(handle, on) }
    @Synchronized fun reset() { if (handle != 0L) nReset(handle) }
    @Synchronized fun write(buf: ByteBuffer, offset: Int, bytes: Int) { if (handle != 0L) nWrite(handle, buf, offset, bytes) }
    @Synchronized fun endOfStream() { if (handle != 0L) nEndOfStream(handle) }
    @Synchronized fun available(): Int = if (handle != 0L) nAvailable(handle) else 0
    @Synchronized fun read(buf: ByteBuffer, offset: Int, maxFrames: Int): Int = if (handle != 0L) nRead(handle, buf, offset, maxFrames) else 0
    @Synchronized fun ended(): Boolean = handle == 0L || nEnded(handle)
    @Synchronized fun mediaFramesAt(outputFrames: Double): Double = if (handle != 0L) nMediaFramesAt(handle, outputFrames) else outputFrames

    @Synchronized fun release() {
        if (handle != 0L) nDestroy(handle)
        handle = 0L
    }

    companion object {
        init { System.loadLibrary("sonata") }

        @JvmStatic private external fun nCreate(): Long
        @JvmStatic private external fun nDestroy(h: Long)
        @JvmStatic private external fun nConfigure(h: Long, sampleRate: Int, channels: Int, isFloat: Boolean)
        @JvmStatic private external fun nSetParams(h: Long, p: FloatArray)
        @JvmStatic private external fun nSetRenderTail(h: Long, on: Boolean)
        @JvmStatic private external fun nReset(h: Long)
        @JvmStatic private external fun nWrite(h: Long, buf: ByteBuffer, offset: Int, bytes: Int)
        @JvmStatic private external fun nEndOfStream(h: Long)
        @JvmStatic private external fun nAvailable(h: Long): Int
        @JvmStatic private external fun nRead(h: Long, buf: ByteBuffer, offset: Int, maxFrames: Int): Int
        @JvmStatic private external fun nEnded(h: Long): Boolean
        @JvmStatic private external fun nMediaFramesAt(h: Long, frames: Double): Double
    }
}
