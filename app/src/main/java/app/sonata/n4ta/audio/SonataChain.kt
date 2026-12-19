@file:OptIn(UnstableApi::class)

package app.sonata.n4ta.audio

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor

/**
 * Replaces ExoPlayer's Sonic chain. The sink always runs at speed 1.0 (so changing speed never
 * drains or flushes the audio), and the native engine tells the sink which part of the song is
 * actually playing.
 */
class SonataChain(val fx: NativeFxProcessor) : AudioProcessorChain {
    private val silence = SilenceSkippingAudioProcessor()
    private val processors = arrayOf<AudioProcessor>(silence, fx)

    override fun getAudioProcessors(): Array<AudioProcessor> = processors
    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters = PlaybackParameters.DEFAULT
    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean {
        silence.setEnabled(skipSilenceEnabled)
        return skipSilenceEnabled
    }
    override fun getMediaDuration(playoutDuration: Long): Long = fx.mediaDurationUs(playoutDuration)
    override fun getSkippedOutputFrameCount(): Long = silence.skippedFrames
}
