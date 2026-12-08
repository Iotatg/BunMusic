package app.bunmusic.core

/**
 * Vote arithmetic for the Return YouTube Dislike data.
 *
 * Two jobs: turn a raw count into something a thumb-sized line can hold, and turn
 * likes/dislikes into a single number that means something. Both are pure and
 * both are easy to get subtly wrong — `1.0K` for 1049 votes, `100%` from a single
 * like — so they live here with tests rather than inline in a composable.
 */
object Votes {

    data class Counts(val likes: Long = 0, val dislikes: Long = 0, val views: Long = 0) {
        val total: Long get() = (likes.coerceAtLeast(0) + dislikes.coerceAtLeast(0))
        val known: Boolean get() = total > 0

        /** Likes as a share of all votes, 0..1. Zero when nobody has voted. */
        val ratio: Double get() = if (total <= 0) 0.0 else likes.toDouble() / total
    }

    /**
     * `999`, `1.2K`, `12K`, `999K`, `1.2M`, `3.4B`.
     *
     * One decimal below ten thousand and below ten million, none above: at 12,431
     * the second decimal is noise, and `12.4K` is a lie about precision the data
     * does not have.
     */
    fun compact(n: Long): String {
        if (n <= 0) return "0"
        if (n < 1_000) return n.toString()
        val (value, suffix) = when {
            n < 1_000_000 -> n / 1_000.0 to "K"
            n < 1_000_000_000 -> n / 1_000_000.0 to "M"
            else -> n / 1_000_000_000.0 to "B"
        }
        return if (value < 10) trim(value) + suffix else value.toInt().toString() + suffix
    }

    /** One decimal, no trailing `.0`, and never a locale comma. */
    private fun trim(v: Double): String {
        val rounded = Math.round(v * 10.0) / 10.0
        return if (rounded == Math.floor(rounded)) rounded.toInt().toString()
        else String.format(java.util.Locale.US, "%.1f", rounded)
    }

    /** Whole percent, clamped. Rounds half up so 94.5 reads as 95. */
    fun percent(ratio: Double): Int {
        if (ratio.isNaN()) return 0
        return Math.round(ratio.coerceIn(0.0, 1.0) * 100.0).toInt()
    }

    /**
     * A word for the number. Thresholds are deliberately generous at the top:
     * YouTube's own like ratios sit in the high nineties on almost everything, so
     * "Loved" has to mean 95+, not 99+.
     */
    fun verdict(ratio: Double): String = when {
        ratio >= 0.95 -> "Loved"
        ratio >= 0.85 -> "Well liked"
        ratio >= 0.65 -> "Mixed"
        else -> "Divisive"
    }

    /** `12K likes · 96%` — the whole line, so every caller formats it the same way. */
    fun line(c: Counts): String {
        if (!c.known) return ""
        return "${compact(c.likes)} likes · ${percent(c.ratio)}%"
    }
}
