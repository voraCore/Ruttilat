package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.InterfaceText
import java.util.Locale
import android.net.Uri
import android.util.LruCache
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.eachIn
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.studio.matches
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class QuranicAudioListeningSource(private val cache: PublicAssetCache) : ChapterMapListeningSource("quranicaudio.com", "QuranicAudio.com", cache) {
    override val publishesChapterIndex = true
    override suspend fun catalog(): ListeningCatalog = coroutineScope {
        val readersRequest = async { cache.catalog("https://quranicaudio.com/api/qaris", list = true) {
            JSONArray(it).objects().also { rows -> check(rows.isNotEmpty()) }
        } }
        val chaptersRequest = async {
            cache.catalog("https://quranicaudio.com/api/surahs", list = true) {
                JSONArray(it).objects().mapNotNull { row ->
                    val id = row.optInt("id").takeIf { it in 1..114 } ?: return@mapNotNull null
                    val name = row.getJSONObject("name")
                    ListeningChapter(id.toString(), name.getString("arabic"), name.getString("simple"), row.getInt("ayah"))
                }.also { rows -> check(rows.size == 114) }
            }
        }
        val readers = readersRequest.await().mapNotNull { row ->
            val readerId = row.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
            val latinName = row.text("name") ?: return@mapNotNull null
            val arabicName = row.text("arabic_name") ?: latinName
            val (latin, latinDetail) = splitRecordingName(latinName)
            val (arabic, arabicDetail) = splitRecordingName(arabicName)
            val name = arabic.substringBefore(" - ").trim()
            val detail = listOfNotNull(
                arabic.substringAfter(" - ", "").ifBlank { null } ?: arabicDetail ?: listeningStyle(latinDetail),
                when (row.optInt("section_id")) {
                    2 -> "تراويح الحرمين"
                    3 -> "روايات غير حفص"
                    4 -> "تلاوة مع ترجمة صوتية"
                    else -> null
                },
            ).distinct().joinToString(" · ").ifBlank { null }
            ListeningReader(id, this@QuranicAudioListeningSource.name, readerId.toString(), name, detail,
                "$latinName $arabicName $name ${detail.orEmpty()}", publishedNames = setOf(latin),
                riwayah = Riwayah.WARSH.takeIf { latinName.contains("warsh", ignoreCase = true) || "ورش" in arabicName })
        }
        ListeningCatalog(chaptersRequest.await(), readers)
    }

    override suspend fun chaptersForReader(readerId: String): Map<String, String> {
        urlsByReader[readerId]?.let { return it }
        require(readerId.toIntOrNull()?.let { it > 0 } == true)
        return cache.catalog("https://quranicaudio.com/quran/$readerId") { page ->
            audioFiles.eachIn(page).mapNotNull { found ->
                val chapter = found.groupValues[2].chapterOrdinal() ?: return@mapNotNull null
                val url = httpsListeningUrl(found.groupValues[1]) ?: return@mapNotNull null
                chapter.toString() to url
            }.toMap()
        }.also { urlsByReader[readerId] = it }
    }

    private companion object {
        val audioFiles = Regex("""(https://download\.quranicaudio\.com/quran/[^\s"'<>\\]+?/(\d{3})\.mp3)""")
    }
}

internal class AlQuranCloudListeningSource(private val cache: PublicAssetCache) : ChapterMapListeningSource("alquran.cloud", "AlQuran.cloud", cache) {
    private val ayahRecordings = LruCache<Pair<String, Int>, Map<Int, String>>(12)
    private val timedChapters = LruCache<String, Set<String>>(32)

    override suspend fun timedChapterIds(reader: ListeningReader): Set<String>? {
        if (reader.id !in cloudHafsEditions) return emptySet()
        timedChapters.get(reader.id)?.let { return it }
        // One publisher manifest covers the whole edition for a multi-chapter TV range.
        return cache.catalog("https://api.alquran.cloud/v1/quran/${reader.id}", 16 * 1024 * 1024) { raw ->
            val data = JSONObject(raw).getJSONObject("data")
            check(data.getJSONObject("edition").getString("identifier") == reader.id)
            data.getJSONArray("surahs").objects().mapNotNull { row ->
                val id = row.optInt("number").takeIf { it in 1..114 } ?: return@mapNotNull null
                val ayahs = row.getJSONArray("ayahs")
                id.toString().takeIf {
                    ayahs.length() == QuranStructure.ayahCount(id) && (0 until ayahs.length()).all { i ->
                        val verse = ayahs.getJSONObject(i)
                        verse.optInt("numberInSurah") == i + 1 && httpsListeningUrl(verse.optString("audio")) != null
                    }
                }
            }.toSet()
        }.also { timedChapters.put(reader.id, it) }
    }

