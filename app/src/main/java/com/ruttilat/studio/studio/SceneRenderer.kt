package com.ruttilat.studio.studio

import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.abs
import android.graphics.Shader
import android.graphics.BitmapShader
import com.ruttilat.studio.data.ayahNumeral
import com.ruttilat.studio.data.InterfaceText
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristic
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import androidx.core.net.toUri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.*
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.say
import java.util.Locale
import kotlin.math.roundToInt

/** The preview draws the moving verses and the fixed labels apart; the export always draws both. */
internal enum class ScenePart { ALL, VERSES, LABELS }

/** The same scene can be used for an editor thumbnail and the encoded MP4. */
object SceneRenderer {
    fun dimensions(project: StudioProject): Pair<Int, Int> {
        val short = project.exportResolution.coerceIn(360, 2160)
        val shape = project.shape
        val long = (short * maxOf(shape.wide, shape.tall) / minOf(shape.wide, shape.tall)).let { it + it % 2 }
        return if (shape.tall >= shape.wide) short to long else long to short
    }

    fun previewDimensions(project: StudioProject): Pair<Int, Int> =
        dimensions(project.copy(exportResolution = project.previewResolution))

    /** Uses Android's Arabic shaping and bidi layout; never truncates Quranic text. */
    fun render(
        context: Context,
        project: StudioProject,
        surahName: String,
        verse: Verse,
        background: Bitmap? = null,
    ): Bitmap {
        return renderFrame(context, project, surahName, verseFrame(verse), background)
    }

    fun renderFrame(
        context: Context,
        project: StudioProject,
        surahName: String,
        frame: StudioFrame,
        background: Bitmap? = null,
        transparent: Boolean = false,
        timeMs: Long? = null,
        layerBitmaps: Map<String, Bitmap> = emptyMap(),
        onBounds: ((List<SceneElementBounds>) -> Unit)? = null,
    ): Bitmap {
        val (width, height) = dimensions(project)
        val bitmap = createBitmap(width, height)
        try {
            drawFrame(Canvas(bitmap), context, project, surahName, frame, width, height, background, transparent, timeMs, layerBitmaps, onBounds)
            return bitmap
        } catch (error: Throwable) {
            bitmap.recycle()
            throw error
        }
    }

    /** Decode once off the main thread, share across frames, then recycle after use. */
    fun loadBackground(context: Context, project: StudioProject): Bitmap? {
        val uri = project.backgroundImageUri?.takeIf { it.isNotBlank() } ?: return null
        val (width, height) = dimensions(project)
        return try {
            decodeLocalBitmap(context, uri.toUri()) { wide, tall -> BackgroundGeometry.sharpness(project, wide, tall, width, height) }
        } catch (error: Exception) {
            throw ToldIOException(say(R.string.background_picture_could_not_read_choose), error)
        }
    }

    /** Canvas preview uses identical line wrapping, font sizes and reference positions. */
    fun draw(
        canvas: Canvas,
        context: Context,
        project: StudioProject,
        surahName: String,
        verse: Verse,
        width: Int,
        height: Int,
        background: Bitmap? = null,
    ) {
        drawFrame(canvas, context, project, surahName, verseFrame(verse), width, height, background)
    }

