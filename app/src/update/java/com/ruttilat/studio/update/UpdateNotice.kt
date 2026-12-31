package com.ruttilat.studio.update

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.ruttilat.studio.BuildConfig
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.TextButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Appears while a newer file arrives, until the reader installs it, and once after the app was replaced. */
@Composable
fun UpdateNotice(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state = Updates.state
    val shown = state is UpdateState.Offered || state is UpdateState.Loading || state is UpdateState.Ready
    AnimatedVisibility(shown, modifier) { UpdateCard(state, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
    if (Updates.renewed) LaunchedEffect(Unit) { Updates.told(context) }
    AnimatedVisibility(Updates.renewed && !shown, modifier) {
        Plate(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("update-done"), padding = PaddingValues(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconSeat(Icons.Outlined.CheckCircle)
                Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(say(R.string.update_done), style = MaterialTheme.typography.titleMedium)
                    Text(say(R.string.update_done_about), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                TextButton({ Updates.dismissRenewed() }, Modifier.heightIn(min = 48.dp).testTag("update-done-seen")) { Text(say(R.string.understood)) }
            }
        }
    }
}

/** The row of the More screen: which file is installed, and a way to ask for a later one. */
@Composable
fun UpdateEntry() {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    val installed = remember(InterfaceText.language) { installedLabel(context) }
    RuttilatRow(say(R.string.update_check), Modifier.testTag("check-for-update"), when (Updates.state) {
        is UpdateState.Offered, is UpdateState.Ready -> say(R.string.update_found)
        is UpdateState.Loading -> say(R.string.update_loading)
        else -> installed
    }, leading = { IconSeat(Icons.Outlined.SystemUpdate) }, trailing = { ForwardMark() }) { open = true }
    if (open) RuttilatSheet({ open = false }, title = say(R.string.update_title), scrolls = true) {
        LaunchedEffect(Unit) { if (Updates.state !is UpdateState.Offered && Updates.state !is UpdateState.Ready) Updates.check(context) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 32.dp).testTag("update-sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            UpdateCard(Updates.state, Modifier)
            Text(say(R.string.update_installed, installed), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

@Composable
private fun UpdateCard(state: UpdateState, modifier: Modifier) {
    val context = LocalContext.current
    val occupied = Updates.occupied()
    Plate(modifier.fillMaxWidth().testTag("update-notice")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconSeat(when (state) { UpdateState.Latest, UpdateState.None -> Icons.Outlined.CheckCircle; UpdateState.Unreachable -> Icons.Outlined.CloudOff; else -> Icons.Outlined.SystemUpdate })
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(when (state) {
                    is UpdateState.Loading -> say(R.string.update_loading)
                    is UpdateState.Ready -> say(R.string.update_ready)
                    is UpdateState.Offered -> say(R.string.update_found)
                    UpdateState.Looking -> say(R.string.update_looking)
                    UpdateState.Unreachable -> say(R.string.update_unreachable)
                    UpdateState.Latest, UpdateState.None -> say(R.string.update_latest)
                }, style = MaterialTheme.typography.titleMedium)
                when (state) {
                    is UpdateState.Offered -> if (state.broken) say(R.string.update_broken) else say(R.string.update_size, megabytes(state.release.size))
                    is UpdateState.Loading -> say(R.string.update_progress, numeral((state.fraction * 100).toInt()), megabytes(state.release.size))
                    is UpdateState.Ready -> say(if (state.opening) R.string.update_opening else if (state.refused) R.string.update_refused else if (occupied) R.string.update_waits else R.string.update_keeps)
                    UpdateState.Unreachable -> say(R.string.update_unreachable_about)
                    else -> null
                }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) }
            }
        }
        val wide = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp)
        when (state) {
            UpdateState.Looking -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            is UpdateState.Loading -> LinearProgressIndicator({ state.fraction }, Modifier.fillMaxWidth().padding(top = 12.dp))
            is UpdateState.Offered -> Button({ Updates.fetch(context) }, wide.testTag("update-download")) { Text(say(R.string.update_download)) }
            is UpdateState.Ready -> {
                Button({ Updates.replace(context) }, wide.testTag("update-install"), enabled = !occupied && !state.opening) { Text(say(R.string.update_install)) }
                // Some phones refuse an app that installs. Their own browser may still bring the same file.
                if (state.refused) TextButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, state.release.url.toUri())) } },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("update-browser")) { Text(say(R.string.update_browser)) }
            }
            else -> OutlinedButton({ Updates.check(context) }, wide.testTag("update-again")) { Text(say(if (state == UpdateState.Unreachable) R.string.try_again else R.string.update_again)) }
        }
    }
}

/** The version, and the moment its file was built: a file may be replaced under the same number. */
private fun installedLabel(context: Context): String {
    val build = runCatching { UpdateStore(context).installed().second }.getOrDefault(0)
    val locale = InterfaceText.language.locale
    val pattern = if (InterfaceText.language == AppLanguage.ARABIC) "d MMMM yyyy" else DateFormat.getBestDateTimePattern(locale, "dMMMMyyyy")
    val moment = Date(build * 1_000)
    return say(R.string.update_version, BuildConfig.VERSION_NAME, SimpleDateFormat(pattern, locale).format(moment).numerals(), SimpleDateFormat("HH:mm", Locale.ROOT).format(moment).numerals())
}

private fun megabytes(bytes: Long) = numeral(((bytes + 524_288) / 1_048_576).toInt())