    override suspend fun catalog(): ListeningCatalog = coroutineScope {
        val tree = async { cache.catalog("https://cdn.islamic.network/quran/info/by-surah/info.json", list = true) {
            JSONArray(it).apply { check(length() > 0) }
        } }
        val editions = async { cache.catalog("https://api.alquran.cloud/v1/edition/format/audio", list = true) {
            JSONObject(it).apply { getJSONArray("data") }
        } }
        val entries = withContext(Dispatchers.Default) { parseCloudSurahCatalog(tree.await(), editions.await()) }
        entries.forEach { (reader, urls) -> urlsByReader[reader.id] = urls }
        ListeningCatalog(emptyList(), entries.map { it.first } + parseCloudSpokenTranslations(editions.await(), entries.map { it.first.id }.toSet()))
    }

    override suspend fun randomExcerpt(readerId: String, chapterIds: Set<String>, random: Random): ListeningTrackId? {
        val chapterId = urlsByReader[readerId]?.keys?.filter(chapterIds::contains)?.randomOrNull(random) ?: return null
        val chapter = chapterId.toInt()
        val recordings = verseRecordings(readerId, chapter)
        val range = randomListeningAyahs(recordings.keys, QuranStructure.ayahCount(chapter), random) ?: return null
        return ListeningTrackId(id, readerId, chapterId, range)
    }

    override suspend fun recordingParts(track: ListeningTrackId): List<Uri> {
        require(track.sourceId == id)
        if (track.ayahs != null || !track.readerId.startsWith("ar.") && urlsByReader[track.readerId] == null) return studioVerseFiles(track)
        if (riwayah(track) != null) {
            try {
                return studioVerseFiles(track)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // A whole-chapter recording may still exist without its verse-by-verse edition.
            }
        }
        return listOf(recording(track))
    }

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? =
        Riwayah.HAFS.takeIf { track.sourceId == id && track.readerId in cloudHafsEditions }

    override suspend fun studioVerseFiles(track: ListeningTrackId): List<Uri> {
        val chapter = track.chapterId.chapterOrdinal() ?: throw ToldIOException(say(R.string.source_incomplete))
        val range = track.ayahs ?: ListeningAyahRange(1, QuranStructure.ayahCount(chapter))
        require(range.last <= QuranStructure.ayahCount(chapter))
        val recordings = verseRecordings(track.readerId, chapter)
        return (range.first..range.last).map { ayah ->
            Uri.parse(recordings[ayah] ?: throw ToldIOException(say(R.string.surah_not_at_source)))
        }
    }

    private suspend fun verseRecordings(readerId: String, chapter: Int): Map<Int, String> {
        require(readerId.matches(cloudEditionId))
        val key = readerId to chapter
        ayahRecordings.get(key)?.let { return it }
        return cache.catalog("https://api.alquran.cloud/v1/surah/$chapter/$readerId", 2 * 1024 * 1024) {
            parseCloudAyahRecordings(JSONObject(it), chapter, readerId).also { check(it.isNotEmpty()) }
        }.also { if (it.isNotEmpty()) ayahRecordings.put(key, it) }
    }
}

internal fun parseCloudAyahRecordings(response: JSONObject, chapter: Int, readerId: String): Map<Int, String> {
    val data = response.optJSONObject("data") ?: return emptyMap()
    if (data.optInt("number") != chapter || data.optJSONObject("edition")?.text("identifier") != readerId) return emptyMap()
    val ayahs = data.optJSONArray("ayahs") ?: return emptyMap()
    val count = QuranStructure.ayahCount(chapter)
    return ayahs.objects().mapNotNull { ayah ->
        val position = ayah.optInt("numberInSurah").takeIf { it in 1..count } ?: return@mapNotNull null
        val audio = ayah.text("audio")?.let(::httpsListeningUrl) ?: return@mapNotNull null
        position to audio
    }.toMap()
}

