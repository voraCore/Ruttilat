package com.ruttilat.studio.ui.mushaf

import androidx.compose.ui.platform.LocalContext
import com.ruttilat.studio.data.KeepingChoice
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.whole
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafDownloadState
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.tightRow
import com.ruttilat.studio.ui.more.storedDownloadSize

/** The chosen Mushaf, offered above the index until all of its pages are on the device. */
@Composable
internal fun OfflineMushaf(model: MushafViewModel, modifier: Modifier = Modifier) {
    val state by model.store.state.collectAsState()
    val download by model.download.state.collectAsState()
    // Changing the edition while the other one is arriving leaves the card with what is arriving.
    val edition = download.edition.takeIf { download.running } ?: state.edition
    LaunchedEffect(edition) { model.download.refresh(edition) }
    val here = download.takeIf { it.edition == edition }
    val stored = here?.stored ?: 0
    val running = download.running
    Plate(modifier.fillMaxWidth().testTag("offline-mushaf"), padding = PaddingValues(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconSeat(Icons.AutoMirrored.Outlined.MenuBook)
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(say(R.string.whole_mushaf_without_connection), style = MaterialTheme.typography.titleMedium, maxLines = 3, autoSize = MaterialTheme.typography.titleMedium.whole())
                Text(when {
                    running -> progressText(download)
                    stored > 0 -> say(R.string.pages_saved, numeral(stored), numeral(edition.structure.pages))
                    else -> say(R.string.about_mb, edition.label, numeral(edition.approximateMegabytes))
                }, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            if (running) PauseButton(model)
            // On a narrow screen or in large type the words need the width more than the button does.
            else if (tightRow(360.dp)) FilledTonalIconButton({ model.download.start(edition) }, Modifier.size(52.dp).testTag("start-mushaf-download")) {
                Icon(Icons.Outlined.FileDownload, if (stored > 0) say(R.string.resume_download_mushaf) else say(R.string.download_whole_mushaf))
            } else FilledTonalButton({ model.download.start(edition) }, Modifier.padding(end = 6.dp).heightIn(min = 48.dp).testTag("start-mushaf-download")) { Text(if (stored > 0) say(R.string.resume_mushaf) else say(R.string.download)) }
        }
        if (running || stored > 0) LinearProgressIndicator({ here?.fraction ?: 0f }, Modifier.fillMaxWidth().padding(top = 12.dp, end = 8.dp))
        here?.error?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** Opens the reader on the page where it was left. */
val LocalMushafDoor = staticCompositionLocalOf<() -> Unit> { {} }

/** Every Mushaf of the app in one place: what is on the device, what can be brought to it, and the one of Warsh that came with the app. */
@Composable
internal fun MushafShelf(model: MushafViewModel, modifier: Modifier = Modifier, onOpened: () -> Unit = {}) {
    val download by model.download.state.collectAsState()
    val keeping by KeepingChoice.from(LocalContext.current).state.collectAsState()
    val door = LocalMushafDoor.current
    var deleting by rememberSaveable { mutableStateOf<MushafEdition?>(null) }
    val editions = MushafEdition.entries.filter { it.unavailableReason == null }
    val kept by produceState(emptyMap<MushafEdition, Pair<Int, Long>>(), download.running, download.stored.takeIf { !download.running }) {
        if (!download.running) value = editions.filter { !it.bundled }.associateWith { model.pages.storedPages(it) to model.pages.storedBytes(it) }
    }
    RowGroup(modifier.testTag("mushaf-shelf")) {
        editions.forEach { edition ->
            val running = download.running && download.edition == edition
            val (stored, bytes) = kept[edition] ?: (0 to 0L)
            val complete = !running && stored == edition.structure.pages
            RuttilatRow(edition.label, Modifier.testTag("shelf-${edition.storageValue}"), subtitle = when {
                edition.bundled -> say(R.string.mushaf_comes_with_app)
                running -> progressText(download)
                complete -> say(R.string.mushaf_on_device, storedDownloadSize(bytes))
                stored > 0 -> say(R.string.pages_saved, numeral(stored), numeral(edition.structure.pages))
                keeping.pages -> say(R.string.pages_when_opened, numeral(edition.approximateMegabytes))
                else -> say(R.string.pages_by_download, numeral(edition.approximateMegabytes))
            }, leading = { IconSeat(if (edition.bundled || complete) Icons.Outlined.OfflinePin else Icons.AutoMirrored.Outlined.MenuBook) }, trailing = if (edition.bundled) null else { {
                Row {
                    if (running) PauseButton(model)
                    else if (!complete) IconButton({ model.download.start(edition) }, Modifier.size(48.dp).testTag("shelf-download-${edition.storageValue}"), enabled = !download.running) {
                        Icon(Icons.Outlined.FileDownload, say(if (stored > 0) R.string.resume_download_of else R.string.download_of, edition.label))
                    }
                    if (!running && stored > 0) IconButton({ deleting = edition }, Modifier.size(48.dp).testTag("shelf-delete-${edition.storageValue}")) { Icon(Icons.Outlined.DeleteOutline, say(R.string.delete_mushaf_pages_from_device), tint = Muted) }
                }
            } }, onClickLabel = say(R.string.open_mushaf)) {
                model.open(edition)
                onOpened()
                door()
            }
            if (running) LinearProgressIndicator({ download.fraction }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp))
            download.error?.takeIf { download.edition == edition }?.let { Text(it, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
    deleting?.let { edition -> AlertDialog({ deleting = null }, title = { Text(say(R.string.delete_mushaf_pages)) },
        text = { Text(say(R.string.delete_pages_about, edition.label, numeral(kept[edition]?.first ?: 0))) },
        confirmButton = { TextButton({ deleting = null; model.download.remove(edition) }, Modifier.heightIn(min = 48.dp).testTag("shelf-delete-confirm")) { Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ deleting = null }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } }) }
}

private fun progressText(download: MushafDownloadState): String =
    say(R.string.pages_progress, numeral(download.stored), numeral(download.pages), numeral((download.fraction * 100).toInt()))

@Composable
private fun PauseButton(model: MushafViewModel) = IconButton(model.download::pause, Modifier.size(48.dp).testTag("pause-mushaf-download")) { Icon(Icons.Outlined.Pause, say(R.string.pause_download)) }

/** The bytes every edition keeps, for the page that adds up what the app holds. */
internal suspend fun MushafViewModel.storedBytes(): Long = MushafEdition.entries.filter { !it.bundled }.sumOf { pages.storedBytes(it) } + search.storedBytes()
