package com.ruttilat.studio.ui.listening

import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.say
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** A name that no list has can still be asked for at the archive, where anyone's recordings may have been kept since. */
internal fun archiveReaderNamed(name: String) = ListeningReader(ArchiveListeningSource.provider.id, ArchiveListeningSource.provider.name, name, name, null, name, needsEditions = true,
    personKey = "${ArchiveListeningSource.provider.id}:$name", isArchive = true, indexed = true, chapterIds = emptySet())
internal fun typedArchiveReader(key: String): ListeningReader? = key.removePrefix("${ArchiveListeningSource.provider.id}:").takeIf { it != key && it.isNotBlank() }?.let(::archiveReaderNamed)

/**
 * The Internet Archive, where anyone keeps recordings under any title. What a reciter has there is found by name and put in order: whole Mushafs, then the
 * prayers of each year, then single recitations. Films are listed too, and only their sound is played.
 */
internal class ArchiveListeningSource(context: Context, cache: PublicAssetCache) : ShelfListeningSource(provider) {
    private val application = context.applicationContext
    private val items = ArchiveItems(cache)
    @Volatile private var known: Map<String, ShelfPerson> = emptyMap()

    override suspend fun people(): List<ShelfPerson> = names(application, "archive.txt").map { (name, forms) -> ShelfPerson(name, name, forms.split('|')) }.also { list -> known = list.associateBy { it.id } }

    private suspend fun forms(person: String): List<String> { if (known.isEmpty()) people(); return known[person]?.forms ?: listOf(person.trim()) }

    override suspend fun shelves() = listOf(ShelfPerson(HEARD, say(R.string.most_heard_this_week)), ShelfPerson(NEWS, say(R.string.newest_recorded)), ShelfPerson(MAKKAH, say(R.string.taraweeh_of, say(R.string.masjid_al_haram))),
        ShelfPerson(MADINAH, say(R.string.taraweeh_of, say(R.string.prophets_mosque))))

    private suspend fun of(person: String): List<ArchiveItem> = coroutineScope {
        val forms = forms(person)
        val query = "(" + forms.flatMap { form -> val name = form.replace("\"", " ").trim(); listOf("title:(\"$name\"~1)", "creator:(\"$name\")") }.joinToString(" OR ") + ") AND mediatype:(audio OR movies)"
        val first = items.find(query)
        val more = (2..minOf(PAGES, (first.total + ArchiveItems.MOST - 1) / ArchiveItems.MOST)).map { async { items.find(query, it).items } }.awaitAll()
        val name = NameInTitles(forms)
        // The archive also answers with fathers and sons of the same name, and with lectures and explanations.
        (first.items + more.flatten()).distinctBy { it.id }.filter { (name.isIn(it.title) || name.isIn(it.title.replace("|", " ")) || !anyName(it.title, forms)) && !it.words.spoken }
            // Others have the same name, and some of those who recite also teach. What says nothing of a recitation is left out.
            .filter { it.words.recited || name.isAll(it.title) || surahAlone(it.title, name) }
    }

    /** «النحل» beside the name is the surah, also where the title does not say so. */
    private fun surahAlone(title: String, name: NameInTitles): Boolean = surahIn("سورة " + plainTitle(name.leave(title))) != null

    /** Titles that never say the name were found by who published them. */
    private fun anyName(title: String, forms: List<String>): Boolean { val plain = plainTitle(title); return forms.any { form -> plainTitle(form).split(' ').let { it.first() in plain && it.last() in plain } } }

    /** An item alone is one recitation, and many of those make one list. An item with several is a list of its own. */
    private class Sorted(all: List<ArchiveItem>) {
        // The archive also counts its pictures and other forms of one sound. A title that names one surah of one night is one recitation, however many files it has.
        private fun ArchiveItem.isOne() = files <= TOGETHER || files < MOST_FOR_ONE && words.once
        private val several = all.filterNot { it.isOne() }
        /** What was uploaded twice under one title is offered once. */
        private val alone = all.filter { it.isOne() }.distinctBy { plainTitle(it.title) }
        /** The best known of each kind first, and then those that say the same of themselves. */
        val mushafs = several.filter { !it.film && (it.files >= 220 || it.files >= 100 && it.words.prayer == null) }.let { found -> found.distinctBy { it.words.kind }.let { best -> best + (found - best.toSet()) } }
        val prayers = several.filter { it.words.prayer != null && it !in mushafs }
        val others = several.filter { it.words.prayer == null && it !in mushafs }
        val years = alone.filter { it.words.prayer != null }.groupBy { it.words.hijriYear ?: 0 }
        val single = alone.filter { it.words.prayer == null }
    }

