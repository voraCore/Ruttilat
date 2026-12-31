package com.ruttilat.studio.ui.mushaf

import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.mushaf.VerseMeaning
import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ruttilat.studio.R
import com.ruttilat.studio.RuttilatApplication
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.khatma.KhatmaStore
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.MushafDownload
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.mushaf.MushafPages
import com.ruttilat.studio.data.mushaf.MushafSearch
import com.ruttilat.studio.data.mushaf.MushafStore
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.VerseCommentary
import com.ruttilat.studio.data.mushaf.WarshMushaf
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.tell
import com.ruttilat.studio.data.told
import com.ruttilat.studio.ui.listening.ListeningChapter
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningVersePosition
import com.ruttilat.studio.ui.listening.activeAt
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.currentAt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Reading state. Sound always belongs to the shared listening session, so the player and the page agree. */
class MushafViewModel(application: Application) : AndroidViewModel(application) {
    val pages = MushafPages.from(application)
    val store = MushafStore.from(application)
    val khatma = KhatmaStore.from(application)
    val commentary = VerseCommentary(application)
    val meaning = VerseMeaning(application)
    val search = MushafSearch(application)
    val download = MushafDownload(pages, search, viewModelScope)
    internal val listening = (application as RuttilatApplication).listening

    var preparingAudio by mutableStateOf(false)
        private set
    var audioError by mutableStateOf<String?>(null)
        private set
    private var stopAfter: AyahRef? = null
    private var request: Job? = null

    init {
        // The wird is counted by the pages that are open, also after an update brought another print.
        store.state.value.takeIf { it.chosen != null }?.let { khatma.setPrint(it.edition) }
        // Warsh is read from the app itself, so its first page opens at once.
        viewModelScope.launch { store.state.map { it.riwayah }.distinctUntilChanged().collect { if (it == Riwayah.WARSH) WarshMushaf.ready(application) } }
    }

    /** The narration of the Mushaf, the wird and new projects. Place and progress are kept. */
    fun choose(riwayah: Riwayah) {
        // The voice of one narration does not go on over the page of another.
        if (listening.spokenRiwayah.let { it != null && it != riwayah } && listening.playback.showsPause) listening.pausePlayback()
        store.choose(riwayah)
        khatma.setPrint(store.state.value.edition)
    }

    /** A choice of narration by its Mushaf. Hafs keeps the drawing it was last read in. */
    fun read(edition: MushafEdition) { if (edition == MushafEdition.MADANI) choose(Riwayah.HAFS) else open(edition) }

    /** One print of the Mushaf, in whichever narration it is. */
    fun open(edition: MushafEdition) {
        store.setEdition(edition)
        choose(edition.riwayah)
    }

    private val riwayah by store.state.map { it.riwayah }.distinctUntilChanged().let { narration ->
        mutableStateOf(store.state.value.riwayah).also { held -> viewModelScope.launch { narration.collect { held.value = it } } }
    }

    /** The verse and word under the recitation, whichever screen started it, in the narration it is recited in. */
    private val heard: RecitedMark? by derivedStateOf {
        val state = listening.playback
        val surah = state.track?.id?.chapterId?.chapterOrdinal() ?: return@derivedStateOf null
        if (state.awaitingResume || state.phase == ListeningPhase.ERROR || state.phase == ListeningPhase.ENDED ||
            state.inOpening || listening.openingText != null || listening.spokenRiwayah == null) return@derivedStateOf null
        val verse = (listening.synchronizedText as? ListeningLoad.Ready)?.value?.activeAt(state)
        if (verse != null) {
            val clock = verse.timing.words.lastOrNull { state.positionMs in it.startMs until it.endMs }
                ?: verse.timing.words.lastOrNull { it.startMs <= state.positionMs }
            RecitedMark(AyahRef(surah, verse.timing.number), clock?.wordIndex, verse.words.size)
        } else (listening.versePositions as? ListeningLoad.Ready)?.value?.currentAt(state)?.let { RecitedMark(AyahRef(surah, it.number), null) }
    }

