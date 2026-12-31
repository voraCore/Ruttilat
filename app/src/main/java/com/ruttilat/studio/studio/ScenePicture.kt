package com.ruttilat.studio.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import androidx.core.net.toUri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.drawn
import com.ruttilat.studio.data.preludeAt
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One moment of the video as a picture: the background as it is then, and everything over it with its entrance finished, as the paused preview shows it. */
internal class ScenePicture(context: Context) {
    private val context = context.applicationContext

    /** The moment before the first word is empty, and a picture of nothing is never wanted. */
    fun momentOf(project: StudioProject, timeMs: Long): Long {
        val first = project.frames.firstOrNull() ?: return timeMs
        return if (project.preludeAt(timeMs)?.isEmpty() == true || timeMs < first.startMs) first.startMs else timeMs.coerceAtMost((project.frames.last().endMs - 1).coerceAtLeast(first.startMs))
    }

    fun draw(made: StudioProject, surah: String, timeMs: Long): Bitmap {
        val project = made.drawn()
        requireTold(project.frames.isNotEmpty() && (project.sound != null || project.frames.all { it.words.isNotEmpty() })) { say(R.string.project_not_ready) }
        val time = momentOf(project, timeMs)
        val image = background(project, time)
        try {
            val canvas = Canvas(image)
            TimelineOverlay(context, project, surah, project.frames, settled = true).use { over ->
                over.prepare()
                canvas.drawBitmap(over.getBitmap(time * 1000), 0f, 0f, null)
            }
            return image
        } catch (error: Throwable) { image.recycle(); throw error }
    }

    /** What stands behind the text at this moment. The darkness over a film comes with the text. */
    fun background(project: StudioProject, time: Long): Bitmap {
        val (width, height) = SceneRenderer.dimensions(project)
        val image = createBitmap(width, height)
        try {
            val canvas = Canvas(image)
            canvas.drawColor(project.background.toInt())
            val film = project.backgroundVideoUri?.toUri()
            if (film != null) filmAt(film, project, time, maxOf(width, height))?.let { frame ->
                BackgroundGeometry.drawImage(canvas, frame, project.backgroundSettings, width, height)
                frame.recycle()
            } else {
                val camera = Backdrop.camera(project, time)
                canvas.withSave {
                    translate(camera.x * width, camera.y * height)
                    scale(camera.scale, camera.scale, width / 2f, height / 2f)
                    val picture = SceneRenderer.loadBackground(context, project)
                    if (picture != null) { BackgroundGeometry.drawImage(this, picture, project.backgroundSettings, width, height); picture.recycle() }
                    else Backdrop.of(project)?.let { scene -> SceneGrade.draw(this, project.backgroundSettings) { scene.drawStill(this, width, height) } }
                }
                SceneRenderer.drawVeil(canvas, project)
            }
            return image
        } catch (error: Throwable) { image.recycle(); throw error }
    }

    /** The background goes on from its beginning when it is shorter than the recitation, or stops on its last picture. */
    private fun filmAt(film: Uri, project: StudioProject, time: Long, most: Int): Bitmap? {
        val settings = project.backgroundSettings
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, film)
            val whole = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val part = ((settings.videoEndMs ?: whole) - settings.videoStartMs).coerceAtLeast(1)
            val inside = if (settings.videoLoop) time % part else time.coerceAtMost(part - 1)
            return reader.boundedFrameAt((settings.videoStartMs + inside) * 1000, most, most)
        } finally { reader.release() }
    }

    /** Among the pictures of the phone, or in the place that was chosen. */
    suspend fun save(project: StudioProject, surah: String, timeMs: Long, destination: Uri?): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var made: Uri? = null
        try {
            val image = draw(project, surah, timeMs)
            try {
                val name = project.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifBlank { say(R.string.ruttilat) }
                val place = destination ?: run {
                    requireTold(Build.VERSION.SDK_INT >= 29) { say(R.string.chosen_place_cannot_opened_choose_another) }
                    resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "$name-${System.currentTimeMillis()}.png")
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Ruttilat")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    })?.also { made = it } ?: throw ToldIOException(say(R.string.device_save_failed))
                }
                val written = resolver.openOutputStream(place, "w")?.use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: false
                if (!written) throw ToldIOException(say(R.string.device_save_failed))
                if (made != null) resolver.update(place, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                place
            } finally { image.recycle() }
        } catch (error: Throwable) {
            made?.let { runCatching { resolver.delete(it, null, null) } }
            when (error) {
                is CancellationException -> throw error
                is OutOfMemoryError -> throw ToldIOException(say(R.string.device_has_too_little_memory_quality), error)
                is Exception -> throw ToldIOException(error.told() ?: say(R.string.device_save_failed), error)
                else -> throw error
            }
        }
    }
}
