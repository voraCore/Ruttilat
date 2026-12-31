package com.ruttilat.studio.data.mushaf

import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.Removed
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.QuranTranslationRepository
import com.ruttilat.studio.data.QuranTranslationResource
import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAsset
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.SafeFile
import com.ruttilat.studio.data.askingAgain
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.repaired
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.data.translationPlainText
import com.ruttilat.studio.studio.ActiveTransfers
import com.ruttilat.studio.studio.Transfer
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Published Arabic explanation of one verse, cached with the other public source responses. */
class VerseCommentary(context: Context) {
    private val cache = PublicAssetCache.from(context.applicationContext)

    /** Written for the count of Hafs. A Warsh verse gets the explanation of every Hafs verse whose words it holds. */
    suspend fun muyassar(ref: AyahRef, riwayah: Riwayah): String = VerseMap.convert(ref, riwayah, Riwayah.HAFS).map { muyassar(AyahRef(ref.surah, it)) }.joinToString("\n\n")

    private suspend fun muyassar(ref: AyahRef): String = cache.repaired("${QuranRepository.API_BASE}/tafsirs/$MUYASSAR/by_ayah/${ref.key}") { address -> cache.get(address,
        PublicAsset.SOURCE_JSON, 512 * 1024, accept = "application/json", refreshable = false) { bytes ->
        val tafsir = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONObject("tafsir")
        checkTold(tafsir.getInt("resource_id") == MUYASSAR && tafsir.getJSONObject("verses").has(ref.key)) { say(R.string.source_sent_commentary_another_verse) }
        translationPlainText(tafsir.getString("text")).trim().also { check(it.isNotEmpty()) }
    } }

    private companion object { const val MUYASSAR = 16 }
}

/**
 * The meaning of a verse in the reader's own language, as its translator published it. Arabic readers have the tafsir instead.
 * Like the tafsir it is written for the count of Hafs.
 */
class VerseMeaning(context: Context) {
    private val context = context.applicationContext
    private val cache = PublicAssetCache.from(context.applicationContext)

    suspend fun translators(): List<QuranTranslationResource> = QuranTranslationRepository(context).resources()

    /** The best known translation of the language where the publisher still has it, and otherwise the first it lists. */
    fun usual(translators: List<QuranTranslationResource>, language: AppLanguage): QuranTranslationResource? {
        val own = translators.filter { it.language.equals(PUBLISHED_LANGUAGES[language], true) }
        return own.firstOrNull { it.id == USUAL[language] } ?: own.firstOrNull()
    }

    suspend fun of(ref: AyahRef, riwayah: Riwayah, translator: Int): String =
        VerseMap.convert(ref, riwayah, Riwayah.HAFS).map { of(AyahRef(ref.surah, it), translator) }.joinToString("\n\n")

    private suspend fun of(ref: AyahRef, translator: Int): String = cache.repaired("${QuranRepository.API_BASE}/quran/translations/$translator?verse_key=${ref.key}&fields=verse_key") { address ->
        cache.get(address, PublicAsset.SOURCE_JSON, 512 * 1024, accept = "application/json", refreshable = false) { bytes ->
            val row = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONArray("translations").getJSONObject(0)
            checkTold(row.getInt("resource_id") == translator && row.getString("verse_key") == ref.key) { say(R.string.source_incomplete) }
            translationPlainText(row.getString("text")).trim().also { check(it.isNotEmpty()) }
        }
    }

    private companion object {
        val PUBLISHED_LANGUAGES = mapOf(AppLanguage.ENGLISH to "english", AppLanguage.FRENCH to "french", AppLanguage.SPANISH to "spanish", AppLanguage.RUSSIAN to "russian")
        val USUAL = mapOf(AppLanguage.ENGLISH to 20, AppLanguage.FRENCH to 31, AppLanguage.SPANISH to 83, AppLanguage.RUSSIAN to 45)
    }
}

data class VerseMatch(val ref: AyahRef, val text: String)

