package app.bunmusic

import app.bunmusic.core.RadioBuilder
import app.bunmusic.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioBuilderTest {

    private fun t(id: String, artist: String = id.take(1)) = Track(
        id = id,
        title = id,
        artist = artist,
        durationMs = 180_000,
        videoId = id,
    )

    @Test
    fun `stations are interleaved rather than concatenated`() {
        val a = listOf(t("a1"), t("a2"), t("a3"))
        val b = listOf(t("b1"), t("b2"), t("b3"))
        val merged = RadioBuilder.merge(listOf(a, b), limit = 6, maxPerArtist = 9)
        assertEquals(listOf("a1", "b1", "a2", "b2", "a3", "b3"), merged.map { it.id })
    }

    @Test
    fun `a track that appears in two stations is played once`() {
        val a = listOf(t("same"), t("a2"))
        val b = listOf(t("same"), t("b2"))
        val merged = RadioBuilder.merge(listOf(a, b), limit = 10, maxPerArtist = 9)
        assertEquals(listOf("same", "b2", "a2"), merged.map { it.id })
    }

    @Test
    fun `the artist cap holds in the first pass and relaxes afterwards`() {
        val a = listOf(t("a1", "One"), t("a2", "One"), t("a3", "One"))
        val b = listOf(t("b1", "Two"))
        val merged = RadioBuilder.merge(listOf(a, b), limit = 4, maxPerArtist = 1)
        assertEquals(listOf("a1", "b1", "a2", "a3"), merged.map { it.id })
    }

    @Test
    fun `excluded ids never appear`() {
        val a = listOf(t("a1"), t("a2"))
        val merged = RadioBuilder.merge(listOf(a), limit = 5, exclude = setOf("a1"))
        assertEquals(listOf("a2"), merged.map { it.id })
    }

    @Test
    fun `the limit is respected`() {
        val a = (1..50).map { t("a$it") }
        assertEquals(7, RadioBuilder.merge(listOf(a), limit = 7, maxPerArtist = 99).size)
    }

    @Test
    fun `no stations is an empty queue, not a crash`() {
        assertTrue(RadioBuilder.merge(emptyList(), limit = 10).isEmpty())
        assertTrue(RadioBuilder.merge(listOf(emptyList()), limit = 10).isEmpty())
    }

    @Test
    fun `seeds are one per artist, most played first`() {
        val day = 86_400_000L
        val now = 1_700_000_000_000L
        val tracks = mapOf(
            "a1" to t("a1", "One"), "a2" to t("a2", "One"),
            "b1" to t("b1", "Two"), "c1" to t("c1", "Three"),
        )
        val events = listOf(
            app.bunmusic.data.Listening.Event("a1", now - day, 180_000),
            app.bunmusic.data.Listening.Event("a1", now - day, 180_000),
            app.bunmusic.data.Listening.Event("a2", now - day, 180_000),
            app.bunmusic.data.Listening.Event("b1", now - 2 * day, 180_000),
            app.bunmusic.data.Listening.Event("c1", now - 3 * day, 180_000),
        )
        val seeds = RadioBuilder.seedsFrom(events, tracks, now, count = 3)
        assertEquals(3, seeds.size)
        assertEquals("One", seeds[0].artist)
        assertEquals(listOf("One", "Two", "Three"), seeds.map { it.artist })
    }
}
