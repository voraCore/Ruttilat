package com.ruttilat.studio.data

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.studio.narration
import com.ruttilat.studio.studio.cutSound
import com.ruttilat.studio.studio.writeAudio
import com.ruttilat.studio.ui.listening.ListeningAyahRange
import com.ruttilat.studio.ui.listening.ListeningCatalog
import com.ruttilat.studio.ui.listening.ListeningSource
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.ListeningVerseTiming
import com.ruttilat.studio.ui.listening.LocalListeningRecording
import com.ruttilat.studio.ui.listening.listeningPersonKey
import com.ruttilat.studio.ui.listening.readVerseTiming
import com.ruttilat.studio.ui.listening.verseTimingText
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The parts of the app that can hold a recitation of the person's own. Each lists only what was put in it. */
enum class OwnPlace(internal val stored: String) { STUDIO("studio"), PLAYER("player"), TELEVISION("television") }

/**
 * A recitation a person kept with its times: one sound on the device, and where every verse and word is heard in it. [verses] run on the
 * clock of that sound. [hand] has the verses whose words were timed in parts, on the clock of the verse, as a project holds them.
 */
internal data class OwnRecitation(
    val id: String,
    /** Grows whenever the sound or its times are written again, so nothing made from the older ones is taken for the new. */
    val revision: Int,
    val title: String, val surahId: Int, val firstAyah: Int, val lastAyah: Int, val riwayah: Riwayah,
    val reader: String,
    /** Who published the recording, and its times where they were not given by hand. */
    val source: String,
    val durationMs: Long, val bytes: Long, val changedAt: Long,
    /** The project it was kept from. */
    val projectId: String,
    val places: Set<OwnPlace>,
    val verses: List<ListeningVerseTiming>,
    val hand: Map<Int, List<WordClock>> = emptyMap(),
    val timedByHand: Boolean = false,
    val meaning: Map<Int, MeaningTiming> = emptyMap(),
    val translationId: Int? = null,
    /** The recording it was timed on. The times are a file beside that recording and are never put on it unasked. */
    val origin: ListeningTrackId? = null,
) {
    /** What a list, a queue or a project calls it. The part after the dash is the revision, and is left out when it is looked for. */
    val editionId: String get() = "$id-$revision"
    val soundName: String get() = "sound-$revision.m4a"
    val whole: Boolean get() = firstAyah == 1 && lastAyah == QuranStructure.ayahCount(surahId, riwayah)
    val hasBasmalah: Boolean get() = firstAyah == 1 && riwayah.basmalahApart(surahId) && verses.first().recordingOpening?.hasBasmalah == true
    val timesWords: Boolean get() = verses.any { it.words.isNotEmpty() } || hand.isNotEmpty()

    fun track() = ListeningTrack(ListeningTrackId(OwnContent.SOURCE, editionId, surahId.toString(), if (whole) null else ListeningAyahRange(firstAyah, lastAyah)),
        MushafStructure.arabicSurahName(surahId), reader, null, say(R.string.own_content), personKey = listeningPersonKey(reader))

    /** The verses asked for with their times. The basmalah before a surah is the first verse of al-Fatihah, as other sources have it. */
    fun clocks(chapter: Int, range: IntRange): List<ListeningVerseTiming>? = when {
        chapter == surahId && range.first >= firstAyah && range.last <= lastAyah -> verses.filter { it.number in range }
        chapter == 1 && range == 1..1 && hasBasmalah -> verses.first().recordingOpening?.phrases()?.firstOrNull { it.isBasmalah }?.let {
            listOf(ListeningVerseTiming(1, it.startMs, it.endMs, words = it.words, riwayah = riwayah)) }
        else -> null
    }

    /** A new video over it. Its times come with it, and the way its translation was divided. */
    fun draft(defaults: StudioDefaults, asked: StudioProject? = null): StudioProject {
        val made = asked?.copy(surahId = surahId, startAyah = firstAyah, endAyah = lastAyah, riwayah = riwayah)
            ?: defaults.effective().applyTo(StudioProject(title = title.take(80), surahId = surahId, startAyah = firstAyah, endAyah = lastAyah, riwayah = riwayah, textEffects = TextEffects.fading))
        return made.copy(studioReciter = StudioReciter(OwnContent.SOURCE, editionId, reader), reciterDisplayName = reader, includeBasmalah = made.includeBasmalah && (hasBasmalah || firstAyah > 1 || !riwayah.basmalahApart(surahId)),
            requireWordTiming = false, handTiming = hand, meaningTiming = meaning,
            translationEnabled = made.translationEnabled || translationId != null, translationResourceId = translationId ?: made.translationResourceId)
    }

    fun toJson(): JSONObject = JSONObject().put("version", 1).put("id", id).put("revision", revision).put("title", title).put("surah", surahId).put("first", firstAyah).put("last", lastAyah)
        .put("riwayah", riwayah.storageValue).put("reader", reader).put("source", source).put("durationMs", durationMs).put("bytes", bytes).put("changedAt", changedAt).put("project", projectId)
        .put("places", JSONArray(places.map { it.stored })).put("times", verseTimingText(verses)).put("byHand", timedByHand)
        .apply {
            if (hand.isNotEmpty()) put("hand", StudioProjectCodec.encodeHandTiming(hand))
            if (meaning.isNotEmpty()) put("meaning", encodeMeaningTiming(meaning))
            translationId?.let { put("translation", it) }
            origin?.let { put("origin", trackJson(it)) }
        }

    companion object {
        fun read(json: JSONObject): OwnRecitation {
            require(json.getInt("version") == 1)
            val riwayah = requireNotNull(Riwayah.from(json.getString("riwayah")))
            val places = json.getJSONArray("places")
            return OwnRecitation(json.getString("id"), json.getInt("revision"), json.getString("title"), json.getInt("surah"), json.getInt("first"), json.getInt("last"), riwayah,
                json.getString("reader"), json.getString("source"), json.getLong("durationMs"), json.getLong("bytes"), json.getLong("changedAt"), json.optString("project"),
                OwnPlace.entries.filterTo(linkedSetOf()) { place -> (0 until places.length()).any { places.getString(it) == place.stored } },
                readVerseTiming(json.getString("times"), OwnContent.SOURCE), json.optJSONObject("hand")?.let(StudioProjectCodec::decodeHandTiming).orEmpty(), json.optBoolean("byHand"),
                json.optJSONObject("meaning")?.let(::decodeMeaningTiming).orEmpty(), if (json.has("translation")) json.getInt("translation") else null,
                json.optJSONObject("origin")?.let(::readTrack)).also {
                require(it.id.matches(OwnContent.ids) && it.revision > 0 && it.surahId in 1..114 && it.firstAyah >= 1 && it.lastAyah in it.firstAyah..QuranStructure.ayahCount(it.surahId, riwayah))
                require(it.verses.map(ListeningVerseTiming::number) == (it.firstAyah..it.lastAyah).toList() && it.verses.all { verse -> verse.endMs != null } && it.reader.length in 1..500)
            }
        }
    }
}

