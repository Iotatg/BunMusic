package app.bunmusic.data

import app.bunmusic.core.Votes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URL

/**
 * Return YouTube Dislike.
 *
 * The service exists because YouTube stopped publishing the dislike count, and it
 * answers with three numbers. We only ever show two of them (likes and the ratio),
 * but views come along for free and cost nothing to keep.
 *
 * Fail-soft by design: an unknown video is not an error, it is a video with no
 * votes to show, and the player simply omits the line.
 */
object VotesApi {

    private const val UA = "BunMusic/2.15 (Android; +https://github.com/Iotatg)"
    private const val BASE = "https://returnyoutubedislikeapi.com/votes?videoId="

    private val cache = object : LinkedHashMap<String, Votes.Counts>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Votes.Counts>?): Boolean =
            size > 80
    }

    fun cached(videoId: String): Votes.Counts? = synchronized(cache) { cache[videoId] }

    suspend fun forVideo(videoId: String): Votes.Counts? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        synchronized(cache) { cache[videoId] }?.let { return@withContext it }
        val body = runCatching { fetch(BASE + videoId) }.getOrNull() ?: return@withContext null
        val obj = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return@withContext null
        val likes = (obj["likes"] as? JsonPrimitive)?.longOrNull ?: 0L
        val dislikes = (obj["dislikes"] as? JsonPrimitive)?.longOrNull ?: 0L
        val views = (obj["viewCount"] as? JsonPrimitive)?.longOrNull ?: 0L
        if (likes <= 0 && dislikes <= 0) return@withContext null
        val counts = Votes.Counts(likes, dislikes, views)
        synchronized(cache) { cache[videoId] = counts }
        counts
    }

    fun clear() = synchronized(cache) { cache.clear() }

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
