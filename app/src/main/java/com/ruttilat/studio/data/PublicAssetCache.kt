package com.ruttilat.studio.data

import android.content.Context
import android.net.ConnectivityManager
import com.ruttilat.studio.BuildConfig
import com.ruttilat.studio.R
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal const val ruttilatUserAgent = "RuttilatAndroid/${BuildConfig.VERSION_NAME}"

/** [REPAIRING] lets the caller look elsewhere before the last copy is used, and keeps that copy when an address disappears. */
internal enum class Asking { PLAIN, REPAIRING, LAST_COPY }
internal enum class PublicAsset { CATALOG, INDEX, PORTRAIT, SOURCE_JSON }
internal const val PUBLISHER_METADATA_AGE_MS = 15 * 60_000L

/** Disk cache for public metadata and images, retained across processes. Audio bypasses it. */
internal class PublicAssetCache(
    private val root: File,
    private val connected: () -> Boolean,
    private val connect: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val locks = Array(64) { Mutex() }
    internal val addresses = PublisherAddresses(File(root, "addresses.json"))
    @Volatile private var refreshAfter = 0L
    fun isOnline(): Boolean = connected()
    fun publisherWindow(): Long = maxOf(now() / PUBLISHER_METADATA_AGE_MS * PUBLISHER_METADATA_AGE_MS, refreshAfter)
    fun refreshPublishers() { refreshAfter = now(); rests.clear() }

    /** Hosts whose last complete answer is being shown because the newest question failed. */
    private val heldHosts = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    /** A publisher that just failed is left alone for a moment instead of delaying every reader that needs it. */
    private val rests = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun showsHeldCopy(domain: String): Boolean = heldHosts.any { it == domain || it.endsWith(".$domain") }
    private fun hostOf(url: String) = publisherHttpsUri(url)?.host.orEmpty()

    /** Read the last complete JSON response without joining or starting a network request. */
    suspend fun cachedJson(url: String, kind: PublicAsset): JSONObject? = withContext(Dispatchers.IO) {
        val file = cacheFile(url, kind, "application/json", null)
        read(file, JSON_LIMIT)?.let { entry -> parseCached(entry.bytes) { JSONObject(it.toString(Charsets.UTF_8)) } }
    }

    suspend fun <T : Any> get(
        url: String,
        kind: PublicAsset,
        limit: Int,
        accept: String? = null,
        language: String? = null,
        retained: (suspend () -> ByteArray?)? = null,
        refreshable: Boolean = kind == PublicAsset.CATALOG,
        asking: Asking = Asking.PLAIN,
        parse: (ByteArray) -> T,
    ): T = readOrFetch(url, kind, limit, accept, language, refreshable, parse, asking = asking) { held ->
        retained?.invoke()?.takeIf { it.isNotEmpty() && it.size <= limit }?.let { bytes ->
            val value = parseCached(bytes, parse)
            if (value != null) return@readOrFetch Fetched(value, bytes)
        }
        if (!connected()) throw ToldIOException(say(R.string.connect_internet_load_first_time))
        val response = askingAgain { request(url, limit, accept, language, held) }
        if (response.unchanged && held != null) Fetched(parse(held.bytes), held.bytes, held.etag, held.modified)
        else Fetched(parse(response.bytes), response.bytes.takeIf { response.cacheable }, response.etag, response.modified)
    }

    suspend fun rememberJson(
        url: String,
        refreshable: Boolean = false,
        keepMs: Long? = null,
        validate: (JSONObject) -> Unit,
        fetch: suspend () -> JSONObject,
    ): JSONObject = readOrFetch(url, PublicAsset.SOURCE_JSON, JSON_LIMIT, "application/json", null, refreshable || keepMs != null, { bytes ->
        JSONObject(bytes.toString(Charsets.UTF_8)).also(validate)
    }, keepMs) {
        val json = fetch().also(validate)
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        Fetched(json, bytes.takeIf { it.size <= JSON_LIMIT })
    }

    private suspend fun <T : Any> readOrFetch(
        url: String,
        kind: PublicAsset,
        limit: Int,
        accept: String?,
        language: String?,
        refreshable: Boolean,
        parse: (ByteArray) -> T,
        keepMs: Long? = null,
        asking: Asking = Asking.PLAIN,
        fetch: suspend (Entry?) -> Fetched<T>,
    ): T = withContext(Dispatchers.IO) {
        val target = cacheFile(url, kind, accept, language)
        locks[target.name.hashCode() and (locks.size - 1)].withLock {
            val disk = read(target, limit)
            if (disk != null && (!refreshable || disk.checkedAt in (if (keepMs == null) publisherWindow() else maxOf(now() - keepMs, refreshAfter))..now() || !connected())) {
                if (disk.bytes.isEmpty()) throw QuranAudioSourceException(404)
                parseCached(disk.bytes, parse)?.let { return@withLock it }
            }
            val checkedAt = now()
            val storedOnly = currentCoroutineContext()[StoredOnly] != null
            val held = disk?.takeIf { it.bytes.isNotEmpty() }
            // The last complete answer outlives a passing failure. A withdrawal is an answer of its own and removes it.
            fun heldValue(): T? = held?.takeIf { checkedAt - it.checkedAt in 0..HELD_COPY_AGE_MS }?.let { parseCached(it.bytes, parse) }?.also { if (!storedOnly) heldHosts += hostOf(url) }
            if (storedOnly || asking == Asking.LAST_COPY) return@withLock heldValue() ?: throw ToldIOException(say(R.string.not_saved_device_yet))
            if ((rests[target.name] ?: 0L) > checkedAt) heldValue()?.let { return@withLock it }
            val result = try { fetch(held) } catch (gone: QuranAudioSourceException) {
                if (gone.status in setOf(404, 410)) {
                    if (refreshable && asking == Asking.PLAIN) write(target, url, byteArrayOf(), checkedAt)
                    throw gone
                }
                rests[target.name] = checkedAt + REST_MS
                if (asking == Asking.PLAIN) heldValue()?.let { return@withLock it }
                throw gone
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failed: Exception) {
                // A page that no longer reads as the document counts as a failure too: the last copy that did is still true.
                rests[target.name] = checkedAt + REST_MS
                if (asking == Asking.PLAIN) heldValue()?.let { return@withLock it }
                throw failed
            }
            currentCoroutineContext().ensureActive()
            rests -= target.name
            heldHosts -= hostOf(url)
            if (result.bytes != null) write(target, url, result.bytes, checkedAt, result.etag, result.modified) else target.delete()
            result.value
        }
    }

    private fun cacheFile(url: String, kind: PublicAsset, accept: String?, language: String?): File {
        val key = MessageDigest.getInstance("SHA-256")
            .digest("$kind\n$url\n$accept\n$language".toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(root, kind.name.lowercase()), key)
    }

    private fun <T : Any> parseCached(bytes: ByteArray, parse: (ByteArray) -> T): T? = try {
        parse(bytes)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private class Entry(val bytes: ByteArray, val checkedAt: Long, val etag: String, val modified: String)
    private fun read(file: File, limit: Int): Entry? = try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            // The header keeps its first shape, so files written by earlier versions still open. Their two marks are empty.
            input.readUTF()
            val etag = input.readUTF()
            val modified = input.readUTF()
            val checkedAt = input.readLong()
            val size = input.readInt()
            if (size !in 0..limit) throw ToldIOException(say(R.string.file_incomplete))
            Entry(ByteArray(size).also(input::readFully), checkedAt, etag, modified)
        }
    } catch (_: IOException) {
        null
    }

    private fun write(file: File, url: String, bytes: ByteArray, checkedAt: Long, etag: String = "", modified: String = "") {
        val directory = file.parentFile ?: return
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) return
        val temporary = File(directory, ".${file.name}.tmp")
        try {
            DataOutputStream(temporary.outputStream().buffered()).use { output ->
                output.writeUTF(url)
                output.writeUTF(etag)
                output.writeUTF(modified)
                output.writeLong(checkedAt)
                output.writeInt(bytes.size)
                output.write(bytes)
            }
            // rename(2) atomically replaces a file on the same Android filesystem.
            // Where a rename cannot replace, drop the old copy first: a withdrawn response must never outlive its replacement.
            if (!temporary.renameTo(file) && !(file.delete() && temporary.renameTo(file))) throw ToldIOException(say(R.string.device_save_failed))
        } catch (_: IOException) {
            // The verified response remains available if the temporary disk store is full.
        } finally {
            temporary.delete()
        }
    }

    private suspend fun request(url: String, limit: Int, accept: String?, language: String?, held: Entry?): Response =
        withPublisherResponse(url, readTimeoutMs = 12_000, connect = connect, configure = {
            accept?.let { setRequestProperty("Accept", it) }
            language?.let { setRequestProperty("Accept-Language", it) }
            held?.etag?.takeIf(String::isNotEmpty)?.let { setRequestProperty("If-None-Match", it) }
            held?.modified?.takeIf(String::isNotEmpty)?.let { setRequestProperty("If-Modified-Since", it) }
        }) { connection, code ->
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && held != null) return@withPublisherResponse Response(byteArrayOf(), true, unchanged = true)
            if (code != HttpURLConnection.HTTP_OK) {
                if (code == 404 || code == 410) throw QuranAudioSourceException(code)
                throw connection.publisherStatus(code)
            }
            val noStore = connection.getHeaderField("Cache-Control").orEmpty().split(',')
                .any { it.trim().equals("no-store", ignoreCase = true) }
            Response(connection.readPublisherBytes(limit), !noStore, connection.mark("ETag"), connection.mark("Last-Modified"))
        }

    private fun HttpURLConnection.mark(name: String) = getHeaderField(name)?.trim()?.takeIf { it.length <= 512 }.orEmpty()

    private class Fetched<T>(val value: T, val bytes: ByteArray?, val etag: String = "", val modified: String = "")
    private class Response(val bytes: ByteArray, val cacheable: Boolean, val etag: String = "", val modified: String = "", val unchanged: Boolean = false)

    companion object {
        private const val JSON_LIMIT = 32 * 1024 * 1024
        private const val HELD_COPY_AGE_MS = 30 * 24 * 60 * 60_000L
        private const val REST_MS = 45_000L
        private var shared: PublicAssetCache? = null

        @Synchronized
        fun from(context: Context): PublicAssetCache {
            val directory = File(context.cacheDir, "public-assets-v1")
            shared?.takeIf { it.root == directory }?.let { return it }
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            return PublicAssetCache(directory, connected = { connectivity?.activeNetwork != null }).also { shared = it }
        }
    }
}
