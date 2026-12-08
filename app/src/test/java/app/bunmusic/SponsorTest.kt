package app.bunmusic

import app.bunmusic.core.Sponsor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The skip engine. Every case here is a bug that would be inaudible in a
 * screenshot and obvious to a listener: a seek past the end of a segment, a
 * double seek at an overlap, a segment from a category nobody asked for.
 */
class SponsorTest {

    private fun seg(a: Long, b: Long, c: String = "sponsor") = Sponsor.Segment(a, b, c)

    @Test
    fun `parses the flat array the exact endpoint returns`() {
        val body = """[{"segment":[0,5.5],"category":"sponsor"},
                       {"segment":[10,12.25],"category":"intro"}]"""
        val list = Sponsor.parse(body)
        assertEquals(2, list.size)
        assertEquals(0L, list[0].startMs)
        assertEquals(5_500L, list[0].endMs)
        assertEquals("intro", list[1].category)
        assertEquals(12_250L, list[1].endMs)
    }

    @Test
    fun `parses the wrapped shape a bulk query returns`() {
        val body = """[{"videoID":"abc","segments":[{"segment":[1,2],"category":"selfpromo"}]}]"""
        val list = Sponsor.parse(body)
        assertEquals(1, list.size)
        assertEquals(1_000L, list[0].startMs)
        assertEquals("selfpromo", list[0].category)
    }

    @Test
    fun `garbage is an empty list, not an exception`() {
        assertEquals(emptyList<Sponsor.Segment>(), Sponsor.parse("not json"))
        assertEquals(emptyList<Sponsor.Segment>(), Sponsor.parse("{}"))
        assertEquals(emptyList<Sponsor.Segment>(), Sponsor.parse("""[{"segment":["a"]}]"""))
    }

    @Test
    fun `only the categories that were asked for survive`() {
        val all = listOf(seg(0, 5_000, "sponsor"), seg(6_000, 8_000, "intro"), seg(9_000, 10_000, "selfpromo"))
        val kept = Sponsor.select(all, setOf("sponsor", "selfpromo"))
        assertEquals(listOf("sponsor", "selfpromo"), kept.map { it.category })
    }

    @Test
    fun `a segment that ends before it starts is dropped`() {
        val kept = Sponsor.select(listOf(seg(9_000, 1_000)), setOf("sponsor"))
        assertTrue(kept.isEmpty())
    }

    @Test
    fun `overlapping segments become one`() {
        val merged = Sponsor.merge(listOf(seg(0, 5_000), seg(4_000, 9_000)))
        assertEquals(1, merged.size)
        assertEquals(0L, merged[0].startMs)
        assertEquals(9_000L, merged[0].endMs)
    }

    @Test
    fun `segments a hair apart are joined, far apart are not`() {
        assertEquals(1, Sponsor.merge(listOf(seg(0, 5_000), seg(5_100, 6_000))).size)
        assertEquals(2, Sponsor.merge(listOf(seg(0, 5_000), seg(6_000, 7_000))).size)
    }

    @Test
    fun `inside a segment the target is its end`() {
        val list = listOf(seg(0, 5_000))
        assertEquals(5_000L, Sponsor.target(1_000, list))
        assertEquals(5_000L, Sponsor.target(0, list))
    }

    @Test
    fun `at the very end of a segment it does not seek again`() {
        val list = listOf(seg(0, 5_000))
        assertNull(Sponsor.target(4_900, list))
        assertNull(Sponsor.target(5_000, list))
        assertNull(Sponsor.target(6_000, list))
    }

    @Test
    fun `the active segment is the one the chip names`() {
        val list = listOf(seg(0, 5_000, "sponsor"), seg(6_000, 9_000, "selfpromo"))
        assertEquals("Self-promo", Sponsor.active(7_000, list)?.label)
        assertNull(Sponsor.active(5_500, list))
    }

    @Test
    fun `an empty selection round-trips through its own token`() {
        assertEquals("none", Sponsor.encode(emptySet()))
        assertTrue(Sponsor.decode("none").isEmpty())
    }

    @Test
    fun `blank means the defaults and a corrupt value falls back to them too`() {
        assertEquals(Sponsor.DEFAULTS, Sponsor.decode(null))
        assertEquals(Sponsor.DEFAULTS, Sponsor.decode(""))
        assertEquals(Sponsor.DEFAULTS, Sponsor.decode("nonsense"))
    }

    @Test
    fun `encoding keeps only known categories`() {
        val encoded = Sponsor.encode(setOf("sponsor", "made-up"))
        assertEquals("sponsor", encoded)
        assertEquals(setOf("sponsor"), Sponsor.decode(encoded))
    }
}
