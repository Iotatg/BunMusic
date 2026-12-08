package app.bunmusic.core

import app.bunmusic.data.Listening
import app.bunmusic.data.Track
import kotlin.math.pow

/**
 * Two lists that are really the same list: "what should I play next" and "what
 * should I keep on disk".
 *
 * Both answers come from the same evidence — the play log — and both need the
 * same correction: a play from three months ago is worth less than one from
 * yesterday, and five plays of the same artist is not five different reasons to
 * queue five songs by them. [replay] ranks for listening; [smartPick] ranks for
 * storage under a byte budget.
 *
 * Pure: the clock is a parameter, so a test can pin "now" and get a fixed order.
 */
object Mix {

    data class Weight(val track: Track, val score: Double, val plays: Int)

    /** A week halves a play's weight: long enough to remember a phase, short enough to move on. */
    const val HALF_LIFE_DAYS = 7.0

    /** A like counts as this many plays *right now* — enough to lift a new favourite above an old habit. */
    private const val LIKE_BONUS = 1.5

    private const val DAY = 86_400_000.0

    /**
     * Recency-weighted play counts. A like is worth [LIKE_BONUS] plays *now*, so a
     * song you loved today outranks one you played twice last month — which is
     * what "replay mix" means, as opposed to "all-time top".
     */
    fun weights(
        events: List<Listening.Event>,
        tracks: Map<String, Track>,
        nowMs: Long,
        liked: Set<String> = emptySet(),
        halfLifeDays: Double = HALF_LIFE_DAYS,
    ): List<Weight> {
        val halfLife = halfLifeDays.coerceAtLeast(0.5) * DAY
        val scores = HashMap<String, Double>()
        val plays = HashMap<String, Int>()
        for (e in events) {
            val age = (nowMs - e.atMs).coerceAtLeast(0L)
            // 0.5^(age/halfLife). No exp() call per event: pow with a constant
            // base is the same curve and reads as the definition.
            scores[e.trackId] = (scores[e.trackId] ?: 0.0) + 0.5.pow(age / halfLife)
            plays[e.trackId] = (plays[e.trackId] ?: 0) + 1
        }
        for (id in liked) {
            if (id in tracks) scores[id] = (scores[id] ?: 0.0) + LIKE_BONUS
        }
        return scores.mapNotNull { (id, score) ->
            val track = tracks[id] ?: return@mapNotNull null
            Weight(track, score, plays[id] ?: 0)
        }.sortedWith(compareByDescending<Weight> { it.score }.thenBy { it.track.title.lowercase() })
    }

    /**
     * The replay mix: recent favourites, at most [maxPerArtist] each in the first
     * pass so one artist cannot own the queue, then whatever is left to fill.
     */
    fun replay(
        events: List<Listening.Event>,
        tracks: Map<String, Track>,
        nowMs: Long,
        size: Int = 30,
        liked: Set<String> = emptySet(),
        maxPerArtist: Int = 2,
    ): List<Track> {
        if (size <= 0) return emptyList()
        val ranked = weights(events, tracks, nowMs, liked)
        if (ranked.isEmpty()) return emptyList()

        val out = ArrayList<Track>(size)
        val perArtist = HashMap<String, Int>()
        for (w in ranked) {
            if (out.size >= size) break
            val key = w.track.artist.trim().lowercase()
            val n = perArtist[key] ?: 0
            if (n >= maxPerArtist) continue
            perArtist[key] = n + 1
            out.add(w.track)
        }
        if (out.size < size) {
            val taken = out.map { it.id }.toHashSet()
            for (w in ranked) {
                if (out.size >= size) break
                if (w.track.id in taken) continue
                out.add(w.track)
            }
        }
        return out
    }

    /**
     * Roughly how many bytes [durationMs] costs at [bitrate] bits per second.
     * Used to fit a download budget before anything has been fetched; being off
     * by a few percent only changes which song is last, not whether it fits.
     */
    fun estimateBytes(durationMs: Long, bitrate: Long): Long {
        if (durationMs <= 0L || bitrate <= 0L) return 0L
        return (durationMs / 1000.0 * bitrate / 8.0).toLong()
    }

    /**
     * Fill a byte budget in rank order. [already] is skipped — those bytes are on
     * disk and spending the budget on them again would download nothing new.
     *
     * A single track larger than the whole budget is still allowed when nothing
     * is downloaded yet: an empty "smart downloads" that refused to fetch anything
     * would be a worse answer than one track.
     */
    fun smartPick(
        ranked: List<Track>,
        bytesOf: (Track) -> Long,
        budgetBytes: Long,
        already: Set<String> = emptySet(),
    ): List<Track> {
        if (budgetBytes <= 0L) return emptyList()
        val out = ArrayList<Track>()
        var used = 0L
        for (t in ranked) {
            if (t.id in already) continue
            val size = bytesOf(t).coerceAtLeast(0L)
            if (used + size > budgetBytes) continue
            used += size
            out.add(t)
        }
        if (out.isEmpty()) {
            ranked.firstOrNull { it.id !in already }?.let { out.add(it) }
        }
        return out
    }
}