    internal fun drawFrame(
        canvas: Canvas,
        context: Context,
        project: StudioProject,
        surahName: String,
        frame: StudioFrame,
        width: Int,
        height: Int,
        background: Bitmap? = null,
        transparent: Boolean = false,
        timeMs: Long? = null,
        layerBitmaps: Map<String, Bitmap> = emptyMap(),
        onBounds: ((List<SceneElementBounds>) -> Unit)? = null,
        part: ScenePart = ScenePart.ALL,
    ) {
        if (width <= 0 || height <= 0) return
        val boundsWidth = width
        val boundsHeight = height
        val (sceneWidth, sceneHeight) = dimensions(project)
        val measured = mutableListOf<SceneElementBounds>()
        canvas.save()
        try {
            canvas.scale(width.toFloat() / sceneWidth, height.toFloat() / sceneHeight)
            canvas.clipRect(0, 0, sceneWidth, sceneHeight)
            if (!transparent) canvas.drawColor(project.background.toInt())
            if (background != null && !background.isRecycled) {
                BackgroundGeometry.drawImage(canvas, background, project.backgroundSettings, sceneWidth, sceneHeight)
            } else if (!transparent) Backdrop.of(project)?.let { scene -> SceneGrade.draw(canvas, project.backgroundSettings) { scene.drawStill(canvas, sceneWidth, sceneHeight) } }
            if (!transparent) { drawVeil(canvas, project); SceneFinish.of(project)?.draw(canvas, sceneWidth, sceneHeight, timeMs ?: 0) }
            val width = sceneWidth
            val height = sceneHeight
            val mediaById = project.mediaLayers.associateBy { it.id }
            project.resolvedLayerOrder().forEach { id ->
                if (id == "verse") {
                    val cue = timeMs?.let(project::preludeAt)
                    if (project.textLayerVisible && cue != null) {
                        if (cue.isNotEmpty() && part != ScenePart.LABELS) drawPrelude(canvas, context, project, cue, width, height)
                        // What stands still is there from the first moment. No verse is being recited yet, so none is named.
                        if (part != ScenePart.VERSES && VerseSheet.hasBeside(project)) VerseSheet(context, project, surahName, frame, width, height).let { it.drawBeside(canvas, null, standing = it.standingAt(timeMs)) }
                    } else if (project.textLayerVisible) drawTextContent(canvas, context, project, surahName, frame, width, height, timeMs, boundsWidth, boundsHeight, part) { id, ayah, rect ->
                        measured += SceneElementBounds(id, ayah.takeIf { id == "verse" || id == SceneParts.TRANSLATION }, rect.left, rect.top, rect.right, rect.bottom)
                    }
                } else {
                    val media = mediaById[id]
                    val written = media?.words?.takeIf { media.visible }?.let { LayerText.picture(context, it, width, height, LayerText.sharpness(media)) }
                    val bitmap = written?.bitmap ?: layerBitmaps[id]
                    val time = timeMs ?: frame.startMs
                    if (media != null && bitmap != null && media.visible && !media.needsRelink && time in media.startMs until media.effectiveEnd(project)) {
                        val (wide, tall) = written?.let { it.wide to it.tall } ?: (bitmap.width to bitmap.height)
                        val seen = if (timeMs == null) media.placedAt(time) else media.seenAt(time, project, project.durationMs())
                        drawMediaBitmap(canvas, bitmap, seen, width, height, wide, tall)
                        measured += seenBounds(seen, wide, tall, width, height)
                    }
                }
            }
        } finally {
            canvas.restore()
        }
        onBounds?.invoke(measured.groupBy { it.id to it.ayah }.values.map { it.reduce(SceneElementBounds::union) })
    }

    /** Darkens the background only; text, labels and layers keep their full strength. */
    internal fun drawVeil(canvas: Canvas, project: StudioProject) {
        val dim = project.backgroundSettings.dim
        if (dim > 0f) canvas.drawColor(Color.argb((dim.coerceIn(0f, 1f) * 255).roundToInt(), 0, 0, 0))
    }

