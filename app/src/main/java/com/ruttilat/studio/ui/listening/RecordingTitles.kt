package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.searchText

/**
 * People who keep recordings in public archives write everything into one title: who recites, in what narration, in the prayers of which year, how it is
 * divided and how large it is. This reads those words. What a title does not say stays unknown and is never guessed.
 */
internal class RecordingWords(title: String) {
    /** In the letters of a search, where no word has a hamza of its own: «أجزاء» is «اجزا» here. */
    private val text = " ${plainTitle(title)} "

    private fun says(vararg words: String) = words.any { " $it " in text }
    private fun says(words: Regex) = words.containsMatchIn(text)

    /** The narration in the words the other publishers use for it. */
    val narration: String? = narrations.firstOrNull { it.first.containsMatchIn(text) }?.second
    val riwayah: Riwayah? get() = Riwayah.entries.firstOrNull { narration?.startsWith(it.publishedName) == true }
    val style: String? = when {
        says("ترديد", "بترديد", "بالترديد", "ترديدي") && says("الاطفال", "اطفال", "الطفل", "طفل") -> "ترديد الأطفال"
        says("معلم", "المعلم", "تعليمي", "التعليمي", "ترديد") -> "معلّم"
        says("مجود", "المجود", "مجوده", "المجوده") -> "مجود"
        says("مرتل", "المرتل", "مرتله", "ترتيل") -> "مرتل"
        else -> null
    }
    val prayer: String? = when {
        says("تراويح", "التراويح", "بالتراويح") -> "تراويح"
        says("تهجد", "التهجد") -> "تهجد"
        says("القيام", "قيام") -> "قيام الليل"
        says("ليالي", "ليله", "الليله") && !says("القدر") -> "ليالي رمضان"
        else -> null
    }
    /** The year of the Hijrah, or the other one where that is all the title gives. */
    val year: Int? = (hijri.findAll(text).map { it.value.trim().toInt() }.lastOrNull { it in 1365..1470 } ?: gregorian.findAll(text).map { it.value.trim().toInt() }.lastOrNull())
    val hijriYear: Int? get() = year?.takeIf { it < 1600 }
    val division: String? = when {
        says(Regex(" (?:مقسمه? |مجزا |مجز |ل|ب)?(?:ال)?(?:صفحات|صفحه|لصفحات) ")) -> "مقسّم صفحات"
        says("ايات", "لايات", "لايه", "الايات", "الايه", "ايه") && says(Regex(" (?:مقسم|مجزا|مجز|رقم) ")) -> "مقسّم آيات"
        says("ارباع", "الربع", "ربع") -> "مقسّم أرباعًا"
        says("احزاب", "حزب", "الحزب") -> "مقسّم أحزابًا"
        says("اجزا", "الاجزا", "الجز", "جز") -> "مقسّم أجزاء"
        else -> null
    }
    val quick: Boolean = says("حدر", "مسرع", "سريع")
    private val rate = bitrate.find(text)?.groupValues?.get(1)

    /** What tells one Mushaf of a reciter from another, the way of reciting first. */
    val kind: String get() = listOfNotNull(style, narration, prayer, year?.toString(), division, "حدر".takeIf { quick }, rate?.let { "$it kbps" }).joinToString(" · ")

    /** Something other than a recitation: a lecture, an explanation, a call to prayer, a song, or a speech in some conflict. */
    val spoken: Boolean = says(lecture) || says(speech)

    /** The title speaks of the Quran, of a surah, of a prayer or of somebody who recites. */
    val recited: Boolean = says(recitation) || style != null || prayer != null || narration != null || division != null

    /** One recitation at one time: a surah or a part of it, in the prayer of one evening or one night. */
    val once: Boolean = (surahIn(title) != null || nightIn(title) != null || says(moment)) && !says(collection)

    /** A title that promises an effect nobody has a source for. Such a recording is found by whoever looks for it, and is not put before the others. */
    val promises: Boolean = says(promise)

