package com.ruttilat.studio.data

import android.content.Context
import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.ui.listening.ListeningAyahRange
import com.ruttilat.studio.ui.listening.ListeningDownloadStore
import com.ruttilat.studio.ui.listening.ListeningSource
import com.ruttilat.studio.ui.listening.ListeningSourceDirectory
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.ListeningVerseTiming
import com.ruttilat.studio.ui.listening.LocalListeningRecording
import com.ruttilat.studio.ui.listening.everyAyahOpeningFile
import com.ruttilat.studio.ui.listening.everyAyahPublishedTiming
import com.ruttilat.studio.ui.listening.httpsListeningUrl
import com.ruttilat.studio.ui.listening.parseListeningVerseTimings
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal sealed interface StudioSourceAudio {
    data class VerseFiles(val files: List<Uri>, val origins: List<Uri>, val timings: List<ListeningVerseTiming>,
        val openingFile: Uri? = null) : StudioSourceAudio
    data class ChapterFile(val recording: Uri, val origin: String, val timings: List<ListeningVerseTiming>,
        val revision: String = "", val fileSize: Long = 0L, val media: PublishedRecordingAsset? = null,
        val publishedDuration: Long = 0L) : StudioSourceAudio
}

private fun sourceDigest(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    .joinToString("") { "%02x".format(it) }

internal fun StudioSourceAudio.firstOrigin(): String = when (this) {
    is StudioSourceAudio.ChapterFile -> origin
    is StudioSourceAudio.VerseFiles -> origins.firstOrNull()?.toString().orEmpty()
}

internal fun StudioSourceAudio.proof(): String = when (this) {
    is StudioSourceAudio.ChapterFile -> revision
    is StudioSourceAudio.VerseFiles -> sourceDigest(origins.joinToString("\n") + "\n" + timings.joinToString("\n") + "\n" + openingFile)
}

internal data class PublisherChapterRecording(val origin: String, val revision: String, val bytes: Long,
    val timings: List<ListeningVerseTiming>, val durationMs: Long, val audioId: Long?)

/** The audio identity and all clocks must occur in the very same publisher response. */
internal fun confirmedChapterRecording(reader: Int, chapter: Int, wordCounts: Map<Int, Int>, audio: JSONObject): PublisherChapterRecording? {
    if (wordCounts.isEmpty() || audio.optInt("chapter_id") != chapter) return null
    if (!audio.isNull("reciter_id") && audio.optInt("reciter_id") != reader) return null
    val url = audio.optString("audio_url").takeIf { it.isNotBlank() }?.let { runCatching { resolveQuranAudioUrl(it) }.getOrNull() } ?: return null
    val rows = audio.optJSONArray("timestamps") ?: return null
    val selected = JSONArray()
    for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: return null
        val ref = row.optString("verse_key")
        val ayah = ref.substringAfter(':', "").toIntOrNull()
        if ((ref == "$chapter:0" && 1 in wordCounts) || (ayah in wordCounts.keys && ref == "$chapter:$ayah")) selected.put(row)
    }
    val clocks = parseListeningVerseTimings(chapter, selected, { row -> row.optString("verse_key").substringAfter(':').toIntOrNull() },
        "timestamp_from", "timestamp_to", includesWords = true)
    if (clocks.map { it.number } != wordCounts.keys.sorted()) return null
    val rowsByKey = (0 until selected.length()).associate { index ->
        val row = selected.getJSONObject(index)
        row.getString("verse_key") to row
    }
    if (clocks.any { timing ->
            val raw = rowsByKey.getValue("$chapter:${timing.number}").optJSONArray("segments")
            raw?.length() != timing.words.size || !completeWordClocks(wordCounts.getValue(timing.number), timing.words)
        }) return null
    if (clocks.zipWithNext().any { (a, b) -> a.words.last().startMs > b.words.first().startMs }) return null
    val bytes = audio.optLong("file_size", 0L)
    val revision = sourceDigest("$reader/$chapter/$url/${audio.opt("id")}/$bytes/${audio.opt("duration")}/$rows")
    return PublisherChapterRecording(url, revision, bytes, clocks, audio.optLong("duration", 0L),
        publishedInteger(audio.opt("id")))
}

