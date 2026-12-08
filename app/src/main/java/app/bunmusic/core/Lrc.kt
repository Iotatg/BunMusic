package app.bunmusic.core

import app.bunmusic.data.LyricLine

/**
 * LRC, in both directions.
 *
 * The player has always been able to *read* LRC ([app.bunmusic.data.LyricsApi]);
 * writing it back is what makes "add your own lyrics" possible. The two directions
 * have to agree, so they live together: a round trip through [parse] and [format]
 * must return the same timings, and that is a test rather than a hope.
 *
 * Only the timestamped subset is handled. Metadata tags (`[ar:…]`, `[offset:…]`)
 * are recognised and skipped on read, never written: an `[offset:]` tag that the
 * app also applies as a setting would shift the lyrics twice.
 */
object Lrc {

    /** `[m:ss]`, `[mm:ss.xx]`, `[mm:ss.xxx]`, and the `:`/`.` separator variants. */
    private val STAMP = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

    fun parse(raw: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (line in raw.lines()) {
            val stamps = STAMP.findAll(line).toList()
            if (stamps.isEmpty()) continue
            val text = line.substring(stamps.last().range.last + 1).trim()
            if (text.isEmpty()) continue
            for (m in stamps) {
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val frac = fracMs(m.groupValues[3])
                out.add(LyricLine(min * 60_000 + sec * 1_000 + frac, text))
            }
        }
        return out.sortedBy { it.atMs }
    }

    /** `12` → 120 ms, `5` → 500 ms, `123` → 123 ms: LRC fractions are decimal, not binary. */
    private fun fracMs(raw: String): Long {
        if (raw.isEmpty()) return 0L
        return when (raw.length) {
            1 -> raw.toLong() * 100
            2 -> raw.toLong() * 10
            else -> raw.take(3).toLong()
        }
    }

    fun format(lines: List<LyricLine>): String =
        lines.sortedBy { it.atMs }
            .joinToString("\n") { "${stamp(it.atMs)} ${it.text.trim()}" }

    /** `[03:07.42]` — centiseconds, because that is what every LRC file in the wild uses. */
    fun stamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val totalSec = safe / 1_000
        val min = totalSec / 60
        val sec = totalSec % 60
        val cs = (safe % 1_000) / 10
        return "[%02d:%02d.%02d]".format(min, sec, cs)
    }

    /** Move every line by [deltaMs], clamping at zero and keeping the order. */
    fun shift(lines: List<LyricLine>, deltaMs: Long): List<LyricLine> =
        lines.map { it.copy(atMs = (it.atMs + deltaMs).coerceAtLeast(0L)) }.sortedBy { it.atMs }

    /**
     * Why this text cannot be saved, or null when it can.
     *
     * Deliberately strict about *one* thing: a file with timestamps that go
     * backwards would highlight the wrong line for the rest of the song, and the
     * listener would blame the app. Plain text with no stamps is allowed — it is
     * a legitimate way to add lyrics to a track nobody has timed.
     */
    fun validate(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return "Nothing to save"
        val hasStamp = STAMP.containsMatchIn(text)
        if (!hasStamp) return null

        // Order is checked on the *raw* text, not on parse()'s output: parse sorts,
        // so a sheet with two lines swapped would look perfectly ordered after
        // sorting and the mistake would only show up as a line that highlights at
        // the wrong time.
        var last = -1L
        var lineNo = 0
        for (line in text.lines()) {
            lineNo++
            val m = STAMP.find(line) ?: continue
            val at = toMs(m)
            if (at < last) return "Line $lineNo starts before the line above it"
            last = at
        }

        val lines = parse(text)
        if (lines.isEmpty()) return "Timestamps found but no lines after them"
        if (lines.first().atMs > 60 * 60_000L) return "The first line starts after an hour"
        return null
    }

    private fun toMs(m: MatchResult): Long {
        val min = m.groupValues[1].toLongOrNull() ?: 0L
        val sec = m.groupValues[2].toLongOrNull() ?: 0L
        return min * 60_000 + sec * 1_000 + fracMs(m.groupValues[3])
    }

    /** True when the text carries at least one timestamp — decides synced vs plain. */
    fun isSynced(raw: String): Boolean = STAMP.containsMatchIn(raw)
}
