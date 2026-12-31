package com.ruttilat.studio.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioMedia
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.effectiveEnd
import com.ruttilat.studio.data.resolvedLayerOrder
import com.ruttilat.studio.data.say
import com.ruttilat.studio.studio.editors.LaidMedia
import com.ruttilat.studio.studio.editors.MediaFacts
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * What stands behind the text and over it, each on a track of its own and as the file it was added from, so that it can be moved, cut and
 * changed for another in the program it goes to. Only a background that the app draws itself has no file, and is made into a film.
 */
internal class SceneMedia(private val context: Context, private val project: StudioProject, private val work: File = context.cacheDir) {
    private val size = SceneRenderer.dimensions(project)
    private val length = project.durationMs()
    private val settings = project.backgroundSettings
    private val video = project.backgroundVideoUri?.toUri()

    /** The background can be handed over as it is, where nothing was cut from it or turned in it. A film that stops on its last picture is made here. */
    private val untouched = settings.run { cropLeft == 0f && cropTop == 0f && cropRight == 1f && cropBottom == 1f && rotationDegrees == 0 && !mirrorX && soft == 0f }
    private fun lasts(film: Uri): Long = facts(film)?.lengthMs?.let { minOf(settings.videoEndMs ?: it, it) - settings.videoStartMs } ?: 0
    val needsFilm: Boolean = SceneAir.of(project) != null || SceneFinish.of(project) != null || settings.graded || when {
        video != null -> !untouched || !settings.videoLoop && lasts(video) < length
        project.backgroundImageUri != null -> false
        else -> settings.scene != "none"
    }

    /** About how large all of it is. */
    fun bytes(): Long {
        fun of(uri: String?) = uri?.let { runCatching { context.contentResolver.openAssetFileDescriptor(it.toUri(), "r")?.use { file -> file.length } }.getOrNull() }?.coerceAtLeast(0) ?: 0
        return project.mediaLayers.filter { it.visible && it.words == null }.distinctBy { it.uri }.sumOf { of(it.uri) } +
            if (needsFilm) ExportQuality.estimate(length, project.exportResolution, project.exportFrameRate, false).estimatedBytes else of(project.backgroundVideoUri ?: project.backgroundImageUri)
    }

    suspend fun lay(film: suspend (StudioProject, File) -> Unit): List<LaidMedia> = buildList {
        when {
            needsFilm -> File(work, "background.mp4").let { file ->
                film(project.copy(textLayerVisible = false, includeRecitation = false, mediaLayers = emptyList(), layerOrder = emptyList()), file)
                add(LaidMedia(file.name, file, "video/mp4", true, facts(Uri.fromFile(file)) ?: unread(file.name), 0, length))
            }
            video != null -> addAll(background(video))
            else -> project.backgroundImageUri?.let { picture(it.toUri(), "background") }?.let { (file, facts) ->
                add(placed(LaidMedia(file.name, file, if (file.extension == "png") "image/png" else "image/jpeg", false, facts, 0, length)))
                if (settings.dim > 0) add(veil())
            }
        }
        val order = project.resolvedLayerOrder()
        val byId = project.mediaLayers.associateBy { it.id }
        order.forEachIndexed { index, id -> byId[id]?.takeIf { it.visible && !it.needsRelink && it.words == null }?.let { layer(it, "layer-${index + 1}", index > order.indexOf("verse")) }?.let(::add) }
    }

    /** The film once, and again as often as it takes to reach the end. */
    private suspend fun background(film: Uri): List<LaidMedia> = buildList {
        val file = copy(film, "background")
        val facts = facts(film) ?: unread(file.name)
        val part = lasts(film).coerceAtLeast(1)
        var at = 0L
        while (at < length) {
            add(placed(LaidMedia(file.name, file, "video/mp4", true, facts, at, minOf(at + part, length), settings.videoStartMs, volume = if (settings.videoMuted) 0f else settings.videoVolume)))
            at += part
        }
        if (settings.dim > 0) add(veil())
    }

    /** As the studio lays a background: it fills the scene or stands whole in it, and is then moved and enlarged. */
    private fun placed(media: LaidMedia): LaidMedia {
        val (width, height) = size
        val fit = (width.toFloat() / media.facts.wide to height.toFloat() / media.facts.tall).let { (a, b) -> if (settings.fit == "contain") minOf(a, b) else maxOf(a, b) } * settings.scale
        return media.copy(x = settings.offsetX, y = settings.offsetY, wide = media.facts.wide * fit / width, tall = media.facts.tall * fit / height)
    }