/** Whole-Mushaf text search. The publisher's plain spelling is fetched once, then searched on the device. */
class MushafSearch(context: Context) {
    private val context = context.applicationContext
    private val cache = PublicAssetCache.from(context.applicationContext)
    /** Beside the pages, where the system does not empty it as it does a cache. */
    private val kept = File(context.applicationContext.filesDir, "mushaf-v1/verses-imlaei.json")
    @Volatile private var index: List<Triple<AyahRef, String, String>>? = null
    @Volatile private var warsh: List<Pair<AyahRef, String>>? = null

    suspend fun find(query: String, riwayah: Riwayah, limit: Int = 60): List<VerseMatch> {
        val term = normalizeVerse(query)
        if (term.length < 2) return emptyList()
        if (riwayah == Riwayah.WARSH) return findInWarsh(term, limit)
        val rows = index ?: load().also { index = it }
        return withContext(Dispatchers.Default) {
            rows.asSequence().filter { it.third.contains(term) }.take(limit).map { VerseMatch(it.first, it.second) }.toList()
        }
    }

    /**
     * The Mushaf writes words the reader spells otherwise, so the everyday spelling of Hafs is searched too and its verses are led to
     * their place in Warsh. What is shown is always Warsh. Without a connection its own text is still searched.
     */
    private suspend fun findInWarsh(term: String, limit: Int): List<VerseMatch> {
        val verses = warsh ?: withContext(Dispatchers.Default) { WarshMushaf.from(context).verses().toList() }.also { warsh = it }
        val spelled = index ?: try { load().also { index = it } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        return withContext(Dispatchers.Default) {
            val led = spelled.orEmpty().filter { it.third.contains(term) }.flatMapTo(hashSetOf()) { (ref) -> VerseMap.toWarsh(ref).map { AyahRef(ref.surah, it) } }
            verses.asSequence().filter { (ref, text) -> ref in led || warshSpellings(text).any { term in it } }.take(limit).map { VerseMatch(it.first, it.second) }.toList()
        }
    }

    /** Keeps the search text on the device, so finding a verse needs no connection either. */
    suspend fun prepare() { if (index == null) index = load() }

    suspend fun storedBytes(): Long = withContext(Dispatchers.IO) { kept.length() }

    internal suspend fun setAside(): Removed? = withContext(Dispatchers.IO) { index = null; Removed.take(context, listOf(kept)) }

    private suspend fun load(): List<Triple<AyahRef, String, String>> = withContext(Dispatchers.IO) {
        kept.takeIf { it.length() in 1..MAX_TEXT_BYTES }?.let { file -> runCatching { read(file.readBytes()) }.getOrNull() }?.let { return@withContext it }
        cache.repaired("${QuranRepository.API_BASE}/quran/verses/imlaei") { address -> cache.get(address,
            PublicAsset.SOURCE_JSON, MAX_TEXT_BYTES, accept = "application/json", refreshable = false) { bytes ->
            read(bytes).also { runCatching { kept.parentFile?.mkdirs(); SafeFile.write(kept, bytes) } }
        } }
    }

    private fun read(bytes: ByteArray): List<Triple<AyahRef, String, String>> {
        val verses = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONArray("verses")
        checkTold(verses.length() == 6236) { say(R.string.text_search_arrived_incomplete_from_source) }
        return (0 until verses.length()).map { at ->
            val row = verses.getJSONObject(at)
            val text = row.getString("text_imlaei")
            Triple(checkNotNull(AyahRef.parse(row.getString("verse_key"))), text, normalizeVerse(text))
        }
    }

    companion object {
        private const val MAX_TEXT_BYTES = 8 * 1024 * 1024

        /** The printed word with its small alif left out, and with it written in full. */
        internal fun warshSpellings(text: String): List<String> = listOf(text, text.replace('\u0670', 'ا')).map { form ->
            normalizeVerse(buildString(form.length) {
                for (char in form) when (char) {
                    in '\u0870'..'\u0879' -> append('ا')
                    '\u06D2', '\u06D1' -> append('ي')
                    '\u0887', '\u0888', '\u08C9', '\u200F', '\u06E5', '\u06E6', in '\u08C8'..'\u08FF', '\u06DE' -> Unit
                    else -> append(char)
                }
            }).replace("اا", "ا")
        }

        /** Only search keys are folded. Displayed verses keep the publisher's text. */
        internal fun normalizeVerse(value: String): String = buildString(value.length) {
            for (char in value.trim()) when (char) {
                in '\u0610'..'\u061A', in '\u064B'..'\u065F', '\u0670', in '\u06D6'..'\u06ED', '\u0640' -> Unit
                'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                'ى' -> append('ي')
                'ؤ' -> append('و')
                'ئ' -> append('ي')
                'ة' -> append('ه')
                ' ', '\u00a0' -> if (isNotEmpty() && last() != ' ') append(' ')
                else -> append(char)
            }
        }
    }
}

data class MushafDownloadState(val edition: MushafEdition? = null, val running: Boolean = false, val stored: Int = 0,
    val bytes: Long = 0, val error: String? = null) {
    val pages: Int get() = edition?.structure?.pages ?: MushafStructure.PAGES
    val complete: Boolean get() = stored == pages
    val fraction: Float get() = stored.toFloat() / pages
}

/** The whole Mushaf on the device, with the text its search reads. Completed pages stay usable whenever it stops. */
class MushafDownload(private val pages: MushafPages, private val search: MushafSearch, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(MushafDownloadState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    init {
        scope.launch { state.collect { now -> ActiveTransfers.set("mushaf", if (now.running) Transfer(say(R.string.pages, now.edition?.label ?: say(R.string.mushaf)), now.stored, now.pages, ::pause) else null) } }
    }

    fun refresh(edition: MushafEdition) {
        if (state.value.running) return
        scope.launch {
            val stored = pages.storedPages(edition)
            val bytes = pages.storedBytes(edition)
            val before = state.value
            if (!before.running) mutableState.value = MushafDownloadState(edition, false, stored, bytes,
                before.error.takeIf { before.edition == edition && stored < edition.structure.pages })
        }
    }

    fun start(edition: MushafEdition) {
        if (job?.isActive == true) return
        mutableState.value = MushafDownloadState(edition, true, state.value.takeIf { it.edition == edition }?.stored ?: 0)
        job = scope.launch(Dispatchers.IO) {
            var failure: String? = null
            try {
                val missing = (1..edition.structure.pages).filterNot { pages.isStored(edition, it) }
                val done = AtomicInteger(edition.structure.pages - missing.size)
                mutableState.value = MushafDownloadState(edition, true, done.get())
                val next = AtomicInteger(0)
                coroutineScope {
                    List(4) { launch {
                        while (true) {
                            val page = missing.getOrNull(next.getAndIncrement()) ?: break
                            askingAgain(listOf(1_000L, 4_000L, 10_000L, 20_000L)) { pages.store(edition, page) }
                            mutableState.value = MushafDownloadState(edition, true, done.incrementAndGet())
                        }
                    } }.joinAll()
                }
                askingAgain(listOf(1_000L, 4_000L, 10_000L)) { search.prepare() }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                failure = error.told() ?: say(R.string.download_mushaf_stopped_check_connection_then)
            } finally {
                // Also after a pause, when nothing here may wait any more.
                val stored = pages.countStored(edition)
                mutableState.value = MushafDownloadState(edition, false, stored, 0, failure)
                if (failure == null && stored == edition.structure.pages) Notices.tell(say(R.string.mushaf_downloaded, edition.label))
            }
            refresh(edition)
        }
    }

    fun pause() { job?.cancel() }

    fun remove(edition: MushafEdition) {
        val running = job
        scope.launch {
            running?.cancel()
            running?.join()
            val aside = try { listOfNotNull(pages.setAside(edition), if (MushafEdition.of(Riwayah.HAFS).all { pages.storedPages(it) == 0 }) search.setAside() else null) }
                catch (error: ToldIOException) { mutableState.value = mutableState.value.copy(error = error.message); return@launch }
            refresh(edition)
            if (aside.isNotEmpty()) Notices.offer(say(R.string.mushaf_pages_deleted), undo = {
                withContext(Dispatchers.IO) { aside.forEach(Removed::putBack) }
                refresh(edition)
            }, forget = { withContext(Dispatchers.IO) { aside.forEach(Removed::forget) } })
        }
    }
}