    private companion object {
        val hijri = Regex("(?<= )1[34]\\d\\d(?= )")
        val gregorian = Regex("(?<= )(?:19[5-9]\\d|20[0-4]\\d)(?= )")
        val bitrate = Regex(" (32|48|64|96|128|160|192|256|320) ?(?:ك|kbps|kb|k) ")
        private const val SAID = "(?:روايه|بروايه|قراه|بقراه|ل|ب) "
        fun named(name: String, from: String = "") = Regex(" (?:$SAID)$name |" + (if (from.isEmpty()) " $name " else " $name عن (?:$from)"))
        /** Names that also belong to reciters count only beside the word for a narration, or before the reader they narrate from. */
        fun only(name: String, from: String) = Regex(" (?:روايه|بروايه) $name | $name عن (?:$from)")
        val narrations = listOf(
            Regex(" (?:الاصبهاني|اصبهاني) ") to "ورش عن نافع من طريق أبي بكر الأصبهاني",
            Regex(" ورش (?:.* )?(?:الازرق|ازرق) ") to "ورش عن نافع من طريق الأزرق",
            named("ورش") to "ورش عن نافع", named("قالون") to "قالون عن نافع",
            Regex(" البزي (?:و ?قنبل) ") to "البزي وقنبل عن ابن كثير", named("البزي") to "البزي عن ابن كثير", named("قنبل") to "قنبل عن ابن كثير",
            named("السوسي") to "السوسي عن أبي عمرو", Regex(" الدوري عن (?:ال)?كسا") to "الدوري عن الكسائي", Regex(" الدوري عن ابي عمرو | (?:روايه|بروايه) الدوري ") to "الدوري عن أبي عمرو",
            Regex(" ابن ذكوان ") to "ابن ذكوان عن ابن عامر", only("هشام", "ابن عامر") to "هشام عن ابن عامر", only("شعبه", "عاصم") to "شعبة عن عاصم",
            Regex(" (?:ابو|ابي) الحارث ") to "أبو الحارث عن الكسائي", Regex(" ابن وردان ") to "ابن وردان عن أبي جعفر", Regex(" ابن جماز ") to "ابن جماز عن أبي جعفر",
            Regex(" رويس ") to "رويس عن يعقوب", only("روح", "يعقوب") to "روح عن يعقوب",
            Regex(" اسحاق عن خلف ") to "إسحاق عن خلف العاشر", Regex(" ادريس عن خلف ") to "إدريس عن خلف العاشر",
            only("خلاد", "حمزه") to "خلاد عن حمزة", only("خلف", "حمزه") to "خلف عن حمزة", named("حفص") to "حفص عن عاصم",
        )
        val promise = Regex(" (?:لرد|لفك|لابطال|لطرد|لجلب|لحرق|لعلاج|لاخراج|لزياده|لتيسير|لقضاء|السحر|مكرره|مكرر) ")
        val recitation = Regex(" (?:سوره|سورتي|سورتا|سور|سوره\\S*|القران|قران|الايات|ايات|ايه|تلاوه|تلاوات|التلاوات|تلاوته|يتلو|ختمه|ختم|المصحف|مصحف|مصاحف|القاري|للقاري|قراءه|بقراءه|قرا|صلاه|صلوات|رمضان|رمضانيه|surat|surah|sura|sourate|quran|qur an|koran|mushaf|juz|recitation|tilawat|taraweeh|hafs|warsh|دعا|ادعيه|القنوت) ")
        val moment = Regex(" (?:عشاييه|مغربيه|فجريه|صلاه العشا|صلاه المغرب|صلاه الفجر|صلاه الجمعه) ")
        val collection = Regex(" (?:مصحف|المصحف|كامل|كاملا|مجموعه|مجموعات|سور|تلاوات|روايع|مختارات برابط|برابط واحد) ")
        /** Such words never stand over a recitation, and what they announce has no place here. */
        val speech = Regex(" (?:كلمه (?!بكلمه |كلمه )|كلمات|كتايب|سرايا|المجاهدين|مجاهدين|الجهاديه|جهاديه|جبهه|تنظيم|قاعده الجهاد|الدوله الاسلاميه|بيان صوتي|اصدار مريي|غزوه|معركه|الرييس|رييس|الوزرا|صحفي|صحفيه|اعدام|اغتيال|انقلاب) ")
        val lecture = Regex(" (?:شرح|فتاوي|فتوي|محاضره|محاضرات|درس|دروس|خطبه|خطب|سلسله|كتاب|كتب|برنامج|لقا|اذان|الاذان|نشيد|اناشيد|انشوده|مقابله|حوار|تفسير|عقيده|العقيده|السيره|سيره|موعظه|مواعظ|الفقه|فقه|توحيد|التوحيد|قصه|قصص|ابتهال|ابتهالات) ")
    }
}

private val joined = Regex("(?<= )(عبد|ابو|ابي) (?=ال)")
private val notWords = Regex("[^\\p{L}\\p{Nd}]+")

/** The words of a title in one spelling, with single spaces between them. */
internal fun plainTitle(title: String): String {
    val text = " " + searchText(title).replace('ئ', 'ي').replace('ؤ', 'و').replace(notWords, " ").trim() + " "
    return text.replace(joined, "$1").trim()
}

