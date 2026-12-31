package com.ruttilat.studio.ui.studio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.SoundTrack
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.VoiceLook
import com.ruttilat.studio.data.VoiceTone
import com.ruttilat.studio.data.ayahNumeral
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.FilterStrip
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.studio.Filter
import com.ruttilat.studio.ui.RuttilatViewModel
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.delay

private val VoiceLook.label: String get() = say(when (this) {
    VoiceLook.ORIGINAL -> R.string.voice_original; VoiceLook.CLEAR -> R.string.voice_clear; VoiceLook.WARM -> R.string.voice_warm; VoiceLook.STEADY -> R.string.voice_steady
    VoiceLook.QUIETER_ROOM -> R.string.voice_quiet; VoiceLook.HALL -> R.string.voice_hall; VoiceLook.MOSQUE -> R.string.voice_mosque
})
private val bandNames get() = listOf(R.string.band_deep, R.string.band_warm, R.string.band_middle, R.string.band_clear, R.string.band_fine).map { say(it) }

/** What is done to the voice of this video. It begins with nothing, and everything a ready treatment sets can be seen and changed. */
@Composable
internal fun VoiceTool(vm: RuttilatViewModel, p: StudioProject) {
    val tone = p.mix.voice
    val done = vm::commitLiveEdit
    // The comparison ends with the page, so that nobody goes on hearing what the video will not hold.
    DisposableEffect(Unit) { onDispose { vm.hearOriginal(false) } }
    val seconds = say(R.string.seconds_suffix)
    if (!vm.editsAllVerses) {
        val ayah = vm.selectedEffectAyah
        LiveSlider(say(R.string.voice_level_verse, ayahNumeral(ayah)), tone.verses[ayah] ?: 0f, -24f..12f, " ${say(R.string.decibel)}", "voice-verse-level", .5f, onDone = done) { value ->
            vm.shapeVoice(true) { it.copy(verses = if (value == 0f) it.verses - ayah else it.verses + (ayah to value)) }
        }
        Note(say(R.string.voice_level_verse_about))
        VoiceMeter(vm)
        return
    }
    FilterStrip(Modifier.testTag("voice-looks")) {
        val worn = VoiceLook.of(tone)
        VoiceLook.entries.forEach { look -> FilterWord(look.label, look == worn, { vm.shapeVoice { look.over(it) } }, Modifier.testTag("voice-look-${look.id}")) }
    }
    Note(say(R.string.voice_treatment_about))
    VoiceMeter(vm)
    if (!tone.untouched) EditorToggle(say(R.string.hear_original), vm.hearsOriginal, vm::hearOriginal, "hear-original")
    LiveSlider(say(R.string.voice_level), tone.level, -24f..12f, " ${say(R.string.decibel)}", "voice-level", .5f, onDone = done) { value -> vm.shapeVoice(true) { it.copy(level = value) } }
    Equalizer(tone, { bands -> vm.shapeVoice(true) { it.copy(bands = bands) } }, done)
    LiveSlider(say(R.string.low_cut), tone.lowCut.toFloat(), 0f..300f, " ${say(R.string.hertz)}", "voice-low-cut", 10f, onDone = done) { value -> vm.shapeVoice(true) { it.copy(lowCut = value.toInt()) } }
    LiveSlider(say(R.string.even_voice), tone.even * 100, 0f..100f, say(R.string.percent_sign), "voice-even", 5f, onDone = done) { value -> vm.shapeVoice(true) { it.copy(even = value / 100) } }
    LiveSlider(say(R.string.hall_amount), tone.hall * 100, 0f..100f, say(R.string.percent_sign), "voice-hall", 5f, onDone = done) { value -> vm.shapeVoice(true) { it.copy(hall = value / 100) } }
    if (tone.hall > 0f) LiveSlider(say(R.string.hall_size), tone.hallSize * 100, 0f..100f, say(R.string.percent_sign), "voice-hall-size", 5f, onDone = done) { value -> vm.shapeVoice(true) { it.copy(hallSize = value / 100) } }
    LiveSlider(say(R.string.voice_comes), tone.fadeInMs / 1000f, 0f..10f, seconds, "voice-fade-in", .5f, onDone = done) { value -> vm.shapeVoice(true) { it.copy(fadeInMs = (value * 1000).toInt()) } }
    LiveSlider(say(R.string.voice_goes), tone.fadeOutMs / 1000f, 0f..10f, seconds, "voice-fade-out", .5f, onDone = done) { value -> vm.shapeVoice(true) { it.copy(fadeOutMs = (value * 1000).toInt()) } }
    if (tone != VoiceTone.NONE) TextButton({ vm.shapeVoice { VoiceTone.NONE } }, Modifier.heightIn(min = 48.dp).testTag("voice-reset")) { Text(say(R.string.reset)) }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = Muted)

