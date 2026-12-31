package com.ruttilat.studio.ui.listening

import androidx.annotation.StringRes
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.MetaChip
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.ValueRow
import kotlinx.coroutines.delay

internal enum class ListeningRepeat(@StringRes private val labelId: Int) {
    OFF(R.string.no_repeat), VERSE(R.string.repeat_verse), SURAH(R.string.repeat_surah);

    val label: String get() = say(labelId)
}

/** Stops the recitation by itself: at a moment on the device clock, or when the current recording ends. */
internal sealed interface SleepTimer {
    data class At(val elapsedMs: Long, val minutes: Int) : SleepTimer
    data object EndOfTrack : SleepTimer
}

internal val sleepMinutes = listOf(15, 30, 45, 60)

/**
 * Where a repeated verse begins again, or null while it is still being recited. Verses end where the publisher
 * starts the next one; a verse in its own file ends with that file.
 */
internal fun repeatedVerseRestart(positions: List<ListeningVersePosition>, verse: Int, part: Int, positionMs: Long, ended: Boolean): ListeningVersePosition? {
    val index = positions.indexOfFirst { it.number == verse }
    val target = positions.getOrNull(index) ?: return null
    if (ended) return target
    val next = positions.getOrNull(index + 1) ?: return null
    val passed = part > target.mediaItemIndex || next.mediaItemIndex == target.mediaItemIndex && positionMs >= next.positionMs
    return target.takeIf { passed }
}

/** The same two choices in the player and in the Mushaf. They belong to the session, so both always agree. */
@Composable
internal fun RecitationHabits(model: ListeningViewModel, modifier: Modifier = Modifier) {
    val repeatable = (model.versePositions as? ListeningLoad.Ready)?.value.orEmpty().isNotEmpty()
    Column(modifier.fillMaxWidth()) {
        ValueRow(say(R.string.repeat), ListeningRepeat.entries.map { it to it.label }, model.repeat, "repeat", offers = { it != ListeningRepeat.VERSE || repeatable || model.repeat == it }, name = { it.name.lowercase() },
            note = if (model.hasPlayback && !repeatable) say(R.string.repeating_verse_possible_when_source_publishes) else null, onSelect = model::changeRepeat)
        val times = listOf(NO_TIMER to say(R.string.no_timer)) + sleepMinutes.map { "$it" to say(R.string.minutes, numeral(it)) } + (AT_THE_END to say(R.string.end_recitation))
        ValueRow(say(R.string.stop_recitation_after), times, when (val timer = model.sleepTimer) { null -> NO_TIMER; is SleepTimer.At -> "${timer.minutes}"; SleepTimer.EndOfTrack -> AT_THE_END }, "sleep",
            offers = { it == NO_TIMER || model.hasPlayback }) { chosen -> if (chosen == AT_THE_END) model.sleepAtEndOfTrack() else model.setSleepTimer(chosen.toIntOrNull()) }
    }
}

private const val NO_TIMER = "off"
private const val AT_THE_END = "end"

/** Reminds the listener why a verse repeats or why the sound will stop. Empty while everything is at its normal value. */
@Composable
internal fun ActiveHabits(model: ListeningViewModel, modifier: Modifier = Modifier) {
    val timer = model.sleepTimer
    if (model.repeat == ListeningRepeat.OFF && timer == null) return
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer) { while (timer is SleepTimer.At) { now = SystemClock.elapsedRealtime(); delay(5_000) } }
    FlowRow(modifier.testTag("active-habits"), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (model.repeat != ListeningRepeat.OFF) MetaChip(say(R.string.repeating, model.repeat.label), icon = Icons.Outlined.RepeatOne)
        when (timer) {
            is SleepTimer.At -> MetaChip(say(R.string.stops_min, numeral((((timer.elapsedMs - now).coerceAtLeast(0) + 59_999) / 60_000).toInt())), icon = Icons.Outlined.Bedtime)
            SleepTimer.EndOfTrack -> MetaChip(say(R.string.stops_at_end_recitation), icon = Icons.Outlined.Bedtime)
            null -> Unit
        }
    }
}
