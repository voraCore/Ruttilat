package com.ruttilat.studio.ui.studio

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.ruttilat.studio.R
import com.ruttilat.studio.data.DownloadTransfer
import com.ruttilat.studio.data.DownloadTransferProgress
import com.ruttilat.studio.data.OwnContent
import com.ruttilat.studio.data.OwnRecitation
import com.ruttilat.studio.data.StudioSourceAudioResolver
import com.ruttilat.studio.data.TimingWork
import com.ruttilat.studio.data.TimingWorks
import com.ruttilat.studio.data.VoiceLevels
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.TimingLayer
import com.ruttilat.studio.data.TimingLayers
import com.ruttilat.studio.data.LEAST_LAYER_MS
import com.ruttilat.studio.data.draw
import com.ruttilat.studio.data.edgesFor
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.soundLength
import com.ruttilat.studio.data.spokenWeight
import com.ruttilat.studio.data.toTimeAnew
import com.ruttilat.studio.data.told
import com.ruttilat.studio.data.voiceFrom
import com.ruttilat.studio.data.voiceUntil
import com.ruttilat.studio.studio.ActiveTransfers
import com.ruttilat.studio.studio.Transfer
import com.ruttilat.studio.studio.Waveform
import com.ruttilat.studio.ui.listening.ListeningDownloadStore
import com.ruttilat.studio.ui.listening.withoutPictures
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The recording whose verses are being timed by hand, and all that is done with it. It outlives a turned screen, and what was timed outlives the app: every
 * step is kept as soon as it is made.
 */
internal class VerseTimer(private val application: Application, private val scope: CoroutineScope, private val own: OwnContent, private val sources: () -> StudioSourceAudioResolver) {
    enum class Stage { BRINGING, READY, FAILED }

    private val works = TimingWorks.from(application)
    private val downloads by lazy { ListeningDownloadStore(application) }
    var work by mutableStateOf<TimingWork?>(null); private set
    var stage by mutableStateOf(Stage.BRINGING); private set
    var progress by mutableStateOf<DownloadTransferProgress?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    /** The voice as far as it was measured, and whether that is all of it. */
    var voice by mutableStateOf<VoiceLevels?>(null); private set
    var measured by mutableStateOf(false); private set
    /** The layer in hand, by its place among all of them. */
    var selected by mutableIntStateOf(0)
    var playing by mutableStateOf(false); private set
    /** Where the recitation stands. While it plays, [heardAt] is closer. */
    var positionMs by mutableLongStateOf(0L); private set
    /** The part of the recording in which layers are drawn. */
    var from by mutableStateOf<Long?>(null)
    var until by mutableStateOf<Long?>(null)
    var drawing by mutableStateOf(false); private set
    var keeping by mutableStateOf(false); private set
    /** How much of the sound is written, where it has to be written anew. */
    var kept by mutableStateOf<Int?>(null); private set
    /** The layer the last touch began. The next touch ends it. */
    var tapped by mutableStateOf<Int?>(null); private set
    var notice by mutableStateOf<String?>(null)
    private var player: ExoPlayer? = null
    private var opening: Job? = null
    private var stopping: Job? = null
    private class Step(val work: TimingWork, val selected: Int)
    private val past = mutableStateListOf<Step>()
    private val undone = mutableStateListOf<Step>()
    private var held: Step? = null

    /** The page is drawn once more after its work was let go, so the last of it stays readable. */
    private var last: TimingWork? = null
    private val shown: TimingWork get() = checkNotNull(work ?: last)
    val layers: TimingLayers get() = shown.layers
    val canGoBack: Boolean get() = past.isNotEmpty()
    val canGoOn: Boolean get() = undone.isNotEmpty()
    val title: String get() = say(R.string.surah_named, brief)
    /** The same without the word before the name, for where there is little room. */
    val brief: String get() = shown.let { "${MushafStructure.surahName(it.surahId)} ${numeral(it.first)}" + if (it.last > it.first) "–${numeral(it.last)}" else "" }

    fun open(next: TimingWork) {
        if (work?.id == next.id) return
        close()
        work = next
        selected = next.layers.nextEmpty ?: 0
        prepare()
    }
    fun timeAnew(item: OwnRecitation) { scope.launch { open(works.all().firstOrNull { it.corrects == item.id } ?: item.toTimeAnew(System.currentTimeMillis())) } }

