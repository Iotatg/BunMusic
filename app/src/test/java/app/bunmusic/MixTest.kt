package app.bunmusic

import app.bunmusic.core.Mix
import app.bunmusic.data.Listening
import app.bunmusic.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MixTest {

    private val day = 86_400_000L
    private val now = 1_700_000_000_000L

    private fun track(id: String, artist: String = "Artist", title: String = id) = Track(
        id = id,
        title = title,
        artist = artist,
        durationMs = 180_000,
        videoId = id,
    )

    private fun play(id: String, daysAgo: Int, times: Int = 1): List<Listening.Event> =
        (0 until times).map { Listening.Event(id, now - daysAgo * day, 180_000) }

    @Test
    fun `a recent play outranks an old one`() {
        val tracks = mapOf("a" to track("a"), "b" to track("b"))
        val events = play("a", 1) + play("b", 30)
        val ranked = Mix.weights(events, tracks, now).map { it.track.id }
        assertEquals(listOf("a", "b"), ranked)
    }

    @Test
    fun `weight halves at the half-life`() {
        val tracks = mapOf("a" to track("a"))
        val fresh = Mix.weights(play("a", 0), tracks, now).first().score
        val old = Mix.weights(play("a", 7), tracks, now).first().score
        assertEquals(fresh / 2.0, old, 0.02)
    }

    @Test
    fun `a like lifts a track above an equal number of plays`() {
        val tracks = mapOf("a" to track("a"), "b" to track("b"))
        val events = play("a", 2) + play("b", 2)
        val ranked = Mix.weights(events, tracks, now, liked = setOf("b")).map { it.track.id }
        assertEquals("b", ranked.first())
    }

    @Test
    fun `unknown ids in the log are ignored`() {
        val tracks = mapOf("a" to track("a"))
        val ranked = Mix.weights(play("ghost", 1), tracks, now)
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun `the replay mix caps each artist before it repeats one`() {
        val tracks = (1..5).associate { "x$it" to track("x$it", "One") } +
            (1..3).associate { "y$it" to track("y$it", "Two") }
        val events = (1..5).flatMap { play("x$it", 1) } + (1..3).flatMap { play("y$it", 1) }
        val mix = Mix.replay(events, tracks, now, size = 8, maxPerArtist = 2)
        val firstFour = mix.take(4).map { it.artist }
        assertEquals(2, firstFour.count { it == "One" })
        assertEquals(2, firstFour.count { it == "Two" })
    }

    @Test
    fun `the replay mix fills past the cap when there is nothing else`() {
        val tracks = (1..5).associate { "x$it" to track("x$it", "One") }
        val events = (1..5).flatMap { play("x$it", 1) }
        val mix = Mix.replay(events, tracks, now, size = 4, maxPerArtist = 2)
        assertEquals(4, mix.size)
        assertEquals(4, mix.map { it.id }.toSet().size)
    }

    @Test
    fun `an empty log gives an empty mix rather than an error`() {
        assertTrue(Mix.replay(emptyList(), mapOf("a" to track("a")), now).isEmpty())
    }

    @Test
    fun `smart pick fills the budget in rank order and stops`() {
        val ranked = listOf(track("a"), track("b"), track("c"))
        val sizes = mapOf("a" to 4L, "b" to 4L, "c" to 4L)
        val picked = Mix.smartPick(ranked, { sizes[it.id] ?: 0L }, budgetBytes = 10L)
        assertEquals(listOf("a", "b"), picked.map { it.id })
    }

    @Test
    fun `smart pick skips what is already downloaded`() {
        val ranked = listOf(track("a"), track("b"), track("c"))
        val picked = Mix.smartPick(ranked, { 4L }, budgetBytes = 10L, already = setOf("a"))
        assertEquals(listOf("b", "c"), picked.map { it.id })
    }

    @Test
    fun `a single oversized track is still allowed when nothing else fits`() {
        val ranked = listOf(track("big"))
        val picked = Mix.smartPick(ranked, { 100L }, budgetBytes = 10L)
        assertEquals(listOf("big"), picked.map { it.id })
    }

    @Test
    fun `a zero budget downloads nothing`() {
        assertTrue(Mix.smartPick(listOf(track("a")), { 1L }, budgetBytes = 0L).isEmpty())
    }

    @Test
    fun `the size estimate is bitrate times seconds over eight`() {
        // 180 s at 256 kbit/s = 5,760,000 bytes.
        assertEquals(5_760_000L, Mix.estimateBytes(180_000, 256_000))
        assertEquals(0L, Mix.estimateBytes(0, 256_000))
        assertEquals(0L, Mix.estimateBytes(180_000, 0))
    }
}