private fun List<TimedWord>.shared() = size > 1 && zipWithNext().any { (a, b) -> a.startMs == b.startMs && a.endMs == b.endMs }

/** What a project says of its recitation, on the clock of a sound that begins with its first page. Null while a part of it is missing. */
internal fun StudioProject.ownRecitation(id: String, revision: Int, title: String, places: Set<OwnPlace>, reader: String, source: String, durationMs: Long, bytes: Long, nowMs: Long): OwnRecitation? {
    val runs = withHandTiming(sourceWords, handTiming).groupBy { it.ayahNumber }
    if ((startAyah..endAyah).any { it !in runs } || durationMs <= 0) return null
    val hand = mutableMapOf<Int, List<WordClock>>()
    // A word may be said to end a moment after the last sample of the sound.
    fun clocks(ayah: Int, words: List<TimedWord>): List<QuranWordAudioTiming> {
        val base = words.first().startMs
        val timed = words.map { QuranWordAudioTiming(it.wordIndex, it.startMs, minOf(it.endMs, durationMs)) }
        val tokens = words.distinctBy { it.wordIndex }.sortedBy { it.wordIndex }.map { it.text }
        val complete = !words.shared() && completeWordClocks(tokens.size, timed)
        // Times that no publisher is trusted with, or that belong to several words together, are kept the way a project keeps them.
        if (words.distinctBy { it.startMs to it.endMs }.size > 1 && !(complete && independentWordClocks(tokens, timed))) hand[ayah] = words.map { WordClock(it.wordIndex, it.startMs - base, it.endMs - base) }
        return if (complete) timed else emptyList()
    }
    val page = sourceAudioPages.firstOrNull()
    val opening = if (startAyah != 1) null else {
        val first = runs.getValue(1).first().startMs
        val said = runs[0]?.let { words -> clocks(0, words) to words }
        val refuge = page?.takeIf { it.istiadhaEndMs > it.istiadhaStartMs && it.istiadhaEndMs <= (said?.second?.first()?.startMs ?: first) }
        RecitationOpening(first, hasBasmalah = if (said != null) true else false.takeIf { !includeBasmalah || first == 0L }, istiadhaStartMs = refuge?.istiadhaStartMs ?: 0, istiadhaEndMs = refuge?.istiadhaEndMs,
            basmalahWords = said?.first?.takeIf { it.size == 4 && it.last().endMs <= first && it.zipWithNext().all { (a, b) -> a.endMs <= b.startMs } }.orEmpty(),
            basmalahStartMs = said?.second?.first()?.startMs, basmalahEndMs = said?.second?.maxOf { it.endMs }?.coerceAtMost(first), hasIstiadha = if (refuge != null) true else null)
    }
    val verses = (startAyah..endAyah).map { ayah ->
        val words = runs.getValue(ayah)
        ListeningVerseTiming(ayah, words.first().startMs, minOf(words.maxOf { it.endMs }, durationMs), words = clocks(ayah, words), usesQuaTiming = usesQuaTiming, recordingOpening = opening.takeIf { ayah == 1 }, riwayah = riwayah)
    }
    if (verses.any { checkNotNull(it.endMs) <= it.startMs }) return null
    fun here(ayah: Int) = ayah in startAyah..endAyah || ayah == 0 && runs[0] != null
    val style = defaultVerseStyle()
    return OwnRecitation(id, revision, title, surahId, startAyah, endAyah, riwayah, reader, source, durationMs, bytes, nowMs, this.id, places,
        verses, hand, handTiming.keys.any(::here), meaningTiming.filterKeys(::here), style.translationResourceId.takeIf { style.translationEnabled })
}

