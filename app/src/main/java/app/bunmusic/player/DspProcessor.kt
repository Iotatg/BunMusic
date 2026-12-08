package app.bunmusic.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.bunmusic.core.Echo
import app.bunmusic.core.Room
import app.bunmusic.core.Spatial
import app.bunmusic.data.Prefs
import java.nio.ByteBuffer

/**
 * The bridge between [Spatial]/[Echo]/[Room] and ExoPlayer.
 *
 * ExoPlayer hands the sink 16-bit PCM in a `ByteBuffer`; the effects work on
 * interleaved floats. This converts in, runs the chain in the order the ear
 * expects (move the sound, then echo it, then put it in a room), and converts
 * back.
 *
 * When every amount is zero the buffer is copied straight through rather than
 * processed and mixed at 0 — the branch costs one comparison and saves a
 * conversion per buffer on the default settings.
 */
class DspProcessor : BaseAudioProcessor() {

    private var spatial: Spatial? = null
    private var echo: Echo? = null
    private var room: Room? = null
    private var scratch = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount !in 1..2) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        val rate = inputAudioFormat.sampleRate
        spatial = Spatial(rate)
        echo = Echo(rate)
        room = Room(rate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        val s = Prefs.settings.value
        val out = replaceOutputBuffer(remaining)
        if (s.spatialAmount <= 0 && s.reverbMix <= 0f && s.delayMix <= 0f) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val channels = inputAudioFormat.channelCount
        val frames = remaining / (2 * channels)
        val needed = frames * channels
        if (needed <= 0) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (scratch.size < needed) scratch = FloatArray(needed)
        for (i in 0 until needed) scratch[i] = inputBuffer.getShort() / 32768f

        spatial?.let {
            it.width = s.spatialAmount / 100f
            it.process(scratch, frames, channels)
        }
        echo?.let {
            it.timeMs = s.delayMs.toFloat()
            it.feedback = s.delayFeedback
            it.mix = s.delayMix
            it.process(scratch, frames, channels)
        }
        room?.let {
            it.mix = s.reverbMix
            it.process(scratch, frames, channels)
        }

        for (i in 0 until needed) {
            out.putShort((scratch[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }
        out.flip()
    }

    override fun onFlush() {
        spatial?.reset()
        echo?.reset()
        room?.reset()
    }

    override fun onReset() {
        spatial = null
        echo = null
        room = null
        scratch = FloatArray(0)
    }
}

/**
 * A renderers factory whose audio sink carries [DspProcessor].
 *
 * `DefaultRenderersFactory` builds its own sink and offers no setter for it, so
 * the documented extension point is the protected `buildAudioSink` override. The
 * three flags are passed through untouched — float output and playback params
 * still behave exactly as they did before this class existed.
 */
class DspRenderersFactory(context: Context) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setAudioProcessors(arrayOf<AudioProcessor>(DspProcessor()))
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .build()
}
