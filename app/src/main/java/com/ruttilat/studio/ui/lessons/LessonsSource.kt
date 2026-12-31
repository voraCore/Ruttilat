package com.ruttilat.studio.ui.lessons

import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.eachIn
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.Repeated
import com.ruttilat.studio.ui.listening.catalog
import com.ruttilat.studio.ui.listening.httpsListeningUrl
import com.ruttilat.studio.ui.listening.latinName
import com.ruttilat.studio.ui.listening.listeningResponse
import com.ruttilat.studio.ui.listening.plain
import com.ruttilat.studio.ui.listening.unescaped
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A publisher of lessons told as data, like the publishers of recitation. The list names the lecturers, a lecturer's page the series, and a series
 * its lessons. What repeats is given with its id, its name, a picture and, in [note], what is written beside it.
 */
internal class LessonsDescription(
    val site: String,
    val name: String,
    val website: String,
    val lecturers: String,
    val lecturer: Repeated,
    val series: Repeated,
    val lesson: Repeated,
    val note: Regex,
    /** How a lesson that is heard names its file in the list. One without it is watched, and its own page names the file. */
    val sound: Regex,
    val film: Regex,
    /** The publisher's word for a series that is watched. */
    val watched: Regex,
)

internal data class Lecturer(val site: String, val id: String, val name: String, val portrait: String?, val series: Int?) {
    val latin: String get() = latinName(id.substringBefore('/'))
}
internal data class LessonSeries(val id: String, val title: String, val picture: String?, val watched: Boolean, val lessons: Int?)
/** [id] is the address of its page. [lengthMs] is what the publisher writes. [sound] is null for a lesson that is watched. */
internal data class Lesson(val id: String, val title: String, val lengthMs: Long?, val sound: String?, val picture: String?)

