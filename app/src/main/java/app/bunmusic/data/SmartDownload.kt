package app.bunmusic.data

import app.bunmusic.core.Mix

/**
 * "Download what I actually play."
 *
 * Manual downloading answers "I want this one offline". This answers the other
 * question — "keep the songs I keep coming back to on the phone" — using the play
 * log rather than a tap per track.
 *
 * The budget is deliberately a constant rather than a slider: half a gigabyte is
 * about a hundred songs at high quality, which is more than a commute and less
 * than a phone's free space. Anything larger and the feature becomes a way to
 * fill the disk by accident.
 */
object SmartDownload {

    const val BUDGET_BYTES = 500L * 1024L * 1024L

    /**
     * Queue the highest-ranked tracks that still fit. Returns how many were
     * newly queued — zero is a legitimate answer ("everything you play is
     * already here"), not an error.
     */
    fun fill(): Int {
        val history = Store.history()
        if (history.size < 3) return 0
        val events = history.map { Listening.Event(it.track.id, it.atMs, it.track.durationMs) }
        val ranked = Mix.weights(
            events = events,
            tracks = Store.tracksById(),
            nowMs = System.currentTimeMillis(),
            liked = Store.likes(),
        ).map { it.track }
        if (ranked.isEmpty()) return 0

        val bitrate = Prefs.settings.value.quality.bitrate
        val already = Downloads.entries.value.map { it.trackId }.toSet()
        val picked = Mix.smartPick(
            ranked = ranked,
            bytesOf = { Mix.estimateBytes(it.durationMs, bitrate) },
            budgetBytes = BUDGET_BYTES,
            already = already,
        )
        return Downloads.enqueueAll(picked)
    }
}
