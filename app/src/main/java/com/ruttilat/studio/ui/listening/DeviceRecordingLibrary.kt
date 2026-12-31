package com.ruttilat.studio.ui.listening

import androidx.annotation.StringRes
import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.DownloadedTelevisionCycle
import com.ruttilat.studio.data.ProjectSourceMode
import com.ruttilat.studio.data.QuranAudioRepository
import com.ruttilat.studio.data.QuranChapterReciter
import com.ruttilat.studio.data.QuranOfflineStore
import com.ruttilat.studio.data.QuranPageAudioRepository
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.StoredPageReference
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.presentation
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount
import com.ruttilat.studio.data.storedPageCoverage
import com.ruttilat.studio.data.numeral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class DeviceRecording(val track: ListeningTrack, val bytes: Long)
internal enum class DeviceRecordingOrigin(@StringRes private val labelId: Int) {
    PLAYER(R.string.player), STUDIO(R.string.studio), TELEVISION(R.string.quran_television), CHAPTER_PACK(R.string.surah_packages);

    val label: String get() = say(labelId)
}

internal data class DeviceRecordingList(
    val key: String, val name: String, val origin: DeviceRecordingOrigin,
    val items: List<DeviceRecording>, val partial: Boolean = false,
    /** The stored pages behind a studio or television group, so that they can be deleted. */
    val pages: List<StoredPageReference> = emptyList(),
)
internal data class DeviceRecordingLibrary(val lists: List<DeviceRecordingList>, val pages: List<StoredPageReference> = emptyList()) {
    val recordings = lists.flatMap { it.items }.distinctBy { it.track.id }
    val origins = buildMap {
        // Prefer the source that holds the audio over a playlist referencing a shared file.
        for (group in lists) for (item in group.items) put(item.track.id, group.origin)
    }
}

internal fun QuranChapterReciter.listeningIdentity(): ListeningReader = presentation().let {
    ListeningReader("quran.com", "Quran.com", id.toString(), it.name, it.detail, it.searchText)
}

/** Rebuild views over files already verified by their respective stores. A playlist never owns another owner's files. */
internal suspend fun deviceRecordingLibrary(
    context: Context, projects: List<StudioProject>, cycles: List<DownloadedTelevisionCycle>,
    chapters: Map<Int, String>, pages: QuranPageAudioRepository = QuranPageAudioRepository(context),
): DeviceRecordingLibrary = withContext(Dispatchers.IO) {
    val playlists = ListeningPlaylistStore(context).load()
    val store = ListeningDownloadStore(context)
    val downloaded = playlists.associate { it.id to store.inventory(it) }
    val refs = pages.retainedDevicePages()
    val offline = QuranOfflineStore(context)
    val packages = offline.packages().filter { it.kind == "audio" }.mapNotNull { item ->
        val reader = item.reciterId ?: return@mapNotNull null
        val chapter = item.surahId ?: return@mapNotNull null
        val file = offline.audioFile(reader, chapter) ?: return@mapNotNull null
        val track = ListeningTrack(ListeningTrackId("quran.com", reader.toString(), chapter.toString()),
            chapters[chapter] ?: MushafStructure.arabicSurahName(chapter),
            item.recordedReader ?: say(R.string.reciter_numbered, numeral(reader)), null, "Quran.com")
        DeviceRecording(track, file.length())
    }
    val nativeReaders = if (packages.isNotEmpty() || refs.any { it.sourceId == "quran.com" } ||
        playlists.any { p -> p.tracks.any { it.id.sourceId == "quran.com" } })
        QuranAudioRepository(context).cachedChapterReciters().map { it.listeningIdentity() } else emptyList()
    collectDeviceRecordingLists(playlists, downloaded, projects, cycles, refs, packages, chapters, nativeReaders)
}

