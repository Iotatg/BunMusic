package app.bunmusic

import app.bunmusic.core.Votes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VotesTest {

    @Test
    fun `small numbers are exact`() {
        assertEquals("0", Votes.compact(0))
        assertEquals("7", Votes.compact(7))
        assertEquals("999", Votes.compact(999))
        // A negative count is nonsense from the API; zero is the honest answer.
        assertEquals("0", Votes.compact(-5))
    }

    @Test
    fun `thousands get one decimal below ten and none above`() {
        assertEquals("1K", Votes.compact(1_000))
        assertEquals("1.2K", Votes.compact(1_234))
        assertEquals("9.9K", Votes.compact(9_949))
        assertEquals("12K", Votes.compact(12_431))
        assertEquals("999K", Votes.compact(999_499))
    }

    @Test
    fun `millions and billions follow the same rule`() {
        assertEquals("1M", Votes.compact(1_000_000))
        assertEquals("1.2M", Votes.compact(1_200_000))
        assertEquals("12M", Votes.compact(12_000_000))
        assertEquals("2.5B", Votes.compact(2_500_000_000))
    }

    @Test
    fun `percent rounds half up and clamps`() {
        assertEquals(96, Votes.percent(0.956))
        assertEquals(94, Votes.percent(0.944))
        assertEquals(0, Votes.percent(-1.0))
        assertEquals(100, Votes.percent(2.0))
        assertEquals(0, Votes.percent(Double.NaN))
    }

    @Test
    fun `verdict thresholds say what the number means`() {
        assertEquals("Loved", Votes.verdict(0.99))
        assertEquals("Loved", Votes.verdict(0.95))
        assertEquals("Well liked", Votes.verdict(0.90))
        assertEquals("Mixed", Votes.verdict(0.70))
        assertEquals("Divisive", Votes.verdict(0.40))
    }

    @Test
    fun `no votes means no line rather than a zero`() {
        assertEquals("", Votes.line(Votes.Counts()))
        assertEquals("12K likes · 96%", Votes.line(Votes.Counts(likes = 12_000, dislikes = 500)))
    }

    @Test
    fun `the ratio is over votes, not over views`() {
        val c = Votes.Counts(likes = 90, dislikes = 10, views = 1_000_000)
        assertEquals(0.9, c.ratio, 1e-9)
        assertTrue(c.known)
    }
}
