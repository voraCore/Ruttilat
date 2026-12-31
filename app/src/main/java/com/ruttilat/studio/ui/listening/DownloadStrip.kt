package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.ProgressRing
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.ui.more.downloadMegabytes

/** Whether a playlist has something to say about its files right now. */
internal fun ListeningDownloads.concerns(playlistId: String): Boolean =
    progress?.playlistId == playlistId || isWaiting(playlistId) || errors[playlistId] != null

/** What a playlist's files are doing, with the one or two things that can be done about it. */
@Composable
internal fun DownloadStrip(playlist: ListeningPlaylist, model: ListeningViewModel, modifier: Modifier = Modifier, title: String? = null) {
    val downloads = model.downloads
    val running = downloads.progress?.takeIf { it.playlistId == playlist.id }
    val waiting = downloads.waiting.firstOrNull { it.playlistId == playlist.id }?.tracks.orEmpty().size
    val error = downloads.errors[playlist.id]
    val held = downloads.held && waiting > 0
    if (running == null && waiting == 0 && error == null) return
    Plate(modifier.fillMaxWidth().testTag("download-strip-${playlist.id}"), padding = PaddingValues(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title ?: when {
                    running?.pausing == true -> say(R.string.stopping_download)
                    running != null -> say(R.string.item_progress, running.track.displayTitle(), numeral(running.completed + 1), numeral(running.total))
                    held -> say(R.string.download_paused_left, trackCount(waiting))
                    waiting > 0 -> say(R.string.waiting, trackCount(waiting))
                    else -> say(R.string.download_did_not_finish)
                }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    title != null && running != null -> say(R.string.item_progress, running.track.displayTitle(), numeral(running.completed + 1), numeral(running.total))
                    title != null && held -> say(R.string.paused_left, trackCount(waiting))
                    title != null && waiting > 0 -> say(R.string.waiting, trackCount(waiting))
                    else -> null
                }
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (running == null) error?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            when {
                running != null -> IconButton(downloads::pause, Modifier.size(48.dp).testTag("listening-pause-download"), enabled = !running.pausing) { Icon(Icons.Outlined.Pause, say(R.string.pause_download)) }
                held -> IconButton(downloads::resume, Modifier.size(48.dp).testTag("listening-resume-download")) { Icon(Icons.Outlined.PlayArrow, say(R.string.continue_download)) }
                error != null && waiting == 0 -> TextButton({ model.downloadTracks(playlist.id, downloads.failed[playlist.id].orEmpty().keys.ifEmpty { playlist.tracks.mapTo(hashSetOf()) { it.id } }) },
                    Modifier.heightIn(min = 48.dp).testTag("listening-retry-download")) { Text(say(R.string.try_again)) }
            }
            if (running != null || waiting > 0) IconButton({ downloads.cancel(playlist.id) }, Modifier.size(48.dp).testTag("listening-cancel-download")) { Icon(Icons.Outlined.Close, say(R.string.cancel_download), tint = Muted) }
        }
        if (running != null) {
            val transfer by running.transfer.progress.collectAsState()
            val share = running.share()
            val bar = Modifier.fillMaxWidth().padding(end = 10.dp, top = 6.dp)
            if (share == null) LinearProgressIndicator(bar) else LinearProgressIndicator({ share }, bar)
            Text(listOfNotNull(share?.let { say(R.string.percent, numeral((it * 100).toInt())) }, say(R.string.received, downloadMegabytes(transfer.downloadedBytes)), transfer.totalBytes?.let { say(R.string.of_total, downloadMegabytes(it)) }).joinToString(" · "),
                Modifier.padding(top = 4.dp).testTag("download-transfer-progress"), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

/** A recording's place in the download, as a small mark at the end of its row. */
@Composable
internal fun RecordingMark(state: RecordingState, model: ListeningViewModel, modifier: Modifier = Modifier) {
    when (state) {
        RecordingState.REMOTE -> Unit
        RecordingState.STORED -> Icon(Icons.Outlined.DownloadDone, say(R.string.saved_device), modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        RecordingState.WAITING -> Icon(Icons.Outlined.Schedule, say(R.string.waiting_download), modifier.size(18.dp), tint = Muted)
        RecordingState.FAILED -> Icon(Icons.Outlined.ErrorOutline, say(R.string.could_not_downloaded), modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
        RecordingState.ARRIVING -> {
            val transfer = model.downloads.progress?.transfer?.progress?.collectAsState()
            ProgressRing((transfer?.value?.activePercent ?: 0) / 100f, modifier.size(22.dp).semantics { contentDescription = say(R.string.downloading_now) }, stroke = 2.5.dp,
                track = MaterialTheme.colorScheme.outlineVariant, color = MaterialTheme.colorScheme.primary)
        }
    }
}