    /** The darkness between the background and the text, as a black picture that can be made lighter. */
    private fun veil(): LaidMedia {
        val file = File(work, "shade.png")
        createBitmap(size.first / 4 * 2, size.second / 4 * 2).let { image -> image.eraseColor(Color.BLACK); file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; image.recycle() }
        return LaidMedia(file.name, file, "image/png", false, MediaFacts(size.first / 4 * 2, size.second / 4 * 2), 0, length, opacity = settings.dim.coerceIn(0f, 1f), shade = true)
    }

    private suspend fun layer(media: StudioMedia, name: String, over: Boolean): LaidMedia? {
        val moving = media.kind == "video"
        val (file, facts) = if (moving) media.uri.toUri().let { copy(it, name) to (facts(it) ?: unread(media.name)) } else picture(media.uri.toUri(), name)
        val from = media.startMs.coerceIn(0, length)
        val until = minOf(media.effectiveEnd(project), length, if (moving) media.startMs + facts.lengthMs else Long.MAX_VALUE)
        if (until <= from) return null
        val bounds = SceneRenderer.mediaBounds(media, facts.wide, facts.tall, size.first, size.second)
        return LaidMedia(file.name, file, if (moving) "video/mp4" else if (file.extension == "png") "image/png" else "image/jpeg", moving, facts, from, until,
            x = media.x, y = media.y, wide = bounds.right - bounds.left, tall = bounds.bottom - bounds.top, opacity = media.opacity.coerceIn(0f, 1f), over = over)
    }

    /** A picture in a kind that every program reads. What was cut from a background or turned in it is done here. */
    private suspend fun picture(uri: Uri, name: String): Pair<File, MediaFacts> {
        val touched = name == "background" && !untouched
        val kind = context.contentResolver.getType(uri) ?: "image/${uri.path.orEmpty().substringAfterLast('.').lowercase().replace("jpg", "jpeg")}"
        val image = try { decodeLocalBitmap(context, uri, 4096) } catch (error: Exception) { throw ToldIOException(say(R.string.one_files_device_could_not_read, name), error) }
        try {
            if (!touched && kind in setOf("image/jpeg", "image/png")) return copy(uri, name, if (kind == "image/png") "png" else "jpg") to MediaFacts(image.width, image.height)
            val shown = if (touched) turned(image) else image
            val file = File(work, "$name.png")
            file.outputStream().use { shown.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return (file to MediaFacts(shown.width, shown.height)).also { if (shown !== image) shown.recycle() }
        } finally { image.recycle() }
    }

    private fun turned(image: Bitmap): Bitmap {
        val wide = ((settings.cropRight - settings.cropLeft) * image.width).roundToInt().coerceAtLeast(1)
        val tall = ((settings.cropBottom - settings.cropTop) * image.height).roundToInt().coerceAtLeast(1)
        val (width, height) = if (settings.rotationDegrees % 180 != 0) tall to wide else wide to tall
        return createBitmap(width, height).also { BackgroundGeometry.drawImage(Canvas(it), image, settings.copy(scale = 1f, offsetX = 0f, offsetY = 0f, fit = "contain"), width, height) }
    }

    private suspend fun copy(uri: Uri, name: String, extension: String = "mp4"): File = File(work, "$name.$extension").also { file ->
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { from -> file.outputStream().use { to ->
                val buffer = ByteArray(256 * 1024)
                while (true) { currentCoroutineContext().ensureActive(); val count = from.read(buffer); if (count < 0) break; to.write(buffer, 0, count) }
            } }
        } catch (error: Exception) { currentCoroutineContext().ensureActive(); throw ToldIOException(say(R.string.one_files_device_could_not_read, file.name), error) }
    }

    /** The sides as they are seen, how far the film is turned for that, and how long it is. */
    private fun facts(film: Uri): MediaFacts? = MediaMetadataRetriever().run {
        try {
            setDataSource(context, film)
            fun read(key: Int) = extractMetadata(key)?.toLongOrNull() ?: 0
            val turned = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt()
            val wide = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(); val tall = read(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            val length = read(MediaMetadataRetriever.METADATA_KEY_DURATION)
            if (wide <= 0 || tall <= 0 || length <= 0) null else MediaFacts(if (turned % 180 == 0) wide else tall, if (turned % 180 == 0) tall else wide, length, turned, extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null)
        } catch (_: Exception) { null } finally { release() }
    }
    private fun unread(name: String): Nothing = throw ToldIOException(say(R.string.video_cannot_read, name))
}