    fun prepare() {
        val asked = work ?: return
        stage = Stage.BRINGING; error = null; progress = null
        opening?.cancel()
        opening = scope.launch {
            try {
                works.keep(asked)
                val transfer = DownloadTransfer()
                val watching = launch { transfer.progress.collectLatest { now ->
                    progress = now
                    ActiveTransfers.set(KEY, Transfer(say(R.string.bringing_recording), now.activePercent ?: 0, 100, null))
                } }
                val sound = try { withContext(transfer) { works.bring(asked, sources(), downloads) } } finally { watching.cancel(); ActiveTransfers.set(KEY, null) }
                val length = withContext(Dispatchers.IO) { soundLength(sound) }
                work = checkNotNull(work).let { now -> now.copy(layers = now.layers.copy(lengthMs = maxOf(length, now.layers.lastPlacedMs))) }
                prepare(Uri.fromFile(sound))
                stage = Stage.READY
                measure(asked, Uri.fromFile(sound).toString())
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { error = failure.told() ?: say(R.string.recording_not_brought); stage = Stage.FAILED }
        }
    }

    private suspend fun measure(asked: TimingWork, sound: String) {
        fun show(now: VoiceLevels, all: Boolean) {
            if (work?.id != asked.id) return
            voice = now; measured = all
            val length = now.levels.size * now.stepMs
            // A file may say less of its length than it holds. What was measured is what is heard.
            if (length > layers.lengthMs || all && length in 1..<layers.lengthMs && length >= layers.lastPlacedMs) work = checkNotNull(work).let { it.copy(layers = it.layers.copy(lengthMs = length)) }
        }
        val before = works.voice(asked)
        if (before != null && before.levels.size * before.stepMs > layers.lengthMs * 9 / 10) { show(before, true); return }
        try { Waveform.voice(application, sound) { now -> withContext(Dispatchers.Main) { show(now, false) } }.let { all -> show(all, true); works.keepVoice(asked, all) } }
        catch (cancel: CancellationException) { throw cancel }
        // The verses can be timed by the ear alone.
        catch (_: Exception) { measured = true }
    }

    @OptIn(UnstableApi::class)
    private fun prepare(sound: Uri) {
        player?.release()
        player = ExoPlayer.Builder(application).build().withoutPictures().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    playing = player.playWhenReady && player.playbackState in setOf(Player.STATE_READY, Player.STATE_BUFFERING)
                    if (!playing) positionMs = player.currentPosition.coerceAtLeast(0)
                }
                override fun onPlayerError(failure: PlaybackException) { notice = say(R.string.recording_not_played) }
            })
            setMediaItem(MediaItem.fromUri(sound), positionMs)
            prepare()
        }
    }

    /** The moment that is heard now. */
    fun heardAt(): Long = player?.takeIf { playing }?.currentPosition?.coerceAtLeast(0) ?: positionMs
    fun play() { stopping?.cancel(); player?.let { if (it.playbackState == Player.STATE_ENDED) it.seekTo(0); it.play() } }
    fun pause() { stopping?.cancel(); player?.pause() }
    fun toggle() = if (playing) pause() else play()
    fun seek(toMs: Long) { stopping?.cancel(); val to = toMs.coerceIn(0, layers.lengthMs); positionMs = to; player?.seekTo(to) }
    fun playFrom(fromMs: Long) { seek(fromMs); play() }
    fun playPart(fromMs: Long, untilMs: Long) {
        playFrom(fromMs)
        stopping = scope.launch { while (heardAt() < untilMs) { delay(8); if (!playing && player?.playbackState != Player.STATE_BUFFERING) return@launch }; player?.pause() }
    }

    /** Everything until [release] is one step back. */
    fun hold() { if (held == null) held = Step(shown, selected) }
    fun release() { held?.let { if (it.work.layers != layers) { past += it; undone.clear() } }; held = null; keep() }
    fun change(make: (TimingLayers) -> TimingLayers?): Boolean {
        val next = make(layers) ?: return false
        return replace(shown.copy(layers = next, changedAt = System.currentTimeMillis()))
    }
    private fun replace(next: TimingWork): Boolean {
        val before = work ?: return false
        if (next.layers == before.layers && next.surahId == before.surahId) return false
        if (held == null) { past += Step(before, selected); undone.clear() }
        work = next
        selected = selected.coerceIn(0, next.layers.layers.lastIndex)
        if (tapped.let { it != null && next.layers.layers.getOrNull(it)?.empty != false }) tapped = null
        if (held == null) keep()
        return true
    }
    fun back() { val step = past.removeLastOrNull() ?: return; undone += Step(shown, selected); show(step) }
    fun forth() { val step = undone.removeLastOrNull() ?: return; past += Step(shown, selected); show(step) }
    private fun show(step: Step) {
        val now = checkNotNull(work)
        work = step.work.copy(layers = step.work.layers.copy(lengthMs = maxOf(now.layers.lengthMs, step.work.layers.lastPlacedMs)), changedAt = System.currentTimeMillis())
        selected = step.selected.coerceIn(0, layers.layers.lastIndex); tapped = null
        keep()
    }
    private fun keep() { val now = work ?: return; scope.launch { try { works.keep(now) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { notice = say(R.string.device_save_failed) } } }

    /** Other verses, or another surah, for the same recording. */
    fun cover(surah: Int, range: IntRange, basmalah: Boolean, inOrder: Boolean) { val now = work ?: return; pause(); replace(now.over(surah, range, basmalah, inOrder).copy(changedAt = System.currentTimeMillis())); selected = selected.coerceIn(0, layers.layers.lastIndex); tapped = null }

    /** What was heard when a finger came down at [touchedAt], on the clock of the device. Where the recitation stands still, that is the moment itself. */
    fun heardThen(touchedAt: Long?, leadMs: Int) = (heardAt() - if (playing) (if (touchedAt == null) 0 else (SystemClock.uptimeMillis() - touchedAt).coerceIn(0, 400)) + leadMs else 0).coerceAtLeast(0)

    /** The layer in hand begins at the moment that is heard, whether the recitation runs or stands. */
    fun beginHere(touchedAt: Long? = null, leadMs: Int = 0): Boolean {
        val index = selected
        val at = heardThen(touchedAt, leadMs)
        val prior = layers.layers.getOrNull(index - 1)
        val done = change { all -> all.begin(index, at)?.let { made ->
            // What was still open is ended by this. The silence that led here belongs to none of the two.
            if (prior?.begun == true && !all.joins) made.part(index - 1, voice).let { parted -> parted.copy(layers = parted.layers.mapIndexed { i, one -> if (i == index) one.copy(startMs = made.layers[index].startMs) else one }) } else made
        } }
        if (!done && layers.layers[index].startMs != at) notice = say(R.string.layer_has_no_room)
        return done
    }
    fun endHere(touchedAt: Long? = null, leadMs: Int = 0): Boolean {
        val index = selected
        val at = heardThen(touchedAt, leadMs)
        if (layers.layers[index].empty) { notice = say(R.string.layer_begins_first); return false }
        val done = change { it.end(index, at) }
        if (!done && layers.layers[index].endMs != at) notice = say(if (at <= checkNotNull(layers.layers[index].startMs)) R.string.layer_ends_before_it_begins else R.string.layer_has_no_room)
        return done
    }
    /** One touch after another: the first begins the layer in hand, the next ends it, and begins the one after it where layers meet. */
    fun touch(touchedAt: Long, leadMs: Int): Boolean {
        val index = selected
        val layer = layers.layers[index]
        if (tapped != index && !layer.begun) return beginHere(touchedAt, leadMs).also { if (it) tapped = index }
        val at = heardThen(touchedAt, leadMs)
        val meets = layers.joins && index < layers.layers.lastIndex
        hold()
        val done = endHere(touchedAt, leadMs)
        if (done) {
            tapped = null
            if (index < layers.layers.lastIndex) { selected = index + 1; if (meets && (layers.layers[index + 1].startMs == at || change { it.begin(index + 1, at)?.join(index) })) tapped = index + 1 }
        }
        release()
        return done
    }
    /** The layer ends and nothing begins: a silence, a bow, a supplication. */
    fun rest(touchedAt: Long, leadMs: Int): Boolean {
        val index = selected
        val at = heardThen(touchedAt, leadMs)
        return change { all -> all.copy(joins = false).end(index, at)?.let { made -> made.copy(joins = all.joins, layers = made.layers.mapIndexed { i, one -> if (i == index) one.copy(joined = false) else one }) } }
            .also { if (it) { tapped = null; if (index < layers.layers.lastIndex) selected = index + 1 } }
    }

    /** The layer in hand in parts that begin at these [words]. Their moments are guessed from the length of their words, and wait to be heard. */
    fun divide(words: List<Int>, texts: TimedText, index: Int = selected) {
        val layer = layers.layers.getOrNull(index) ?: return
        val count = texts.count(layer.verse)
        val all = layer.words ?: 1..count
        val begins = (listOf(all.first) + words.filter { it > all.first && it <= all.last }).distinct().sorted()
        val weights = begins.mapIndexed { at, first -> spokenWeight(texts.text(layer.copy(words = first..((begins.getOrNull(at + 1) ?: (all.last + 1)) - 1)))) }
        change { it.parted(index, begins, count, layer.edgesFor(voice, weights)) }
    }
    /** Every word of the layer in hand becomes a layer of its own. A verse that was divided is put together first. */
    fun cutIntoWords(texts: TimedText) {
        val layer = layers.layers[selected]
        if (layer.words != null && layer.words.first == layer.words.last) return
        divide((layer.words ?: 1..texts.count(layer.verse)).toList(), texts)
    }
    /** The verse is parted before [word]. Where the recitation stands inside the layer, the sound is parted there, and otherwise where the length of the words says. */
    fun cutBefore(index: Int, word: Int, texts: TimedText) {
        val layer = layers.layers.getOrNull(index) ?: return
        val at = heardAt()
        if (layer.placed && at - checkNotNull(layer.startMs) > 300 && checkNotNull(layer.endMs) - at > LEAST_LAYER_MS) change { it.cut(index, word, texts.count(layer.verse), at, true) }
        else divide(listOf(word), texts, index)
    }

    /** Draws a layer for all that has no place set by hand. [text] gives the words of a layer. */
    fun draw(text: (TimingLayer) -> String) {
        val sound = voice ?: return
        val start = layers
        if (drawing) return
        drawing = true
        scope.launch {
            try {
                val (begins, ends) = reach(sound)
                val made = withContext(Dispatchers.Default) { start.draw(sound, begins, ends) { spokenWeight(text(it)) } }
                if (made == null) notice = say(R.string.layers_not_drawn)
                else if (layers == start) { pause(); change { made }; tapped = null; layers.layers.indexOfFirst { it.placed && !it.sure }.takeIf { it >= 0 }?.let { selected = it; seek(checkNotNull(layers.layers[it].startMs)) } }
            } finally { drawing = false }
        }
    }
    /** Where layers are drawn: what was chosen, or from the first voice to the last. */
    fun reach(sound: VoiceLevels): Pair<Long, Long> {
        val begins = from ?: sound.voiceFrom(0)
        return begins to (until?.takeIf { it > begins } ?: sound.voiceUntil(layers.lengthMs))
    }

    /** Makes the recitation of these verses, and lets go of the work. [beside] keeps the one that was timed anew as it is, and makes another. */
    fun finish(title: String, verses: IntRange, beside: Boolean = false, onDone: (OwnRecitation, TimingWork) -> Unit) {
        val whole = work ?: return
        val done = whole.copy(layers = whole.layers.only(verses), first = maxOf(1, verses.first), last = verses.last)
        val sound = works.sound(whole) ?: run { notice = say(R.string.recording_not_brought); return }
        if (keeping || !done.layers.complete) return
        pause()
        keeping = true; kept = null
        scope.launch {
            try {
                val item = own.keepTimed(done, sound, title, beside) { percent -> scope.launch { if (keeping) kept = percent } }
                works.delete(whole)
                close()
                onDone(item, done)
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Exception) { notice = failure.told() ?: say(R.string.device_save_failed) }
            finally { keeping = false; kept = null }
        }
    }

    /** Leaves the page. What was timed stays among the unfinished ones, unless nothing was. */
    fun close() {
        val left = work
        if (left != null) last = left
        opening?.cancel(); stopping?.cancel()
        player?.release(); player = null
        work = null; voice = null; measured = false; playing = false; positionMs = 0; from = null; until = null; error = null; notice = null; past.clear(); undone.clear(); held = null; drawing = false; tapped = null
        if (left != null && left.layers.untouched) scope.launch { works.delete(left) }
    }

    private companion object { const val KEY = "verse-timing" }
}