internal fun collectDeviceRecordingLists(
    playlists: List<ListeningPlaylist>, downloaded: Map<String, Map<ListeningTrackId, Long>>,
    projects: List<StudioProject>, cycles: List<DownloadedTelevisionCycle>, pages: List<StoredPageReference>,
    chapterPacks: List<DeviceRecording>, chapters: Map<Int, String>, nativeReaders: List<ListeningReader>,
): DeviceRecordingLibrary {
    val groups = mutableListOf<DeviceRecordingList>()
    val byReader = nativeReaders.associateBy { it.key }
    val sourceNames = listeningProviders.associate { it.id to it.name }
    val saved = playlists.flatMap { it.tracks }.associateBy { it.id }
    val recordedBytes = downloaded.values.flatMap { it.entries }.associate { it.key to it.value }
    val usedProjectPages = mutableSetOf<String>()
    val usedCyclePages = mutableSetOf<String>()
    val byKey = pages.associateBy { it.key }

    fun recordings(refs: List<StoredPageReference>, label: String? = null): List<DeviceRecording> =
        storedPageCoverage(refs).map { part ->
            val id = part.trackId
            val chapter = id.chapterId.toInt()
            val track = saved[id] ?: ListeningTrack(id, chapters[chapter] ?: numeral(chapter),
                label?.takeIf(String::isNotBlank) ?: part.readerName ?: say(R.string.reciter_numbered, id.readerId.toIntOrNull()?.let(::numeral) ?: id.readerId),
                null, sourceNames[id.sourceId] ?: id.sourceId)
            DeviceRecording(track.withDownloadedReader(byReader["${id.sourceId}:${id.readerId}"]), part.bytes)
        }.sortedWith(compareBy({ it.track.id.chapterId.toInt() }, { it.track.id.ayahs?.first ?: 1 }))

    val covered = recordings(pages)
    val exact = (chapterPacks + covered).associateBy { it.track.id }
    for (playlist in playlists) {
        val available = playlist.tracks.distinctBy { it.id }.mapNotNull { track ->
            val id = track.id
            val size = recordedBytes[id] ?: exact[id]?.bytes ?: id.ayahs?.let { range ->
                covered.firstOrNull { part ->
                    val other = part.track.id
                    other.sourceId == id.sourceId && other.readerId == id.readerId && other.chapterId == id.chapterId &&
                        (other.ayahs == null || range.first >= other.ayahs.first && range.last <= other.ayahs.last)
                }?.bytes
            } ?: return@mapNotNull null
            DeviceRecording(track.withDownloadedReader(byReader["${id.sourceId}:${id.readerId}"]), size)
        }
        if (available.isNotEmpty()) groups += DeviceRecordingList("playlist:${playlist.id}", playlist.name,
            DeviceRecordingOrigin.PLAYER, available, available.size < playlist.tracks.distinctBy { it.id }.size)
    }
    for (project in projects.filter { it.sourceMode == ProjectSourceMode.QURAN_COM }) {
        val reader = project.studioReciter
        val keys = project.sourceAudioPages.mapTo(hashSetOf()) { it.key }
        val refs = pages.mapNotNull { page ->
            if (!page.projectOwned || page.sourceId != (reader?.sourceId ?: "quran.com") ||
                page.readerId != (reader?.editionId ?: project.reciterId.toString()) || page.chapter != project.surahId ||
                keys.isNotEmpty() && page.key !in keys) return@mapNotNull null
            val slice = maxOf(project.startAyah, page.range.first)..minOf(project.endAyah, page.range.last)
            if (slice.isEmpty()) return@mapNotNull null
            if (slice == page.range) usedProjectPages += page.key
            page.copy(range = slice)
        }
        val available = recordings(refs, reader?.name ?: project.reciterDisplayName)
        if (available.isNotEmpty()) {
            val count = available.sumOf { it.track.id.ayahs?.let { span -> span.last - span.first + 1 } ?: QuranStructure.ayahCount(project.surahId) }
            groups += DeviceRecordingList("project:${project.id}", project.title, DeviceRecordingOrigin.STUDIO,
                available, count < project.endAyah - project.startAyah + 1, refs)
        }
    }
    for (cycle in cycles) {
        val queue = cycle.configuration
        val reader = queue.studioReciter
        val refs = cycle.pages.mapNotNull { page ->
            val ref = page.audioKey?.let(byKey::get) ?: return@mapNotNull null
            if (!ref.pinned || ref.chapter != page.surahId || ref.range != page.startAyah..page.endAyah ||
                ref.sourceId != (reader?.sourceId ?: "quran.com") || ref.readerId != (reader?.editionId ?: queue.reciterId.toString()))
                return@mapNotNull null
            usedCyclePages += ref.key
            ref
        }
        val items = recordings(refs, reader?.name ?: cycle.reciterName)
        if (items.isEmpty()) continue
        val ordered = if (!queue.reverse) items else items.sortedByDescending { it.track.id.chapterId.toInt() }
        val expected = (queue.startChapter..queue.endChapter).sumOf(QuranStructure::ayahCount)
        val count = ordered.sumOf { it.track.id.ayahs?.let { span -> span.last - span.first + 1 } ?: QuranStructure.ayahCount(it.track.id.chapterId.toInt()) }
        val name = cycle.name.ifBlank { say(R.string.cycle, chapters[queue.startChapter] ?: numeral(queue.startChapter), cycle.reciterName) }
        groups += DeviceRecordingList("cycle:${cycle.id}", name, DeviceRecordingOrigin.TELEVISION, ordered, count < expected, refs)
    }

    fun groupEditions(items: List<DeviceRecording>, origin: DeviceRecordingOrigin, refs: List<StoredPageReference> = emptyList()) {
        items.groupBy { it.track.id.sourceId to it.track.id.readerId }.forEach { (edition, recordings) ->
            val entries = recordings.distinctBy { it.track.id }.sortedWith(compareBy({ it.track.id.chapterId.toIntOrNull() ?: Int.MAX_VALUE }, { it.track.id.ayahs?.first ?: 1 }))
            val first = entries.first().track
            groups += DeviceRecordingList("${origin.name}:${edition.first}:${edition.second}", first.voice + " · " + first.sourceName, origin, entries,
                pages = refs.filter { it.sourceId == edition.first && it.readerId == edition.second })
        }
    }
    groupEditions(chapterPacks.map { it.copy(track = it.track.withDownloadedReader(byReader["${it.track.id.sourceId}:${it.track.id.readerId}"])) }, DeviceRecordingOrigin.CHAPTER_PACK)
    val looseProject = pages.filter { it.projectOwned && it.key !in usedProjectPages }
    val looseTelevision = pages.filter { it.pinned && it.key !in usedCyclePages && !it.projectOwned }
    groupEditions(recordings(looseProject), DeviceRecordingOrigin.STUDIO, looseProject)
    groupEditions(recordings(looseTelevision), DeviceRecordingOrigin.TELEVISION, looseTelevision)
    return DeviceRecordingLibrary(groups, pages)
}

internal fun ListeningTrack.withDownloadedReader(reader: ListeningReader?): ListeningTrack {
    if (id.chapterId.chapterOrdinal() == null || reader == null || reader.sourceId != id.sourceId || reader.id != id.readerId || reader.name.isBlank()) return this
    return copy(readerName = reader.name, readerDetail = reader.detail, sourceName = reader.sourceName,
        portraitUrl = reader.portraitUrl ?: portraitUrl, personKey = reader.personKey)
}

internal fun downloadedRecordingCount(count: Int): String = sayCount(R.plurals.recordings_count, count)
