package com.ruttilat.studio.data.advice

import androidx.annotation.DrawableRes
import com.ruttilat.studio.R
import com.ruttilat.studio.data.HijriDay
import kotlin.random.Random

/** A place at night that stands behind an advice. */
internal enum class AdviceScene(val stored: String, @DrawableRes val picture: Int) {
    SEA("sea", R.drawable.advice_sea), FOREST("forest", R.drawable.advice_forest), SHORE("shore", R.drawable.advice_shore),
    LAKE("lake", R.drawable.advice_lake), RAIN("rain", R.drawable.advice_rain), STARS("stars", R.drawable.advice_stars);

    companion object {
        /** A scene that this version does not know yet is replaced by one of its own, always the same for the same advice. */
        fun of(stored: String, id: String): AdviceScene = entries.firstOrNull { it.stored == stored } ?: entries[Math.floorMod(id.hashCode(), entries.size)]
    }
}

/** What is quoted from the Quran: its place, and its words as they are written in the Mushaf. */
internal data class AdviceVerse(val surah: Int, val first: Int, val last: Int, val words: String)

/** Days of the Hijri year that a text belongs to. It is shown from [NEAR] days before the first of them, and until the last where there is one. */
internal data class AdviceSeason(val from: Int, val until: Int? = null) {
    fun isDue(today: Long, date: (Long) -> HijriDay = HijriDay::of): Boolean {
        if (until != null) { val now = date(today).inYear; if (if (from <= until) now in from..until else now >= from || now <= until) return true }
        return (1..NEAR).any { date(today + it).inYear == from }
    }

    companion object {
        const val NEAR = 20
        private val written = Regex("(before|during)=(\\d{1,2})/(\\d{1,2})(?:-(\\d{1,2})/(\\d{1,2}))?")

        /** Null for what this version does not understand, so that a text is never shown out of its time. */
        fun read(text: String): AdviceSeason? {
            val (kind, month, day, lastMonth, lastDay) = written.matchEntire(text)?.destructured ?: return null
            fun place(month: String, day: String): Int? = if (month.isEmpty()) null else (month.toInt() * 100 + day.toInt()).takeIf { month.toInt() in 1..12 && day.toInt() in 1..30 }
            val until = place(lastMonth, lastDay)
            return AdviceSeason(place(month, day) ?: return null, until).takeIf { (kind == "during") == (until != null) }
        }
    }
}

/**
 * A short text to stop at. [texts] holds it for each language, where a word between two stars is golden and an empty line parts two paragraphs.
 * [own] is one that the person wrote.
 */
internal data class Advice(val id: String, val scene: AdviceScene, val texts: Map<String, String>, val notes: Map<String, String> = emptyMap(), val verse: AdviceVerse? = null, val own: Boolean = false,
    /** Null for a text of every time. */
    val season: AdviceSeason? = null) {
    fun text(language: String): String = texts[language] ?: texts["ar"] ?: texts.values.first()
    fun note(language: String): String? = if (language in texts) notes[language] else notes["ar"]
    /** As it is read out and copied: without the stars, and with its verse. */
    fun plain(language: String): String = listOfNotNull(text(language).replace("*", ""), verse?.let { "﴿${it.words}﴾" }).joinToString("\n")
        // Where the language runs from the left, the signs around a verse stay on their sides.
        .let { if (language == "ar" || language !in texts) it else it.replace("﴿", "\u200F﴿").replace("﴾", "﴾\u200F") }
}

/** The list of advices as it is written: a plain text that a person can add to. */
internal class AdviceList(val version: Int, val items: List<Advice>) {
    companion object {
        private val head = Regex("@ ([a-z0-9-]{2,40}) ([a-z]{2,20})(?: ([a-z]+=[0-9/-]+))?")
        private val field = Regex("(?:(note)\\.)?([a-z]{2}): (.*)")
        private val quoted = Regex("verse: (\\d{1,3}):(\\d{1,3})(?:-(\\d{1,3})|:\\d+-\\d+)? \\| (.+)")

        /** What cannot be understood is left out alone, so one mistake never takes the others with it. Null where nothing is left. */
        fun read(text: String): AdviceList? {
            var version = 0
            val items = LinkedHashMap<String, Advice>()
            var id: String? = null
            var scene = ""
            var season: AdviceSeason? = null
            var texts = LinkedHashMap<String, StringBuilder>()
            var notes = LinkedHashMap<String, String>()
            var verse: AdviceVerse? = null
            var open: StringBuilder? = null
            fun close() {
                val done = id ?: return
                val whole = texts.mapValues { it.value.toString().trim() }.filterValues { it.isNotEmpty() && it.length <= LONGEST }
                if (whole.isNotEmpty()) items[done] = Advice(done, AdviceScene.of(scene, done), whole, notes, verse, season = season)
            }
            for (line in text.lineSequence()) {
                val starts = head.matchEntire(line.trim())
                when {
                    line.startsWith("#") -> Unit
                    line.startsWith("@") -> {
                        close()
                        val time = starts?.groupValues?.get(3).orEmpty()
                        season = AdviceSeason.read(time)
                        id = starts?.groupValues?.get(1)?.takeIf { time.isEmpty() || season != null }; scene = starts?.groupValues?.get(2).orEmpty()
                        texts = LinkedHashMap(); notes = LinkedHashMap(); verse = null; open = null
                    }
                    id == null -> if (line.startsWith("version:")) version = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    line.startsWith("verse:") -> { open = null; verse = quoted.matchEntire(line)?.groupValues?.let { (_, surah, first, last, words) -> AdviceVerse(surah.toInt(), first.toInt(), last.ifEmpty { first }.toInt(), words.trim()) }?.takeIf { it.surah in 1..114 } }
                    else -> {
                        val key = field.matchEntire(line)?.groupValues
                        if (key == null) open?.append('\n')?.append(line.trim())
                        else if (key[1].isNotEmpty()) { open = null; notes[key[2]] = key[3].trim() }
                        else open = StringBuilder(key[3].trim()).also { texts[key[2]] = it }
                    }
                }
            }
            close()
            return AdviceList(version, items.values.toList()).takeIf { items.isNotEmpty() }
        }
        const val LONGEST = 900
    }
}

/** The one whose turn it is. All of them are shown before one is shown again, in another order each time, and never one twice in a row. */
internal fun List<Advice>.inTurn(turn: Long): Advice? {
    if (isEmpty()) return null
    if (size < 3) return this[Math.floorMod(turn, size.toLong()).toInt()]
    fun round(number: Long) = indices.shuffled(Random(number * 7919 + 13))
    val round = Math.floorDiv(turn, size.toLong())
    val order = round(round).toMutableList()
    if (order.first() == round(round - 1).last()) order.add(1, order.removeAt(0))
    return this[order[Math.floorMod(turn, size.toLong()).toInt()]]
}