    private fun drawPrelude(canvas: Canvas, context: Context, project: StudioProject, cue: String, width: Int, height: Int) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = project.textColor.toInt()
            textSize = project.fontSize * project.textScale * minOf(width, height) / 360f
            typeface = QuranFonts.typeface(context, QuranFonts.DEFAULT_ID)
            textLocale = Locale.forLanguageTag("ar")
        }
        val shape = project.metadataDisplay.shapeOf(SceneParts.VERSE)
        paint.shapedAs(shape)
        val layout = textLayout(shapedText(context, cue, shape, paint, true), paint, (width * .82f).toInt().coerceAtLeast(1), lines = shape.lines)
        canvas.withTranslation((.5f + project.textX) * width - layout.width / 2f,
            (.5f + project.textY) * height - layout.height / 2f) {
            // The opening words are kept as plain as the verses that follow them.
            val edges = project.textEffects.edges
            val unit = minOf(width, height) / 360f
            turned(shape.turn, layout.width / 2f, layout.height / 2f) {
                if (edges.ground.seen) drawGround(this, edges.ground, linesOf(layout), unit, width.toFloat(), 1f)
                val saved = if (shape.strength < 1f) saveLayerAlpha(null, (shape.strength * 255).roundToInt()) else save()
                drawEdged(this, layout, edges, unit * project.textScale, shape.thicker(paint.textSize))
                restoreToCount(saved)
            }
        }
    }

    fun mediaBounds(media: StudioMedia, sourceWidth: Int, sourceHeight: Int, width: Int, height: Int): SceneElementBounds {
        // Words have a size of their own. A picture takes its size from the scene.
        val targetWidth = if (media.words != null) sourceWidth * minOf(width, height) / LayerText.SHORT.toFloat() * media.scale else width * .45f * media.scale
        val targetHeight = targetWidth * sourceHeight.coerceAtLeast(1) / sourceWidth.coerceAtLeast(1)
        val centerX = width * (.5f + media.x)
        val centerY = height * (.5f + media.y)
        return SceneElementBounds(media.id, left = (centerX - targetWidth / 2) / width,
            top = (centerY - targetHeight / 2) / height, right = (centerX + targetWidth / 2) / width, bottom = (centerY + targetHeight / 2) / height)
    }

    /** Draws a layer as it stands in [media], turned and with its corners. */
    fun drawMediaBitmap(canvas: Canvas, bitmap: Bitmap, media: StudioMedia, width: Int, height: Int, wide: Int = bitmap.width, tall: Int = bitmap.height) {
        if (bitmap.isRecycled || !media.visible || media.needsRelink || media.opacity <= 0f) return
        val bounds = mediaBounds(media, wide, tall, width, height)
        val box = RectF(bounds.left * width, bounds.top * height, bounds.right * width, bounds.bottom * height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = (media.opacity.coerceIn(0f, 1f) * 255).roundToInt() }
        val saved = canvas.save()
        if (media.turn != 0f) canvas.rotate(media.turn, box.centerX(), box.centerY())
        if (media.corners > 0f && media.words == null) {
            paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setRectToRect(RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), box, Matrix.ScaleToFit.FILL) }) }
            val round = minOf(box.width(), box.height()) / 2 * media.corners
            canvas.drawRoundRect(box, round, round, paint)
        } else canvas.drawBitmap(bitmap, null, box, paint)
        canvas.restoreToCount(saved)
    }

    /** Where a turned layer reaches, for whoever touches it or frames it. */
    fun seenBounds(media: StudioMedia, wide: Int, tall: Int, width: Int, height: Int): SceneElementBounds {
        val box = mediaBounds(media, wide, tall, width, height)
        if (media.turn % 180f == 0f) return box
        val angle = Math.toRadians(media.turn.toDouble())
        val across = (box.right - box.left) * width; val down = (box.bottom - box.top) * height
        val reachX = ((across * abs(cos(angle)) + down * abs(sin(angle))) / 2 / width).toFloat(); val reachY = ((across * abs(sin(angle)) + down * abs(cos(angle))) / 2 / height).toFloat()
        val x = (box.left + box.right) / 2; val y = (box.top + box.bottom) / 2
        return box.copy(left = x - reachX, top = y - reachY, right = x + reachX, bottom = y + reachY)
    }

    /** The verses of one frame, measured once. [drawFrame] uses it for a single picture; the film and the live preview keep it. */
    internal fun layOut(context: Context, project: StudioProject, surahName: String, frame: StudioFrame): VerseSheet {
        val (width, height) = dimensions(project)
        return VerseSheet(context, project, surahName, frame, width, height)
    }

    private fun drawTextContent(canvas: Canvas, context: Context, project: StudioProject,
        surahName: String, frame: StudioFrame, width: Int, height: Int, timeMs: Long?, boundsWidth: Int, boundsHeight: Int, part: ScenePart, onBounds: (String, Int, RectF) -> Unit) {
        checkTold((frame.words.isNotEmpty() || project.sound != null) && frame.words.all { it.text.isNotBlank() }) {
            say(R.string.text_frame_not_ready_load_then)
        }
        val sheet = VerseSheet(context, project, surahName, frame, width, height)
        val state = sheet.stateAt(timeMs)
        if (part != ScenePart.LABELS) sheet.draw(canvas, state, boundsWidth, boundsHeight, onBounds)
        if (part != ScenePart.VERSES) sheet.drawBeside(canvas, state)
    }

    internal fun labelFont(context: Context): Typeface = ResourcesCompat.getFont(context, R.font.arabic) ?: Typeface.create("sans-serif", Typeface.NORMAL)

    internal fun measuredLayoutBounds(canvas: Canvas, layout: StaticLayout, start: Int, end: Int, width: Int, height: Int): RectF? {
        val rect = RectF()
        // A line that was ended by hand is selected to the edge of the page, so each line is asked for its own letters.
        if (start < end) for (line in layout.getLineForOffset(start.coerceIn(0, layout.text.length))..layout.getLineForOffset((end - 1).coerceIn(0, layout.text.length))) {
            val from = maxOf(start, layout.getLineStart(line))
            val until = minOf(end, layout.getLineVisibleEnd(line))
            if (from >= until) continue
            val path = Path()
            layout.getSelectionPath(from, until, path)
            val own = RectF().also { path.computeBounds(it, true) }
            if (own.isEmpty) continue
            own.left = maxOf(own.left, layout.getLineLeft(line)); own.right = minOf(own.right, layout.getLineRight(line))
            if (rect.isEmpty) rect.set(own) else rect.union(own)
        }
        if (rect.isEmpty) return null
        val matrix = Matrix()
        @Suppress("DEPRECATION")
        canvas.getMatrix(matrix)
        matrix.mapRect(rect)
        if (!rect.intersect(0f, 0f, width.toFloat(), height.toFloat())) return null
        return RectF(rect.left / width, rect.top / height, rect.right / width, rect.bottom / height)
    }

    internal fun nativeOrnament(style:VerseStyle)=style.fontId=="uthmanic" || style.fontId=="qpc-hafs" || style.fontId.startsWith("qcf-")

    internal fun verseMarker(style:VerseStyle,ayah:Int):String {
        val digits=ayahNumeral(ayah)
        return when(style.verseNumberStyle) {
            "none"->""
            "plain"->digits
            "parentheses"->"($digits)"
            "ornament"->"\u06DD$digits"
            else->if(nativeOrnament(style))"\u06DD$digits" else "﴿$digits﴾"
        }
    }

    private fun verseFrame(verse: Verse): StudioFrame {
        val words = verse.publisherTokens()
        return StudioFrame(words = words.mapIndexed { i, word -> TimedWord(verse.surahId, verse.number, i + 1, word, 0, 1, i == words.lastIndex) },
            startMs = 0, endMs = 1)
    }

    /** Translations choose their own direction; labels follow the language they are written in. */
    internal fun annotationLayout(line: AnnotationLine, paint: TextPaint, width: Int, text: CharSequence = line.text, lines: Float = 1f): StaticLayout =
        textLayout(text, paint, width,
            if (line.translation || !InterfaceText.language.rightToLeft) TextDirectionHeuristics.FIRSTSTRONG_LTR else TextDirectionHeuristics.RTL, lines)

    // Layout.BREAK_STRATEGY_HIGH_QUALITY is the public API 23 name of the identical LineBreaker mode.
    @android.annotation.SuppressLint("WrongConstant")
    internal fun textLayout(text: CharSequence, paint: TextPaint, width: Int,
        direction: TextDirectionHeuristic = TextDirectionHeuristics.RTL, lines: Float = 1f): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(direction)
            .setIncludePad(true)
            .setLineSpacing(0f, 1.25f * lines)
            .setBreakStrategy(android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .build()

}