    override suspend fun sets(person: String): List<ShelfSet> {
        if (person == HEARD) return listOf(ShelfSet("heard", say(R.string.most_heard_this_week), EditionGroup.RECITATIONS))
        if (person == NEWS) return listOf(ShelfSet("prayers", say(R.string.newest_prayers), EditionGroup.PRAYERS), ShelfSet("new", say(R.string.newest_recitations), EditionGroup.RECITATIONS))
        if (person == MAKKAH || person == MADINAH) return (lastYear() downTo FIRST_YEAR).filter { person == MADINAH || it != 1410 }.map { ShelfSet("y$it", "$it", EditionGroup.PRAYERS) }
        val name = NameInTitles(forms(person))
        val sorted = Sorted(of(person))
        // The best known are opened at once to see which surahs they have. The others open when they are chosen.
        val opened = coroutineScope {
            val together = Semaphore(6)
            sorted.mushafs.take(OPENED).map { item -> async { together.withPermit { withTimeoutOrNull(9_000) { try { item.id to items.inside(item.id, item.title, name) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null } } } } }.awaitAll().filterNotNull().toMap()
        }
        fun of(item: ArchiveItem, group: EditionGroup): ShelfSet {
            val inside = opened[item.id]
            val surahs = inside?.mapNotNull { it.surah }?.toSet()?.takeIf { it.size == inside.size && it.size > 9 }
            // What says neither how nor in what narration it is recited is told by what is in it, and the rest keeps its title.
            val words = item.words
            val plain = words.style == null && words.narration == null && words.prayer == null && words.division == null
            val kind = when { !plain -> words.kind; surahs?.size == 114 -> listOf("مصحف كامل", words.kind).filter(String::isNotEmpty).joinToString(" · ")
                group == EditionGroup.MUSHAFS && name.isAll(item.title) -> "مصحف"; else -> tidyTitle(item.title, name).let { if (it.length > 90) it.take(88).substringBeforeLast(' ') + "…" else it } }
            return ShelfSet("i${item.id}", kind, group, words.riwayah, "$HOME/details/${item.id}", surahs = surahs)
        }
        val prayers = sorted.years.map { (year, list) ->
            year to ShelfSet("p$year", listOfNotNull(list.mapNotNull { it.words.prayer }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key, year.takeIf { it > 0 }?.toString()).joinToString(" · "), EditionGroup.PRAYERS)
        } + (sorted.prayers + sorted.mushafs.filter { it.words.prayer != null }).map { (it.words.hijriYear ?: 0) to of(it, EditionGroup.PRAYERS) }
        return sorted.mushafs.filter { it.words.prayer == null }.map { of(it, EditionGroup.MUSHAFS) } + prayers.sortedWith(compareBy({ -it.first }, { it.second.surahs == null })).map { it.second } +
            listOfNotNull(ShelfSet("single", say(R.string.single_recitations), EditionGroup.RECITATIONS).takeIf { sorted.single.isNotEmpty() }) + sorted.others.map { of(it, EditionGroup.RECITATIONS) }
    }

    override suspend fun sounds(person: String, set: String, cursor: String?): ShelfSounds {
        if (person == NEWS || person == HEARD) return news(set, cursor?.toInt() ?: 1)
        if (person == MAKKAH || person == MADINAH) return haram(person, set.drop(1).toInt())
        val name = NameInTitles(forms(person))
        if (set.startsWith("i")) return ShelfSounds(items.inside(set.drop(1), name = name))
        val sorted = Sorted(of(person))
        if (set != "single") return ShelfSounds(sorted.years[set.drop(1).toInt()].orEmpty().sortedWith(compareBy({ nightIn(it.title) ?: 99 }, { it.title })).map { alone(it, name) })
        val from = cursor?.toInt() ?: 0
        return ShelfSounds(sorted.single.drop(from).take(SHOWN).map { alone(it, name) }, (from + SHOWN).takeIf { it < sorted.single.size }?.toString())
    }

