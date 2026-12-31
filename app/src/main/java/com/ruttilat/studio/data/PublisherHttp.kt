package com.ruttilat.studio.data

import com.ruttilat.studio.R
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun publisherHttpsUri(address: String): URI? {
    val uri = try { URI(address) } catch (_: URISyntaxException) { return null }
    return uri.takeIf { it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrBlank() && it.rawUserInfo == null }
}

private fun publisherRedirect(base: URI, location: String?): URI {
    val reference = location?.trim()?.takeIf { it.isNotEmpty() } ?: throw ToldIOException(say(R.string.source_address_failed))
    val target = try {
        // URI.resolve("?token=…") drops the filename on Android and the JVM.
        if (reference.startsWith('?')) base.toString().substringBefore('#').substringBefore('?') + reference
        else base.resolve(reference).toString()
    } catch (error: IllegalArgumentException) {
        throw ToldIOException(say(R.string.source_address_failed), error)
    }
    return publisherHttpsUri(target) ?: throw ToldIOException(say(R.string.source_address_failed))
}

private sealed interface PublisherReply<out T> {
    data class Redirect(val target: URI) : PublisherReply<Nothing>
    data class Complete<T>(val value: T) : PublisherReply<T>
}

/** Open anonymous publisher requests over HTTPS. Recheck each hop before connecting to it. */
internal suspend fun <T> withPublisherResponse(
    url: String,
    connectTimeoutMs: Int = 7_000,
    readTimeoutMs: Int = 9_000,
    method: String = "GET",
    connect: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
    configure: HttpURLConnection.() -> Unit = {},
    read: suspend (HttpURLConnection, Int) -> T,
): T = withContext(Dispatchers.IO) {
    var next = publisherHttpsUri(url) ?: throw ToldIOException(say(R.string.source_address_failed))
    requireNetworkAllowed()
    repeat(5) {
        currentCoroutineContext().ensureActive()
        val connection = connect(next)
        val reply = coroutineScope {
            val request = async {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                connection.requestMethod = method
                connection.setRequestProperty("User-Agent", ruttilatUserAgent)
                connection.configure()
                when (val status = connection.responseCode) {
                    301, 302, 303, 307, 308 -> PublisherReply.Redirect(publisherRedirect(next, connection.getHeaderField("Location")))
                    else -> PublisherReply.Complete(read(connection, status))
                }
            }
            // Disconnect also when the caller cancels a worker blocked in a network read.
            try { request.await() } finally { connection.disconnect() }
        }
        when (reply) {
            is PublisherReply.Redirect -> next = reply.target
            is PublisherReply.Complete -> return@withContext reply.value
        }
    }
    throw ToldIOException(say(R.string.source_address_failed))
}

internal suspend fun HttpURLConnection.readPublisherBytes(limit: Int, progress: DownloadTransfer.Body? = null): ByteArray {
    val expected = ruttilatContentLength
    if (expected > limit) throw ToldIOException(say(R.string.file_larger_than_app_can_take))
    return inputStream.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (count > limit - output.size()) throw ToldIOException(say(R.string.file_larger_than_app_can_take))
            output.write(buffer, 0, count)
            progress?.report(output.size().toLong())
        }
        if (output.size() == 0 || expected >= 0 && output.size().toLong() != expected)
            throw ToldIOException(say(R.string.source_incomplete))
        output.toByteArray()
    }
}

/** The publisher answered, but not with the document. [retryAfterMs] is what it asked for, when it asked. */
internal class PublisherStatusException(val status: Int, val retryAfterMs: Long? = null) : ToldIOException(when (status) {
    403, 401 -> say(R.string.source_refused_request_now, status)
    429 -> say(R.string.source_asks_wait_before_next_try)
    in 500..599 -> say(R.string.source_down_now, status)
    else -> say(R.string.source_could_not_reached, status)
}) {
    val passing: Boolean get() = status == 408 || status == 429 || status in 500..599
}

internal fun HttpURLConnection.publisherStatus(status: Int): PublisherStatusException =
    PublisherStatusException(status, getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.takeIf { it in 0..3_600 }?.times(1_000))

/** How long to rest before asking again, or null when the answer would be the same. */
private fun IOException.restBeforeAsking(restMs: Long): Long? = when (this) {
    is PublisherStatusException -> if (!passing || (retryAfterMs ?: 0) > 4_000) null else maxOf(retryAfterMs ?: 0, restMs)
    is QuranAudioSourceException -> restMs.takeIf { status in 500..599 || status == 429 }
    is javax.net.ssl.SSLPeerUnverifiedException, is javax.net.ssl.SSLHandshakeException -> null
    is java.net.SocketException, is java.net.SocketTimeoutException, is java.net.UnknownHostException, is java.io.EOFException, is javax.net.ssl.SSLException -> restMs
    else -> null
}

/** A dropped connection or a busy server is asked once more after a short rest. A refusal is an answer, so it is not repeated. */
internal suspend fun <T> askingAgain(restMs: Long = 700, ask: suspend () -> T): T = askingAgain(listOf(restMs), ask)

/** Longer work rides out a connection that drops and comes back: one more try after each rest in [rests]. */
internal suspend fun <T> askingAgain(rests: List<Long>, ask: suspend () -> T): T {
    for (rest in rests) try { return ask() } catch (error: IOException) {
        currentCoroutineContext().ensureActive()
        kotlinx.coroutines.delay(error.restBeforeAsking(rest) ?: throw error)
    }
    return ask()
}
