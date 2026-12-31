package com.ruttilat.studio.data.news

import java.util.Calendar
import java.util.TimeZone
import org.json.JSONObject

/** Something the maker of Ruttilat tells those who use it: news of the app, or an update that comes. */
internal data class AppNews(
    val id: String, val kind: String, val atMs: Long, val untilMs: Long?,
    val titles: Map<String, String>, val bodies: Map<String, String>,
    val link: String? = null, val buttons: Map<String, String> = emptyMap(),
) {
    fun title(language: String) = titles.said(language)
    fun body(language: String) = bodies.said(language)
    /** The words of the button, and none where it leads nowhere. */
    fun button(language: String) = if (link == null || buttons.isEmpty()) null else buttons.said(language)
    /** Whose page the button opens, so that it is seen before it is touched. */
    val host: String? get() = link?.removePrefix("https://")?.substringBefore('/')?.removePrefix("www.")
    fun isDue(nowMs: Long) = atMs <= nowMs && (untilMs == null || untilMs > nowMs)

    companion object {
        const val SOON = "soon"
        const val UPDATE = "update"
        const val NEWS = "news"
        private fun Map<String, String>.said(language: String) = this[language] ?: this["ar"] ?: values.first()

        /** What the site gives out. News of a kind that this version does not know are plain news to it, and what is not whole is left out. */
        fun read(text: String): List<AppNews>? = runCatching {
            val root = JSONObject(text)
            require(root.getInt("schema") == 1)
            val rows = root.getJSONArray("news")
            (0 until minOf(rows.length(), MOST)).mapNotNull { index -> runCatching { of(rows.getJSONObject(index)) }.getOrNull() }.distinctBy { it.id }.sortedByDescending { it.atMs }
        }.getOrNull()

        private fun of(row: JSONObject): AppNews {
            fun words(name: String, most: Int) = row.optJSONObject(name)?.let { all -> all.keys().asSequence().filter { it.length == 2 }.associateWith { all.getString(it).trim() }.filterValues { it.isNotEmpty() && it.length <= most } }.orEmpty()
            val titles = words("title", 120)
            val bodies = words("body", 1_000)
            require(titles.isNotEmpty() && bodies.isNotEmpty())
            val link = row.optString("link").takeIf { it.startsWith("https://") && it.length <= 500 && it.none(Char::isWhitespace) && '@' !in it.removePrefix("https://").substringBefore('/') }
            return AppNews(row.getString("id").also { require(it.matches(Regex("[0-9a-zA-Z-]{1,40}"))) }, row.optString("kind").takeIf { it in setOf(SOON, UPDATE) } ?: NEWS, row.getLong("at"), if (row.isNull("until")) null else row.getLong("until"),
                titles, bodies, link, if (link == null) emptyMap() else words("button", 40))
        }
        private const val MOST = 20
    }
}

/**
 * How the people who use Ruttilat are counted without knowing any of them. The phone itself remembers the day it was last counted on, and says only whether this
 * is its first time today, this week, this month or ever. So nothing that could name a phone has to be sent, and nothing is kept that could join two days.
 */
internal data class UseReport(val week: Boolean, val month: Boolean, val first: Boolean) {
    fun written(version: String, channel: String, language: String): String =
        JSONObject().put("week", week).put("month", month).put("new", first).put("version", version).put("channel", channel).put("language", language).toString()

    companion object {
        private const val DAY_MS = 86_400_000L
        /** The site counts by the clock of the world, so every phone does. */
        fun day(nowMs: Long): Long = Math.floorDiv(nowMs, DAY_MS)
        /** Null while this day was counted already. A clock that was set back counts nothing twice. */
        fun due(countedDay: Long?, nowMs: Long): UseReport? {
            val today = day(nowMs)
            if (countedDay == null) return UseReport(week = true, month = true, first = true)
            if (today <= countedDay) return null
            // The first day of the count of days was a Thursday, and a week begins on Monday.
            return UseReport(Math.floorDiv(today + 3, 7L) != Math.floorDiv(countedDay + 3, 7L), monthOf(today) != monthOf(countedDay), first = false)
        }
        private fun monthOf(day: Long): Int = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = day * DAY_MS }.let { it.get(Calendar.YEAR) * 12 + it.get(Calendar.MONTH) }
    }
}
