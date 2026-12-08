package app.bunmusic.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The three effects BunMusic applies to its own audio stream, as plain Kotlin.
 *
 * No `android.*`, no Media3, no player: every class here takes an interleaved
 * float buffer and mutates it. That is what makes the maths testable on a JVM —
 * and the maths is where the bugs live. A wrong delay line length is inaudible
 * in a screenshot and obvious in a unit test.
 *
 * All three are stereo. A mono buffer is processed as "left = right = mono", so a
 * podcast does not silently lose the effect.
 */

/**
 * 8D audio: an equal-power pan that sweeps the whole mix around the head.
 *
 * `width` is the sweep amplitude (0 = dead centre, 1 = full left/right), `rateHz`
 * the speed of one full revolution. At 0.12 Hz a revolution takes eight seconds,
 * which is the slow, slightly seasick motion the effect is known for; faster
 * reads as tremolo rather than movement.
 *
 * The gains are normalised so the centre is unity, then scaled by [HEADROOM] so
 * the extremes do not clip. Without the headroom a full-width sweep adds 3 dB on
 * one side and the loudest choruses distort.
 */
class Spatial(private val sampleRate: Int) {

    var width: Float = 0f
    var rateHz: Float = 0.12f

    private var phase = 0.0

    fun reset() {
        phase = 0.0
    }

    fun process(buf: FloatArray, frames: Int, channels: Int) {
        if (width <= 0f || frames <= 0) return
        val step = 2.0 * PI * rateHz / sampleRate
        val amp = width.coerceIn(0f, 1f)
        for (i in 0 until frames) {
            val pan = (sin(phase) * amp).toFloat()
            val theta = (pan + 1f) * (PI.toFloat() / 4f)
            val gl = cos(theta) * SQRT2 * HEADROOM
            val gr = sin(theta) * SQRT2 * HEADROOM
            val base = i * channels
            buf[base] *= gl
            if (channels > 1) buf[base + 1] *= gr
            phase += step
            if (phase > 2.0 * PI) phase -= 2.0 * PI
        }
    }

    private companion object {
        const val SQRT2 = 1.4142135f
        const val HEADROOM = 0.85f
    }
}

/**
 * A single tap delay with feedback — the "slap" that makes a vocal sound like it
 * was recorded in a room rather than a booth.
 *
 * [mix] is the wet share (0 = dry only). [feedback] above ~0.7 stops decaying and
 * starts accumulating, so it is clamped; a runaway delay line is not a taste
 * question, it is a broken speaker.
 */
class Echo(private val sampleRate: Int, private val maxMs: Int = 1_200) {

    var timeMs: Float = 320f
    var feedback: Float = 0.35f
    var mix: Float = 0f

    private val size = (sampleRate.toLong() * maxMs / 1000L).toInt().coerceAtLeast(2) + 1
    private val left = FloatArray(size)
    private val right = FloatArray(size)
    private var write = 0

    fun reset() {
        left.fill(0f)
        right.fill(0f)
        write = 0
    }

    fun process(buf: FloatArray, frames: Int, channels: Int) {
        if (mix <= 0f || frames <= 0) return
        val delay = ((timeMs.coerceIn(1f, maxMs.toFloat()) / 1000f) * sampleRate).toInt()
            .coerceIn(1, size - 1)
        val wet = mix.coerceIn(0f, 1f)
        val fb = feedback.coerceIn(0f, 0.75f)
        for (i in 0 until frames) {
            val base = i * channels
            val read = (write - delay + size) % size
            val dl = left[read]
            val dr = right[read]
            val inL = buf[base]
            val inR = if (channels > 1) buf[base + 1] else inL
            left[write] = inL + dl * fb
            right[write] = inR + dr * fb
            buf[base] = inL * (1f - wet) + dl * wet
            if (channels > 1) buf[base + 1] = inR * (1f - wet) + dr * wet
            write = (write + 1) % size
        }
    }
}

/**
 * A small Schroeder reverb: four damped comb filters in parallel into two allpass
 * filters in series, per channel.
 *
 * This is the Freeverb topology without the eight-voice bank. Four combs are
 * enough to stop the tail sounding like a single echo, and the damping term is
 * what makes it read as a room instead of a metal pipe: high frequencies decay
 * faster than low ones, exactly as they do in air.
 *
 * Tunings are the classic 44.1 kHz lengths, rescaled to whatever the device is
 * actually running at.
 */
class Room(private val sampleRate: Int) {

    var mix: Float = 0f
    var decay: Float = 0.78f
    var damping: Float = 0.28f

    private val scale = sampleRate / 44_100.0
    private val combL = intArrayOf(1116, 1188, 1277, 1356).map { Comb((it * scale).toInt().coerceAtLeast(2)) }
    private val combR = intArrayOf(1139, 1211, 1300, 1379).map { Comb((it * scale).toInt().coerceAtLeast(2)) }
    private val apL = intArrayOf(556, 441).map { AllPass((it * scale).toInt().coerceAtLeast(2)) }
    private val apR = intArrayOf(579, 464).map { AllPass((it * scale).toInt().coerceAtLeast(2)) }

    fun reset() {
        combL.forEach { it.reset() }
        combR.forEach { it.reset() }
        apL.forEach { it.reset() }
        apR.forEach { it.reset() }
    }

    fun process(buf: FloatArray, frames: Int, channels: Int) {
        if (mix <= 0f || frames <= 0) return
        val wet = mix.coerceIn(0f, 1f)
        val fb = decay.coerceIn(0.3f, 0.95f)
        val damp = damping.coerceIn(0f, 0.95f)
        for (i in 0 until frames) {
            val base = i * channels
            val inL = buf[base]
            val inR = if (channels > 1) buf[base + 1] else inL
            // Feeding both sides of the stereo image into both combs is what makes
            // the tail wide; feeding each side only into its own bank sounds narrow.
            val mono = (inL + inR) * 0.5f
            var wl = 0f
            var wr = 0f
            for (c in combL) wl += c.process(mono, fb, damp)
            for (c in combR) wr += c.process(mono, fb, damp)
            wl *= 0.25f
            wr *= 0.25f
            for (a in apL) wl = a.process(wl, 0.5f)
            for (a in apR) wr = a.process(wr, 0.5f)
            buf[base] = inL * (1f - wet) + wl * wet
            if (channels > 1) buf[base + 1] = inR * (1f - wet) + wr * wet
        }
    }

    private class Comb(size: Int) {
        private val buf = FloatArray(size)
        private var idx = 0
        private var store = 0f

        fun reset() {
            buf.fill(0f)
            idx = 0
            store = 0f
        }

        fun process(x: Float, feedback: Float, damp: Float): Float {
            val y = buf[idx]
            store = y * (1f - damp) + store * damp
            buf[idx] = x + store * feedback
            idx = (idx + 1) % buf.size
            return y
        }
    }

    private class AllPass(size: Int) {
        private val buf = FloatArray(size)
        private var idx = 0

        fun reset() {
            buf.fill(0f)
            idx = 0
        }

        fun process(x: Float, g: Float): Float {
            val delayed = buf[idx]
            buf[idx] = x + delayed * g
            idx = (idx + 1) % buf.size
            // y[n] = w[n-M] - g·x[n]. The `g` on the direct term is what makes the
            // structure allpass; without it the filter colours the tail instead of
            // only smearing it.
            return delayed - g * x
        }
    }
}
