package app.bunmusic.data

import app.bunmusic.core.Sponsor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * SponsorBlock client.
 *
 * One exact query per video (`?videoID=`), not the hashed-prefix endpoint: the
 * prefix query deliberately returns segments for *every* video that shares the
 * hash prefix, which is efficient for a bulk client and wrong for a player that
 * is about to seek. A 404 means "nobody has submitted anything", which is a
 * normal answer, not a failure.
 *
 * Everything here fails soft. A skip list is a convenience; a track that will not
 * play because a lookup timed out is not acceptable.
 */
object SponsorBlock {

    private const val UA = "BunMusic/2.15 (Android; +https://github.com/Iotatg)"
    private const val BASE = "https://sponsor.ajay.app/api/skipSegments"

    private val cache = object : LinkedHashMap<String, List<Sponsor.Segment>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Sponsor.Segment>>?): Boolean =
            size > 64
    }

    fun cached(videoId: String): List<Sponsor.Segment>? = synchronized(cache) { cache[videoId] }

    /**
     * Fetch and cache the skip list for [videoId], already filtered by the
     * categories the listener enabled — the ticker never has to think about
     * categories at all.
     */
    suspend fun segments(videoId: String, categories: Set<String>): List<Sponsor.Segment> =
        withContext(Dispatchers.IO) {
            if (videoId.isBlank() || categories.isEmpty()) return@withContext emptyList()
            synchronized(cache) { cache[videoId] }?.let { return@withContext it }

            val url = buildString {
                append(BASE)
                append("?videoID=").append(videoId)
                append("&categories=").append(encodeCategories(categories))
                append("&actionTypes=").append(encodeActions())
            }
            val body = runCatching { fetch(url) }.getOrNull() ?: return@withContext emptyList()
            val selected = Sponsor.select(Sponsor.parse(body), categories)
            synchronized(cache) { cache[videoId] = selected }
            selected
        }

    fun clear() = synchronized(cache) { cache.clear() }

    /** `["sponsor","selfpromo"]`, percent-encoded — the API does not accept bare commas. */
    internal fun encodeCategories(categories: Set<String>): String =
        "%5B" + categories.joinToString(",") { "%22$it%22" } + "%5D"

    /** Only `skip` actions; `poi` and `chapter` are markers, not things to jump over. */
    internal fun encodeActions(): String = "%5B%22skip%22%5D"

    private fun fetch(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "application/json")
        return try {
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
