package com.ruttilat.studio.studio

import com.ruttilat.studio.data.seenAt
import com.ruttilat.studio.data.placedAt
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.ruttilat.studio.data.told
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioMedia
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.effectiveEnd
import com.ruttilat.studio.data.preludeAt
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.resolvedLayerOrder
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sourceEndMs
import java.io.Closeable
import kotlin.math.roundToInt

/** A full-frame transparent overlay: timed user media, then correctly shaped Arabic. */
internal class TimelineOverlay(
    private val context: Context,
    private val project: StudioProject,
    private val surahName: String,
    private val frames: List<StudioFrame>,
    /** A single picture shows its text at rest, whatever moment of its entrance it was taken in. */
    private val settled: Boolean = false,
) : Closeable {
    private val sceneProject = project.copy(frames = frames)
    private val sourceEndMs = sceneProject.sourceEndMs()
    private val length = sceneProject.durationMs()
    private val lastWordEndMs = frames.maxOfOrNull { it.endMs } ?: 0L
    private val size = SceneRenderer.dimensions(project)
    private val image = createBitmap(size.first, size.second)
    private val textImage = createBitmap(size.first, size.second)
    private val canvas = Canvas(image)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sources = mutableMapOf<String, Source>()
    private var lastFrameId: String? = null
    private var lastMediaIds: List<String>? = null
    private var lastPrelude: String? = null
    private var lastPreludeAlpha = 1f
    private var lastStanding = emptyMap<String, Float>()
    private var lastState: SheetState? = null
    private var drawnOnce = false
    private val textCanvas = Canvas(textImage)
    private val sheets = ArrayDeque<Pair<String, VerseSheet>>()
    private val beside = VerseSheet.hasBeside(project)
    private val light = Backdrop.of(project)?.takeIf { project.backgroundSettings.moving && it != Backdrop.PAPER }

    /** What people wrote over the video is drawn with the layers, so the picture of the verses is made without it. */
    private val wordless = sceneProject.copy(mediaLayers = emptyList(), layerOrder = emptyList())
    private val air = SceneAir.of(project)
    private val finish = SceneFinish.of(project)

    /** Run off the main thread before Transformer starts. */
    fun prepare() {
        try {
            project.mediaLayers.filter { it.visible && !it.needsRelink }.forEach { media ->
                requireTold(media.kind in setOf("image", "video", "text")) { say(R.string.kind_file_not_supported) }
                media.words?.let { words ->
                    val made = LayerText.picture(context, words, size.first, size.second, LayerText.sharpness(media))
                    sources[media.id] = Source(media, bitmap = made.bitmap, wide = made.wide, tall = made.tall)
                    return@forEach
                }
                val uri = media.uri.toUri()
                requireTold(uri.scheme in setOf("content", "file", "android.resource")) { say(R.string.choose_file_from_device) }
                if (media.kind == "image") {
                    val decoded = decodeLocalBitmap(context, uri) { wide, tall -> SceneRenderer.mediaBounds(media, wide, tall, size.first, size.second).let { (it.right - it.left) * size.first / wide } }
                    sources[media.id] = Source(media, bitmap = decoded)
                } else {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        checkTold(duration != null && duration > 0) { say(R.string.video_cannot_read, media.name) }
                        sources[media.id] = Source(media, retriever = retriever, durationMs = duration)
                    } catch (error: Exception) { retriever.release(); throw error }
                }
            }
        } catch (error: Exception) {
            close()
            throw ToldIOException(say(R.string.one_files_device_could_not_read, error.told().orEmpty()), error)
        }
    }

    fun getBitmap(presentationTimeUs: Long): Bitmap {
        val time = presentationTimeUs / 1000
        // Match preview seeking: retain the previous word frame through source pauses.
        val first = frames.firstOrNull()
        val padding = first != null && (time < first.startMs || time >= lastWordEndMs)
        val frame = when {
            first == null -> null
            time < first.startMs -> first
            time < sourceEndMs + project.tailOutMs -> frameAt(time) ?: first
            else -> null
        }
        val prelude = sceneProject.preludeAt(time)
        // Still text is simply held around the recitation. Text that enters or leaves keeps its own clock there, so it never flashes.
        val textTime = if (padding && prelude == null && frame?.let { EffectsMath.frameAnimated(sceneProject, it) } != true) null else time
        val active = sources.values.filter { time >= it.media.startMs && time < it.media.effectiveEnd(project) &&
            (it.retriever == null || time - it.media.startMs < it.durationMs) }
        val seen = active.associate { it.media.id to if (settled) it.media.placedAt(time) else it.media.seenAt(time, project, length) }
        val ids = seen.values.map { "${it.id} ${it.x} ${it.y} ${it.scale} ${it.turn} ${it.opacity}" }
        val preludeAlpha = if (prelude == null || settled) 1f else EffectsMath.preludeAlpha(sceneProject, time)
        // What is pinned keeps to the clock of the film, also where the verse is only held.
        val standing = if (beside && frame != null) sheetOf(frame).standingAt(time, settled) else emptyMap()
        val updateText = drawText(frame, prelude, textTime, standing) || preludeAlpha != lastPreludeAlpha || prelude != null && standing != lastStanding
        lastPreludeAlpha = preludeAlpha
        lastStanding = standing
        if (!updateText && light == null && air?.still != false && finish?.still != false && ids == lastMediaIds && active.none { it.retriever != null }) return image
        image.eraseColor(Color.TRANSPARENT)
        if (project.backgroundVideoUri != null) SceneRenderer.drawVeil(canvas, project)
        light?.drawLight(canvas, size.first, size.second, time)
        air?.draw(canvas, size.first, size.second, time)
        finish?.draw(canvas, size.first, size.second, time)
        val activeById = active.associateBy { it.media.id }
        sceneProject.resolvedLayerOrder().forEach { id ->
            if (id == "verse") {
                paint.alpha = (preludeAlpha * 255).roundToInt()
                canvas.drawBitmap(textImage, 0f, 0f, paint)
                paint.alpha = 255
                // The opening words fade and what stands still beside them does not.
                if (prelude != null && project.textLayerVisible && beside && frame != null) sheetOf(frame).drawBeside(canvas, null, standing = standing)
            } else activeById[id]?.let { source ->
                val videoFrame = source.retriever?.boundedFrameAt((time - source.media.startMs).coerceAtLeast(0) * 1000,
                    maxOf(size.first,size.second), maxOf(size.first,size.second))
                val bitmap = videoFrame ?: source.bitmap
                try { bitmap?.let { SceneRenderer.drawMediaBitmap(canvas, it, seen.getValue(id), size.first, size.second, source.wide ?: it.width, source.tall ?: it.height) } }
                finally { videoFrame?.recycle() }
            }
        }
        lastMediaIds = ids
        return image
    }

    /** Returns true when the text differs from the last picture. A frame is measured once, then only its changes are drawn. */
    private fun drawText(frame: StudioFrame?, prelude: String?, time: Long?, standing: Map<String, Float>): Boolean {
        val shown = frame?.takeIf { prelude == null && project.textLayerVisible }
        val sheet = shown?.let(::sheetOf)
        val state = (if (settled) sheet?.settledAt(time ?: checkNotNull(shown).startMs) else sheet?.stateAt(time))?.copy(standing = standing)
        if (drawnOnce && frame?.id == lastFrameId && prelude == lastPrelude && state == lastState) return false
        textImage.eraseColor(Color.TRANSPARENT)
        when {
            frame == null -> Unit
            sheet == null || state == null -> SceneRenderer.drawFrame(textCanvas, context, wordless, surahName, frame, size.first, size.second, transparent = true, timeMs = time, part = if (prelude == null) ScenePart.ALL else ScenePart.VERSES)
            else -> {
                sheet.draw(textCanvas, state)
                if (beside) sheet.drawBeside(textCanvas, state)
            }
        }
        lastFrameId = frame?.id
        lastPrelude = prelude
        lastState = state
        drawnOnce = true
        return true
    }

    private fun sheetOf(frame: StudioFrame): VerseSheet = sheets.firstOrNull { (id, _) -> id == frame.id }?.second ?: SceneRenderer.layOut(context, sceneProject, surahName, frame).also { made ->
        sheets.addFirst(frame.id to made)
        while (sheets.size > 2) sheets.removeLast()
    }

    private fun frameAt(time:Long):StudioFrame? {
        var low=0;var high=frames.lastIndex;var found=-1
        while(low<=high) {
            val middle=(low+high) ushr 1
            if(frames[middle].startMs<=time){found=middle;low=middle+1}else high=middle-1
        }
        return frames.getOrNull(found)
    }

    override fun close() {
        sources.values.forEach { it.bitmap?.recycle(); it.retriever?.release() }
        sources.clear()
        if (!image.isRecycled) image.recycle()
        if (!textImage.isRecycled) textImage.recycle()
    }

    private data class Source(val media: StudioMedia, val bitmap: Bitmap? = null,
        val retriever: MediaMetadataRetriever? = null, val durationMs: Long = 0, val wide: Int? = null, val tall: Int? = null)
}
