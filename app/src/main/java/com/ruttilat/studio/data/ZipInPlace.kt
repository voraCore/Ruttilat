package com.ruttilat.studio.data

import com.ruttilat.studio.R
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One file inside a compressed one that stays at its publisher. The table at the end of the archive says where each file begins, so a recitation
 * is asked for alone and the rest of the archive is never fetched.
 */
internal data class ZippedFile(val archive: String, val name: String, val headerAt: Long, val packed: Long, val size: Long, val stored: Boolean) {
    /** One line that names this file, to keep in a list and to open later without reading the table again. */
    val address: String get() = "$SCHEME:$archive#$headerAt,$packed,$size,${if (stored) 0 else 8},${URLEncoder.encode(name, "UTF-8")}"

    companion object {
        const val SCHEME = "zip"
        fun of(address: String): ZippedFile? {
            if (!address.startsWith("$SCHEME:https://")) return null
            val parts = address.substringAfterLast('#').split(',', limit = 5)
            if (parts.size != 5) return null
            val (at, packed, size) = parts.take(3).map { it.toLongOrNull()?.takeIf { number -> number >= 0 } ?: return null }
            val stored = when (parts[3]) { "0" -> true; "8" -> false; else -> return null }
            return ZippedFile(address.removePrefix("$SCHEME:").substringBeforeLast('#'), URLDecoder.decode(parts[4], "UTF-8"), at, packed, size, stored)
        }
    }
}

internal object ZipInPlace {
    private const val TAIL = 66_000
    private const val MOST_TABLE = 24 * 1024 * 1024
    /** Where the bytes of a file begin, after a header whose length only the header itself tells. */
    private val bodies = ConcurrentHashMap<Pair<String, Long>, Long>()

    /** The files of the archive at [address], in their order. Folders, encrypted files and rare ways of packing are left out. */
    suspend fun files(address: String): List<ZippedFile> {
        val (tail, length) = askingAgain { range(address, "bytes=-$TAIL") }
        val from = length - tail.size
        val end = (tail.size - 22 downTo 0).firstOrNull { tail.int(it) == 0x06054b50 && it + 22 + tail.short(it + 20) <= tail.size } ?: throw unreadable()
        var size = tail.uint(end + 12)
        var at = tail.uint(end + 16)
        if (at == 0xFFFFFFFFL || size == 0xFFFFFFFFL || tail.short(end + 10) == 0xFFFF) {
            // An archive of more than four gigabytes keeps the true numbers in a second, longer end.
            val locator = end - 20
            if (locator < 0 || tail.int(locator) != 0x07064b50) throw unreadable()
            val wide = askingAgain { range(address, tail.long(locator + 8).let { "bytes=$it-${it + 55}" }) }.first
            if (wide.size < 56 || wide.int(0) != 0x06064b50) throw unreadable()
            size = wide.long(40); at = wide.long(48)
        }
        if (size !in 0..MOST_TABLE.toLong() || at < 0 || at + size > length) throw unreadable()
        val table = if (at >= from) tail.copyOfRange((at - from).toInt(), (at - from + size).toInt()) else askingAgain { range(address, "bytes=$at-${at + size - 1}") }.first
        return parse(address, table)
    }

    internal fun parse(address: String, table: ByteArray): List<ZippedFile> = buildList {
        var at = 0
        while (at + 46 <= table.size && table.int(at) == 0x02014b50) {
            val flags = table.short(at + 8)
            val method = table.short(at + 10)
            var packed = table.uint(at + 20)
            var size = table.uint(at + 24)
            val nameLength = table.short(at + 28)
            val extraLength = table.short(at + 30)
            var header = table.uint(at + 42)
            val next = at + 46 + nameLength + extraLength + table.short(at + 32)
            if (next > table.size) throw unreadable()
            val name = name(table.copyOfRange(at + 46, at + 46 + nameLength), flags and 0x800 != 0)
            // The numbers that do not fit are written after the name, in the order they are missed.
            var extra = at + 46 + nameLength
            while (extra + 4 <= at + 46 + nameLength + extraLength) {
                val length = table.short(extra + 2)
                if (table.short(extra) == 1) {
                    var wide = extra + 4
                    fun next(): Long = table.long(wide).also { wide += 8 }
                    if (size == 0xFFFFFFFFL) size = next()
                    if (packed == 0xFFFFFFFFL) packed = next()
                    if (header == 0xFFFFFFFFL) header = next()
                }
                extra += 4 + length
            }
            if (!name.endsWith('/') && flags and 1 == 0 && (method == 0 || method == 8) && size > 0) add(ZippedFile(address, name, header, packed, size, method == 0))
            at = next
        }
    }