private val sons = setOf("بن", "ابن")

/** Whether a title names this person, and not a son or a father of the same name. */
internal class NameInTitles(forms: Collection<String>) {
    private val names = forms.map { form -> plainTitle(form).split(' ').filterIndexed { index, word -> index == 0 || word !in sons } }.filter { it.isNotEmpty() && it != listOf("") }.distinct()

    /** Where in the words of the title the name stands. */
    private fun find(words: List<String>): IntRange? {
        for (name in names) for (start in words.indices) {
            if (words[start] != name[0] || start > 0 && words[start - 1] in sons) continue
            var at = start
            var next = 1
            // A father's or a grandfather's name may stand between the two.
            while (next < name.size && at + 1 < words.size && at - start <= name.size + 2) { at++; if (words[at] == name[next]) next++ }
            if (next == name.size) return start..at
        }
        return null
    }

    fun isIn(title: String): Boolean = find(plainTitle(title).split(' ')) != null

    /** Whether the title says little more than the name itself. */
    fun isAll(title: String): Boolean = isIn(title) && plainTitle(leave(title)).split(' ').count { word -> word.any { it in 'ء'..'ي' } && word !in introductions } < 2

    /** The title without the name and what introduces it. */
    fun leave(title: String): String {
        val words = title.split(' ').filter(String::isNotBlank)
        // The title keeps its own spelling, so each of its words is matched by the plain form of it.
        val plain = ArrayList<Pair<String, IntRange>>()
        var index = 0
        while (index < words.size) {
            val own = plainTitle(words[index])
            val pair = if (index + 1 < words.size && own in setOf("عبد", "ابو", "ابي")) plainTitle(words[index] + " " + words[index + 1]).takeIf { ' ' !in it } else null
            if (pair != null) { plain += pair to index..index + 1; index += 2 } else { own.split(' ').forEach { plain += it to index..index }; index++ }
        }
        val found = find(plain.map { it.first }) ?: return title
        var from = plain[found.first].second.first
        val to = plain[found.last].second.last
        while (from > 0 && plainTitle(words[from - 1]).split(' ').all { it in introductions }) from--
        return (words.take(from) + words.drop(to + 1)).joinToString(" ")
    }

    private companion object {
        val introductions = setOf("", "الشيخ", "شيخ", "للشيخ", "القاري", "للقاري", "بصوت", "الدكتور", "د", "فضيله", "المقري", "للمقري", "الامام", "للامام", "تلاوه", "ل", "بصوته", "الحافظ", "بتلاوه")
    }
}

private val counted = Regex("\\s*\\(\\s*\\d{1,2}\\s*\\)\\s*$")
private val coded = Regex("^\\s*(?:\\d{4,}|[A-Za-z]*\\d+[A-Za-z]+\\d*)\\s+")
private val videoMark = Regex("\\s*[\\[(]\\s*[A-Za-z0-9_-]{2,}(?:[ ][A-Za-z0-9_-]+){0,4}\\s*[])]\\s*$")
private val fileMark = Regex("\\(?\\s*(?:MP ?[34]|m4a)\\b[^)]*\\)?|\\.lite\\b|\\bHD\\b|\\b\\d{2,3} ?[Kk]bps\\b", RegexOption.IGNORE_CASE)
private val latinTail = Regex("[|｜:–-]?\\s*[A-Za-zÀ-ʯ][A-Za-zÀ-ʯ'’`´.,:&\\s-]*\\d*\\s*$")
private val pictures = Regex("[\\p{So}\\p{Cs}\\x{FE0F}#​]")
private val loose = Regex("\\s+")
private val edges = charArrayOf(' ', '-', '–', '|', '｜', ':', '،', ',', '.', '_', '*', '~', '…', '؛', '/', '\\', '(')

/** A title as it reads best in a list: without the codes of files, and without the name that already stands above the list. */
internal fun tidyTitle(title: String, name: NameInTitles? = null): String {
    val arabic = title.any { it in 'ء'..'ي' }
    var text = title.replace('_', ' ').replace(pictures, " ").replace(loose, " ").trim()
    text = text.replace(coded, "").replace(counted, "")
    if (arabic) text = text.replace(videoMark, "").replace(fileMark, " ").replace(loose, " ").trim().replace(latinTail, "")
    if (name != null) text = name.leave(text).takeIf { left -> left.any(Char::isLetterOrDigit) } ?: text
    return text.replace(loose, " ").trim(*edges).ifBlank { title.trim() }
}

private val leadingNumber = Regex("^[^\\p{L}\\d]{0,3}(\\d{1,3})(?!\\d)")

