package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.DisplayFont
import com.ruttilat.studio.design.Lattice
import com.ruttilat.studio.design.palette

/** The people of a playlist, most present first. Their faces are its cover. */
internal data class PlaylistVoice(val key: String, val name: String, val portraitUrl: String?, val count: Int)

private fun ListeningTrack.voiceKey(): String = personKey?.takeIf(String::isNotBlank) ?: listeningPersonKey(readerName).ifBlank { "${id.sourceId}:${id.readerId}" }

internal fun ListeningPlaylist.voices(portrait: (ListeningTrack) -> String?): List<PlaylistVoice> =
    tracks.groupBy { it.voiceKey() }.map { (key, recordings) ->
        val editions = recordings.distinctBy { Triple(it.id.sourceId, it.id.readerId, it.portraitUrl) }
        PlaylistVoice(key, recordings.first().voice, editions.firstNotNullOfOrNull(portrait), recordings.size)
    }.sortedByDescending { it.count }

internal fun List<PlaylistVoice>.credits(): String = take(2).joinToString(say(R.string.list_separator)) { it.name } + if (size > 2) say(R.string.and_more, com.ruttilat.studio.data.numeral(size - 2)) else ""

private val coverTones = listOf(Color(0xFF1C5B4B), Color(0xFF24566B), Color(0xFF7A5520), Color(0xFF4C5A2B), Color(0xFF5C3F33), Color(0xFF2E4A78))

/** A portrait where a publisher has one, and otherwise the first letter of the family name on one of the identity's quiet tones. */
@Composable
internal fun VoiceTile(name: String, portraitUrl: String?, key: String, modifier: Modifier = Modifier) {
    val image = rememberPublishedImage(portraitUrl)
    if (image != null) { Image(image, null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter); return }
    val tone = coverTones[Math.floorMod(key.hashCode(), coverTones.size)]
    val letter = remember(name) { name.split(' ').lastOrNull { it.isNotBlank() }?.removePrefix("ال")?.firstOrNull()?.toString() ?: "ق" }
    BoxWithConstraints(modifier.background(Brush.linearGradient(listOf(lerp(tone, Color.White, .1f), lerp(tone, Color.Black, .28f)))), contentAlignment = Alignment.Center) {
        val size = with(LocalDensity.current) { (minOf(maxWidth, maxHeight) * .46f).toSp() }
        Text(letter, style = MaterialTheme.typography.headlineLarge.copy(fontFamily = DisplayFont, fontSize = size, lineHeight = size * 1.5f), color = Color(0xFFF6EBD2))
    }
}

/** One face fills the cover; two share it; from three on they form a mosaic. */
@Composable
internal fun PlaylistCover(playlist: ListeningPlaylist, model: ListeningViewModel, modifier: Modifier = Modifier) {
    val voices = remember(playlist.tracks, model.catalog) { playlist.voices(model::portraitFor) }
    Box(modifier.clip(MaterialTheme.shapes.medium).background(palette.hero).testTag("listening-playlist-art-${playlist.id}"), contentAlignment = Alignment.Center) {
        val gap = Arrangement.spacedBy(1.5.dp)
        when (voices.size) {
            0 -> {
                Lattice(Modifier.matchParentSize(), moving = false)
                Icon(Icons.Outlined.LibraryMusic, null, Modifier.size(34.dp), tint = palette.heroGold)
            }
            1 -> VoiceTile(voices[0].name, voices[0].portraitUrl, voices[0].key, Modifier.fillMaxSize())
            2 -> Row(Modifier.fillMaxSize(), gap) { voices.forEach { VoiceTile(it.name, it.portraitUrl, it.key, Modifier.weight(1f).fillMaxHeight()) } }
            3 -> Row(Modifier.fillMaxSize(), gap) {
                VoiceTile(voices[0].name, voices[0].portraitUrl, voices[0].key, Modifier.weight(1.25f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), gap) { voices.drop(1).forEach { VoiceTile(it.name, it.portraitUrl, it.key, Modifier.weight(1f).fillMaxWidth()) } }
            }
            else -> Column(Modifier.fillMaxSize(), gap) {
                voices.take(4).chunked(2).forEach { pair -> Row(Modifier.weight(1f).fillMaxWidth(), gap) { pair.forEach { VoiceTile(it.name, it.portraitUrl, it.key, Modifier.weight(1f).fillMaxHeight()) } } }
            }
        }
    }
}