/** Playback's segment arrays can exist for a recording whose public content release has no word timings. */
internal fun PublisherChapterRecording.forPlayback(reader: Int, chapter: Int, playback: JSONObject): PublisherChapterRecording? {
    if (playback.optInt("chapter_id") != chapter || !playback.isNull("reciter_id") && playback.optInt("reciter_id") != reader) return null
    if (audioId != null && !playback.isNull("id") && playback.optLong("id") != audioId) return null
    val playbackUrl = runCatching { resolveQuranAudioUrl(playback.getString("audio_url")) }.getOrNull()
    if (origin != playbackUrl) return null
    val duration = playback.optLong("duration").takeIf { it > 0 } ?: durationMs
    val size = bytes.takeIf { it > 0 } ?: playback.optLong("file_size")
    return copy(revision = sourceDigest("$revision\n$duration\n$size"), bytes = size, durationMs = duration)
}

internal class StudioSourceAudioResolver(context: Context) {
    private val application = context.applicationContext
    private val cache = PublicAssetCache.from(application)
    private val quran = QuranAudioRepository(application)
    private val directory = ListeningSourceDirectory.from(application)
    val sources: Map<String, ListeningSource> get() = directory.current()
    private val own = OwnContent.from(application)
    /** A publisher, or what the person kept for themself. */
    fun source(id: String): ListeningSource? = when (id) { OwnContent.SOURCE -> own.source; OwnSounds.SOURCE -> OwnSounds.from(application).source; else -> sources[id] }
    internal val pageStore by lazy { QuranPageAudioRepository(context.applicationContext) }
    private val downloaded = ListeningDownloadStore(context)

    suspend fun localChapter(reciter: Int, chapter: Int): LocalListeningRecording? =
        downloaded.findRecording(ListeningTrackId("quran.com", reciter.toString(), chapter.toString()))

