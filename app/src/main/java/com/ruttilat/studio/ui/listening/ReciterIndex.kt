package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import androidx.annotation.StringRes
import com.ruttilat.studio.R
import com.ruttilat.studio.data.ReciterNameSearch
import com.ruttilat.studio.data.ReciterQuery
import com.ruttilat.studio.data.SourceOrder
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.searchKey
import com.ruttilat.studio.data.withoutArticle

/** Ways to narrow the directory. Each one is read from what publishers wrote about their editions. */
internal enum class ReciterFacet(@StringRes private val labelId: Int, private vararg val signs: String) {
    WORDS(R.string.word_by_word),
    MUJAWWAD(R.string.mujawwad, "مجود", "mujawwad", "mujawad"),
    MUALLIM(R.string.muallim, "معلم", "muallim", "mualim"),
    WARSH(R.string.warsh, "ورش", "warsh"),
    QALUN(R.string.qalun, "قالون", "qalun", "qaloon", "qalon"),
    READINGS(R.string.other_readings, "الدوري", "السوسي", "شعبه", "البزي", "قنبل", "ابن ذكوان", "هشام عن", "خلف عن", "خلاد", "رويس", "ابن جماز", "ابن وردان", "الكسائي", "روح عن", "اسحاق عن", "ادريس عن",
        "duri", "doori", "susi", "soosi", "shubah", "bazzi", "qunbul", "khalaf an");

    val label: String get() = say(labelId)

    fun describes(edition: ListeningReader, text: String): Boolean =
        if (this == WORDS) edition.timing == ReaderTiming.WORD else signs.any { it in text }
}

/** One person, however many publishers and editions carry the voice. */
internal class ReciterEntry(val person: ListeningPerson) {
    val key: String get() = person.key
    val name: String = person.voice
    val sources: Int = person.readers.distinctBy { it.sourceId }.size
    val facets: Set<ReciterFacet>
    val letter: String
    /** Written in other letters than the interface. These names follow the rest. */
    internal val foreign: Boolean
    /** The plain spelling orders the list and is compared thousands of times, so it is worked out once. */
    internal val plain = searchKey(name)
    private val nameWords by lazy(LazyThreadSafetyMode.PUBLICATION) { ReciterNameSearch(name) }
    private val aliases by lazy(LazyThreadSafetyMode.PUBLICATION) { ReciterNameSearch((person.readers.flatMap { it.publishedNames + it.name + it.searchName } + person.name).distinct().joinToString(" ")) }

    init {
        val texts = person.readers.associateWith { searchKey("${it.detail.orEmpty()} ${it.searchName}") }
        facets = ReciterFacet.entries.filterTo(linkedSetOf()) { facet -> texts.any { (edition, text) -> facet.describes(edition, text) } }
        val first = plain.firstOrNull()
        val arabicFirst = first != null && first in 'ء'..'ي'
        foreign = arabicFirst != (InterfaceText.language == AppLanguage.ARABIC)
        letter = if (first != null && !foreign) first.toString().uppercase() else if (arabicFirst) "ع" else LATIN
    }

    /** The closest this voice can be followed in one narration. An edition that waits to be opened is known only from a verified list of words. */
    fun level(narration: Riwayah): ReaderTiming? = person.readers.filter { it.follows(narration) }.maxOfOrNull { if (it.needsEditions) ReaderTiming.WORD else it.timing ?: ReaderTiming.AYAH }

    /** The displayed name leads; other published spellings only help to find it. */
    fun score(query: ReciterQuery): Int = nameWords.score(query).let { if (it > 0) it * 2 else aliases.score(query) }

    companion object { const val LATIN = "A" }
}

/** [people] are the first of [total] that the publisher has. */
internal class SourceSection(val sourceId: String, val people: List<ReciterEntry>, val total: Int)

internal class ReciterIndex(people: List<ListeningPerson>) {
    val entries: List<ReciterEntry> = people.map(::ReciterEntry).sortedWith(byName)
    private val byKey = entries.associateBy { it.key }
    val counts: Map<ReciterFacet, Int> = ReciterFacet.entries.associateWith { facet -> entries.count { facet in it.facets } }.filterValues { it > 0 }

