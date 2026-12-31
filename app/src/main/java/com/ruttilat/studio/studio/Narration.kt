package com.ruttilat.studio.studio

import com.ruttilat.studio.data.voiceSpans
import com.ruttilat.studio.data.strengthOf
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.VoicePlan
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.SoundTrack
import androidx.media3.transformer.Effects
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import com.ruttilat.studio.R
import com.ruttilat.studio.data.SourceAudioPage
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say

/** One recording outside the pages of a project, and the part of it that is used. */
internal class SoundPart(val uri: Uri, val startMs: Long, val durationMs: Long)

/** The voice of a project in the order it is heard, with the silence before it and after it where they are asked for. */
@OptIn(UnstableApi::class)
internal fun narration(pages: List<SourceAudioPage>, single: SoundPart?, leadMs: Long = 0, tailMs: Long = 0, plan: VoicePlan = VoicePlan.UNTOUCHED, startsAt: Long = leadMs): EditedMediaItemSequence {
    val memory = VoiceMemory()
    fun shaped(item: EditedMediaItem, atMs: Long) = if (plan.untouched) item else item.buildUpon().setEffects(Effects(listOf(VoiceProcessor(plan, startsAt + atMs, memory, lasting = true)), emptyList())).build()
    val voice = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
    if (leadMs > 0) voice.addGap(leadMs * 1000)
    var cursor = 0L
    pages.sortedBy { it.startMs }.forEach { page ->
        requireTold(page.uri.toUri().scheme in setOf("file", "content") && page.durationMs > 0 && page.startMs >= cursor) { say(R.string.load_recitation_project_before_exporting) }
        if (page.startMs > cursor) voice.addGap((page.startMs - cursor) * 1000)
        voice.addItem(shaped(soundItem(page.uri.toUri(), page.fromMs, page.durationMs), page.startMs))
        cursor = page.startMs + page.durationMs
    }
    if (pages.isEmpty() && single != null) voice.addItem(shaped(soundItem(single.uri, single.startMs, single.durationMs), 0))
    if (tailMs > 0) voice.addGap(tailMs * 1000)
    return voice.build()
}

@OptIn(UnstableApi::class)
internal fun soundItem(uri: Uri, startMs: Long, durationMs: Long): EditedMediaItem = EditedMediaItem.Builder(MediaItem.Builder().setUri(uri)
    .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(startMs + durationMs).build()).build()).setRemoveVideo(true).build()

/** The other sounds of a video, each on a line of its own from the first moment of the film to the last. */
@OptIn(UnstableApi::class)
internal fun besideVoice(project: StudioProject): List<EditedMediaItemSequence> {
    val film = project.durationMs()
    val spans = project.voiceSpans()
    return project.mix.tracks.filter { !it.muted && !it.needsRelink && it.volume > 0f }.mapNotNull { track ->
        val end = track.endIn(film)
        if (end - track.startMs < SoundTrack.LEAST_MS / 5) return@mapNotNull null
        val strength = project.strengthOf(track, spans)
        val line = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        if (track.startMs > 0) line.addGap(track.startMs * 1000)
        var at = track.startMs
        while (at < end) {
            val part = minOf(track.partMs, end - at)
            // A rest too short to be decoded is left out, and the silence of the end stands for it.
            if (part < 60 && at > track.startMs) break
            line.addItem(soundItem(track.uri.toUri(), track.fromMs, part).buildUpon().setEffects(Effects(listOf(
                ChannelMixingAudioProcessor().apply { for (channels in 1..8) putChannelMixingMatrix(backgroundChannelMatrix(channels, 1f)) }, StrengthProcessor(strength, at)), emptyList())).build())
            at += part
        }
        if (at < film) line.addGap((film - at) * 1000)
        line.build()
    }
}
