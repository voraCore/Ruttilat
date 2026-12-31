package com.ruttilat.studio.ui.listening

import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.eachIn
import com.ruttilat.studio.data.publisherStatus
import com.ruttilat.studio.data.readPublisherBytes
import com.ruttilat.studio.data.repaired
import com.ruttilat.studio.data.samePublisher
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.withPublisherResponse
import java.net.URI
import kotlinx.coroutines.CancellationException

private val audioAddress = Regex("""(?:https?:)?//[^\s"'<>\\()]+?\.(?:mp3|m4a|ogg|opus)\b""", RegexOption.IGNORE_CASE)

/** The one recording a page names for a surah. Two different ones, or a number of another surah, settle nothing. */
internal fun recordingNamedOn(page: String, chapterId: String): String? = audioAddress.eachIn(page.replace("\\/", "/"))
    .mapNotNull { found -> httpsListeningUrl(found.value.replaceFirst(Regex("^http:", RegexOption.IGNORE_CASE), "https:")) }
    .filter { url -> runCatching { URI(url).path }.getOrNull()?.substringAfterLast('/')?.substringBeforeLast('.')?.toIntOrNull()?.toString() == chapterId }
    .distinct().take(2).toList().singleOrNull()

/** Opens the first bytes. A page in place of a recording is read once for the recording it names. */
internal suspend fun openRecording(url: String, chapterId: String): String = withPublisherResponse(url, readTimeoutMs = 9_000, configure = { setRequestProperty("Range", "bytes=0-262143") }) { connection, code ->
    if (code != 200 && code != 206) throw connection.publisherStatus(code)
    if (!connection.contentType.orEmpty().startsWith("text/")) {
        if (connection.inputStream.read(ByteArray(1_024)) <= 0) throw ToldIOException(say(R.string.file_from_source_not_valid_recitation))
        null
    } else recordingNamedOn(connection.readPublisherBytes(1024 * 1024).toString(Charsets.UTF_8), chapterId)?.takeIf { it != url && samePublisher(url, it) }
        ?: throw ToldIOException(say(R.string.file_from_source_not_valid_recitation))
}?.let { openRecording(it, chapterId) } ?: url

private val reading = Regex("""\S+ عن \S+""")
private val styles = listOf("مجود", "معلّم", "ترجمة")

/** The same person reading the same way. An unpublished reading is never passed off as a published one. */
internal fun sameRecitation(original: String?, other: String?): Boolean {
    val wanted = original?.let(reading::find)?.value
    val given = other?.let(reading::find)?.value
    if (wanted != null && given != wanted || wanted == null && given != null && given != "حفص عن عاصم") return false
    return styles.all { (it in original.orEmpty()) == (it in other.orEmpty()) }
}

internal class RepairedRecording(val track: ListeningTrack, val parts: List<Uri>, val replaced: Boolean)

/**
 * A recording that stopped opening: first the publisher is asked again for its present address, then the same reader's
 * same recitation is looked for with the other publishers. Null when neither opens.
 */
internal suspend fun repairRecording(track: ListeningTrack, sources: Map<String, ListeningSource>, readers: List<ListeningReader>, cache: PublicAssetCache): RepairedRecording? {
    suspend fun opened(source: ListeningSource, id: ListeningTrackId): List<Uri>? = try {
        val parts = source.recordingParts(id)
        val first = parts.first().toString()
        val works = if (!first.startsWith("http")) first else cache.repaired(first) { openRecording(it, id.chapterId) }
        when {
            works == first -> parts
            parts.size == 1 -> listOf(Uri.parse(works))
            else -> null
        }
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }

    sources[track.id.sourceId]?.let { source ->
        cache.refreshPublishers()
        source.forget(track.id.readerId)
        opened(source, track.id)?.let { return RepairedRecording(track, it, replaced = false) }
    }
    val person = track.personKey ?: return null
    val others = readers.filter { it.personKey == person && it.sourceId != track.id.sourceId && !it.isArchive && it.sourceId in sources }
    var tried = 0
    for (reader in others) {
        val source = sources.getValue(reader.sourceId)
        val editions = try { if (reader.needsEditions) source.editions(reader) else listOf(reader) }
            catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { continue }
        for (edition in editions.filter { sameRecitation(track.readerDetail, it.detail) }.take(2)) {
            if (tried++ >= 5) return null
            val recorded = try { edition.chapterIds ?: source.availableChapterIds(edition.id) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { continue }
            if (track.id.chapterId !in recorded) continue
            val id = ListeningTrackId(edition.sourceId, edition.id, track.id.chapterId)
            val parts = opened(source, id) ?: continue
            return RepairedRecording(track.copy(id = id, readerDetail = edition.detail, sourceName = edition.sourceName), parts, replaced = true)
        }
    }
    return null
}
