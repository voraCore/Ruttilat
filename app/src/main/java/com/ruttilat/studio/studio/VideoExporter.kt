package com.ruttilat.studio.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.ruttilat.studio.R
import com.ruttilat.studio.data.*
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.soundFrame
import com.ruttilat.studio.data.tell
import com.ruttilat.studio.data.told
import java.io.File
import java.io.IOException
import java.util.PriorityQueue
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.android.asCoroutineDispatcher

/** Renders the editable word timeline and local media into H.264/AAC MP4 on the device. */
@OptIn(UnstableApi::class)
class VideoExporter(context: Context) {
    private val context = context.applicationContext

    suspend fun export(project: StudioProject, surahName: String, verses: List<Verse>, onProgress: (Int) -> Unit): Uri {
        return export(project, surahName, verses, null, onProgress)
    }

    suspend fun export(project: StudioProject, surahName: String, verses: List<Verse>, destination: Uri?, onProgress: (Int) -> Unit): Uri = export(project, surahName, verses, destination, null, onProgress)

    /** Makes the film for the gallery, for the place that was chosen, or for another part of this app, which gets it as the file [into]. */
    internal suspend fun export(project: StudioProject, surahName: String, verses: List<Verse>, destination: Uri?, into: File?, onProgress: (Int) -> Unit): Uri {
        requireTold(into != null || destination?.scheme == "content" || destination == null && android.os.Build.VERSION.SDK_INT >= 29) {
            say(R.string.choose_where_save_video_first)
        }
        val sourceRepository = QuranRepository(context, project.riwayah)
        sourceRepository.initializeChapters()
        sourceRepository.ensureChapter(project.surahId)
        if (project.opensWithBasmalah) sourceRepository.ensureBasmalah()
        require(project.secondsPerVerse in 1..60 && project.startAyah > 0 && project.endAyah >= project.startAyah)
        requireTold(project.exportFrameRate in ExportQuality.frameRates) { say(R.string.choose_30_or_60_frames_per) }
        requireTold(project.sourceAudioComplete) { say(R.string.project_not_ready) }
        val selected = verses.filter { it.surahId == project.surahId && it.number in project.startAyah..project.endAyah }.sortedBy { it.number }
        requireTold(selected.map { it.number } == (project.startAyah..project.endAyah).toList() && selected.all { it.text.isNotBlank() }) {
            say(R.string.text_chosen_verses_incomplete_load_surah)
        }
        val canonicalVerses = sourceRepository.verses(project.surahId).filter { it.number in project.startAyah..project.endAyah }
        requireTold(project.sound != null || selected == canonicalVerses) { say(R.string.text_differs_from_source) }
        val workDir = File(context.cacheDir, "ruttilat-export-${UUID.randomUUID()}")
        var published: Uri? = null
        var completed = false
        var overlay: TimelineOverlay? = null
        var timingLoader: QuranTimingRepository? = null
        try {
            withContext(Dispatchers.Main.immediate) { onProgress(0) }
            withContext(Dispatchers.IO) { checkTold(workDir.mkdirs()) { say(R.string.device_save_failed) } }
            val cachedTimingAudioValid = withContext(Dispatchers.IO) {
                if(project.sourceAudioPages.isNotEmpty())project.sourceAudioPages.all { page ->
                    runCatching { require(page.uri.toUri().scheme in setOf("file","content"));verifyAudioInput(page.uri.toUri());true }.getOrDefault(false)
                } else project.timingAudioUri?.let { runCatching { verifyAudioInput(it.toUri()); true }.getOrDefault(false) } == true
            }
            requireTold(project.sound == null || cachedTimingAudioValid) { say(R.string.saved_recording_no_longer_device) }
            val loaded = if (project.sound == null && project.includeRecitation && project.audioUri == null &&
                (project.frames.isEmpty() || !cachedTimingAudioValid)) {
                val repo = QuranRepository(context, project.riwayah)
                repo.initializeChapters()
                repo.ensureChapter(project.surahId)
                if (project.opensWithBasmalah) repo.ensureBasmalah()
                timingLoader = QuranTimingRepository(context)
                checkNotNull(timingLoader).load(project, repo)
            } else null
            val timedProject = if (loaded == null) project else project.copy(timingAudioUri=loaded.audioUri,timingOffsetMs=loaded.offsetMs,timingSource=loaded.source,
                    sourceAudioPages=loaded.sourcePages,sourceAudioManifestKey=loaded.manifestKey,sourceAudioComplete=true)
            val candidateFrames = if(project.sound!=null) listOf(checkNotNull(timedProject.soundFrame())) else if(loaded!=null) {
                val sourceFrames=retimeFramesForProject(timedProject,
                    shiftFrames(project.sourceLayoutFrames.ifEmpty { project.frames },-project.leadInMs),withHandTiming(loaded.words,project.handTiming))
                shiftFrames(sourceFrames,project.leadInMs)
            }else project.frames.ifEmpty {
                shiftFrames(framesForProject(timedProject,manualTimedWords(selected,project.secondsPerVerse)),project.leadInMs)
            }
            val sourceInfo=if(project.sound!=null) emptyMap() else prepareProjectAnnotations(context,timedProject,sourceRepository)
            val renderProject=timedProject.copy(verseAnnotations=sourceInfo)
            val wordsByAyah = canonicalVerses.associate { it.number to it.publisherTokens() }
            val basmalah = if (project.opensWithBasmalah) sourceRepository.basmalah().publisherTokens() else emptyList()
            val frames = candidateFrames.map { frame -> frame.copy(words = frame.words.map { word ->
                requireTold(word.surahId == project.surahId) { say(R.string.text_differs_from_source) }
                val source = if (word.ayahNumber == 0 && project.opensWithBasmalah) basmalah else wordsByAyah[word.ayahNumber]
                val text = source?.getOrNull(word.wordIndex - 1) ?: tell(say(R.string.text_differs_from_source))
                word.copy(text = text, isVerseEnd = word.ayahNumber > 0 && word.wordIndex == source.size)
            }) }
            requireTold(frames.isNotEmpty() && frames.all { (project.sound != null || it.words.isNotEmpty()) && it.endMs > it.startMs }) {
                say(R.string.there_nothing_export_yet_set_words)
            }
            if(project.sound==null && timedProject.sourceAudioPages.isNotEmpty()) {
                val expected=wordsByAyah.flatMap { (ayah,words) -> words.indices.map { ayah to it+1 } }.toSet()
                requireTold(frames.flatMap { it.words }.filter { it.ayahNumber>0 }.map { it.ayahNumber to it.wordIndex }.toSet()==expected) {
                    say(R.string.project_not_ready)
                }
            }
            val sourceDurationMs=(timedProject.sourceAudioPages.maxOfOrNull { it.startMs+it.durationMs }
                ?: (frames.maxOf { it.endMs }-project.leadInMs)).coerceAtLeast(1)
            val durationMs = project.leadInMs+sourceDurationMs+project.tailOutMs
            val audioPages=if(project.audioUri==null)timedProject.sourceAudioPages.sortedBy { it.startMs } else emptyList()
            val audio = if (!project.includeRecitation) null else (project.audioUri ?: audioPages.firstOrNull()?.uri ?: loaded?.audioUri ?: project.timingAudioUri)?.toUri()
            val audioOffset = if (project.audioUri != null) 0L else loaded?.offsetMs ?: project.timingOffsetMs
            requireTold(!project.includeRecitation || audio != null) { say(R.string.load_recitation_project_before_exporting) }
            withContext(Dispatchers.IO) {
                if(audioPages.isNotEmpty() && project.includeRecitation)audioPages.forEach { verifyAudioInput(it.uri.toUri()) }
                else audio?.let { verifyAudioInput(it) }
                overlay = TimelineOverlay(context, renderProject.copy(frames=frames), surahName, frames).also { it.prepare() }
            }
            withContext(Dispatchers.Main.immediate) { onProgress(25) }
            val baseItems = withContext(Dispatchers.IO) { buildBackground(project, durationMs, workDir) }
            val backgroundAudio = withContext(Dispatchers.IO) { backgroundHasAudio(project) }
            val cadence = if (project.backgroundVideoUri != null) withContext(Dispatchers.IO) {
                frameCadenceItem(project, durationMs, File(workDir, "cadence.png"))
            } else null
            // The strengths follow the times that are really written, also where these were only read now.
            val heard = timedProject.copy(frames = frames)
            val beside = withContext(Dispatchers.IO) { besideVoice(heard) }
            val composition = Composition.Builder(buildList {
                if (cadence != null) {
                    // Media3's first video input establishes the output timestamps. A transparent
                    // image supplies the selected cadence while the original video keeps its source clock.
                    add(EditedMediaItemSequence.withVideoFrom(listOf(cadence)))
                }
                add(if (backgroundAudio) EditedMediaItemSequence.withAudioAndVideoFrom(baseItems) else EditedMediaItemSequence.withVideoFrom(baseItems))
                if (audio != null) add(narration(audioPages, SoundPart(audio, audioOffset, sourceDurationMs), project.leadInMs, project.tailOutMs, heard.voicePlan()))
                addAll(beside)
            }).setEffects(Effects(emptyList(), listOfNotNull(
                Presentation.createForWidthAndHeight(SceneRenderer.dimensions(project).first,
                    SceneRenderer.dimensions(project).second, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                if (Backdrop.camera(project, durationMs, durationMs).scale != 1f) MatrixTransformation { us ->
                    Backdrop.camera(project, us / 1000, durationMs).let { camera -> android.graphics.Matrix().apply { setScale(camera.scale, camera.scale); postTranslate(2 * camera.x, -2 * camera.y) } }
                } else null,
                SceneOverFilm(checkNotNull(overlay)),
            ))).build()
            val output = File(workDir, "ruttilat.mp4")
            transform(composition, output, project, upright = into != null, onProgress)
            withContext(Dispatchers.IO) {
                verifyOutput(output, project.includeRecitation || backgroundAudio || beside.isNotEmpty(), SceneRenderer.dimensions(project), project.exportFrameRate)
                if (into != null) { output.copyTo(into, overwrite = true); published = into.toUri(); return@withContext }
                val resolver = context.contentResolver
                val title = project.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifBlank { say(R.string.ruttilat) }
                val uri = destination ?: if (android.os.Build.VERSION.SDK_INT >= 29) resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "$title-${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Ruttilat")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }) ?: throw ToldIOException(say(R.string.video_could_not_saved_movies_folder))
                else throw ToldIOException(say(R.string.chosen_place_cannot_opened_choose_another))
                published = uri
                resolver.openOutputStream(uri, "w")?.use { destination -> output.inputStream().use { source ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        destination.write(buffer, 0, count)
                    }
                } } ?: throw ToldIOException(say(R.string.video_could_not_saved_check_free))
                currentCoroutineContext().ensureActive()
                if (destination == null && android.os.Build.VERSION.SDK_INT >= 29) {
                    checkTold(resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) > 0) { say(R.string.video_could_not_saved_check_free) }
                }
            }
            withContext(Dispatchers.Main.immediate) { onProgress(100) }
            completed = true
            return checkNotNull(published)
        } catch (error: CancellationException) { throw error }
        catch (error: OutOfMemoryError) { throw ToldIOException(say(R.string.device_has_too_little_memory_quality),error) }
        catch (error: SecurityException) { throw ToldIOException(say(R.string.one_files_could_not_read_choose), error) }
        catch (error: Exception) { throw IOException(error.told() ?: say(R.string.video_could_not_exported_device), error) }
        finally {
            withContext(NonCancellable + Dispatchers.IO) {
                overlay?.close()
                if (!completed && into == null) published?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                timingLoader?.releaseTemporaryAudio()
                workDir.deleteRecursively()
            }
        }
    }

    private fun backgroundHasAudio(project: StudioProject): Boolean {
        val uri=project.backgroundVideoUri?.toUri() ?: return false
        if(project.backgroundSettings.videoMuted)return false
        val extractor=MediaExtractor()
        return try { extractor.setDataSource(context,uri,null);(0 until extractor.trackCount).any { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true } }
        finally { extractor.release() }
    }

    private suspend fun buildBackground(project: StudioProject, durationMs: Long, directory: File): List<EditedMediaItem> {
        val b=project.backgroundSettings
        val videoUri=project.backgroundVideoUri?.toUri()
        if(videoUri!=null) {
            requireTold(videoUri.scheme in setOf("file","content","android.resource")){say(R.string.choose_background_video_from_device)}
            val retriever=MediaMetadataRetriever()
            try {
                retriever.setDataSource(context,videoUri)
                val videoDuration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?:0L
                val end=b.videoEndMs?:videoDuration
                requireTold(b.videoStartMs in 0 until end && end<=videoDuration){say(R.string.chosen_part_goes_past_end_background)}
                val available=end-b.videoStartMs
                val result=mutableListOf<EditedMediaItem>()
                var remaining=durationMs
                while(remaining>0) {
                    currentCoroutineContext().ensureActive()
                    val part=minOf(remaining,available)
                    // Each item owns its processor state; surround input is downmixed
                    // to stereo before AAC encoding and composition with recitation.
                    val processors=if(b.videoMuted)emptyList()else listOf(ChannelMixingAudioProcessor().apply {
                        for(channels in 1..8)putChannelMixingMatrix(backgroundChannelMatrix(channels,b.videoVolume))
                    })
                    val effects=Effects(processors,BackgroundGeometry.videoEffects(project))
                    result+=EditedMediaItem.Builder(MediaItem.Builder().setUri(videoUri).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(b.videoStartMs).setEndPositionMs(b.videoStartMs+part).build()).build())
                        .setRemoveAudio(b.videoMuted).setEffects(effects).setFrameRate(project.exportFrameRate).build()
                    remaining-=part
                    if(!b.videoLoop && remaining>0) {
                        val lastPts=lastVideoSampleBefore(videoUri,end*1000)
                        val last=retriever.getFrameAtTime(lastPts,MediaMetadataRetriever.OPTION_CLOSEST)
                            ?:tell(say(R.string.background_video_unreadable))
                        try { result+=backgroundStill(project,last,remaining,File(directory,"hold.png"),videoHold=true) } finally { last.recycle() }
                        remaining=0
                    }
                }
                return result
            } finally { retriever.release() }
        }
        val background=SceneRenderer.loadBackground(context,project)
        return try { listOf(backgroundStill(project,background,durationMs,File(directory,"background.png"))) }
        finally { background?.recycle() }
    }

    /** Read actual presentation timestamps, including reordered frames, rather than guessing a frame interval. */
    private suspend fun lastVideoSampleBefore(uri:Uri,endUs:Long):Long {
        val extractor=MediaExtractor()
        try {
            extractor.setDataSource(context,uri,null)
            val video=(0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true
            }?:tell(say(R.string.background_video_unreadable))
            extractor.selectTrack(video)
            extractor.seekTo((endUs-1).coerceAtLeast(0),MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var last=-1L
            var samples=0
            while(extractor.sampleTime>=0) {
                val pts=extractor.sampleTime
                if(pts<endUs&&pts>last)last=pts
                // Do not stop at the first PTS beyond the cut: B-frame presentation
                // timestamps need not follow the extractor's decode order.
                if(samples++%256==0)currentCoroutineContext().ensureActive()
                if(!extractor.advance())break
            }
            checkTold(last>=0){say(R.string.background_video_unreadable)}
            return last
        }finally{extractor.release()}
    }

    private fun backgroundStill(project:StudioProject, source:Bitmap?, durationMs:Long, file:File,videoHold:Boolean=false):EditedMediaItem {
        val (filmWidth,filmHeight)=SceneRenderer.dimensions(project)
        // The film comes closer to a still background, so it is drawn as large as it is seen at the end, up to what the library reads whole.
        val closer=if(!videoHold&&Backdrop.camera(project,1,1).scale!=1f)minOf(Backdrop.closest(project.backgroundSettings),WHOLE_PICTURE/maxOf(filmWidth,filmHeight))else 1f
        val width=(filmWidth*closer).roundToInt();val height=(filmHeight*closer).roundToInt()
        val image=createBitmap(width,height)
        try {
            // Media3 Presentation/viewport fills video letterboxing with black.
            val canvas=Canvas(image);canvas.drawColor(if(videoHold)Color.BLACK else project.background.toInt())
            if(source!=null)BackgroundGeometry.drawImage(canvas,source,project.backgroundSettings,width,height)
            // The veil over a video belongs to the overlay, which also covers its held last frame.
            if(!videoHold) { if(source==null)Backdrop.of(project)?.let { scene -> SceneGrade.draw(canvas,project.backgroundSettings) { scene.drawStill(canvas,width,height) } };SceneRenderer.drawVeil(canvas,project) }
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        }finally{image.recycle()}
        return EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(file)).setMimeType(MimeTypes.IMAGE_PNG).setImageDurationMs(durationMs).build()).setFrameRate(project.exportFrameRate).build()
    }

    private fun frameCadenceItem(project: StudioProject, durationMs: Long, file: File): EditedMediaItem {
        val (width, height) = SceneRenderer.dimensions(project)
        val image = createBitmap(width, height)
        try {
            image.eraseColor(Color.TRANSPARENT)
            file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { image.recycle() }
        return EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(file)).setMimeType(MimeTypes.IMAGE_PNG)
            .setImageDurationMs(durationMs).build()).setFrameRate(project.exportFrameRate).build()
    }

    /** The codecs answer to a thread of their own, as in [writeAudio]: starting or ending one can take seconds, and the screen stays free meanwhile. */
    private suspend fun transform(composition: Composition, output: File, project:StudioProject, upright: Boolean, onProgress: (Int) -> Unit) {
        val thread = HandlerThread("ruttilat-video").apply { start() }
        try { withContext(Handler(thread.looper).asCoroutineDispatcher()) { transform(composition, output, project, thread.looper, upright, onProgress) } }
        finally { thread.quitSafely() }
    }

    private suspend fun transform(composition: Composition, output: File, project:StudioProject, looper: Looper, upright: Boolean, onProgress: (Int) -> Unit) {
        suspend fun report(value: Int) = withContext(Dispatchers.Main) { onProgress(value) }
        coroutineScope {
            val completion = CompletableDeferred<Unit>()
            val bitrate = ExportQuality.videoBitrate(project.exportResolution, project.exportFrameRate)
            val encoder=DefaultEncoderFactory.Builder(context).setEnableFallback(false)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).setiFrameIntervalSeconds(1f).setMaxBFrames(0).build())
                .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(ExportQuality.AUDIO_BITRATE).build()).build()
            // An upright film is stored lying down with a note to turn it, which some editing programs do not read.
            val transformer = Transformer.Builder(context).setPortraitEncodingEnabled(upright).setLooper(looper).setEncoderFactory(encoder).setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { completion.complete(Unit) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        completion.completeExceptionally(ToldIOException(say(R.string.device_cannot_make_quality_try_1080p, exportException.errorCode), exportException))
                    }
                }).build()
            var progress: Job? = null
            try {
                transformer.start(composition, output.absolutePath)
                progress = launch {
                    val holder = ProgressHolder()
                    var last = 25
                    while (isActive) {
                        delay(300)
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            val current = 25 + holder.progress.coerceIn(0, 100) * 70 / 100
                            if (current > last) { report(current); last = current }
                        }
                    }
                }
                completion.await()
                report(96)
            } finally {
                progress?.cancel()
                withContext(NonCancellable) { transformer.cancel() }
                completion.cancel()
            }
        }
    }

    private fun verifyAudioInput(uri: Uri) {
        requireTold(uri.scheme in setOf("content", "file", "android.resource")) { say(R.string.load_recitation_project_before_exporting) }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            checkTold((0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }) { say(R.string.file_has_no_sound) }
        } finally { extractor.release() }
    }

    private suspend fun verifyOutput(file: File, expectAudio: Boolean, expectedSize: Pair<Int,Int>, expectedFrameRate: Int) {
        checkTold(file.isFile && file.length() > 0) { say(R.string.video_could_not_saved_check_free) }
        val metadata=MediaMetadataRetriever()
        try {
            metadata.setDataSource(file.absolutePath)
            val encodedWidth=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:0
            val encodedHeight=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:0
            val rotation=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?:0
            val actual=if(rotation%180!=0)encodedHeight to encodedWidth else encodedWidth to encodedHeight
            checkTold(actual==expectedSize){say(R.string.device_did_not_produce_chosen_quality)}
        }finally{metadata.release()}
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val tracks = (0 until extractor.trackCount).map { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty() }
            checkTold(tracks.any { it.startsWith("video/") }) { say(R.string.video_could_not_exported_device) }
            checkTold(!expectAudio || tracks.any { it.startsWith("audio/") }) { say(R.string.recitation_not_joined_video_try_again) }
            extractor.selectTrack(tracks.indexOfFirst { it.startsWith("video/") })
            // Sort only a bounded reorder window; long chapters never retain every frame timestamp.
            val pending = PriorityQueue<Long>()
            val idealInterval = 1_000_000.0 / expectedFrameRate
            var previous: Long? = null
            var count = 0L
            fun verifyTimestamp(timestamp: Long) {
                previous?.let { before ->
                    checkTold(abs((timestamp - before) - idealInterval) <= 1_000.0) {
                        say(R.string.device_did_not_reach_frames_per, expectedFrameRate)
                    }
                }
                previous = timestamp
                count++
            }
            var read = 0L
            while (extractor.sampleTime >= 0) {
                if (read++ % 1024 == 0L) currentCoroutineContext().ensureActive()
                pending.add(extractor.sampleTime)
                if (pending.size > 32) verifyTimestamp(pending.remove())
                if (!extractor.advance()) break
            }
            while (pending.isNotEmpty()) verifyTimestamp(pending.remove())
            checkTold(count >= 2) { say(R.string.film_too_short_choose_longer_range) }
        } finally { extractor.release() }
    }
}

/** The longest side of a picture that the library reads as it is, without making it smaller. */
private const val WHOLE_PICTURE = 4096f

/** Mono/stereo retain their channel layout. Standard surround uses Media3's speaker
 * coefficients; wider 7/8-channel layouts fall back to a safe all-channel average.
 * Normalize correlated full-scale inputs before applying the user's gain, avoiding
 * clipping and keeping the encoded background at no more than two channels. */
@OptIn(UnstableApi::class)
internal fun backgroundChannelMatrix(channels:Int,volume:Float):ChannelMixingMatrix {
    require(channels in 1..8 && volume.isFinite() && volume in 0f..1f)
    val outputs=if(channels==1)1 else 2
    val matrix=when {
        channels<=2->ChannelMixingMatrix.createForConstantGain(channels,outputs)
        channels<=6->ChannelMixingMatrix.createForConstantPower(channels,outputs)
        else->ChannelMixingMatrix(channels,outputs,FloatArray(channels*outputs){1f/channels})
    }
    val peak=(0 until outputs).maxOf { output ->
        (0 until channels).sumOf { input -> matrix.getMixingCoefficient(input,output).toDouble() }
    }.toFloat().coerceAtLeast(1f)
    return matrix.scaleBy(volume/peak)
}
