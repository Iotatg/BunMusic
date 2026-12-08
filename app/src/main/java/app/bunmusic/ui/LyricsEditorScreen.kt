package app.bunmusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bunmusic.core.G
import app.bunmusic.core.Glyph
import app.bunmusic.core.Ink
import app.bunmusic.core.Lrc
import app.bunmusic.core.SoraFamily
import app.bunmusic.data.LocalLyrics
import app.bunmusic.data.LyricsApi
import app.bunmusic.data.Store
import app.bunmusic.player.Playback

/**
 * Write the lyrics yourself.
 *
 * Two kinds of sheet arrive here: plain text for a song nobody has timed, and
 * LRC for one where the listener wants the lines to move. Both are the same text
 * box — [Lrc.validate] decides which one it is, and the player picks synced or
 * plain from whether stamps are present.
 *
 * The stamp button is the reason this is a screen rather than a dialog: building
 * an LRC by hand means typing `[03:07.42]` while the song plays, and nobody can
 * do that. Tap it on the beat, type the line, repeat.
 */
@Composable
fun LyricsEditorScreen(trackId: String, onBack: () -> Unit) {
    val track = remember(trackId) { Store.track(trackId) }
    var text by remember(trackId) { mutableStateOf(LocalLyrics.get(trackId).orEmpty()) }
    var error by remember(trackId) { mutableStateOf<String?>(null) }
    var note by remember(trackId) { mutableStateOf<String?>(null) }
    val state by Playback.state.collectAsState()

    // Prefill from the provider once, and only when nothing has been typed:
    // reopening an edited sheet must never overwrite it with the API's version.
    LaunchedEffect(trackId) {
        if (text.isBlank() && track != null) {
            val found = runCatching { LyricsApi.forTrack(track) }.getOrNull()
            if (found != null && !found.isEmpty) {
                text = if (found.synced) Lrc.format(found.lines) else found.plain.orEmpty()
            }
        }
    }

    fun shiftBy(deltaMs: Long) {
        val lines = Lrc.parse(text)
        if (lines.isEmpty()) {
            error = "Nothing to shift — add a timestamp first"
            note = null
            return
        }
        text = Lrc.format(Lrc.shift(lines, deltaMs))
        error = null
        note = "Shifted every line by ${if (deltaMs > 0) "+" else ""}${deltaMs / 1000f}s"
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        item { BackBar("Lyrics", onBack) }

        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Display("Lyrics", 30)
                Spacer(Modifier.height(4.dp))
                Text(
                    track?.let { "${it.title} · ${it.artist}" } ?: "This track is no longer in the library",
                    color = Ink.Muted, fontSize = 12.sp, fontFamily = SoraFamily,
                    maxLines = 2,
                )
            }
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                        note = null
                    },
                    minLines = 12,
                    maxLines = 24,
                    placeholder = {
                        Text(
                            "[00:12.40] First line\n[00:18.10] Second line\n\n" +
                                "No timestamps? Plain text works too.",
                            color = Ink.Faint, fontSize = 12.sp, fontFamily = SoraFamily,
                        )
                    },
                    textStyle = TextStyle(
                        color = Ink.Text,
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                        fontFamily = SoraFamily,
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Ink.Lime,
                        unfocusedBorderColor = Ink.Line,
                        cursorColor = Ink.Lime,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Stamp ${Lrc.stamp(state.positionMs)}", leading = G.Clock) {
                        val line = Lrc.stamp(state.positionMs)
                        text = if (text.isBlank()) "$line " else text.trimEnd() + "\n$line "
                        error = null
                        note = null
                    }
                    Chip("−0.2s") { shiftBy(-200) }
                    Chip("+0.2s") { shiftBy(200) }
                }

                Spacer(Modifier.height(6.dp))

                Text(
                    "The stamp button inserts the playhead's position as a new line. " +
                        "Shift moves every timestamp together when the whole sheet runs early or late.",
                    color = Ink.Faint, fontSize = 11.sp, fontFamily = SoraFamily, lineHeight = 16.sp,
                )

                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = Ink.Rose, fontSize = 12.sp, fontFamily = SoraFamily)
                }
                note?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = Ink.Mint, fontSize = 12.sp, fontFamily = SoraFamily)
                }

                Spacer(Modifier.height(16.dp))

                ActionButton(
                    label = if (LocalLyrics.has(trackId)) "Save changes" else "Save lyrics",
                    glyph = G.Check,
                    filled = true,
                ) {
                    val problem = Lrc.validate(text)
                    if (problem != null) {
                        error = problem
                        note = null
                    } else {
                        LocalLyrics.put(trackId, text)
                        LyricsApi.forget(trackId)
                        error = null
                        note = "Saved. The player uses this sheet from now on."
                    }
                }

                if (LocalLyrics.has(trackId)) {
                    Spacer(Modifier.height(8.dp))
                    ActionButton(label = "Delete my lyrics", glyph = G.Trash, filled = false) {
                        LocalLyrics.remove(trackId)
                        LyricsApi.forget(trackId)
                        text = ""
                        error = null
                        note = "Deleted. The player falls back to the providers."
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(label: String, glyph: G, filled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (filled) Ink.Lime else Ink.Card)
            .clickable { onClick() }
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(glyph, if (filled) Ink.OnAccent else Ink.Muted, 15.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            color = if (filled) Ink.OnAccent else Ink.Text,
            fontSize = 13.sp,
            fontFamily = SoraFamily,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