internal val describedLessons = listOf(
    LessonsDescription("assabile.com", "Assabile.com", "https://ar.assabile.com/lessons",
        lecturers = "https://ar.assabile.com/lessons",
        lecturer = Repeated(Regex("""<a class="person" href="/[a-z0-9-]+(?:/lessons)?">.*?</a>""", RegexOption.DOT_MATCHES_ALL), id = Regex("""href="/([^"]+)""""), name = Regex("<b>(.*?)</b>", RegexOption.DOT_MATCHES_ALL),
            more = Regex("""src="(/media/portraits/[^"]+)"""")),
        series = Repeated(Regex("""<a class="person" href="/[a-z0-9-]+/lessons/[^"/]+">.*?</a>""", RegexOption.DOT_MATCHES_ALL), id = Regex("""href="/([^"]+)""""), name = Regex("<b>(.*?)</b>", RegexOption.DOT_MATCHES_ALL),
            more = Regex("""src="(/media/series/[^"]+)"""")),
        lesson = Repeated(Regex("""<li\b[^>]*>\s*<a href="/[a-z0-9-]+/lessons/[^"/]+/episode-[^"]+">.*?</li>""", RegexOption.DOT_MATCHES_ALL), id = Regex("""<a href="/([^"]+)""""), name = Regex("<b>(.*?)</b>", RegexOption.DOT_MATCHES_ALL),
            more = Regex("""src="(/media/lessons/[^"]+)"""")),
        note = Regex("<small>([^<]+)</small>"),
        sound = Regex(""""src":"([^"]+)""""),
        film = Regex("""<video\b[^>]*\bsrc="([^"]+)""""),
        watched = Regex("مرئي")),
)

/** Reads any publisher that has a [LessonsDescription]. */
internal class DescribedLessons(val site: LessonsDescription, private val cache: PublicAssetCache) {
    suspend fun lecturers(): List<Lecturer> = cache.catalog(site.lecturers, 2 * 1024 * 1024, list = true) { html -> site.lecturers(html).ifEmpty { throw ToldIOException(say(R.string.lessons_failed)) } }
    suspend fun series(lecturer: String): List<LessonSeries> = cache.catalog(address(lecturer), 2 * 1024 * 1024) { html -> site.series(html).ifEmpty { throw ToldIOException(say(R.string.lessons_failed)) } }
    suspend fun lessons(series: String): List<Lesson> = cache.catalog(address(series), 3 * 1024 * 1024) { html -> site.lessons(html).ifEmpty { throw ToldIOException(say(R.string.lessons_failed)) } }

    /** The film of a lesson that is watched. The publisher names it on the lesson's page alone. */
    suspend fun film(lesson: Lesson): String {
        val page = listeningResponse(address(lesson.id), 1024 * 1024)
        return withContext(Dispatchers.Default) { site.film(page) } ?: throw ToldIOException(say(R.string.source_address_failed))
    }

    /** The file of a lesson in the player's own queue. */
    suspend fun sound(track: ListeningTrackId): String = lessons(track.readerId.removePrefix(LESSONS)).firstOrNull { it.id == track.chapterId.removePrefix(LESSON) }?.sound
        ?: throw ToldIOException(say(R.string.source_address_failed))

    private fun address(path: String): String = URI(site.website).resolve("/$path").toString()
}

private const val LESSONS = "lessons/"
private const val LESSON = "lesson/"
/** A lesson is played, queued and kept by the same player as a recitation, and is told from one by its id. */
internal val ListeningTrackId.isLesson: Boolean get() = readerId.startsWith(LESSONS)

internal fun LessonsDescription.track(lecturer: Lecturer, series: LessonSeries, lesson: Lesson) = ListeningTrack(
    ListeningTrackId(site, LESSONS + series.id, LESSON + lesson.id), lesson.title, lecturer.name, series.title, name, lecturer.portrait, "$site:${lecturer.id}")

private fun LessonsDescription.address(raw: String): String? = runCatching { URI(website).resolve(raw.replace("\\/", "/")).toString() }.getOrNull()?.let(::httpsListeningUrl)

private class Named(val id: String, val name: String, val picture: String?, val note: String?, val html: String)
private fun LessonsDescription.named(list: Repeated, html: String): List<Named> = list.each.eachIn(html).mapNotNull { block ->
    val inside = block.value
    val id = list.id.find(inside)?.groupValues?.get(1) ?: return@mapNotNull null
    val name = list.name.find(inside)?.groupValues?.get(1)?.let(::plain)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
    Named(id, name, list.more?.find(inside)?.groupValues?.get(1)?.let { address(it) }, note.find(inside)?.groupValues?.get(1)?.let(::plain), inside)
}.distinctBy { it.id }.toList()

internal fun LessonsDescription.lecturers(html: String): List<Lecturer> = named(lecturer, html).map { Lecturer(site, it.id, it.name, it.picture, it.note?.let(::countIn)) }
internal fun LessonsDescription.series(html: String): List<LessonSeries> = named(series, html).map { LessonSeries(it.id, it.name, it.picture, it.note?.let(watched::containsMatchIn) == true, it.note?.let(::countIn)) }
internal fun LessonsDescription.lessons(html: String): List<Lesson> = named(lesson, html).map { row ->
    Lesson(row.id, row.name, row.note?.let(::lengthIn), sound.find(row.html.unescaped())?.groupValues?.get(1)?.let { address(it) }, row.picture)
}
internal fun LessonsDescription.film(page: String): String? = film.eachIn(page).mapNotNull { address(it.groupValues[1].unescaped()) }.distinct().singleOrNull()

private val figure = Regex("\\d+")
/** Arabic writes one and two in words. A number that cannot be read is not shown. */
internal fun countIn(note: String): Int? {
    figure.find(note)?.let { return it.value.toIntOrNull() }
    val words = note.split(' ', '،', ',').filter(String::isNotBlank)
    return when { words.any { it == "واحد" || it == "واحدة" } -> 1; words.lastOrNull()?.endsWith("ان") == true -> 2; else -> null }
}
private val clock = Regex("(?:(\\d+):)?(\\d{1,2}):(\\d{2})")
internal fun lengthIn(note: String): Long? = clock.matchEntire(note.trim())?.let { (it.groupValues[1].ifEmpty { "0" }.toLong() * 3600 + it.groupValues[2].toLong() * 60 + it.groupValues[3].toLong()) * 1000 }?.takeIf { it > 0 }