    /** The same while it recites the Mushaf that is open. */
    val recited: RecitedMark? by derivedStateOf { heard.takeIf { listening.spokenRiwayah == riwayah } }

    /** Opens the Mushaf of the recitation that is heard, and gives the page it has reached. The recitation goes on, and nothing is chosen for the reader. */
    fun openHeard(): Int? {
        val surah = listening.playback.track?.id?.chapterId?.chapterOrdinal() ?: return null
        val at = heard?.ref ?: AyahRef(surah, listening.restingAyah ?: 1)
        store.visit(listening.spokenRiwayah ?: return null)
        return store.state.value.structure.pageOf(at)
    }

    /** Something plays that recites another narration, so this page offers its own recitation instead of steering that one. */
    val hearsAnother: Boolean get() = listening.spokenRiwayah.let { it != null && it != riwayah }

    init {
        viewModelScope.launch {
            snapshotFlow { recited?.ref }.collect { ref ->
                val end = stopAfter ?: return@collect
                if (ref != null && ref > end) {
                    stopAfter = null
                    listening.pausePlayback()
                }
            }
        }
    }

    fun listen(readerKey: String, from: AyahRef, until: AyahRef? = null, onStarted: () -> Unit = {}) {
        request?.cancel()
        audioError = null
        preparingAudio = true
        request = viewModelScope.launch {
            try {
                val reader = listening.findReader(readerKey) ?: tell(say(R.string.chosen_reciter_could_not_reached_check))
                val riwayah = store.state.value.riwayah
                val narrated = listening.riwayahOf(reader, from.surah)
                checkTold(narrated == riwayah) { say(R.string.recording_not_riwayah_choose_reciter_from, riwayah.label) }
                val recorded = listening.recordedChapters(reader) ?: tell(say(R.string.surahs_edition_could_not_checked_try))
                checkTold(from.surah.toString() in recorded) { say(R.string.edition_has_no_surah_choose_another, MushafStructure.surahName(from.surah)) }
                val tracks = (from.surah..(until?.surah ?: 114)).filter { it.toString() in recorded }.map { surah ->
                    reader.track(ListeningChapter(surah.toString(), MushafStructure.surahName(surah), "", riwayah.mushaf.ayahCount(surah)))
                }
                stopAfter = until
                listening.playFromVerse(tracks, 0, from.ayah)
                onStarted()
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { audioError = error.told() ?: say(R.string.recitation_could_not_start_try_again) }
            finally { preparingAudio = false }
        }
    }

    fun clearAudioError() { audioError = null }

    fun toggleBookmark(ref: AyahRef) {
        val state = store.state.value
        val removed = state.bookmarks.filter { it.placeIn(state.riwayah) == ref }
        store.toggleBookmark(ref)
        val place = say(R.string.verse_reference, MushafStructure.surahName(ref.surah), state.structure.verseNumeral(ref))
        if (removed.isEmpty()) Notices.tell(say(R.string.bookmark_saved, place))
        else Notices.offer(say(R.string.bookmark_removed, place), undo = { store.restore(removed, null, null) })
    }
    fun cancelListen() { request?.cancel() }

    /** Moves inside the open recording when it already covers the verse. */
    fun seekTo(ref: AyahRef): Boolean {
        val track = listening.playback.track ?: return false
        if (hearsAnother) return false
        if (track.id.chapterId.chapterOrdinal() != ref.surah || !listening.playback.canChooseVerse) return false
        val position: ListeningVersePosition = (listening.versePositions as? ListeningLoad.Ready)?.value?.firstOrNull { it.number == ref.ayah } ?: return false
        stopAfter = null
        listening.seekVerse(track.id, position)
        if (!listening.playback.showsPause) listening.resumePlayback()
        return true
    }
}
