package com.ruttilat.studio.data.khatma

import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.VerseMap
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Ten whole juz a day is the longest wird, which makes three days the shortest complete khatma. */
const val MAX_WIRD_QUARTERS = 80
const val MIN_KHATMA_DAYS = 3

/** Where the khatma opens and whether it returns to the start of the Mushaf after an-Nas. */
data class KhatmaScope(val startJuz: Int = 1, val completesMushaf: Boolean = true) {
    init { require(startJuz in 1..MushafStructure.JUZ) }
    val startQuarter: Int get() = (startJuz - 1) * MushafStructure.QUARTERS_IN_JUZ
    val totalQuarters: Int get() = if (completesMushaf) MushafStructure.QUARTERS else MushafStructure.QUARTERS - startQuarter
    val minimumDays: Int get() = if (completesMushaf) MIN_KHATMA_DAYS else daysFor(totalQuarters, MAX_WIRD_QUARTERS)
}

/** One missed day in four may be folded into the days that remain. The others stay as they are. */
const val MERGE_SHARE = 4

/** The reader fixes either the number of days or the size of one wird; the other value follows. */
sealed interface KhatmaPace {
    data class Days(val count: Int) : KhatmaPace
    data class Wird(val quarters: Int) : KhatmaPace
}

fun daysFor(total: Int, wird: Int): Int = (total + wird - 1) / wird

/** One day's reading as consecutive quarters. A wird may pass an-Nas and continue from al-Fatihah. */
data class Wird(val index: Int, val quarters: List<Int>, val riwayah: Riwayah = Riwayah.HAFS,
    /** Set where the narration changed: the first verse not read yet, and the last one read before it. */
    val opening: AyahRef? = null, val closing: AyahRef? = null,
    /** The Mushaf it is read from: its pages and where its quarters open. */
    val print: MushafEdition = MushafEdition.madinah(riwayah)) {
    private val mushaf get() = print.structure
    val size: Int get() = quarters.size
    val start: AyahRef get() = opening ?: mushaf.quarterStart(quarters.first())
    val end: AyahRef get() = closing?.takeIf { it >= start } ?: mushaf.quarterEnd(quarters.last())
    /** Contiguous stretches: two when the wird crosses the end of the Mushaf, otherwise one. */
    val stretches: List<ClosedRange<AyahRef>> get() {
        val turn = quarters.indexOfFirst { it == 0 }.takeIf { it > 0 }
        return if (turn == null) listOf(start..end) else listOf(start..mushaf.last, AyahRef(1, 1)..end)
    }
    val pages: List<Int> get() = stretches.flatMap { (mushaf.pageOf(it.start)..mushaf.lastPageOf(it.endInclusive)).toList() }
    operator fun contains(ref: AyahRef): Boolean = stretches.any { ref in it }
}

