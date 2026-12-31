package com.ruttilat.studio.ui.listening

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.QuranPageAudioRepository
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.OpeningPhrase
import com.ruttilat.studio.data.RecitationOpening
import com.ruttilat.studio.data.SafeFile
import com.ruttilat.studio.data.StudioReciter
import com.ruttilat.studio.data.StudioSourceAudio
import com.ruttilat.studio.data.StudioSourceAudioResolver
import com.ruttilat.studio.data.basmalahReplacement
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import java.io.File
import org.json.JSONObject

internal fun ListeningTrackId.startsAtFirstAyah() = chapterId.chapterOrdinal() != null && (ayahs?.first ?: 1) == 1
internal fun ListeningTrackId.startsWithOpening() = startsAtFirstAyah() && chapterId.chapterOrdinal() !in setOf(1, 9)

internal fun firstRecitedWordStart(timing: ListeningVerseTiming?): Long? {
    if (timing?.number != 1 || timing.mediaItemIndex != 0) return null
    val first = timing.words.minWithOrNull(compareBy({ it.startMs }, { it.wordIndex }))
    return first?.startMs?.takeIf { first.wordIndex == 1 && it >= 0 && first.endMs > it }
        ?: timing.recordingOpening?.firstWordMs ?: timing.openingBoundaryMs
}

internal class UnverifiedOpening(message: String) : ToldIOException(message)
internal val missingOpeningBoundary get() = say(R.string.publisher_does_not_say_where_basmalah)

internal data class ListeningOpening(val uri: Uri, val start: Long, val end: Long?, val bodyStart: Long, val text: String,
    val original: Boolean = false, val leadMs: Long = 0, val source: RecitationOpening? = null,
    val publisherPrelude: Boolean = false) {
    val itemCount get() = when { original -> 0; leadMs > 0 -> 2; else -> 1 }

    fun caption(position: Long): String? = if (original || position < leadMs) source?.caption(position) ?: text.takeIf { original && it.isNotBlank() }
        else text.takeIf(String::isNotBlank)

    /** The same phrases as [caption] with their times. A basmalah from another file of the edition goes on until [until], where that file ends. */
    fun phrases(until: Long): List<OpeningPhrase> = source?.phrases().orEmpty().filter { original || it.endMs <= leadMs } +
        listOfNotNull(text.takeIf { it.isNotBlank() && (!original || source == null) }?.let { said ->
            val from = if (original) 0L else leadMs
            val end = if (original) bodyStart else until
            OpeningPhrase(said, from, end).takeIf { end > from }
        })

    fun items(firstBody: MediaItem, id: String): List<MediaItem> = buildList {
        if (leadMs > 0) {
            val clip = firstBody.clippingConfiguration
            add(firstBody.buildUpon().setClippingConfiguration(clip.buildUpon()
                .setEndPositionMs(clip.startPositionMs + leadMs).build()).build())
        }
        add(MediaItem.Builder().setMediaId(id).setUri(uri)
        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start)
            .setEndPositionMs(end ?: C.TIME_END_OF_SOURCE).build()).build())
    }

    fun itemAt(position: Long) = if (leadMs > 0 && position >= leadMs) 1 to (position - leadMs) else 0 to position

    fun body(items: List<MediaItem>): List<MediaItem> {
        val first = items.first()
        val clipping = first.clippingConfiguration
        val newStart = clipping.startPositionMs + bodyStart
        if (newStart < clipping.startPositionMs || clipping.endPositionMs != C.TIME_END_OF_SOURCE && newStart >= clipping.endPositionMs)
            throw UnverifiedOpening(missingOpeningBoundary)
        val adjusted = first.buildUpon().setClippingConfiguration(clipping.buildUpon().setStartPositionMs(newStart).build()).build()
        return listOf(adjusted) + items.drop(1)
    }

    fun save(folder: File, fromBody: Boolean = false) {
        val bytes = File(folder, if (fromBody) "0.audio" else "opening.audio").length()
        require(bytes > 0)
        val json = JSONObject().put("version", 3).put("start", start).put("end", end ?: JSONObject.NULL)
            .put("body", bodyStart).put("text", text).put("original", original).put("lead", leadMs).put("source", source?.toJson())
            .put("fromBody", fromBody).put("bytes", bytes).put("publisherPrelude", publisherPrelude).toString()
        SafeFile.write(File(folder, "opening.json"), json.toByteArray(Charsets.UTF_8))
    }

    companion object {
        fun read(folder: File, sourceId: String? = null): ListeningOpening? = runCatching {
            val metadata = File(folder, "opening.json"); if (metadata.length() !in 1..16_384) return null
            val json = JSONObject(metadata.readText())
            // Version 2 could clip the refuge using Quran.com's website-only clocks. Other
            // publishers' version 2 plans still refer to their own labelled recordings.
            val version = json.optInt("version")
            if (version != 3 && !(version == 2 && sourceId != null && sourceId != "quran.com")) return null
            val file = File(folder, if (json.optBoolean("fromBody")) "0.audio" else "opening.audio")
            if (!file.isFile || file.length() != json.getLong("bytes") || file.length() < 1) return null
            ListeningOpening(Uri.fromFile(file), json.getLong("start"), if (json.isNull("end")) null else json.getLong("end"),
                json.getLong("body"), json.getString("text"), json.optBoolean("original"), json.optLong("lead"),
                RecitationOpening.read(json.optJSONObject("source")), json.optBoolean("publisherPrelude")).also {
                require(it.start >= 0 && it.bodyStart >= 0 && it.leadMs in 0..it.bodyStart && (it.end == null || it.end > it.start))
                require(if (it.publisherPrelude) !it.original && it.start == 0L && it.end == null && it.bodyStart == 0L && it.text.isEmpty()
                    else it.original || it.text.isNotBlank())
            }
        }.getOrNull()
    }
}