    private fun alone(item: ArchiveItem, name: NameInTitles?) = ShelfSound(item.id, tidyTitle(item.title, name), null, listOfNotNull(item.words.narration?.takeIf { "حفص" !in it }, item.words.style, say(R.string.sound_of_film).takeIf { item.film }).joinToString(" · ").ifEmpty { null })

    private suspend fun news(set: String, page: Int): ShelfSounds {
        val recitation = "title:(سورة OR تلاوة OR تلاوات OR القرآن OR القران OR قرآن OR ترتيل) AND NOT title:(شرح OR تفسير OR درس OR محاضرة OR خطبة OR فتاوى OR كتاب)"
        val (query, order) = when (set) {
            "heard" -> "$recitation AND mediatype:(audio) AND files_count:[1 TO $TOGETHER]" to "week desc"
            "prayers" -> "title:(صلاة OR تراويح OR التراويح OR التهجد OR القيام) AND title:(الحرم OR النبوي OR القارئ OR الشيخ OR سورة OR تلاوة) AND NOT title:(خطبة OR شرح OR درس) AND mediatype:(audio OR movies) AND files_count:[1 TO $TOGETHER]" to "publicdate desc"
            else -> "$recitation AND mediatype:(audio OR movies) AND files_count:[1 TO $TOGETHER]" to "publicdate desc"
        }
        val found = items.find(query, page, 60, order, keepMs = 60 * 60_000L)
        return ShelfSounds(found.items.filterNot { it.words.spoken || it.words.promises }.map { alone(it, null) }, (page + 1).takeIf { page * 60 < minOf(found.total, 1200) }?.toString())
    }

    /** One Ramadan in one of the two mosques, where each surah is an item of its own. */
    private suspend fun haram(mosque: String, year: Int): ShelfSounds {
        val place = if (mosque == MAKKAH) "\"الحرم المكي\" OR \"المسجد الحرام\"" else "\"الحرم النبوي\" OR \"الحرم المدني\" OR \"المسجد النبوي\""
        val found = items.find("title:($place) AND title:(تراويح OR التراويح OR التهجد OR مصحف) AND title:($year OR ${year.toString().map { '٠' + (it - '0') }.joinToString("")}) AND mediatype:(audio OR movies)", rows = 900).items.filterNot { it.words.spoken }
        // The same surah is kept at two speeds and as a film. What was prayed comes first, as it was recited.
        val surahs = found.filter { it.files <= TOGETHER }.mapNotNull { item -> wholeSurah(item.title)?.let { it to item } }.groupBy({ it.first }, { it.second })
            .mapValues { (_, same) -> same.minWith(compareBy({ it.film }, { it.words.quick })) }.toSortedMap()
        val taken = surahs.values.mapTo(HashSet()) { it.id }
        val rest = found.filter { it.id !in taken && it.files <= TOGETHER && wholeSurah(it.title) == null }.sortedWith(compareBy({ nightIn(it.title) ?: 99 }, { it.title }))
        return ShelfSounds(surahs.map { (surah, item) -> ShelfSound(item.id, MushafStructure.arabicSurahName(surah), surah, year.toString()) } + rest.map { alone(it, null) })
    }

    override suspend fun addresses(person: String, set: String, key: String): List<String> = items.addresses(key)

    companion object {
        private const val HOME = "https://archive.org"
        private const val HEARD = "heard"; private const val NEWS = "newest"; private const val MAKKAH = "makkah"; private const val MADINAH = "madinah"
        /** An item with one recording also holds its other formats and pictures, so more files than these are several recordings. */
        private const val TOGETHER = 24
        private const val MOST_FOR_ONE = 100
        private const val OPENED = 12
        private const val SHOWN = 600
        private const val PAGES = 3
        private const val FIRST_YEAR = 1407
        /** The last Ramadan that has begun. */
        internal fun lastYear(now: Long = System.currentTimeMillis()): Int {
            // Days since the first of Muharram 1, in the reckoning of thirty years with eleven long ones.
            val day = now / 86_400_000 + 492_148
            val year = ((30 * day + 10_646) / 10_631).toInt()
            val began = (year - 1) * 354L + (3 + 11 * year) / 30
            return if (day - began >= 236) year else year - 1
        }
        val provider = ListeningProvider("archive.org", "Archive.org", "https://archive.org", "IA", "https://archive.org/images/glogo.png", ListeningSourceStatus.AUDIO_ONLY)
    }
}