/**
 * The surahs of a set whose files are numbered by them. Numbers from one to thirty with nothing else may be the thirty parts of the Quran, so they count
 * only where the names say so as well. Some Mushafs join the short surahs and go on counting: «050 - جزء عم» is not Surah Qaf. A name that says more
 * than one surah, a part, or another surah than its number is therefore no surah.
 */
internal fun surahNumbers(names: List<String>, title: String): List<Int?> {
    val none = names.map { null }
    val said = RecordingWords(title)
    if (said.division != null && !Regex(" سوره? | سور ").containsMatchIn(" ${plainTitle(title)} ")) return none
    // Some write the name of their site before every number.
    val before = if (names.size < 2) 0 else names.reduce { first, second -> first.commonPrefixWith(second) }.takeWhile { !it.isDigit() }.length
    val numbers = names.map { leadingNumber.find(it.drop(before))?.groupValues?.get(1) }
    val found = numbers.mapNotNull { it?.toIntOrNull() }
    if (found.isEmpty() || found.any { it > 114 } || found.size * 10 < names.size * 9 || found.distinct().size * 10 < found.size * 9) return none
    // What most of the files say is about the reciter or the Mushaf, though it may sound like a surah: Muhammad, Yusuf, Ibrahim.
    val words = names.map { " ${plainTitle(it)} " }
    val shared = if (names.size < 4) emptySet() else words.flatMap { it.trim().split(' ').distinct() }.groupingBy { it }.eachCount().filterValues { it * 2 > names.size }.keys
    val own = words.map { text -> text.trim().split(' ').filterNot { it in shared }.joinToString(" ", " ", " ") }
    val named = own.zip(numbers).map { (text, number) -> surahsNamed(text, number?.toIntOrNull()) }
    val confirmed = named.zip(numbers).count { (surahs, number) -> number?.toIntOrNull() in surahs } + own.zip(numbers).zip(named).count { (own, surahs) -> surahs.isEmpty() && own.second?.toIntOrNull()?.takeIf { it in 1..114 }?.let { namesSurah(own.first, it) } == true }
    val denied = named.zip(numbers).count { (surahs, number) -> surahs.isNotEmpty() && number?.toIntOrNull() !in surahs }
    if (denied * 2 > found.size) return none
    val complete = found.size > 109
    val certain = complete || confirmed * 2 > found.size || found.max() > 60 && numbers.filterNotNull().all { it.length == 3 } && !inParts.containsMatchIn(" ${plainTitle(title)} ")
    if (!certain) return none
    // With a file for every number there is nothing left to join.
    if (complete) return numbers.map { it?.toIntOrNull()?.takeIf { number -> number in 1..114 } }
    val ends = names.mapIndexed { index, name -> spannedNumbers.find(name.drop(before))?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..114 && it != numbers[index]?.toIntOrNull() } }.let { all -> all.groupingBy { it }.eachCount().let { counts -> all.map { end -> end.takeIf { counts.getValue(it) * 2 <= names.size } } } }
    return numbers.mapIndexed { index, number ->
        val surah = number?.toIntOrNull()?.takeIf { it in 1..114 } ?: return@mapIndexed null
        when {
            ends[index] != null -> null
            joinedSurahs.containsMatchIn(own[index]) || named[index].size > 1 || named[index].isNotEmpty() && surah !in named[index] -> null
            else -> surah
        }
    }
}

/** Every surah that is called by its name here. The names of one letter are taken for one only beside their own number. */
private fun surahsNamed(text: String, number: Int?): Set<Int> = surahByName.entries.filter { (name, surah) -> (name.length > 1 || surah == number) && " $name " in text }.map { it.value }.toSet()
private val spannedNumbers = Regex("^[^\\p{L}\\d]{0,3}\\d{1,3}[\\s_–—-]+(\\d{1,3})(?![\\dkKك])(?! ?(?:kbps|kb|ك))")
private val joinedSurahs = Regex(" (?:جز|الجز|اجزا|الي|حتي|من اول|من سوره|سورتي|ما بين|قصار|juz|joz|hizb|حزب|الحزب|ربع|الربع|مقطع|المقطع) ", RegexOption.IGNORE_CASE)
private val inParts = Regex(" (?:[1-9]\\d|10\\d|11[0-3]) (?:مقطع|مقطعا|مقاطع|ملف|ملفا|جز|جزا|قسم|قسما|ربع|ربعا|حزب|حزبا) ")

private fun namesSurah(text: String, surah: Int): Boolean {
    val plain = plainTitle(text).replace(" ", "")
    return plainTitle(MushafStructure.arabicSurahName(surah)).replace(" ", "").removePrefix("ال") in plain
}