internal fun parseCloudSurahCatalog(tree: JSONArray, editionCatalog: JSONObject): List<Pair<ListeningReader, Map<String, String>>> {
    val editions = editionCatalog.getJSONArray("data").objects().mapNotNull { row ->
        val identifier = row.text("identifier") ?: return@mapNotNull null
        identifier to row
    }.toMap()
    val bitrates = tree.objects().firstOrNull { it.text("type") == "directory" }?.getJSONArray("contents")
        ?: throw ToldIOException(say(R.string.source_recitations_not_available_now))
    val chapterUrls = linkedMapOf<String, MutableMap<String, String>>()
    bitrates.objects().sortedByDescending { it.optInt("name") }.forEach { bitrateRow ->
        val bitrate = bitrateRow.optInt("name").takeIf { it in 16..320 } ?: return@forEach
        bitrateRow.optJSONArray("contents")?.objects().orEmpty().forEach editionLoop@{ editionDirectory ->
            val id = editionDirectory.text("name")?.takeIf { it in editions && it.matches(cloudEditionId) } ?: return@editionLoop
            val urls = chapterUrls.getOrPut(id) { linkedMapOf() }
            editionDirectory.optJSONArray("contents")?.objects().orEmpty().forEach fileLoop@{ file ->
                val filename = file.text("name")?.takeIf { it.endsWith(".mp3") } ?: return@fileLoop
                val chapter = filename.removeSuffix(".mp3").chapterOrdinal() ?: return@fileLoop
                urls.getOrPut(chapter.toString()) { "https://cdn.islamic.network/quran/audio-surah/$bitrate/$id/$filename" }
            }
        }
    }
    return chapterUrls.mapNotNull { (id, urls) ->
        if (urls.isEmpty()) return@mapNotNull null
        val edition = editions.getValue(id)
        val arabic = edition.text("name") ?: return@mapNotNull null
        val english = edition.text("englishName")
        val arabicParts = splitRecordingName(arabic)
        val spoken = edition.text("language").let { it != null && it != "ar" }
        val detail = arabicParts.second ?: spokenIn(edition.text("language")).takeIf { spoken }
        val name = arabicParts.first
        ListeningReader("alquran.cloud", "AlQuran.cloud", id, name, detail,
            "$arabic ${english.orEmpty()} $name ${detail.orEmpty()}", chapterIds = urls.keys,
            timing = ReaderTiming.AYAH.takeIf { id in cloudHafsEditions }, riwayah = Riwayah.HAFS.takeIf { id in cloudHafsEditions },
            publishedNames = setOfNotNull(english?.let { splitRecordingName(it).first }), translation = spoken) to urls
    }
}

/** «Spoken translation · French», with the language as it is called in the language of the app. */
internal fun spokenIn(language: String?): String = listOfNotNull(say(R.string.spoken_translation), language?.let { Locale.forLanguageTag(it).getDisplayLanguage(InterfaceText.language.locale) }?.ifBlank { null }).joinToString(" · ")

/** Translations that are read aloud verse by verse, and have no file for a whole surah. */
internal fun parseCloudSpokenTranslations(editionCatalog: JSONObject, whole: Set<String>): List<ListeningReader> = editionCatalog.getJSONArray("data").objects().mapNotNull { row ->
    val id = row.text("identifier")?.takeIf { it.matches(cloudEditionId) && it !in whole } ?: return@mapNotNull null
    val language = row.text("language")?.takeIf { it != "ar" } ?: return@mapNotNull null
    val name = row.text("englishName") ?: row.text("name") ?: return@mapNotNull null
    ListeningReader("alquran.cloud", "AlQuran.cloud", id, splitRecordingName(name).first, spokenIn(language), "$name ${row.text("name").orEmpty()} ${spokenIn(language)}",
        chapterIds = (1..114).map(Int::toString).toSet(), translation = true)
}

private val cloudEditionId = Regex("[a-z]{2}\\.[a-z0-9-]+")

// The audio catalog also contains translations and other readings whose numbering can differ.
// These are the individually identified Hafs editions of the verse recordings.
private val cloudHafsEditions = setOf(
    "ar.abdullahbasfar", "ar.abdurrahmaansudais", "ar.ahmedajamy", "ar.alafasy",
    "ar.aymanswoaid", "ar.hanirifai", "ar.hudhaify", "ar.husary", "ar.husarymujawwad",
    "ar.ibrahimakhbar", "ar.mahermuaiqly", "ar.muhammadayyoub", "ar.muhammadjibreel", "ar.shaatree",
)

private fun splitRecordingName(name: String): Pair<String, String?> {
    val labelledVariant = Regex("""^(.+?)\s*[\[(]([^\])]+)[\])]$""").matchEntire(name)
    if (labelledVariant != null) return labelledVariant.groupValues[1].trim() to labelledVariant.groupValues[2].trim()
    if (name.endsWith(" المرتل")) return name.removeSuffix(" المرتل") to "مرتل"
    return name to null
}

