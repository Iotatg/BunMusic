package app.bunmusic.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * SponsorBlock, reduced to the part that matters: given a list of segments and
 * a playback position, say whether the listener is inside one and where to jump.
 *
 * The whole decision is pure — no network, no player, no clock — because the
 * interesting bugs in a skip engine are not "did the request work" but "did it
 * seek to the end of a segment it was already past" and "did two overlapping
 * segments make it seek twice a second".
 */
object Sponsor {

    data class Segment(val startMs: Long, val endMs: Long, val category: String) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
        val label: String get() = LABELS[category] ?: category
    }

    /** Categories the API knows, in the order they are worth showing. */
    val LABELS: Map<String, String> = linkedMapOf(
        "sponsor" to "Sponsor",
        "selfpromo" to "Self-promo",
        "interaction" to "Interaction ask",
        "intro" to "Intro",
        "outro" to "Outro",
        "preview" to "Preview",
        "music_offtopic" to "Non-music",
        "filler" to "Filler",
    )

    /**
     * Two categories on by default. Intro/outro are left off deliberately: on a
     * music video the intro *is* the song, and skipping it would cut the first
     * verse. Sponsor and self-promo are the two nobody wants to hear.
     */
    val DEFAULTS: Set<String> = setOf("sponsor", "selfpromo")

    /** Empty means "the listener turned everything off", so it needs its own token. */
    private const val NONE = "none"

    fun encode(categories: Set<String>): String {
        val kept = categories.filter { it in LABELS }
        return if (kept.isEmpty()) NONE else kept.joinToString(",")
    }

    fun decode(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return DEFAULTS
        if (raw == NONE) return emptySet()
        val kept = raw.split(',').map { it.trim() }.filter { it in LABELS }.toSet()
        // A stored value with nothing recognisable in it is a corrupt preference,
        // not a deliberate "skip nothing" — that one has its own token.
        return kept.ifEmpty { DEFAULTS }
    }

    /**
     * The API answers with an array of `{segment:[start,end], category}` objects.
     * A whole-video query wraps them one level deeper (`{segments:[...]}`), and a
     * video with no submissions answers 404 — which the caller turns into an
     * empty list. Both shapes are handled here so the client stays dumb.
     */
    fun parse(body: String): List<Segment> {
        val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val flat = ArrayList<Segment>()
        fun one(o: JsonObject) {
            val seg = o["segment"] as? JsonArray ?: return
            val a = (seg.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return
            val b = (seg.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return
            val cat = (o["category"] as? JsonPrimitive)?.contentOrNull ?: "sponsor"
            flat.add(Segment((a * 1000).toLong(), (b * 1000).toLong(), cat))
        }
        when (root) {
            is JsonArray -> root.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val inner = o["segments"] as? JsonArray
                if (inner != null) inner.forEach { i -> (i as? JsonObject)?.let(::one) } else one(o)
            }
            is JsonObject -> {
                val inner = root["segments"] as? JsonArray ?: return emptyList()
                inner.forEach { i -> (i as? JsonObject)?.let(::one) }
            }
            else -> return emptyList()
        }
        return flat
    }

    /** Keep what the listener asked for, drop nonsense, and fold overlaps together. */
    fun select(segments: List<Segment>, enabled: Set<String>): List<Segment> =
        merge(segments.filter { it.category in enabled && it.endMs > it.startMs && it.startMs >= 0L })

    /**
     * Sort and union. Two segments that overlap — or touch within [GAP_MS] — become
     * one, because seeking to the end of the first would land inside the second and
     * the ticker would immediately seek again. That double-seek is audible as a
     * stutter, and it is the one failure mode a skip engine must not have.
     */
    fun merge(segments: List<Segment>): List<Segment> {
        if (segments.isEmpty()) return emptyList()
        val sorted = segments.sortedBy { it.startMs }
        val out = ArrayList<Segment>(sorted.size)
        var cur = sorted.first()
        for (s in sorted.drop(1)) {
            if (s.startMs <= cur.endMs + GAP_MS) {
                // Keep the earlier category: it is the one that started the block.
                cur = Segment(cur.startMs, maxOf(cur.endMs, s.endMs), cur.category)
            } else {
                out.add(cur)
                cur = s
            }
        }
        out.add(cur)
        return out
    }

    /**
     * Where to seek, or null to leave the playhead alone.
     *
     * The 400 ms floor exists so a segment the listener is *already* at the end of
     * does not produce a seek-to-where-you-already-are loop at the ticker's twice
     * a second. [SKIP_MARGIN_MS] stops a skip from firing when the playhead is a
     * hair before the end, where the seek would be shorter than the round trip.
     */
    fun target(positionMs: Long, segments: List<Segment>): Long? {
        for (s in segments) {
            if (positionMs < s.startMs || positionMs >= s.endMs) continue
            if (s.endMs - positionMs < MIN_SKIP_MS) return null
            return s.endMs
        }
        return null
    }

    /** The segment the playhead sits in, for the "skipped" chip. */
    fun active(positionMs: Long, segments: List<Segment>): Segment? =
        segments.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs }

    private const val GAP_MS = 150L
    private const val MIN_SKIP_MS = 400L
}