/** How strong the voice is now, and whether it had to be held back. */
@Composable
private fun VoiceMeter(vm: RuttilatViewModel) {
    var level by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    val playing = vm.previewPlaying
    LaunchedEffect(playing) {
        if (!playing) { level = 0f; held = false; return@LaunchedEffect }
        var quiet = 0
        while (true) {
            val (peak, least) = vm.soundMeter()
            // From -48 decibels to the top, as the ear hears it rather than as the file counts it.
            val now = if (peak <= 0f) 0f else ((20 * log10(peak) + 48) / 48).coerceIn(0f, 1f)
            level = maxOf(now, level - .04f)
            if (least < .8f) { held = true; quiet = 0 } else if (++quiet > 20) held = false
            delay(50)
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(say(R.string.voice_now), style = MaterialTheme.typography.bodySmall, color = Muted)
        val base = MaterialTheme.colorScheme.surfaceContainerHighest
        val good = Accent
        val warm = Gold
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
        Canvas(Modifier.weight(1f).height(8.dp).testTag("voice-meter").semantics { progressBarRangeInfo = ProgressBarRangeInfo(level, 0f..1f) }) {
            val round = CornerRadius(size.height / 2)
            drawRoundRect(base, cornerRadius = round)
            val wide = size.width * level
            if (wide > size.height) drawRoundRect(if (level > .94f) warm else good, Offset(if (rtl) size.width - wide else 0f, 0f), Size(wide, size.height), round)
        }
    }
    if (held) Note(say(R.string.voice_held))
}

/** The five bands as one curve, low tones where the reading begins. The curve is worked out from the same filters that are heard. */
@Composable
private fun Equalizer(tone: VoiceTone, onChange: (List<Float>) -> Unit, onDone: () -> Unit) {
    var chosen by rememberSaveable { mutableIntStateOf(2) }
    val current by rememberUpdatedState(tone)
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onDone)
    val names = bandNames
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val line = MaterialTheme.colorScheme.outlineVariant
    val curve = Accent
    val mark = Gold
    val rate = 44_100
    // Even steps for the ear: from 40 hertz to 16 thousand.
    fun place(hertz: Float) = (log10(hertz / 40f) / log10(16_000f / 40f)).coerceIn(0f, 1f)
    Text(say(R.string.equalizer), style = MaterialTheme.typography.titleSmall)
    Canvas(Modifier.fillMaxWidth().height(132.dp).clip(MaterialTheme.shapes.small).background(base).testTag("equalizer").semantics { contentDescription = say(R.string.equalizer) }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val edge = 26.dp.toPx()
            fun x(index: Int) = size.width - edge - place(VoiceTone.BANDS[index].toFloat()) * (size.width - edge * 2)
            val band = VoiceTone.BANDS.indices.minBy { abs(x(it) - down.position.x) }
            chosen = band
            down.consume()
            var moved = false
            drag(down.id) { at ->
                at.consume(); moved = true
                val value = ((.5f - at.position.y / size.height) / .42f * 12f).coerceIn(-12f, 12f)
                change(current.bands.toMutableList().also { it[band] = (value * 2).toInt() / 2f })
            }
            if (moved) finish()
        }
    }) {
        val edge = 26.dp.toPx()
        fun x(hertz: Float) = size.width - edge - place(hertz) * (size.width - edge * 2)
        fun y(gain: Float) = size.height * (.5f - gain / 12f * .42f)
        for (gain in listOf(-12f, -6f, 0f, 6f, 12f)) drawLine(line.copy(alpha = if (gain == 0f) 1f else .4f), Offset(0f, y(gain)), Offset(size.width, y(gain)), 1.dp.toPx())
        val filters = Filter.of(tone, rate, 1)
        val path = Path()
        val steps = 90
        for (step in 0..steps) {
            val hertz = 40f * (400f).pow(step / steps.toFloat())
            val gain = filters.sumOf { it.answer(hertz, rate).toDouble() }.toFloat().coerceIn(-14f, 14f)
            if (step == 0) path.moveTo(x(hertz), y(gain)) else path.lineTo(x(hertz), y(gain))
        }
        drawPath(path, curve, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        VoiceTone.BANDS.forEachIndexed { index, hertz ->
            val at = Offset(x(hertz.toFloat()), y(tone.bands[index]))
            drawCircle(base, 10.dp.toPx(), at)
            drawCircle(if (index == chosen) mark else curve, if (index == chosen) 8.dp.toPx() else 6.dp.toPx(), at)
        }
    }
    FilterStrip { names.forEachIndexed { index, name -> FilterWord(name, index == chosen, { chosen = index }, Modifier.testTag("band-$index")) } }
    LiveSlider("${names[chosen]} · ${numeral(VoiceTone.BANDS[chosen])} ${say(R.string.hertz)}", tone.bands[chosen], -12f..12f, " ${say(R.string.decibel)}", "band-gain", .5f, onDone = onDone) { value -> onChange(tone.bands.toMutableList().also { it[chosen] = value }) }
}