    /** The recording and its clocks, only where the publisher recites the narration that was asked for. */
    suspend fun resolve(reciter: StudioReciter, chapter: Int, range: IntRange, wordCounts: Map<Int, Int>? = null,
        riwayah: Riwayah = Riwayah.HAFS): StudioSourceAudio {
        if (reciter.sourceId == OwnContent.SOURCE) return own.studioSound(reciter, chapter, range, wordCounts, riwayah)
        val provider = sources[reciter.sourceId] ?: throw ToldIOException(say(R.string.source_recitations_not_available_now))
        val track = ListeningTrackId(provider.id, reciter.editionId, chapter.toString())
        fun mismatch() = ToldIOException(say(R.string.recording_not_riwayah_so_not_joined, riwayah.label))
        val liveProof = wordCounts != null && cache.isOnline()
        if (provider.id == "quran.com" && wordCounts != null) {
            if (riwayah != Riwayah.HAFS) throw mismatch()
            val reader = reciter.editionId.toInt()
            val release = cache.publishedStudioTiming(reader, chapter)
            val words = withContext(Dispatchers.Default) { confirmedChapterRecording(reader, chapter, wordCounts, release) }
                ?: throw ToldIOException(missingStudioWords)
            val playback = quran.updatedChapterTiming("/chapter_recitations/$reader/$chapter?segments=true").getJSONObject("audio_file")
            val published = words.forPlayback(reader, chapter, playback) ?: throw ToldIOException(missingStudioWords)
            val media = cache.recordingAsset(published.origin)
            // The catalog's file_size can describe an earlier encoding of the same rendition.
            // A different CDN length needs its own HTTP validator and a matching decoded duration.
            val resized = media?.takeIf { published.bytes > 0 && it.bytes != published.bytes }
            if (resized != null && (published.durationMs <= 0 || resized.etag.isEmpty() && resized.modified.isEmpty())) throw ToldIOException(missingStudioWords)
            val local = if (liveProof) null else localChapter(reader, chapter)?.takeIf { it.origin == published.origin }?.parts?.singleOrNull()
            val revision = if (media == null) published.revision else sourceDigest(published.revision + "\n" + media)
            return StudioSourceAudio.ChapterFile(local ?: Uri.parse(media?.url ?: published.origin), published.origin, published.timings,
                revision, media?.bytes ?: published.bytes, media, published.durationMs.takeIf { resized != null } ?: 0L)
        }
        fun usableLocal(clocks: List<ListeningVerseTiming>): Boolean = clocks.isNotEmpty() &&
            (wordCounts == null || range.all { ayah -> clocks.firstOrNull { it.number == ayah }?.let {
                completeWordClocks(wordCounts[ayah] ?: 0, it.words)
            } == true })
        if (provider.id in setOf("everyayah.com", "alquran.cloud")) {
            if (provider.riwayah(track) != riwayah) throw mismatch()
            val verseTrack = track.copy(ayahs = ListeningAyahRange(range.first, range.last))
            val local = if (liveProof) null else downloaded.findRecording(verseTrack)?.takeIf { it.parts.size == range.count() }
            val verseFiles = local?.parts ?: provider.studioVerseFiles(verseTrack)
            if (verseFiles != null) {
                if (verseFiles.size != range.count()) throw ToldIOException(say(R.string.recordings_chosen_verses_incomplete_at_their))
                val origins = local?.partOrigins ?: verseFiles
                val timings = if (wordCounts != null) cache.everyAyahPublishedTiming(verseTrack, origins)
                    else local?.timings.orEmpty().takeIf(::usableLocal) ?: cache.everyAyahPublishedTiming(verseTrack, origins)
                if (wordCounts == null || usableLocal(timings)) {
                    val opening = local?.opening?.takeIf { it.publisherPrelude }?.uri ?: cache.everyAyahOpeningFile(verseTrack, origins.firstOrNull())
                    return StudioSourceAudio.VerseFiles(verseFiles, origins, timings, opening)
                }
            }
        }
        val local = if (liveProof) null else downloaded.findRecording(track)?.takeIf { it.parts.size == 1 && it.origin != null }
        val recording = local?.parts?.single() ?: provider.recording(track)
        val origin = local?.origin ?: provider.recordingOrigin(track, recording)
        if (origin == null || httpsListeningUrl(origin) == null) throw ToldIOException(say(R.string.source_address_failed))
        val retainedClocks = if (wordCounts != null) null else local?.takeUnless { it.early && cache.isOnline() }?.timings.orEmpty().takeIf(::usableLocal)
        // Words that were kept before they were moved to the voice are asked for again, and serve where there is nothing better.
        val early = if (wordCounts == null && local?.early == true && retainedClocks == null) local.timings.takeIf(::usableLocal) else null
        val complete = retainedClocks ?: try { provider.synchronizedVerses(track, origin).ifEmpty { early.orEmpty() } }
            catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { early ?: throw error }
        val clocks = complete.filter { it.number in range }
        if (clocks.map { it.number } != range.toList() || clocks.any { it.endMs == null }) {
            throw ToldIOException(say(R.string.recording_has_no_published_timing_all))
        }
        // Clocks kept on the device before narrations were recorded belong to Hafs: nothing else was joined to its text.
        val stated = clocks.mapNotNull { it.riwayah }.distinct().singleOrNull()
        if ((stated ?: if (retainedClocks != null) Riwayah.HAFS else provider.riwayah(track)) != riwayah) throw mismatch()
        if (local != null && retainedClocks == null) downloaded.retainVerseTiming(track, local, complete)
        val revision = if (wordCounts == null) "" else withContext(Dispatchers.Default) { sourceDigest(origin + "\n" + complete.joinToString("\n")) }
        return StudioSourceAudio.ChapterFile(recording, origin, clocks, revision)
    }
}