/** The recitation made of [TimingWork.layers]: its sound begins [from] into the recording. Words timed in [before] stay with the verses whose places did not change. */
internal fun TimingWork.timedRecitation(id: String, revision: Int, title: String, before: OwnRecitation?, from: Long, durationMs: Long, bytes: Long, nowMs: Long): OwnRecitation {
    fun here(timeMs: Long, least: Long) = (timeMs - from).coerceIn(least, durationMs - 1 + least)
    val parts = layers.layers.groupBy { it.verse }.mapValues { (_, all) -> all.map { layer -> Triple(layer.words, here(checkNotNull(layer.startMs), 0), here(checkNotNull(layer.endMs), 1)) } }
    val hand = parts.filterValues { it.size > 1 || it[0].first != null }.mapValues { (_, all) -> val base = all[0].second
        all.flatMap { (words, start, end) -> checkNotNull(words).map { WordClock(it, start - base, end - base) } } }
    val said = parts[0]?.let { it.first().second to it.last().third }
    val verses = parts.filterKeys { it > 0 }.map { (ayah, all) ->
        val start = all.first().second
        val end = all.last().third
        val kept = before?.verses?.firstOrNull { it.number == ayah }?.takeIf { ayah !in hand && it.startMs == start && it.endMs == end }
        val opening = if (ayah != 1) null else kept?.recordingOpening?.takeIf { it.basmalahStartMs == said?.first && it.basmalahEndMs == said?.second && it.hasBasmalah == (said != null) }
            ?: RecitationOpening(start, hasBasmalah = said != null, basmalahStartMs = said?.first, basmalahEndMs = said?.second?.coerceAtMost(start))
        // Where every word has a layer of its own, whoever listens can follow them as well.
        val words = all.takeIf { it.all { part -> part.first?.let { words -> words.first == words.last } == true } }?.map { QuranWordAudioTiming(checkNotNull(it.first).first, it.second, it.third) }
            ?.takeIf { completeWordClocks(it.maxOf { word -> word.wordIndex }, it) }.orEmpty()
        kept?.copy(recordingOpening = opening) ?: ListeningVerseTiming(ayah, start, end, words = words, recordingOpening = opening, riwayah = riwayah)
    }
    val same = verses.filter { verse -> verse.number !in hand && before?.verses?.any { it.number == verse.number && it.startMs == verse.startMs && it.endMs == verse.endMs } == true }.mapTo(hashSetOf()) { it.number }
    if (before != null && 0 !in hand && 0 in before.hand && said != null && before.verses.first().recordingOpening?.let { it.basmalahStartMs == said.first && it.basmalahEndMs == said.second } == true) same += 0
    return OwnRecitation(id, revision, title, surahId, verses.first().number, verses.last().number, riwayah, reader, source, durationMs, bytes, nowMs, before?.projectId.orEmpty(),
        before?.places ?: OwnPlace.entries.toSet(), verses, before?.hand.orEmpty().filterKeys { it in same } + hand, timedByHand = true,
        meaning = before?.meaning.orEmpty().filterKeys { it in same }, translationId = before?.translationId, origin = before?.origin ?: recording.takeIf { it.sourceId != OwnContent.SOURCE })
}