/** QUA publishes verified editions together with their original audio provenance. */
internal class QuaListeningSource(private val cache: PublicAssetCache, tvOnly: Boolean = false) : ChapterMapListeningSource(
    if (tvOnly) "tvquran.com" else "audio.qud.dev",
    if (tvOnly) "TVQuran.com" else "Quranic Universal Audio",
    cache,
) {
    override val timedRiwayat = Riwayah.entries.toSet()
    private val tvOnly = tvOnly
    private val narrations = ConcurrentHashMap<String, Riwayah>()

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? {
        if (urlsByReader[track.readerId] == null) catalog()
        return narrations[track.readerId]
    }

    override suspend fun catalog(): ListeningCatalog = withContext(Dispatchers.IO) {
        val entries = cache.catalog("${cache.quaRelease()}/catalog.json") {
            parseQuaCatalog(JSONObject(it), tvOnly).also { rows -> check(rows.isNotEmpty()) }
        }
        entries.forEach { (reader, urls) -> urlsByReader[reader.id] = urls; reader.riwayah?.let { narrations[reader.id] = it } }
        ListeningCatalog(emptyList(), entries.map { it.first })
    }
}

internal fun parseQuaCatalog(response: JSONObject, tvOnly: Boolean): List<Pair<ListeningReader, Map<String, String>>> =
    response.getJSONArray("recitations").objects().mapNotNull { edition ->
        if (edition.text("quality") != "verified" || edition.text("audio_category") != "by_surah") return@mapNotNull null
        val upstream = edition.text("channel")
        // Tarteel explicitly requires publishers to self-host production audio.
        if (upstream == "tarteel" || (tvOnly && upstream != "tvquran")) return@mapNotNull null
        val editionId = edition.text("slug") ?: return@mapNotNull null
        val english = edition.text("name_en")
        val name = edition.text("name_ar") ?: english ?: return@mapNotNull null
        val byChapter = edition.optJSONObject("audio")?.optJSONObject("chapter_urls") ?: return@mapNotNull null
        val urls = byChapter.keys().asSequence().mapNotNull { chapter ->
            val chapterNumber = chapter.chapterOrdinal() ?: return@mapNotNull null
            val url = byChapter.text(chapter)?.let(::httpsListeningUrl) ?: return@mapNotNull null
            val uri = URI(url)
            if (!uri.path.endsWith(".mp3", ignoreCase = true)) return@mapNotNull null
            if (tvOnly && !uri.host.endsWith(".tvquran.com")) return@mapNotNull null
            chapterNumber.toString() to url
        }.toMap()
        if (urls.isEmpty()) return@mapNotNull null
        val detail = listOfNotNull(listeningStyle(edition.text("riwayah")), listeningStyle(edition.text("style")),
            edition.text("variant_label")).joinToString(" · ").ifBlank { null }
        val sourceId = if (tvOnly) "tvquran.com" else "audio.qud.dev"
        val sourceName = if (tvOnly) "TVQuran.com" else "Quranic Universal Audio"
        val riwayah = quaRiwayah(edition.text("riwayah"))
        val coverage = edition.optJSONObject("coverage")
        val missing = coverage?.text("missing_verses")?.split(',')?.map(String::trim).orEmpty()
        val validMissing = missing.all { ref ->
            val chapter = ref.substringBefore(':').toIntOrNull() ?: return@all false
            ref.substringAfter(':', "").toIntOrNull()?.let { it in 1..QuranStructure.ayahCount(chapter, riwayah ?: Riwayah.HAFS) } == true
        }
        val expected = urls.keys.sumOf { QuranStructure.ayahCount(it.toInt(), riwayah ?: Riwayah.HAFS) }
        val complete = if (riwayah != null && validMissing && coverage?.optInt("ayahs") == expected - missing.size)
            urls.keys - missing.map { it.substringBefore(':') }.toSet() else null
        ListeningReader(sourceId, sourceName, editionId, name, detail,
            "$name ${english.orEmpty()} ${detail.orEmpty()}", chapterIds = urls.keys,
            timing = ReaderTiming.WORD.takeIf { riwayah != null }, timedChapterIds = complete, riwayah = riwayah, publishedNames = setOfNotNull(english),
            publisherPersonId = edition.text("reciter_id")?.let { PublishedPersonId("audio.qud.dev", it) }) to urls
    }