/** What one part of a divided Mushaf is, from the number its file has. */
internal fun partName(name: String, division: String?): String? {
    val number = name.trim().takeIf { it.all(Char::isDigit) } ?: return null
    if (number.length == 6 && number.take(3).toInt() in 1..114) return "${MushafStructure.arabicSurahName(number.take(3).toInt())} · ${say(R.string.verse_numbered, numeral(number.drop(3).toInt()))}"
    val value = number.toIntOrNull()?.let(::numeral) ?: return null
    return when (division) {
        "مقسّم صفحات" -> say(R.string.page_numbered, value)
        "مقسّم أجزاء" -> say(R.string.juz_named, value)
        "مقسّم أرباعًا" -> say(R.string.quarter_named, value)
        "مقسّم أحزابًا" -> say(R.string.hizb_named, value)
        else -> null
    }
}

/** The surah a title is about, where it is about the whole of it. */
internal fun wholeSurah(title: String): Int? = if (partOfSurah.containsMatchIn(" ${plainTitle(title)} ")) null else surahIn(title)

/** The surah a title names, whole or a part of it. */
internal fun surahIn(title: String): Int? {
    val text = " ${plainTitle(title)} "
    val at = listOf(" سوره ", " سورتي ").map { it to text.indexOf(it) }.firstOrNull { it.second >= 0 } ?: return null
    val after = text.substring(at.second + at.first.length).trim().split(' ').filterNot { it.all(Char::isDigit) }
    for (length in 3 downTo 1) if (after.size >= length) surahByName[after.take(length).joinToString(" ")]?.let { return it }
    return null
}
private val partOfSurah = Regex(" (?:تيسر|من سوره|اواخر|اوايل|اول|اخر|خواتيم|الايات|الايه|ايات|ايه|مقطع|ربع|الربع|جز|الجز|صفحه|من الايه|بدايه|نهايه) ")
private val surahByName by lazy { (1..114).associateBy { plainTitle(MushafStructure.arabicSurahName(it)) } }

private val ordinals = listOf("الاولي", "الثانيه", "الثالثه", "الرابعه", "الخامسه", "السادسه", "السابعه", "الثامنه", "التاسعه", "العاشره")
/** The night of Ramadan a title speaks of, in letters or in digits. */
internal fun nightIn(title: String): Int? {
    val text = " ${plainTitle(title)} "
    Regex(" (?:ليله|الليله|ليلة) (\\d{1,2}) ").find(text)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..30 }?.let { return it }
    Regex(" (\\d{1,2}) رمضان ").find(text)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..30 }?.let { return it }
    val at = Regex(" (?:ليله|الليله) ").find(text) ?: return null
    val said = " " + text.substring(at.range.last)
    val tens = when { " والعشرو" in said || " والعشري" in said -> 20; " عشره " in said || " عشر " in said -> 10; " الثلاث" in said -> return 30; " العشرو" in said || " العشري" in said -> return 20; else -> 0 }
    val unit = listOf("الحاديه", "الواحده").firstOrNull { " $it" in said }?.let { 1 } ?: (ordinals.indexOfFirst { " $it " in said || " $it" in said && tens > 0 } + 1)
    return (tens + unit).takeIf { it in 1..30 }
}

/** Numbers inside names count as numbers, so the tenth follows the ninth. */
internal val byNumbersInside = Comparator<String> { first, second ->
    val a = pieces.findAll(first).map { it.value }.toList()
    val b = pieces.findAll(second).map { it.value }.toList()
    for (index in 0 until minOf(a.size, b.size)) {
        val x = a[index].toLongOrNull(); val y = b[index].toLongOrNull()
        val order = if (x != null && y != null) x.compareTo(y) else a[index].compareTo(b[index], ignoreCase = true)
        if (order != 0) return@Comparator order
    }
    a.size - b.size
}
/** The recordings of a list by the surah their titles name, by their names, or as their publisher has them. */
internal fun List<ListeningTrack>.arranged(order: com.ruttilat.studio.data.ListOrder): List<ListeningTrack> = when (order) {
    com.ruttilat.studio.data.ListOrder.SURAH -> sortedWith(compareBy<ListeningTrack> { it.id.chapterId.chapterOrdinal() ?: surahIn(it.title) ?: 115 }.thenBy { nightIn(it.title) ?: 31 })
    com.ruttilat.studio.data.ListOrder.NAME -> sortedWith(compareBy(byNumbersInside) { plainTitle(it.title) })
    else -> this
}
private val pieces = Regex("\\d{1,17}|\\D+")