/** A recitation of the person's own, opened again to move the places of its verses. A verse that was timed in parts comes back in the same parts. */
internal fun OwnRecitation.toTimeAnew(nowMs: Long): TimingWork {
    val said = verses.first().recordingOpening?.takeIf { hasBasmalah }
    val basmalah = said?.basmalahStartMs?.let { start -> said.basmalahEndMs?.let { listOf(0 to (start to it)) } }.orEmpty()
    val places = basmalah + verses.map { it.number to (it.startMs to checkNotNull(it.endMs)) }
    val layers = places.flatMapIndexed { index, (verse, place) ->
        val limit = places.getOrNull(index + 1)?.second?.first ?: durationMs
        val end = minOf(place.second, limit)
        val parts = hand[verse]?.parts().orEmpty()
        if (parts.size < 2 && (parts.isEmpty() || parts[0].first.first == parts[0].first.last)) listOf(TimingLayer(verse, null, place.first, end))
        else parts.mapIndexed { at, (words, start, until) -> TimingLayer(verse, words, place.first + start, minOf(place.first + until, parts.getOrNull(at + 1)?.let { place.first + it.second } ?: limit)) }
    }
    val joined = layers.mapIndexed { index, one -> one.copy(joined = layers.getOrNull(index + 1)?.startMs == one.endMs) }
    val all = TimingLayers(joined, durationMs, joins = joined.count { it.joined } * 2 > joined.size).let { if (it.valid) it else TimingLayers(places.mapIndexed { at, (verse, place) -> TimingLayer(verse, null, place.first, minOf(place.second, places.getOrNull(at + 1)?.second?.first ?: durationMs)) }, durationMs) }
    return TimingWork(UUID.randomUUID().toString().replace("-", "").take(16), ListeningTrackId(OwnContent.SOURCE, editionId, surahId.toString(), if (whole) null else ListeningAyahRange(firstAyah, lastAyah)), title, reader, source,
        surahId, firstAyah, lastAyah, riwayah, all, nowMs, corrects = id)
}
/** Words that share one time were timed together. Each run of them is one part of the verse, and words that are said one by one are not parts. */
internal fun List<WordClock>.parts(): List<Triple<IntRange, Long, Long>> {
    val runs = ArrayList<MutableList<WordClock>>()
    for (clock in this) if (runs.lastOrNull()?.last()?.let { it.startMs == clock.startMs && it.endMs == clock.endMs && clock.word == it.word + 1 } == true) runs.last() += clock else runs += mutableListOf(clock)
    return runs.map { Triple(it.first().word..it.last().word, it.first().startMs, it.first().endMs) }
}

