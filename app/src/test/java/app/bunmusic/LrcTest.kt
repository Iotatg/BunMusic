package app.bunmusic

import app.bunmusic.core.Lrc
import app.bunmusic.data.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The LRC codec, in both directions.
 *
 * The editor writes what this formats and the player reads what this parses, so
 * a round trip that loses 10 ms is a lyric sheet that drifts a line by the end of
 * the song. The fraction handling is the fiddly part: `[00:01.5]` is half a
 * second, not five milliseconds.
 */
class LrcTest {

    @Test
    fun `parses centiseconds`() {
        val lines = Lrc.parse("[00:12.40] Hello")
        assertEquals(1, lines.size)
        assertEquals(12_400L, lines[0].atMs)
        assertEquals("Hello", lines[0].text)
    }

    @Test
    fun `parses one and three digit fractions by decimal value`() {
        assertEquals(500L, Lrc.parse("[00:00.5] x")[0].atMs)
        assertEquals(5L, Lrc.parse("[00:00.005] x")[0].atMs)
        assertEquals(123L, Lrc.parse("[00:00.123] x")[0].atMs)
    }

    @Test
    fun `minutes are not capped at sixty`() {
        assertEquals(3_723_000L, Lrc.parse("[62:03.00] long")[0].atMs)
    }

    @Test
    fun `a line with two stamps yields two lines`() {
        val lines = Lrc.parse("[00:10.00][00:20.00] chorus")
        assertEquals(2, lines.size)
        assertEquals(listOf(10_000L, 20_000L), lines.map { it.atMs })
    }

    @Test
    fun `metadata tags are skipped`() {
        val lines = Lrc.parse("[ar:Someone]\n[offset:+200]\n[00:05.00] real")
        assertEquals(1, lines.size)
        assertEquals("real", lines[0].text)
    }

    @Test
    fun `stamps with no text are dropped`() {
        assertTrue(Lrc.parse("[00:05.00]\n[00:06.00]  ").isEmpty())
    }

    @Test
    fun `format and parse round-trip to the same millisecond`() {
        val lines = listOf(
            LyricLine(0, "first"),
            LyricLine(12_400, "second"),
            LyricLine(3_723_450, "third"),
        )
        assertEquals(lines, Lrc.parse(Lrc.format(lines)))
    }

    @Test
    fun `stamp is zero padded`() {
        assertEquals("[00:00.00]", Lrc.stamp(0))
        assertEquals("[01:07.00]", Lrc.stamp(67_000))
        assertEquals("[00:00.05]", Lrc.stamp(50))
    }

    @Test
    fun `shifting moves every line and clamps at zero`() {
        val lines = listOf(LyricLine(1_000, "a"), LyricLine(2_000, "b"))
        assertEquals(listOf(1_200L, 2_200L), Lrc.shift(lines, 200).map { it.atMs })
        assertEquals(listOf(0L, 500L), Lrc.shift(lines, -1_500).map { it.atMs })
    }

    @Test
    fun `shifting keeps the order`() {
        val lines = listOf(LyricLine(5_000, "a"), LyricLine(1_000, "b"))
        assertEquals(listOf(1_000L, 5_000L), Lrc.shift(lines, 0).map { it.atMs })
    }

    @Test
    fun `plain text with no stamps is valid`() {
        assertNull(Lrc.validate("just a line\nand another"))
        assertFalse(Lrc.isSynced("just a line"))
    }

    @Test
    fun `empty text is not valid`() {
        assertNotNull(Lrc.validate("   "))
    }

    @Test
    fun `timestamps that go backwards are refused`() {
        val message = Lrc.validate("[00:10.00] late\n[00:05.00] early")
        assertNotNull(message)
        assertTrue(message!!.contains("before"))
    }

    @Test
    fun `a stamp with no text after it is refused`() {
        assertNotNull(Lrc.validate("[00:10.00]"))
    }

    @Test
    fun `a first line after an hour is refused`() {
        assertNotNull(Lrc.validate("[75:00.00] too far"))
    }

    @Test
    fun `a valid synced sheet passes`() {
        assertNull(Lrc.validate("[00:10.00] one\n[00:20.00] two"))
        assertTrue(Lrc.isSynced("[00:10.00] one"))
    }
}