/** The opening is the same publisher edition's Hafs 1:1. A whole-file ayah item has its own clock. */
internal class ListeningOpeningResolver(context: Context, private val pages: QuranPageAudioRepository, private val quran: QuranRepository) {
    private val resolver by lazy { StudioSourceAudioResolver(context.applicationContext) }
    private val assets = PublicAssetCache.from(context.applicationContext)

    suspend fun publisherPrelude(track: ListeningTrackId, firstOrigin: Uri?): ListeningOpening? =
        assets.everyAyahOpeningFile(track, firstOrigin)?.let { ListeningOpening(it, 0, null, 0, "", publisherPrelude = true) }

    suspend fun opening(track: ListeningTrackId, bodyStart: Long, bodyUri: Uri, first: ListeningVerseTiming?,
        clipStart: Long = 0L, savedBasmalah: suspend () -> ListeningOpening? = { null }): ListeningOpening {
        val info = first?.recordingOpening
        // An unclassified span can contain isti'adhah, basmalah or both. Play it intact on its own clock.
        val insertion = info.basmalahReplacement(bodyStart)
        // In Warsh the first verse of al-Fatihah is not the basmalah, so there is nothing to borrow from it.
        if (!track.startsWithOpening() || insertion == null || info?.hasBasmalah == true || first?.riwayah == Riwayah.WARSH) {
            return ListeningOpening(bodyUri, clipStart, clipStart + bodyStart, bodyStart,
                first?.embeddedOpeningText.orEmpty().takeIf { info == null }.orEmpty(), original = true, source = info)
        }
        val cut = insertion.last
        val lead = insertion.first
        savedBasmalah()?.takeIf { !it.original && !it.publisherPrelude }?.let { return it.copy(bodyStart = cut, leadMs = lead, source = info) }
        val prefix = track.copy(chapterId = "1", ayahs = ListeningAyahRange(1, 1))
        val page = pages.listeningRecording(prefix)?.parts?.singleOrNull()
        if (page != null) {
            val verse = page.verses.single()
            val start = firstRecitedWordStart(verse.timing)
            if (start != null && page.startMs + start < page.endMs)
                return ListeningOpening(page.uri, page.startMs + start, page.endMs, cut, verse.text, leadMs = lead, source = info)
        }
        val audio = resolver.resolve(StudioReciter(track.sourceId, track.readerId, track.readerId), 1, 1..1)
        quran.ensureChapter(1)
        val text = quran.verse(1,1).text
        val basmalah = when (audio) {
            is StudioSourceAudio.VerseFiles -> {
                val timing = audio.timings.singleOrNull()
                val start = if (timing?.recordingOpening?.separateVerseFile == true) 0 else firstRecitedWordStart(timing) ?: throw UnverifiedOpening(missingOpeningBoundary)
                ListeningOpening(audio.files.single(), start, null, cut, text)
            }
            is StudioSourceAudio.ChapterFile -> {
                val verse = audio.timings.single()
                val start = firstRecitedWordStart(verse) ?: verse.startMs.takeIf { it > 0 } ?: throw UnverifiedOpening(missingOpeningBoundary)
                val end = verse.endMs ?: throw UnverifiedOpening(say(R.string.publisher_does_not_say_where_basmalah))
                if (end <= start) throw UnverifiedOpening(say(R.string.publisher_does_not_say_where_basmalah))
                ListeningOpening(audio.recording, start, end, cut, text)
            }
        }
        return basmalah.copy(leadMs = lead, source = info)
    }
}

