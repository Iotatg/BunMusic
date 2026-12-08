package app.bunmusic.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Lyrics the listener typed themselves.
 *
 * Kept in their own preferences file, not in [Prefs]: a lyric sheet is kilobytes
 * of text per song, and every `Prefs.update` rewrites the whole settings blob.
 * Putting lyrics there would make toggling a switch copy a megabyte of LRC.
 *
 * The raw LRC is stored, not the parsed lines, because the editor has to reopen
 * with exactly what was typed — including a line the parser would drop. Parsing
 * happens on read, in [app.bunmusic.data.LyricsApi].
 */
object LocalLyrics {

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.getSharedPreferences("bunmusic_lyrics", Context.MODE_PRIVATE)
    }

    private fun ready(): Boolean = ::sp.isInitialized

    fun get(trackId: String): String? {
        if (!ready() || trackId.isBlank()) return null
        return sp.getString(trackId, null)?.takeIf { it.isNotBlank() }
    }

    fun has(trackId: String): Boolean = get(trackId) != null

    fun put(trackId: String, raw: String) {
        if (!ready() || trackId.isBlank()) return
        sp.edit().putString(trackId, raw.trim()).apply()
    }

    fun remove(trackId: String) {
        if (!ready() || trackId.isBlank()) return
        sp.edit().remove(trackId).apply()
    }

    fun count(): Int = if (!ready()) 0 else sp.all.count { it.value is String && (it.value as String).isNotBlank() }

    /** For backup: every hand-written sheet, keyed by track id. */
    fun all(): Map<String, String> {
        if (!ready()) return emptyMap()
        return sp.all.mapNotNull { (k, v) ->
            val text = v as? String ?: return@mapNotNull null
            if (text.isBlank()) null else k to text
        }.toMap()
    }

    fun restore(incoming: Map<String, String>) {
        if (!ready() || incoming.isEmpty()) return
        val edit = sp.edit()
        for ((k, v) in incoming) if (k.isNotBlank() && v.isNotBlank()) edit.putString(k, v)
        edit.apply()
    }
}