/** The sounds beside the voice. One of them is open at a time. */
@Composable
internal fun TracksTool(vm: RuttilatViewModel, p: StudioProject) {
    val tracks = p.mix.tracks
    var again by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null) vm.addTrack(uri, again); again = null }
    fun pick(replace: String? = null) { again = replace; picker.launch(arrayOf("audio/*", "video/*")) }
    val open = tracks.firstOrNull { it.id == vm.heldTrack } ?: tracks.singleOrNull()
    if (tracks.isEmpty()) StateNotice(say(R.string.no_other_sounds), Modifier.overMargin(), say(R.string.other_sounds_about))
    else PanelCard {
        tracks.forEach { track ->
            Row(Modifier.fillMaxWidth().partedInGroup().selectable(track == open, role = Role.RadioButton) { vm.heldTrack = track.id }.testTag("sound-track-${tracks.indexOf(track)}").heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(track.name, style = MaterialTheme.typography.titleSmall, color = if (track == open) Accent else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Note(if (track.needsRelink) say(R.string.needs_linking, track.name) else "${clockOf(track.startMs)} – ${clockOf(track.endIn(p.durationMs()))}")
                }
                IconButton({ vm.changeTrack(track.id) { it.copy(muted = !it.muted) } }, Modifier.testTag("sound-mute-${tracks.indexOf(track)}")) {
                    Icon(if (track.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, say(if (track.muted) R.string.unmute_sound else R.string.mute_sound, track.name), tint = if (track.muted) Muted else Accent)
                }
            }
        }
    }
    if (tracks.size < SoundTrack.MOST) OutlinedButton({ pick() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("add-sound-track")) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.add_sound)) }
    if (open == null) return
    if (open.needsRelink) { OutlinedButton({ pick(open.id) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sound-relink")) { Text(say(R.string.link_file_from_device_again)) } }
    val done = vm::commitLiveEdit
    val seconds = say(R.string.seconds_suffix)
    val film = p.durationMs()
    fun set(live: Boolean = false, change: (SoundTrack) -> SoundTrack) = vm.changeTrack(open.id, live, change)
    LiveSlider(say(R.string.sound_volume), open.volume * 100, 0f..100f, say(R.string.percent_sign), "sound-volume", 5f, onDone = done) { value -> set(true) { it.copy(volume = value / 100) } }
    LiveSlider(say(R.string.sound_yields), open.yields * 100, 0f..100f, say(R.string.percent_sign), "sound-yields", 5f, onDone = done) { value -> set(true) { it.copy(yields = value / 100) } }
    SettledSlider(say(R.string.sound_starts), open.startMs / 1000f, 0f..(film / 1000f - .5f).coerceAtLeast(.1f), seconds, "sound-start", .1f) { value -> set { it.movedTo((value * 1000).toLong()) } }
    OutlinedButton({ set { it.movedTo(vm.timelineMs) } }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sound-start-here"), vm.timelineMs < film - 500) { Text(say(R.string.starts_here)) }
    EditorToggle(say(R.string.sound_loops), open.loops, { on -> set { it.copy(loops = on, endMs = null) } }, "sound-loops")
    val whole = open.lengthMs / 1000f
    SettledSlider(say(R.string.start_clip), open.fromMs / 1000f, 0f..((open.untilMs - SoundTrack.LEAST_MS) / 1000f).coerceAtLeast(.1f), seconds, "sound-part-from", .1f) { value -> set { it.copy(fromMs = (value * 1000).toLong()) } }
    SettledSlider(say(R.string.end_clip), open.untilMs / 1000f, ((open.fromMs + SoundTrack.LEAST_MS) / 1000f).coerceAtMost(whole)..whole, seconds, "sound-part-until", .1f) { value -> set { it.copy(untilMs = (value * 1000).toLong().coerceAtMost(it.lengthMs)) } }
    LiveSlider(say(R.string.sound_comes), open.fadeInMs / 1000f, 0f..10f, seconds, "sound-fade-in", .5f, onDone = done) { value -> set(true) { it.copy(fadeInMs = (value * 1000).toInt()) } }
    LiveSlider(say(R.string.sound_goes), open.fadeOutMs / 1000f, 0f..10f, seconds, "sound-fade-out", .5f, onDone = done) { value -> set(true) { it.copy(fadeOutMs = (value * 1000).toInt()) } }
    TextButton({ vm.removeTrack(open.id) }, Modifier.heightIn(min = 48.dp).testTag("remove-sound-track")) { Text(say(R.string.remove_sound), color = MaterialTheme.colorScheme.error) }
}

/** It keeps its length when it is taken elsewhere. */
internal fun SoundTrack.movedTo(timeMs: Long) = copy(startMs = timeMs, endMs = endMs?.let { it + timeMs - startMs })
internal fun clockOf(ms: Long): String = "${numeral((ms / 60_000).toInt())}:${numeral((ms / 1000 % 60).toInt()).padStart(2, numeral(0).single())}"
