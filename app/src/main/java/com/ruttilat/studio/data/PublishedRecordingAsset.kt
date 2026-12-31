package com.ruttilat.studio.data

import com.ruttilat.studio.R
import com.ruttilat.studio.ui.listening.readListeningResponse
import java.io.IOException
import java.net.HttpURLConnection
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** HTTP metadata of the exact HTTPS asset linked beside the publisher's word clocks. */
internal data class PublishedRecordingAsset(val url: String, val bytes: Long, val etag: String, val modified: String) {
    fun validateDownload(connection: HttpURLConnection) {
        val length = connection.ruttilatContentLength
        if (connection.url.toExternalForm() != url || (length >= 0 && length != bytes) ||
            (etag.isNotEmpty() && etag != connection.getHeaderField("ETag")) ||
            (modified.isNotEmpty() && modified != connection.getHeaderField("Last-Modified"))) {
            throw ToldIOException(say(R.string.recitation_file_changed_since_timing_checked))
        }
    }
}

internal suspend fun PublicAssetCache.recordingAsset(origin: String): PublishedRecordingAsset? {
    val key = "$origin#ruttilat-http-audio"
    fun decode(json: JSONObject) = PublishedRecordingAsset(json.getString("url"), json.getLong("bytes"),
        json.getString("etag"), json.getString("modified"))
    if (!isOnline()) return cachedJson(key, PublicAsset.SOURCE_JSON)?.let(::decode)
    val response = rememberJson(key, refreshable = true, validate = { require(decode(it).bytes > 0) }) {
        suspend fun probe(method: String) = readListeningResponse(origin, requestMethod = method) { connection ->
            val type = connection.contentType.orEmpty().substringBefore(';')
            if (type.startsWith("text/") || type.contains("json")) throw ToldIOException(say(R.string.source_did_not_send_sound_file))
            val bytes = connection.ruttilatContentLength
            if (bytes <= 0) throw ToldIOException(say(R.string.recording_could_not_checked_at_source))
            JSONObject().put("url", connection.url.toExternalForm()).put("bytes", bytes)
                .put("etag", connection.getHeaderField("ETag").orEmpty())
                .put("modified", connection.getHeaderField("Last-Modified").orEmpty())
        }
        try { probe("HEAD") }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: IOException) { probe("GET") }
    }
    return decode(response)
}

/** The publisher commonly reports whole seconds for a recording with a fractional final second. */
internal fun compatibleRecordingDuration(published: Long, decoded: Long): Boolean =
    published > 0 && decoded > 0 && abs(published - decoded) <= if (published % 1000L == 0L) 1000L else 250L
