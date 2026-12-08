package app.bunmusic.core

import app.bunmusic.data.Track

/**
 * One radio from several seeds.
 *
 * `YtMusic.radio()` builds a station around a single video. Picking three artists
 * and getting one queue out of them is a merge problem, not a request problem:
 * every station comes back in its own order, most of them share the obvious hits,
 * and simply concatenating three lists plays three separate stations in a row.
 *
 * So the merge is round-robin — first pick from station A, then B, then C — with
 * two rules: a track appears once, and no artist appears more than [maxPerArtist]
 * times until every station has been drained once. That is what makes the result
 * feel like one station instead of a playlist of three.
 *
 * Pure, so the ordering is a test rather than a listening session.
 */
object RadioBuilder {

    fun merge(
        stations: List<List<Track>>,
        limit: Int = 50,
        maxPerArtist: Int = 2,
        exclude: Set<String> = emptySet(),
    ): List<Track> {
        if (limit <= 0 || stations.isEmpty()) return emptyList()
        val out = ArrayList<Track>(limit)
        val seen = HashSet<String>(exclude)
        val perArtist = HashMap<String, Int>()
        val cursors = IntArray(stations.size)

        fun artistKey(t: Track) = t.artist.trim().lowercase()

        fun take(station: Int, enforceCap: Boolean): Boolean {
            val list = stations[station]
            while (cursors[station] < list.size) {
                val t = list[cursors[station]]
                if (t.id in seen) {
                    cursors[station]++
                    continue
                }
                val key = artistKey(t)
                // Blocked by the cap: leave it where it is. Advancing the cursor
                // here would consume the song without playing it, and the second
                // pass would then find the station empty.
                if (enforceCap && (perArtist[key] ?: 0) >= maxPerArtist) return false
                cursors[station]++
                seen.add(t.id)
                perArtist[key] = (perArtist[key] ?: 0) + 1
                out.add(t)
                return true
            }
            return false
        }

        // Pass one: one song per station, in turn, respecting the artist cap.
        var progressed = true
        while (out.size < limit && progressed) {
            progressed = false
            for (i in stations.indices) {
                if (out.size >= limit) break
                if (take(i, enforceCap = true)) progressed = true
            }
        }

        // Pass two: the cap was the only thing left. Fill the rest in the same
        // round-robin order so the tail still alternates between seeds.
        progressed = true
        while (out.size < limit && progressed) {
            progressed = false
            for (i in stations.indices) {
                if (out.size >= limit) break
                if (take(i, enforceCap = false)) progressed = true
            }
        }
        return out
    }

    /**
     * Which seeds to use when the listener just says "build me a radio": the top
     * artists from the play log, one track each, deduplicated by artist so three
     * seeds are three different sounds.
     */
    fun seedsFrom(
        events: List<app.bunmusic.data.Listening.Event>,
        tracks: Map<String, Track>,
        nowMs: Long,
        count: Int = 3,
    ): List<Track> {
        if (count <= 0) return emptyList()
        val ranked = Mix.weights(events, tracks, nowMs)
        val out = ArrayList<Track>(count)
        val artists = HashSet<String>()
        for (w in ranked) {
            if (out.size >= count) break
            val key = w.track.artist.trim().lowercase()
            if (key.isEmpty() || !artists.add(key)) continue
            out.add(w.track)
        }
        // Not enough variety in the log: fall back to the most recent tracks.
        if (out.size < count) {
            val taken = out.map { it.id }.toHashSet()
            for (w in ranked) {
                if (out.size >= count) break
                if (w.track.id in taken) continue
                out.add(w.track)
            }
        }
        return out
    }
}
