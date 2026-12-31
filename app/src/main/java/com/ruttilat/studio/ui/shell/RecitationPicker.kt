package com.ruttilat.studio.ui.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.ui.listening.shownTitle
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.ui.listening.ListeningChapter
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningReader
import com.ruttilat.studio.ui.listening.ListeningViewModel
import com.ruttilat.studio.ui.listening.ReaderTiming
import com.ruttilat.studio.ui.listening.ReciterSheet
import com.ruttilat.studio.ui.listening.action
import kotlinx.coroutines.launch

/** What to play once the reader is known. Without [from] the request only changes the remembered reader. */
internal data class RecitationRequest(val from: AyahRef? = null, val until: AyahRef? = null, val openPlayer: Boolean = false) {
    companion object {
        val Saver = listSaver<RecitationRequest?, String>(
            save = { request -> request?.let { listOf(it.from?.key.orEmpty(), it.until?.key.orEmpty(), it.openPlayer.toString()) } ?: emptyList() },
            restore = { if (it.size < 3) null else RecitationRequest(AyahRef.restore(it[0]), AyahRef.restore(it[1]), it[2] == "true") })
        fun surah(surah: Int, riwayah: Riwayah) = RecitationRequest(AyahRef(surah, 1), AyahRef(surah, riwayah.mushaf.ayahCount(surah)), openPlayer = true)
    }
}

/**
 * Recordings of this narration that the Mushaf can follow. Most publishers say so in their lists. The rest, and the recordings that lack
 * some chapters, are asked one by one and join the list as they answer. The second value tells that some have not answered yet.
 */
@Composable
private fun followingReaders(listening: ListeningViewModel, readers: List<ListeningReader>, riwayah: Riwayah, chapter: String?): Pair<List<ListeningReader>, Boolean> {
    val (known, open) = remember(readers, riwayah, chapter) {
        readers.filter { !it.isArchive && (chapter == null || it.supportsChapter(chapter)) && (it.follows(riwayah) || !it.needsEditions && it.riwayah == riwayah) }
            .partition { it.follows(riwayah) && (chapter == null || it.needsEditions || it.chapterIds?.size == 114 || it.timedChapterIds?.contains(chapter) == true || it.sourceId in wholeVerseSources) }
    }
    val answered = remember(riwayah, chapter) { mutableStateMapOf<String, ReaderTiming?>() }
    // The list grows as the sources answer. A question that was asked is not put off by the next of them, or the first readers would wait for the last source.
    val asked = remember(riwayah, chapter) { mutableSetOf<String>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(open) {
        open.filter { asked.add(it.key) }.forEach { reader -> scope.launch { answered[reader.key] = listening.readerTiming(reader, chapter?.toIntOrNull()) } }
    }
    val found = answered.toMap()
    return remember(known, open, found) { known + open.mapNotNull { reader -> found[reader.key]?.let { reader.copy(timing = it) } } to open.any { it.key !in found } }
}

/** One file for each verse, so its bounds are those of the file. */
private val wholeVerseSources = setOf("everyayah.com", "alquran.cloud")

/** Reader choice for the Mushaf, the surah index and the daily wird. No reader is ever assumed for the user. */
@Composable
internal fun RecitationPicker(listening: ListeningViewModel, request: RecitationRequest, riwayah: Riwayah, savedKey: String?, onForget: () -> Unit,
    onReader: (ListeningReader) -> Unit, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { listening.loadFullCatalog() }
    val chapter = request.from?.surah?.let { ListeningChapter(it.toString(), MushafStructure.surahName(it), "", riwayah.mushaf.ayahCount(it)) }
    when (val catalog = listening.catalog) {
        is ListeningLoad.Ready -> followingReaders(listening, catalog.value.readers, riwayah, chapter?.id).let { (readers, asking) -> ReciterSheet(chapter, readers, onDismiss = onDismiss, onSelect = onReader, model = listening, asking = asking,
            title = if (chapter == null) say(R.string.reciter_mushaf, riwayah.shortLabel) else say(R.string.who_recites_surah, chapter.shownTitle), narration = riwayah, footer = {
                Column {
                    Text(say(R.string.choice_stays_mushaf_daily_reading_change), style = MaterialTheme.typography.bodySmall, color = Muted)
                    if (chapter == null && savedKey != null) TextButton({ onForget(); onDismiss() }, Modifier.heightIn(min = 48.dp).testTag("forget-default-reader")) { Text(say(R.string.remove_saved_reciter)) }
                }
            }) }
        is ListeningLoad.Error -> RuttilatSheet(onDismiss, title = say(R.string.choose_reciter)) {
            StateNotice(say(R.string.reciters_could_not_loaded), detail = catalog.message, action = say(R.string.try_again), onAction = listening::retryUnavailableSources)
        }
        else -> RuttilatSheet(onDismiss, title = say(R.string.choose_reciter)) { WorkingLine(say(R.string.loading_reciters_from_sources), Modifier.padding(bottom = 32.dp)) }
    }
}