    /** Names are written in UTF-8, or in the letters of the Windows of whoever packed them. */
    private fun name(bytes: ByteArray, utf8: Boolean): String {
        if (utf8 || bytes.none { it < 0 }) return bytes.toString(Charsets.UTF_8)
        return try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() } catch (_: CharacterCodingException) { bytes.toString(Charset.forName("windows-1256")) }
    }

    /** The bytes of [file] from [position] to its end. What is not packed is asked for from there; what is packed has to be read up to there. */
    suspend fun open(file: ZippedFile, position: Long = 0): InputStream = withContext(Dispatchers.IO) { requireNetworkAllowed(); opened(file, position) }

    @Throws(IOException::class)
    private fun opened(file: ZippedFile, position: Long): InputStream {
        val key = file.archive to file.headerAt
        val body = bodies[key]
        val most = file.headerAt + 30 + 2 * 65_535L + file.packed
        if (body != null && file.stored) return connect(file.archive, "bytes=${body + position}-${body + file.packed - 1}").let { bounded(it, file.packed - position) }
        val stream = connect(file.archive, "bytes=${file.headerAt}-${body?.plus(file.packed)?.minus(1) ?: (most - 1)}")
        try {
            val header = ByteArray(30).also { stream.readAll(it) }
            if (header.int(0) != 0x04034b50) throw unreadable()
            val names = header.short(26) + header.short(28)
            bodies[key] = file.headerAt + 30 + names
            stream.pass(names.toLong())
            if (file.stored) {
                if (position <= SKIPPED) { stream.pass(position); return bounded(stream, file.packed - position) }
                stream.close()
                return opened(file, position)
            }
            val inflater = Inflater(true)
            return object : InflaterInputStream(bounded(stream, file.packed), inflater, 32 * 1024) {
                override fun close() { inflater.end(); super.close() }
            }.also { it.pass(position) }
        } catch (error: Throwable) { stream.close(); throw error }
    }

    private const val SKIPPED = 256 * 1024L

    private fun bounded(stream: InputStream, length: Long) = object : FilterInputStream(stream) {
        private var left = length
        override fun read(): Int = if (left <= 0) -1 else super.read().also { if (it >= 0) left-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int = if (left <= 0) -1 else super.read(b, off, minOf(len.toLong(), left).toInt()).also { if (it > 0) left -= it }
        override fun skip(n: Long): Long = super.skip(minOf(n, left)).also { left -= it }
    }

    private fun InputStream.readAll(into: ByteArray) { var at = 0; while (at < into.size) { val count = read(into, at, into.size - at); if (count < 0) throw EOFException(); at += count } }
    private fun InputStream.pass(bytes: Long) { var left = bytes; val waste = ByteArray(16 * 1024); while (left > 0) { val count = read(waste, 0, minOf(left, waste.size.toLong()).toInt()); if (count < 0) throw EOFException(); left -= count } }

    /** Follows the publisher to the server that keeps the file. Only a part of it is taken, so a server that hands over nothing but the whole is refused. */
    private fun connect(address: String, range: String): InputStream {
        var next = publisherHttpsUri(address) ?: throw ToldIOException(say(R.string.source_address_failed))
        repeat(5) {
            val connection = next.toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 12_000; connection.readTimeout = 25_000
                connection.setRequestProperty("User-Agent", ruttilatUserAgent)
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Range", range)
                when (val status = connection.responseCode) {
                    301, 302, 303, 307, 308 -> next = publisherHttpsUri(next.resolve(connection.getHeaderField("Location").orEmpty()).toString()) ?: throw ToldIOException(say(R.string.source_address_failed))
                    HttpURLConnection.HTTP_PARTIAL -> return object : FilterInputStream(connection.inputStream) { override fun close() { try { super.close() } finally { connection.disconnect() } } }
                    HttpURLConnection.HTTP_OK -> throw ToldIOException(say(R.string.archive_only_whole))
                    else -> throw connection.publisherStatus(status)
                }
            } catch (error: Throwable) { connection.disconnect(); throw error }
            connection.disconnect()
        }
        throw ToldIOException(say(R.string.source_address_failed))
    }

    /** A part of the archive, and how long the whole of it is. */
    private suspend fun range(address: String, range: String): Pair<ByteArray, Long> = withPublisherResponse(address, 12_000, 25_000, configure = {
        setRequestProperty("Accept-Encoding", "identity"); setRequestProperty("Range", range)
    }) { connection, status ->
        if (status == HttpURLConnection.HTTP_OK) throw ToldIOException(say(R.string.archive_only_whole))
        if (status != HttpURLConnection.HTTP_PARTIAL) throw connection.publisherStatus(status)
        val length = connection.getHeaderField("Content-Range").orEmpty().substringAfterLast('/').toLongOrNull() ?: throw unreadable()
        connection.readPublisherBytes(MOST_TABLE) to length
    }

    private fun unreadable() = ToldIOException(say(R.string.archive_unreadable))
    private fun ByteArray.short(at: Int): Int = (this[at].toInt() and 0xFF) or (this[at + 1].toInt() and 0xFF shl 8)
    private fun ByteArray.int(at: Int): Int = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).getInt(at)
    private fun ByteArray.uint(at: Int): Long = int(at).toLong() and 0xFFFFFFFFL
    private fun ByteArray.long(at: Int): Long = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).getLong(at)
}
