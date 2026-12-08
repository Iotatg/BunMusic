package app.bunmusic

import app.bunmusic.core.Echo
import app.bunmusic.core.Room
import app.bunmusic.core.Spatial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The three effects, on buffers rather than on a speaker.
 *
 * A wrong delay length, a runaway feedback or a NaN in a comb filter all sound
 * like "the audio is broken" and none of them are visible in a screenshot. These
 * tests pin the properties that matter: zero means passthrough, the effect does
 * something, the output stays finite, and nothing depends on the clock.
 */
class DspTest {

    private fun stereo(frames: Int, value: Float = 1f): FloatArray =
        FloatArray(frames * 2) { if (it % 2 == 0) value else -value }

    @Test
    fun `zero width is bit-for-bit passthrough`() {
        val spatial = Spatial(48_000)
        spatial.width = 0f
        val buf = stereo(256, 0.4f)
        val before = buf.copyOf()
        spatial.process(buf, 256, 2)
        assertTrue(before.contentEquals(buf))
    }

    @Test
    fun `a wide sweep actually moves the image`() {
        val spatial = Spatial(48_000)
        spatial.width = 0.9f
        spatial.rateHz = 1.0f
        val buf = stereo(4_800, 0.5f)
        spatial.process(buf, 4_800, 2)
        // Some frame in a full cycle must have the two channels at different gains.
        var differing = 0
        for (i in 0 until 4_800) {
            if (abs(buf[i * 2] - buf[i * 2 + 1]) > 0.01f) differing++
        }
        assertTrue("expected a moving image, got $differing differing frames", differing > 100)
    }

    @Test
    fun `the sweep stays bounded`() {
        val spatial = Spatial(44_100)
        spatial.width = 1f
        val buf = stereo(8_000, 1f)
        spatial.process(buf, 8_000, 2)
        for (v in buf) assertTrue("sample out of range: $v", abs(v) <= 1.5f)
    }

    @Test
    fun `delay with no mix is passthrough`() {
        val echo = Echo(48_000)
        echo.mix = 0f
        val buf = stereo(512, 0.3f)
        val before = buf.copyOf()
        echo.process(buf, 512, 2)
        assertTrue(before.contentEquals(buf))
    }

    @Test
    fun `the echo arrives one delay later`() {
        val rate = 48_000
        val echo = Echo(rate)
        echo.timeMs = 10f
        echo.feedback = 0f
        echo.mix = 0.5f
        val frames = 1_000
        val buf = FloatArray(frames * 2)
        buf[0] = 1f
        buf[1] = 1f
        echo.process(buf, frames, 2)
        val delay = (0.010f * rate).toInt()
        // Dry is halved, wet is the impulse half a mix later.
        assertTrue("dry should be attenuated", buf[0] < 0.6f)
        assertTrue("the echo should appear at sample $delay", buf[delay * 2] > 0.3f)
        assertNotEquals(0f, buf[delay * 2 + 1])
    }

    @Test
    fun `feedback never runs away`() {
        val echo = Echo(48_000)
        echo.timeMs = 5f
        echo.feedback = 10f // clamped to 0.75 internally
        echo.mix = 0.8f
        val frames = 48_000
        val buf = stereo(frames, 0.9f)
        echo.process(buf, frames, 2)
        for (v in buf) assertTrue("unbounded: $v", abs(v) < 20f)
    }

    @Test
    fun `reverb with no mix is passthrough`() {
        val room = Room(44_100)
        room.mix = 0f
        val buf = stereo(256, 0.2f)
        val before = buf.copyOf()
        room.process(buf, 256, 2)
        assertTrue(before.contentEquals(buf))
    }

    @Test
    fun `reverb produces a finite decaying tail`() {
        val room = Room(44_100)
        room.mix = 0.7f
        val frames = 44_100
        val buf = FloatArray(frames * 2)
        // One impulse, then silence.
        buf[0] = 1f
        buf[1] = 1f
        room.process(buf, frames, 2)
        for (v in buf) assertTrue("not finite: $v", v.isFinite() && abs(v) < 20f)

        // Comb outputs are impulses spaced by their delay, so a single sample can
        // legitimately be zero. Energy over a window is the honest measure.
        fun energy(from: Int, to: Int): Float {
            var sum = 0f
            for (i in from until to) sum += abs(buf[i * 2]) + abs(buf[i * 2 + 1])
            return sum
        }
        val early = energy(1_000, 5_000)
        val late = energy(35_000, 44_000)
        assertTrue("expected a tail", early > 0f)
        assertTrue("the tail should decay: early=$early late=$late", late < early)
    }

    @Test
    fun `mono is processed as both sides`() {
        val spatial = Spatial(48_000)
        spatial.width = 0.8f
        val buf = FloatArray(1_000) { 0.5f }
        spatial.process(buf, 1_000, 1)
        // A mono buffer has one channel; the effect must not touch index+1 or crash.
        assertEquals(1_000, buf.size)
        assertTrue(buf.any { abs(it - 0.5f) > 0.001f })
    }
}
