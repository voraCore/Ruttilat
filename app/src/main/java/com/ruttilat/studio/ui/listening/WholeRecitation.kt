package com.ruttilat.studio.ui.listening

import androidx.annotation.StringRes
import android.net.ConnectivityManager
import android.os.StatFs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.surahsLabel
import com.ruttilat.studio.ui.more.storedDownloadSize

/** How much of the Mushaf to keep. A whole recitation can pass a gigabyte, so its shorter shares stand beside it. */
internal enum class RecitationShare(@StringRes private val labelId: Int, @StringRes private val playlistId: Int, val from: Int) {
    ALL(R.string.whole_mushaf, R.string.mushaf, 1), MUFASSAL(R.string.from_surah_qaf_nas, R.string.al_mufassal, 50), AMMA(R.string.juz_amma, R.string.juz_amma, 78);

    val label: String get() = say(labelId)
    val playlist: String get() = say(playlistId)
}

private class ShareSize(val known: Long, val waiting: Int, val unknown: Int)

/** One edition kept on the device, with its real size from the source before anything starts. */
@Composable
internal fun WholeRecitationSheet(model: ListeningViewModel, reader: ListeningReader? = null, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf(reader) }
    LaunchedEffect(Unit) { model.loadFullCatalog() }
    val edition = chosen
    if (edition == null) {
        when (val catalog = model.catalog) {
            is ListeningLoad.Ready -> ReciterSheet(null, catalog.value.readers.filterNot { it.isArchive }, model, onDismiss, onSelect = { chosen = it }, title = say(R.string.by_which_reciter))
            is ListeningLoad.Error -> RuttilatSheet(onDismiss, title = say(R.string.by_which_reciter)) { StateNotice(say(R.string.reciters_could_not_loaded), detail = catalog.message, action = say(R.string.try_again), onAction = model::retryUnavailableSources) }
            else -> RuttilatSheet(onDismiss, title = say(R.string.by_which_reciter)) { WorkingLine(say(R.string.loading_reciters_from_sources), Modifier.padding(bottom = 32.dp)) }
        }
        return
    }
    LaunchedEffect(edition.key) { model.loadReader(edition) }
    RuttilatSheet(onDismiss, title = say(R.string.download_recitation), scrolls = true) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            ListeningReciterAvatar(edition.portraitUrl, Modifier.size(56.dp), edition.personKey.hashCode())
            Column(Modifier.weight(1f)) {
                Text(edition.voice, style = MaterialTheme.typography.titleLarge)
                Text(edition.editionLabel(), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
        when (val result = model.recordingsForReader(edition)) {
            is ListeningLoad.Ready -> {
                val tracks = remember(result.value) { result.value.filter { it.id.chapterId.chapterOrdinal() != null && it.id.ayahs == null }.distinctBy { it.id } }
                if (tracks.isEmpty()) StateNotice(say(R.string.no_complete_surahs_edition), Modifier.padding(bottom = 16.dp), action = say(R.string.another_reciter), onAction = { chosen = null })
                else Shares(tracks, model) { share, wanted -> model.downloadRecitation(edition, share, wanted); onDismiss() }
            }
            is ListeningLoad.Error -> StateNotice(result.message, Modifier.padding(bottom = 16.dp), action = say(R.string.try_again), onAction = { model.loadReader(edition) })
            else -> WorkingLine(say(R.string.loading_reciters_surahs), Modifier.padding(bottom = 32.dp))
        }
    }
}

@Composable
private fun Shares(tracks: List<ListeningTrack>, model: ListeningViewModel, onDownload: (RecitationShare, List<ListeningTrack>) -> Unit) {
    val context = LocalContext.current.applicationContext
    val free = remember { runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(0L) }
    val metered = remember { runCatching { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true }.getOrDefault(false) }
    // Short surahs are asked about first, so the smaller shares know their size soonest.
    val shares = remember(tracks) {
        RecitationShare.entries.associateWith { share -> tracks.filter { checkNotNull(it.id.chapterId.chapterOrdinal()) >= share.from } }
            .filter { (share, wanted) -> wanted.isNotEmpty() && (share == RecitationShare.ALL || wanted.size < tracks.size) }
    }
    val sizes = remember(tracks) { mutableStateMapOf<ListeningTrackId, Long>() }
    LaunchedEffect(tracks) { model.downloads.measure(tracks.sortedByDescending { it.id.chapterId.chapterOrdinal() }) { id, size -> sizes[id] = size ?: -1 } }
    var selected by rememberSaveable { mutableStateOf(RecitationShare.ALL) }
    val share = selected.takeIf { it in shares } ?: RecitationShare.ALL
    fun sizeOf(wanted: List<ListeningTrack>): ShareSize {
        val answers = wanted.map { sizes[it.id] }
        return ShareSize(answers.sumOf { (it ?: 0L).coerceAtLeast(0L) }, answers.count { it == null }, answers.count { it == -1L })
    }
    Column(Modifier.selectableGroup()) {
        shares.forEach { (option, wanted) ->
            val size = sizeOf(wanted)
            Row(Modifier.fillMaxWidth().selectable(option == share, role = Role.RadioButton) { selected = option }.heightIn(min = 64.dp).testTag("recitation-share-${option.name}")
                .padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(option == share, null)
                Column(Modifier.weight(1f)) {
                    Text(if (option == RecitationShare.ALL && wanted.size < 114) say(R.string.every_recorded_surah) else option.label, style = MaterialTheme.typography.titleMedium)
                    Text(surahsLabel(wanted.size), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                Text(when {
                    size.waiting > 0 -> say(R.string.calculating)
                    size.unknown == wanted.size -> say(R.string.not_stated)
                    size.unknown > 0 -> say(R.string.more_than, storedDownloadSize(size.known))
                    else -> storedDownloadSize(size.known)
                }, style = MaterialTheme.typography.titleMedium, color = if (size.waiting > 0) Muted else MaterialTheme.colorScheme.primary)
            }
        }
    }
    val wanted = shares.getValue(share)
    val needed = sizeOf(wanted).known
    val fits = free <= 0 || needed < free
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!fits) Text(say(R.string.not_enough_space_device_has_free, storedDownloadSize(free)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        else Text((if (metered) say(R.string.metered_connection) else "") + (if (free > 0) say(R.string.device_has_free, storedDownloadSize(free)) else "") +
            say(R.string.whole_recitation_note), style = MaterialTheme.typography.bodyMedium, color = Muted)
        Button({ onDownload(share, wanted) }, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("start-whole-recitation"), enabled = fits) {
            Icon(Icons.Outlined.FileDownload, null, Modifier.size(20.dp)); Text(say(R.string.download_count, surahsLabel(wanted.size)), Modifier.padding(start = 8.dp))
        }
    }
}
