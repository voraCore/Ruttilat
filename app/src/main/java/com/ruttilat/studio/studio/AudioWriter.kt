package com.ruttilat.studio.studio

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** As much as a voice needs to sound as it was published. What is kept for long is written with it. */
internal const val VOICE_BITRATE = 192_000
private const val STEP_MS = 400L
/** Longer than the slowest phone needs for one more piece of the file. */
private const val STUCK_MS = 45_000L

/**
 * Joins [items] into one AAC file. The device's codecs answer to a thread of their own: ending the work waits for them,
 * and a slow or stuck codec must never hold the screen.
 */
@OptIn(UnstableApi::class)
internal suspend fun writeAudio(context: Context, items: List<EditedMediaItem>, destination: File, failure: String, bitrate: Int? = null, onProgress: (Int) -> Unit = {}) =
    writeAudio(context, Composition.Builder(EditedMediaItemSequence.withAudioFrom(items)).build(), destination, failure, bitrate, onProgress)

@OptIn(UnstableApi::class)
internal suspend fun writeAudio(context: Context, composition: Composition, destination: File, failure: String, bitrate: Int? = null, onProgress: (Int) -> Unit = {}) {
    val thread = HandlerThread("ruttilat-audio").apply { start() }
    try {
        withContext(Handler(thread.looper).asCoroutineDispatcher()) {
            val done = CompletableDeferred<Unit>()
            val transformer = Transformer.Builder(context).setLooper(thread.looper).setAudioMimeType(MimeTypes.AUDIO_AAC)
                .apply { if (bitrate != null) setEncoderFactory(DefaultEncoderFactory.Builder(context).setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(bitrate).build()).build()) }.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) { done.complete(Unit) }
                override fun onError(composition: Composition, result: ExportResult, error: ExportException) { done.completeExceptionally(IOException(failure, error)) }
            }).build()
            var stuck = false
            try {
                transformer.start(composition, destination.absolutePath)
                // A codec that has stopped answering says nothing, so the work is watched and given up instead of being waited for without an end.
                val holder = ProgressHolder()
                var reached = -1L
                var still = 0
                while (withTimeoutOrNull(STEP_MS) { done.await() } == null) {
                    val shown = if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress else 0
                    onProgress(shown)
                    val now = shown * 1_000_000_000L + destination.length()
                    if (now != reached) { reached = now; still = 0 } else if (++still * STEP_MS >= STUCK_MS) { stuck = true; throw IOException(failure) }
                }
            }
            // To end a stuck codec takes as long as it is stuck, and nobody waits for that.
            finally { if (stuck) Handler(thread.looper).post { runCatching { transformer.cancel() } } else withContext(NonCancellable) { transformer.cancel() } }
        }
    } finally { thread.quitSafely() }
}
