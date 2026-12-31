package com.ruttilat.studio.ui.lessons

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal data class Film(val lecturer: Lecturer, val series: LessonSeries, val lesson: Lesson, val loading: Boolean = true, val playing: Boolean = false, val ended: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0, val error: String? = null)

/** The lessons and the film that is watched. What is only heard goes to the app's player, so it goes on behind other pages and in the background. */
class LessonsViewModel(application: Application) : AndroidViewModel(application) {
    private val sites = PublicAssetCache.from(application).let { cache -> describedLessons.map { DescribedLessons(it, cache) } }
    private val places = LessonPlaces(application)
    internal var lecturers by mutableStateOf<ListeningLoad<List<Lecturer>>>(ListeningLoad.Idle)
        private set
    private val series = mutableStateMapOf<String, ListeningLoad<List<LessonSeries>>>()
    private val lessons = mutableStateMapOf<String, ListeningLoad<List<Lesson>>>()
    internal var film by mutableStateOf<Film?>(null)
        private set
    internal var player by mutableStateOf<ExoPlayer?>(null)
        private set
    private var opening: Job? = null

    internal val publishers: String get() = sites.joinToString { it.site.name }
    internal fun seriesOf(lecturer: String) = series[lecturer] ?: ListeningLoad.Idle
    internal fun lessonsOf(id: String) = lessons[id] ?: ListeningLoad.Idle
    /** Where a film was left, or null for one that was not begun or was seen to its end. */
    internal fun placeIn(lesson: Lesson): Long? { keptPlaces; return places.of(lesson.id) }
    private var keptPlaces by mutableIntStateOf(0)

    internal fun loadLecturers() = load(lecturers, { lecturers = it }) { sites.flatMap { it.lecturers() } }
    internal fun loadSeries(lecturer: Lecturer) = load(seriesOf(lecturer.id), { series[lecturer.id] = it }) { siteOf(lecturer).series(lecturer.id) }
    internal fun loadLessons(lecturer: Lecturer, id: String) = load(lessonsOf(id), { lessons[id] = it }) { siteOf(lecturer).lessons(id) }
    private fun siteOf(lecturer: Lecturer) = sites.first { it.site.site == lecturer.site }

    private fun <T> load(now: ListeningLoad<T>, put: (ListeningLoad<T>) -> Unit, read: suspend () -> T) {
        if (now is ListeningLoad.Ready || now == ListeningLoad.Loading) return
        put(ListeningLoad.Loading)
        viewModelScope.launch {
            put(try { ListeningLoad.Ready(withTimeout(40_000) { read() }) } catch (cancel: CancellationException) {
                if (!isActive) throw cancel
                ListeningLoad.Error(say(R.string.lessons_failed))
            } catch (error: Exception) { ListeningLoad.Error(error.told() ?: say(R.string.lessons_failed)) })
        }
    }

    internal fun track(lecturer: Lecturer, series: LessonSeries, lesson: Lesson): ListeningTrack = siteOf(lecturer).site.track(lecturer, series, lesson)

    internal fun watch(lecturer: Lecturer, series: LessonSeries, lesson: Lesson) {
        if (film?.lesson?.id == lesson.id && film?.error == null) return
        keepPlace()
        film = Film(lecturer, series, lesson, durationMs = lesson.lengthMs ?: 0)
        opening?.cancel()
        player?.stop()
        opening = viewModelScope.launch {
            try {
                val address = withTimeout(30_000) { siteOf(lecturer).film(lesson) }
                val screen = player ?: created().also { player = it }
                screen.setMediaItem(MediaItem.fromUri(address), places.of(lesson.id) ?: 0)
                screen.prepare()
                screen.play()
                while (isActive) {
                    film = film?.copy(positionMs = screen.currentPosition, durationMs = screen.duration.takeIf { it > 0 } ?: film?.durationMs ?: 0)
                    delay(400)
                }
            } catch (cancel: CancellationException) { if (isActive) film = film?.copy(loading = false, error = say(R.string.lesson_could_not_open)); throw cancel }
            catch (error: Exception) { film = film?.copy(loading = false, error = error.told() ?: say(R.string.lesson_could_not_open)) }
        }
    }

    private fun created() = ExoPlayer.Builder(getApplication<Application>()).build().apply {
        // The same rule as every player: one sound at a time. The recitation stops when a film speaks, and the other way round.
        setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        setHandleAudioBecomingNoisy(true)
        addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                val ended = player.playbackState == Player.STATE_ENDED
                film = film?.copy(loading = player.playbackState == Player.STATE_BUFFERING, playing = player.isPlaying, ended = ended, positionMs = player.currentPosition)
                if (ended) film?.let { places.forget(it.lesson.id); keptPlaces++ } else if (!player.isPlaying) keepPlace()
            }
            override fun onPlayerError(error: PlaybackException) { film = film?.copy(loading = false, playing = false, error = say(R.string.lesson_could_not_open)) }
        })
    }

    /** The lessons before and after this one that are watched too. */
    internal fun around(film: Film): Pair<Lesson?, Lesson?> {
        val all = (lessonsOf(film.series.id) as? ListeningLoad.Ready)?.value.orEmpty().filter { it.sound == null }
        val at = all.indexOfFirst { it.id == film.lesson.id }
        return if (at < 0) null to null else all.getOrNull(at - 1) to all.getOrNull(at + 1)
    }

    internal fun playPause() {
        val screen = player ?: return
        when {
            screen.isPlaying || screen.playWhenReady && screen.playbackState == Player.STATE_BUFFERING -> screen.pause()
            screen.playbackState == Player.STATE_ENDED -> { screen.seekTo(0); screen.play() }
            else -> screen.play()
        }
    }
    internal fun pause() { player?.pause(); keepPlace() }
    internal fun seek(ms: Long) { player?.let { it.seekTo(ms.coerceIn(0, it.duration.coerceAtLeast(0))); film = film?.copy(positionMs = it.currentPosition, ended = false) } }
    internal fun again() { film?.let { film = null; watch(it.lecturer, it.series, it.lesson) } }

    internal fun leaveFilm() {
        keepPlace()
        opening?.cancel()
        player?.release()
        player = null
        film = null
    }

    private fun keepPlace() {
        val now = film ?: return
        val at = player?.currentPosition ?: return
        if (!now.ended && now.error == null && at > 10_000 && (now.durationMs == 0L || at < now.durationMs - 10_000)) { places.keep(now.lesson.id, at); keptPlaces++ }
    }

    override fun onCleared() = leaveFilm()
}

/** Where each film was left on this device. The oldest are let go. */
internal class LessonPlaces(context: Context) {
    private val kept = context.getSharedPreferences("lesson_places", Context.MODE_PRIVATE)
    fun of(id: String): Long? = kept.getString(id, null)?.substringBefore('@')?.toLongOrNull()
    fun forget(id: String) = kept.edit().remove(id).apply()
    fun keep(id: String, at: Long) {
        val edit = kept.edit().putString(id, "$at@${System.currentTimeMillis()}")
        val old = kept.all.entries.sortedBy { (it.value as? String)?.substringAfter('@')?.toLongOrNull() ?: 0 }
        old.take((old.size - 200).coerceAtLeast(0)).forEach { edit.remove(it.key) }
        edit.apply()
    }
}
