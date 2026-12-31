package com.ruttilat.studio.ui.listening

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.ruttilat.studio.data.ZipInPlace
import com.ruttilat.studio.data.ZippedFile
import java.io.EOFException
import java.io.InputStream
import kotlinx.coroutines.runBlocking

/** A player for sound alone. It opens a recitation wherever it is kept: a file of its own, one inside an archive, or the sound of a film. */
@OptIn(UnstableApi::class)
internal fun soundPlayer(context: Context): ExoPlayer.Builder =
    ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(SoundSource.Factory(DefaultDataSource.Factory(context)), SoundExtractors(context)))

/** The picture of a film is never decoded, since nothing shows it. */
internal fun ExoPlayer.withoutPictures(): ExoPlayer = apply { trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build() }

/** Hands every address to whatever can open it. */
@OptIn(UnstableApi::class)
private class SoundSource(private val usual: DataSource) : DataSource {
    private val zipped = ZippedSource()
    private var now = usual
    override fun open(spec: DataSpec): Long { now = if (ZippedFile.of(spec.uri.toString()) == null) usual else zipped; return now.open(spec) }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = now.read(buffer, offset, length)
    override fun addTransferListener(listener: TransferListener) { usual.addTransferListener(listener); zipped.addTransferListener(listener) }
    override fun getUri(): Uri? = now.uri
    override fun getResponseHeaders(): Map<String, List<String>> = now.responseHeaders
    override fun close() = now.close()

    class Factory(private val usual: DataSource.Factory) : DataSource.Factory { override fun createDataSource(): DataSource = SoundSource(usual.createDataSource()) }
}

@OptIn(UnstableApi::class)
private class ZippedSource : BaseDataSource(true) {
    private var uri: Uri? = null
    private var stream: InputStream? = null
    private var left = 0L

    override fun open(spec: DataSpec): Long {
        val file = checkNotNull(ZippedFile.of(spec.uri.toString()))
        uri = spec.uri
        transferInitializing(spec)
        if (spec.position > file.size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        left = if (spec.length == C.LENGTH_UNSET.toLong()) file.size - spec.position else minOf(spec.length, file.size - spec.position)
        stream = if (left > 0) runBlocking { ZipInPlace.open(file, spec.position) } else null
        transferStarted(spec)
        return left
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val count = stream?.read(buffer, offset, minOf(length.toLong(), left).toInt()) ?: -1
        if (count < 0) throw EOFException()
        left -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri
    override fun close() {
        uri = null
        val open = stream ?: return
        stream = null
        try { open.close() } finally { transferEnded() }
    }
}