data class Khatma(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val scope: KhatmaScope,
    /** Cumulative quarter count at the end of every wird. The last entry is always the full scope. */
    val ends: List<Int>,
    val startedOn: Long,
    /** Epoch day on which each finished wird was marked, in order. */
    val finishedOn: List<Long> = emptyList(),
    /** Calendar anchor: wird [anchorIndex] is due on [anchorDay]. Redistribution moves the anchor. */
    val anchorIndex: Int = 0,
    val anchorDay: Long = startedOn,
    val reminderMinutes: Int? = null,
    /** Last page opened inside the current wird, so the reader resumes where the day was left. */
    val resumePage: Int? = null,
    /** Missed wirds already folded into the ones after them. */
    val merged: Int = 0,
    val riwayah: Riwayah = Riwayah.HAFS,
    /** Where the narration changed: the wird that was next then, and the first verse it had to read. */
    val seam: Pair<Int, AyahRef>? = null,
    /** The Mushaf it is read from. [resumePage] is one of its pages. */
    val print: MushafEdition = MushafEdition.madinah(riwayah),
) {
    val days: Int get() = ends.size
    val done: Int get() = finishedOn.size
    val complete: Boolean get() = done >= days
    val doneQuarters: Int get() = if (done == 0) 0 else ends[done - 1]
    val progress: Float get() = doneQuarters.toFloat() / scope.totalQuarters

    fun wird(index: Int): Wird {
        require(index in ends.indices)
        val first = if (index == 0) 0 else ends[index - 1]
        return Wird(index, (first until ends[index]).map { (scope.startQuarter + it) % MushafStructure.QUARTERS }, riwayah,
            seam?.takeIf { it.first == index }?.second, seam?.takeIf { it.first == index + 1 }?.second?.let(print.structure::before), print)
    }
    val current: Wird? get() = if (complete) null else wird(done)
    fun dueDay(index: Int): Long = anchorDay + index - anchorIndex
    val lastDay: Long get() = dueDay(ends.lastIndex)

    /** Whole days since the next wird was due. Today's wird is not late. */
    fun daysBehind(today: Long): Int = if (complete) 0 else (today - dueDay(done)).coerceAtLeast(0).toInt()
    /** Whole days whose wirds are read before their time. Having read today's is being on time. */
    fun daysAhead(today: Long): Int = if (complete) 0 else (dueDay(done) - today - 1).coerceAtLeast(0).toInt()

    /** How many missed wirds this khatma may fold in all: a quarter of the days it was planned for. */
    val mergeLimit: Int get() = (days + merged) / MERGE_SHARE
    /** What folding would take in now. The rest of the missed days still count as late. */
    fun mergeable(today: Long): Int {
        val waiting = days - done
        val fewest = daysFor((scope.totalQuarters - doneQuarters).coerceAtLeast(1), MAX_WIRD_QUARTERS)
        return minOf(daysBehind(today), mergeLimit - merged, waiting - fewest).coerceAtLeast(0)
    }
    fun finishedToday(today: Long): Boolean = finishedOn.lastOrNull() == today

    fun finishWird(today: Long): Khatma = if (complete) this else copy(finishedOn = finishedOn + today, resumePage = null)
    fun undoWird(): Khatma = if (finishedOn.isEmpty()) this else copy(finishedOn = finishedOn.dropLast(1), resumePage = null)

    /** Keeps what was read and moves the rest so the next wird is due today. */
    fun shiftToToday(today: Long): Khatma = copy(anchorIndex = done, anchorDay = if (finishedToday(today)) today + 1 else today)

    /** Folds the missed wirds that may be folded into all that remain. The last day stays, and so does whatever lateness is left. */
    fun mergeMissed(today: Long): Khatma {
        val folded = mergeable(today)
        if (folded == 0) return this
        val shares = spread(scope.totalQuarters - doneQuarters, days - done - folded)
        return copy(ends = ends.take(done) + shares.map { it + doneQuarters }, anchorIndex = done, anchorDay = dueDay(done) + folded, resumePage = null, merged = merged + folded)
    }

    /**
     * The same plan in another Mushaf, of the same narration or another. Its quarters open a few verses earlier or later, so the next wird begins with the verse the
     * reader had reached and none is passed over.
     */
    fun inPrint(target: MushafEdition): Khatma {
        if (target.structure === print.structure) return if (target == print) this else copy(print = target)
        val next = current ?: return copy(riwayah = target.riwayah, print = target, seam = null)
        val reached = VerseMap.place(next.start, riwayah, target.riwayah)
        val moved = copy(riwayah = target.riwayah, print = target, seam = null, resumePage = resumePage?.let { VerseMap.page(it, print, target) })
        val planned = moved.wird(done)
        val own = planned.stretches.first()
        val seam = if (done == 0 || reached == own.start || reached >= own.endInclusive) null else done to reached
        return moved.copy(seam = seam).let { if (it.resumePage in it.wird(done).pages) it else it.copy(resumePage = null) }
    }

    /** Consecutive days with a finished wird, still alive when today's has not been read yet. */
    fun streak(today: Long): Int {
        val read = finishedOn.toSet()
        var day = if (today in read) today else today - 1
        var count = 0
        while (day in read) { count++; day-- }
        return count
    }

    companion object {
        fun plan(title: String, scope: KhatmaScope, pace: KhatmaPace, today: Long, reminderMinutes: Int? = null, print: MushafEdition = MushafEdition.MADANI): Khatma =
            Khatma(title = title, scope = scope, ends = schedule(scope, pace), startedOn = today, reminderMinutes = reminderMinutes, riwayah = print.riwayah, print = print)

        fun schedule(scope: KhatmaScope, pace: KhatmaPace): List<Int> {
            val total = scope.totalQuarters
            return when (pace) {
                is KhatmaPace.Days -> {
                    requireTold(pace.count in scope.minimumDays..total) { say(R.string.length_not_possible_khatma) }
                    spread(total, pace.count)
                }
                is KhatmaPace.Wird -> {
                    requireTold(pace.quarters in 1..MAX_WIRD_QUARTERS) { say(R.string.daily_amount_not_possible_khatma) }
                    (1..daysFor(total, pace.quarters)).map { (it * pace.quarters).coerceAtMost(total) }
                }
            }
        }

        /** Even shares whose sizes differ by at most one quarter. */
        private fun spread(total: Int, days: Int): List<Int> = (1..days).map { it * total / days }
    }
}