/** Everything a person kept for themself, each in a folder with its sound. The folder is complete or it is not there. */
internal class OwnContent private constructor(context: Context) {
    private val context = context.applicationContext
    private val root = File(this.context.filesDir, "own-content")
    private val lock = Mutex()
    private val shown = MutableStateFlow<List<OwnRecitation>?>(null)
    /** Null until it was read once. The latest is first. */
    val items: StateFlow<List<OwnRecitation>?> = shown.asStateFlow()

    suspend fun all(): List<OwnRecitation> = shown.value ?: lock.withLock { shown.value ?: scan().also { shown.value = it } }

    private suspend fun scan(): List<OwnRecitation> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { folder ->
            // Something was being written, or taken away, when the app was closed.
            if (!folder.name.matches(ids)) { folder.deleteRecursively(); return@mapNotNull null }
            val item = runCatching { OwnRecitation.read(JSONObject(String(SafeFile.read(File(folder, CONTENT))))) }.getOrNull()?.takeIf { it.id == folder.name } ?: return@mapNotNull null
            folder.listFiles().orEmpty().filter { it.name.startsWith("sound-") && it.name != item.soundName }.forEach(File::delete)
            item.takeIf { File(folder, item.soundName).length() == item.bytes }
        }.sortedByDescending { it.changedAt }
    }

    suspend fun find(editionId: String): OwnRecitation? = editionId.substringBefore('-').let { id -> all().firstOrNull { it.id == id } }
    fun sound(item: OwnRecitation): Uri = Uri.fromFile(File(File(root, item.id), item.soundName))

    /** Keeps the sound of a project with its times. [replaces] is what was kept from it before, and stays as it is until the new one is whole. */
    @OptIn(UnstableApi::class)
    suspend fun keep(project: StudioProject, title: String, places: Set<OwnPlace>, reader: String, source: String, replaces: OwnRecitation? = null): OwnRecitation = withContext(Dispatchers.IO) {
        requireTold(project.includeRecitation && project.sourceAudioComplete && project.sourceAudioPages.isNotEmpty() && project.sourceWords.isNotEmpty() && places.isNotEmpty()) { say(R.string.project_not_ready) }
        all()
        val id = replaces?.id ?: UUID.randomUUID().toString().replace("-", "").take(16)
        val revision = (replaces?.revision ?: 0) + 1
        val work = File(root, ".new-${UUID.randomUUID()}")
        try {
            checkTold(work.mkdirs()) { say(R.string.device_save_failed) }
            val sound = File(work, "sound-$revision.m4a")
            // One page is kept as it is. Several are joined the way the film joins them.
            val single = project.sourceAudioPages.singleOrNull()?.let { Uri.parse(it.uri) }?.takeIf { it.scheme == "file" }?.path?.let(::File)
            if (single != null) single.copyTo(sound)
            else writeAudio(context, Composition.Builder(narration(project.sourceAudioPages, null)).build(), sound, say(R.string.device_save_failed))
            val length = project.sourceAudioPages.maxOf { it.startMs + it.durationMs }
            checkTold(soundLength(sound) + 500 >= length) { say(R.string.device_save_failed) }
            val item = project.ownRecitation(id, revision, title.trim().take(120), places, reader, source, length, sound.length(), System.currentTimeMillis()) ?: throw ToldIOException(say(R.string.project_not_ready))
            store(work, item)
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { throw if (error is Told) error else ToldIOException(say(R.string.device_save_failed), error) }
        finally { withContext(NonCancellable) { work.deleteRecursively() } }
    }

    /**
     * Makes a recitation of the verses a person timed on [sound]: the part they are in, taken out of it, and where each of them is heard there. One that
     * [TimingWork.corrects] another takes its place, or stands [beside] it as a file of its own.
     */
    suspend fun keepTimed(work: TimingWork, sound: File, title: String, beside: Boolean = false, onProgress: (Int) -> Unit = {}): OwnRecitation = withContext(Dispatchers.IO) {
        requireTold(work.layers.complete && work.layers.verses.last() >= 1) { say(R.string.project_not_ready) }
        val before = work.corrects?.let { id -> all().firstOrNull { it.id == id } }
        val replaces = before?.takeUnless { beside }
        val id = replaces?.id ?: UUID.randomUUID().toString().replace("-", "").take(16)
        val revision = (replaces?.revision ?: 0) + 1
        val layers = work.layers.layers
        // The sound of a recitation that is only timed anew stays whole.
        val from = if (before != null) 0 else (checkNotNull(layers.first().startMs) - BESIDE_MS).coerceAtLeast(0)
        val until = (checkNotNull(layers.last().endMs) + BESIDE_MS).coerceAtMost(work.layers.lengthMs)
        val folder = File(root, ".new-${UUID.randomUUID()}")
        try {
            checkTold(folder.mkdirs()) { say(R.string.device_save_failed) }
            requireTold(root.usableSpace > sound.length() / 4 + 4_000_000) { say(R.string.device_save_failed) }
            val kept = File(folder, "sound-$revision.m4a")
            val began = if (before != null) { sound.copyTo(kept); 0L } else cutSound(context, sound, from, until, kept, onProgress = onProgress)
            // What was heard while the verses were timed says how long the sound is. A file may say less than it holds.
            val length = maxOf(soundLength(kept), checkNotNull(layers.last().endMs) - began)
            store(folder, work.timedRecitation(id, revision, if (replaces != null) replaces.title else title.trim().take(120), before, began, length, kept.length(), System.currentTimeMillis()))
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { throw if (error is Told) error else ToldIOException(say(R.string.device_save_failed), error) }
        finally { withContext(NonCancellable) { folder.deleteRecursively() } }
    }

    /** The files of times that were made on one recording, the latest first. */
    suspend fun timesOf(track: ListeningTrackId): List<OwnRecitation> = all().filter { it.origin?.sourceId == track.sourceId && it.origin.readerId == track.readerId && it.origin.chapterId == track.chapterId }

    /** Puts what is ready in [work] in its place, at once and whole. */
    private suspend fun store(work: File, item: OwnRecitation): OwnRecitation = withContext(NonCancellable) { lock.withLock {
        val folder = File(root, item.id)
        if (folder.isDirectory) {
            checkTold(File(work, item.soundName).renameTo(File(folder, item.soundName))) { say(R.string.device_save_failed) }
            write(folder, item)
            folder.listFiles().orEmpty().filter { it.name.startsWith("sound-") && it.name != item.soundName }.forEach(File::delete)
        } else {
            write(work, item)
            checkTold(work.renameTo(folder)) { say(R.string.device_save_failed) }
        }
        shown.value = listOf(item) + shown.value.orEmpty().filterNot { it.id == item.id }
        item
    } }

    private fun write(folder: File, item: OwnRecitation) = SafeFile.write(File(folder, CONTENT), item.toJson().toString().toByteArray())

    /** Another name, or other sections. In no section at all it could not be found again, so that is a deletion and is asked for as one. */
    suspend fun change(id: String, title: String? = null, places: Set<OwnPlace>? = null) = withContext(Dispatchers.IO) {
        require(places == null || places.isNotEmpty())
        all()
        lock.withLock {
            val now = shown.value.orEmpty()
            val item = now.firstOrNull { it.id == id } ?: return@withLock
            val next = item.copy(title = title?.trim()?.take(120)?.ifBlank { null } ?: item.title, places = places ?: item.places)
            if (next == item) return@withLock
            write(File(root, id), next)
            shown.value = now.map { if (it.id == id) next else it }
        }
    }

    /** Takes it off the lists and holds its files, so that the deletion can be taken back until [Removed.forget]. */
    suspend fun remove(id: String): Removed? = withContext(Dispatchers.IO) {
        all()
        lock.withLock {
            val item = shown.value.orEmpty().firstOrNull { it.id == id } ?: return@withLock null
            val aside = File(root, ".gone-${UUID.randomUUID()}")
            checkTold(File(root, id).renameTo(aside)) { say(R.string.device_save_failed) }
            shown.value = shown.value.orEmpty().filterNot { it.id == id }
            Removed(item, aside)
        }
    }

    inner class Removed(val item: OwnRecitation, private val aside: File) {
        suspend fun takeBack() = withContext(Dispatchers.IO) { lock.withLock {
            if (aside.renameTo(File(root, item.id))) shown.value = (shown.value.orEmpty() + item).sortedByDescending { it.changedAt }
        } }
        suspend fun forget() = withContext(Dispatchers.IO) { aside.deleteRecursively(); Unit }
    }

    /** What the player opens: the sound with its times, and nothing to ask of a publisher. */
    suspend fun recording(track: ListeningTrackId): LocalListeningRecording? = find(track.readerId)?.takeIf { it.surahId.toString() == track.chapterId }?.let { item ->
        LocalListeningRecording(listOf(sound(item)), null, timings = item.verses)
    }

    /** What the studio and the television cut their pages from. */
    suspend fun studioSound(reciter: StudioReciter, chapter: Int, range: IntRange, wordCounts: Map<Int, Int>?, riwayah: Riwayah): StudioSourceAudio {
        val item = find(reciter.editionId) ?: throw ToldIOException(say(R.string.own_content_deleted))
        if (item.riwayah != riwayah) throw ToldIOException(say(R.string.recording_not_riwayah_so_not_joined, riwayah.label))
        val clocks = item.clocks(chapter, range) ?: throw ToldIOException(say(R.string.own_content_has_other_verses, MushafStructure.surahName(item.surahId), numeral(item.firstAyah), numeral(item.lastAyah)))
        if (wordCounts != null && clocks.any { !completeWordClocks(wordCounts[it.number] ?: 0, it.words) }) throw ToldIOException(missingStudioWords)
        return StudioSourceAudio.ChapterFile(sound(item), "$SOURCE/${item.editionId}", clocks, item.editionId)
    }

    /** The same as a source, for whoever only knows sources. It is in no list of publishers. */
    val source: ListeningSource = object : ListeningSource {
        override val id = SOURCE
        override val name get() = say(R.string.own_content)
        override val timedRiwayat = Riwayah.entries.toSet()
        override suspend fun catalog() = ListeningCatalog(emptyList(), emptyList())
        override suspend fun availableChapterIds(readerId: String) = setOfNotNull(find(readerId)?.surahId?.toString())
        override suspend fun recording(track: ListeningTrackId): Uri = find(track.readerId)?.let(::sound) ?: throw ToldIOException(say(R.string.own_content_deleted))
        override suspend fun recordingOrigin(track: ListeningTrackId, recording: Uri): String? = null
        override suspend fun riwayah(track: ListeningTrackId): Riwayah? = find(track.readerId)?.riwayah
        override suspend fun synchronizedVerses(track: ListeningTrackId, recordingUrl: String) = find(track.readerId)?.verses.orEmpty()
    }

    companion object {
        const val SOURCE = "own"
        private const val CONTENT = "content.json"
        /** What is kept of the sound before the first verse and after the last. */
        private const val BESIDE_MS = 450L
        val ids = Regex("[0-9a-f]{16}")
        private var shared: OwnContent? = null

        @Synchronized fun from(context: Context): OwnContent {
            val app = context.applicationContext
            return shared?.takeIf { it.context === app } ?: OwnContent(app).also { shared = it }
        }
    }
}
