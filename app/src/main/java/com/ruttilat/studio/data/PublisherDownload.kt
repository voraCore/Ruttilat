package com.ruttilat.studio.data

import com.ruttilat.studio.R
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val QUIET_ATTEMPTS = 3

/**
 * One published file, whole or not at all. When the connection drops, the next request asks for the rest of the same version, so a
 * long surah is never started again for its last minute. [target] appears only when every byte has arrived. With [keepPartial] a
 * paused download also continues later.
 */
internal suspend fun downloadPublisherFile(
    address: String, target: File, limit: Long, media: PublishedRecordingAsset? = null,
    connectTimeoutMs: Int = 15_000, readTimeoutMs: Int = 30_000, keepPartial: Boolean = false,
    connect: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
    onSize: suspend (Long) -> Unit = {}, onProgress: suspend (loaded: Long, total: Long) -> Unit = { _, _ -> },
): Unit = withContext(Dispatchers.IO) {
    if (keepPartial && target.isFile) return@withContext withDownloadBody(target.length()) { body -> body?.report(target.length()) }
    val partial = File(target.parentFile, "${target.name}.part")
    val mark = File(target.parentFile, "${target.name}.mark")
    // First line: the version the bytes belong to. Second line: its full length.
    var version = ""
    var expected = -1L
    if (keepPartial && partial.length() > 0) runCatching { mark.readLines() }.getOrNull()?.takeIf { it.size == 2 }?.let { (saved, length) -> version = saved; expected = length.toLongOrNull() ?: -1L }
    var loaded = if (version.isNotEmpty()) partial.length() else 0L
    if (loaded == 0L) partial.delete()
    var transfer: DownloadTransfer.Body? = null
    var finished = false
    var quiet = 0
    try {
        while (true) {
            val before = loaded
            try {
                withPublisherResponse(address, connectTimeoutMs, readTimeoutMs, connect = connect, configure = {
                    // A transparent decompression would make lengths and offsets meaningless.
                    setRequestProperty("Accept-Encoding", "identity")
                    if (loaded > 0) { setRequestProperty("Range", "bytes=$loaded-"); setRequestProperty("If-Range", version) }
                }) { connection, status ->
                    if (status == 416 && loaded > 0 && loaded == expected) return@withPublisherResponse
                    val continues = status == HttpURLConnection.HTTP_PARTIAL && loaded > 0 && connection.getHeaderField("Content-Range").orEmpty().startsWith("bytes $loaded-")
                    if (status != HttpURLConnection.HTTP_OK && !continues) {
                        if (status == HttpURLConnection.HTTP_PARTIAL || status == 416) { loaded = 0; version = "" }
                        throw connection.publisherStatus(status)
                    }
                    if (!continues) {
                        media?.validateDownload(connection)
                        loaded = 0
                        expected = connection.ruttilatContentLength
                        if (expected > limit) throw FileTooLargeException()
                        version = connection.getHeaderField("ETag")?.takeUnless { it.startsWith("W/") } ?: connection.getHeaderField("Last-Modified").orEmpty()
                        if (keepPartial && version.isNotEmpty() && expected > 0) mark.writeText("$version\n$expected") else mark.delete()
                        onSize(expected)
                    }
                    if (transfer == null) transfer = trackDownloadBody(expected)
                    transfer?.report(loaded)
                    connection.inputStream.use { input -> FileOutputStream(partial, continues).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            loaded += count
                            if (loaded > limit) throw FileTooLargeException()
                            transfer?.report(loaded)
                            onProgress(loaded, expected)
                        }
                    } }
                    if (loaded == 0L || expected > 0 && loaded < expected) throw EOFException()
                    if (expected > 0 && loaded > expected || media != null && loaded != media.bytes) throw ToldIOException(say(R.string.file_incomplete))
                }
                break
            } catch (dropped: IOException) {
                currentCoroutineContext().ensureActive()
                val passing = when (dropped) {
                    is FileTooLargeException -> false
                    is PublisherStatusException -> dropped.passing || dropped.status == HttpURLConnection.HTTP_PARTIAL || dropped.status == 416
                    is EOFException, is java.net.SocketException, is java.net.SocketTimeoutException, is java.net.UnknownHostException, is java.net.ProtocolException -> true
                    is javax.net.ssl.SSLHandshakeException, is javax.net.ssl.SSLPeerUnverifiedException -> false
                    is javax.net.ssl.SSLException -> true
                    else -> false
                }
                quiet = if (loaded > before) 0 else quiet + 1
                if (!passing || quiet >= QUIET_ATTEMPTS) throw if (dropped is EOFException) ToldIOException(say(R.string.download_cut_off_check_connection_then), dropped) else dropped
                // Without a version to compare, bytes from two answers must not be joined.
                if (version.isEmpty()) loaded = 0
                delay(((dropped as? PublisherStatusException)?.retryAfterMs ?: 0L).coerceIn(700L shl quiet, 8_000L))
            }
        }
        if (target.exists() && !target.delete() || !partial.renameTo(target)) throw ToldIOException(say(R.string.device_save_failed))
        finished = true
    } finally {
        transfer?.close()
        if (finished || !keepPartial || version.isEmpty()) { partial.delete(); mark.delete() }
    }
}

internal class FileTooLargeException : ToldIOException(say(R.string.file_larger_than_app_can_take))