/** «جزءان وربعان» — the amount a reader would say aloud. Four quarters have a name of their own. */
fun quartersLabel(count: Int): String {
    val juz = count / 8
    val quarters = count % 8
    return listOfNotNull(
        juz.takeIf { it > 0 }?.let { sayCount(R.plurals.juz_count, it) },
        when (quarters) { 0 -> null; 4 -> say(R.string.one_hizb); else -> sayCount(R.plurals.quarters_count, quarters) },
    ).joinToString(say(R.string.amount_and)).ifEmpty { "—" }
}

fun daysLabel(count: Int): String = sayCount(R.plurals.days_count, count)

/** Where the reader stands against the calendar, or nothing when reading is on time. */
fun Khatma.standing(today: Long): String? = daysBehind(today).let { late ->
    if (late > 0) sayCount(R.plurals.khatma_late, late) else daysAhead(today).takeIf { it > 0 }?.let { sayCount(R.plurals.khatma_ahead, it) }
}

data class FinishedKhatma(val title: String, val startedOn: Long, val finishedOn: Long, val days: Int)
data class KhatmaState(val active: Khatma? = null, val finished: List<FinishedKhatma> = emptyList())

internal object KhatmaCodec {
    fun encode(state: KhatmaState): String = JSONObject().put("v", 1).apply {
        state.active?.let { k ->
            put("active", JSONObject().put("id", k.id).put("title", k.title).put("juz", k.scope.startJuz).put("whole", k.scope.completesMushaf)
                .put("ends", JSONArray(k.ends)).put("started", k.startedOn).put("finished", JSONArray(k.finishedOn))
                .put("anchorIndex", k.anchorIndex).put("anchorDay", k.anchorDay).put("reminder", k.reminderMinutes ?: -1).put("page", k.resumePage ?: 0).put("merged", k.merged).put("riwayah", k.riwayah.storageValue).put("print", k.print.storageValue)
                .put("seam", k.seam?.let { JSONArray().put(it.first).put(it.second.key) } ?: JSONObject.NULL))
        }
        put("history", JSONArray().apply { state.finished.forEach { put(JSONObject().put("title", it.title).put("from", it.startedOn).put("to", it.finishedOn).put("days", it.days)) } })
    }.toString()

    fun decode(raw: String?): KhatmaState {
        if (raw.isNullOrBlank()) return KhatmaState()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return KhatmaState()
        val active = runCatching { root.optJSONObject("active")?.let(::khatma) }.getOrNull()
        val rows = root.optJSONArray("history") ?: JSONArray()
        val history = (0 until rows.length()).mapNotNull { index -> runCatching {
            val row = rows.getJSONObject(index)
            FinishedKhatma(row.getString("title").take(80), row.getLong("from"), row.getLong("to"), row.getInt("days")).also { check(it.finishedOn >= it.startedOn && it.days in 1..240) }
        }.getOrNull() }
        return KhatmaState(active, history)
    }

    private fun khatma(row: JSONObject): Khatma {
        val scope = KhatmaScope(row.getInt("juz"), row.getBoolean("whole"))
        val ends = row.getJSONArray("ends").let { array -> (0 until array.length()).map(array::getInt) }
        val finished = row.getJSONArray("finished").let { array -> (0 until array.length()).map(array::getLong) }
        check(ends.size in 1..240 && ends.last() == scope.totalQuarters && ends.first() > 0 && ends.zipWithNext().all { (a, b) -> b > a && b - a <= MAX_WIRD_QUARTERS })
        check(ends.first() <= MAX_WIRD_QUARTERS && finished.size <= ends.size && finished.zipWithNext().all { (a, b) -> b >= a })
        val riwayah = Riwayah.from(row.optString("riwayah")) ?: Riwayah.HAFS
        val print = MushafEdition.of(riwayah).firstOrNull { it.storageValue == row.optString("print") } ?: MushafEdition.madinah(riwayah)
        return Khatma(row.getString("id"), row.getString("title").take(80), scope, ends, row.getLong("started"), finished,
            row.getInt("anchorIndex").also { check(it in 0..ends.size) }, row.getLong("anchorDay"),
            row.getInt("reminder").takeIf { it in 0 until 1440 }, row.getInt("page").takeIf { it in 1..print.structure.pages },
            row.optInt("merged").coerceIn(0, 240), riwayah,
            row.optJSONArray("seam")?.let { it.getInt(0) to checkNotNull(AyahRef.parse(it.getString(1), riwayah)) }, print)
    }
}