    /** The voices most publishers carry. It is a count from the catalogs, not a taste. */
    val prominent: List<ReciterEntry> = entries.filter { it.sources > 1 }
        .sortedWith(compareByDescending<ReciterEntry> { it.sources }.thenByDescending { it.person.portraitUrl != null }.thenBy { it.name })

    private companion object { val byName = compareBy<ReciterEntry>({ it.foreign }, { it.plain }) }

    operator fun get(key: String): ReciterEntry? = byKey[key]

    private val from = java.util.concurrent.ConcurrentHashMap<String, List<ReciterEntry>>()

    /** The people of one publisher with nothing but what it has of them, those whom most publishers carry first. */
    fun of(sourceId: String): List<ReciterEntry> = from.getOrPut(sourceId) {
        entries.filter { entry -> entry.person.readers.any { it.sourceId == sourceId } }
            .sortedWith(compareByDescending<ReciterEntry> { it.sources }.thenByDescending { it.person.portraitUrl != null })
            .map { entry -> if (entry.sources == 1) entry else ReciterEntry(entry.person.copy(readers = entry.person.readers.filter { it.sourceId == sourceId })) }
    }

    /** The first people of every publisher in the order the listener gave them. Those who can be followed most closely in [narration] come first. */
    fun sections(sources: List<String>, narration: Riwayah? = null): List<SourceSection> = sources.mapNotNull { id ->
        val own = of(id).let { all -> if (narration == null) all else all.sortedByDescending { it.level(narration) } }
        if (own.isEmpty()) null else SourceSection(id, own.take(PER_SOURCE), own.size)
    }

    /** One publisher alone shows only what it has of each person. */
    fun filter(facet: ReciterFacet?, sourceId: String?): List<ReciterEntry> =
        (if (sourceId == null) entries else of(sourceId).sortedWith(byName)).filter { facet == null || facet in it.facets }

    /** Names that answer equally well follow the order of the publishers, and then the number of them. */
    fun search(text: String, within: List<ReciterEntry> = entries, order: SourceOrder = SourceOrder()): List<ReciterEntry> {
        val query = ReciterQuery(text)
        if (query.terms.isEmpty()) return within
        return within.mapNotNull { entry -> entry.score(query).takeIf { it > 0 }?.let { entry to it } }
            .sortedWith(compareByDescending<Pair<ReciterEntry, Int>> { it.second }.thenBy { (entry, _) -> entry.person.readers.minOf { order.rank(it.sourceId) } }.thenByDescending { it.first.sources }.thenBy { it.first.name })
            .map { it.first }
    }
}

/** «البقرة العفاسي» names a surah and a voice at once, so it can be played without another step. */
internal data class ListeningCommand(val chapter: ListeningChapter, val readerWords: String, val explicit: Boolean)

internal fun listeningCommand(text: String, chapters: List<ListeningChapter>): ListeningCommand? {
    val words = searchKey(text).split(' ').filter(String::isNotEmpty)
    val spoken = words.map { word -> word.map { it.digitToIntOrNull()?.digitToChar() ?: it }.joinToString("") }
    var best: Triple<ListeningChapter, IntRange, Int>? = null
    for ((chapter, title) in chapters.flatMap { listOf(it to it.title, it to it.shownTitle) }.distinct()) {
        val name = searchKey(title).split(' ').filter(String::isNotEmpty)
        if (name.isEmpty()) continue
        for (start in 0..words.size - name.size) {
            val same = name.indices.all { offset ->
                val word = words[start + offset]
                word == name[offset] || word.withoutArticle() == name[offset].withoutArticle() || name[offset].withoutArticle() == word
            }
            if (same && (best == null || name.size > best.third)) best = Triple(chapter, start until start + name.size, name.size)
        }
    }
    if (best == null) spoken.forEachIndexed { index, word ->
        if (best == null) chapters.firstOrNull { it.id == word }?.let { best = Triple(it, index..index, 1) }
    }
    val (chapter, range) = best ?: return null
    val before = range.first - 1
    val explicit = before >= 0 && words[before] in setOf("سوره", "surah", "sura", "sourate", "сура")
    val rest = words.filterIndexed { index, word -> index !in range && !(explicit && index == before) && word !in setOf("بصوت", "للقارئ", "القارئ") }
    return ListeningCommand(chapter, rest.joinToString(" "), explicit)
}
