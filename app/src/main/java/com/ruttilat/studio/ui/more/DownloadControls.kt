package com.ruttilat.studio.ui.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.DownloadTransferProgress
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.data.numeral
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.floor

@Composable
internal fun DownloadProgressDetails(
    transfer: DownloadTransferProgress,
    fraction: Float? = null,
    singleBody: Boolean = false,
) {
    val knownTotal = transfer.totalBytes ?: transfer.activeTotalBytes?.takeIf { singleBody }
    val byteProgress = transfer.fraction ?: knownTotal?.takeIf { it > 0 }?.let { transfer.activeBytes.toFloat() / it }
    val progress = byteProgress ?: fraction
    val percent = progress?.let(::downloadPercentage) ?: say(R.string.percentage_not_available)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        val transferred = say(R.string.downloaded, downloadMegabytes(transfer.downloadedBytes))
        val label = if (byteProgress == null && knownTotal == null && fraction != null) say(R.string.steps, percent) else percent
        Text("$label · $transferred", style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("download-transfer-progress"))
        Text(if (knownTotal != null) say(R.string.total_size, downloadMegabytes(knownTotal))
            else say(R.string.total_size_not_known_yet), style = MaterialTheme.typography.bodySmall, color = Muted)
        if (knownTotal == null) transfer.activeTotalBytes?.let {
            Text(say(R.string.files_being_downloaded, downloadPercentage(transfer.activeBytes.toFloat() / it), downloadMegabytes(it)),
                style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

internal fun storedDownloadSize(bytes: Long): String = when {
    bytes < 1_000 -> say(R.string.bytes, numeral(bytes.toInt()))
    bytes < 999_500 -> say(R.string.kilobytes, numeral(((bytes + 500) / 1_000).toInt()))
    bytes >= 1_000_000_000 -> say(R.string.gigabytes, decimal(bytes / 1_000_000_000.0, 1))
    bytes >= 100_000_000 -> say(R.string.megabytes, numeral((bytes / 1_000_000).toInt()))
    else -> downloadMegabytes(bytes)
}

internal fun downloadMegabytes(bytes: Long): String {
    if (bytes in 1..9_999) return say(R.string.under_0_01_mb)
    return say(R.string.megabytes, decimal(bytes / 1_000_000.0, 2))
}

private fun downloadPercentage(fraction: Float): String = say(R.string.percent, numeral(floor(fraction.coerceIn(0f, 1f) * 100).toInt()))

private fun decimal(value: Double, places: Int): String =
    NumberFormat.getNumberInstance(if (InterfaceText.language == AppLanguage.ARABIC) Locale.forLanguageTag("ar-u-nu-arab") else InterfaceText.language.locale)
        .apply { maximumFractionDigits = places }.format(value)
