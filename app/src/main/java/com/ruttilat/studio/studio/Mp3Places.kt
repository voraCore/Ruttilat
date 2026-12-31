package com.ruttilat.studio.studio

import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * Many recitations are MP3 files that spend another number of bytes on every moment, and either say nothing of where each moment is or say it for a hundred
 * places only. A player that is asked for a moment then guesses, and can be wrong by seconds. This counts the frames of the file and writes a table of
 * them before the first one, in the form players know. Not a single sample is changed.
 */
internal object Mp3Places {
    private val rates = arrayOf(intArrayOf(11025, 12000, 8000), null, intArrayOf(22050, 24000, 16000), intArrayOf(44100, 48000, 32000))
    private val first = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val second = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
    private const val TABLE_AT = 4 + 32
    private const val TABLE_HEAD = 26
    /** Bytes for one place, enough for a minute of the largest frames. */
    private const val ENTRY = 3

    private class Frame(val size: Int, val rate: Int, val samples: Int, val bitrate: Int)

    /** The frame a header stands for, or null where the four bytes are no header of a layer three frame. */
    private fun frame(header: Int): Frame? {
        if (header ushr 21 and 0x7FF != 0x7FF || header ushr 17 and 3 != 1) return null
        val version = header ushr 19 and 3
        val rate = rates[version]?.getOrNull(header ushr 10 and 3) ?: return null
        val bitrate = (if (version == 3) first else second).getOrNull(header ushr 12 and 15)?.takeIf { it > 0 } ?: return null
        val samples = if (version == 3) 1152 else 576
        return Frame(samples / 8 * bitrate * 1000 / rate + (header ushr 9 and 1), rate, samples, bitrate)
    }

    /** A frame of a file, by the byte it begins with and the moment it holds. */
    class Place(val offset: Long, val timeUs: Long)

    /** The frame at a moment of an MP3 file, found by counting and never taken from what the file says of itself. Null for any other kind of file. */
    fun at(file: File, timeUs: Long): Place? = counted(file)?.let { found ->
        val index = (timeUs * found.kind.rate / 1_000_000 / found.kind.samples).toInt().coerceIn(0, found.count - 1)
        var offset = found.from
        for (frame in 0 until index) offset += found.sizes[frame]
        Place(offset, index.toLong() * found.kind.samples * 1_000_000 / found.kind.rate)
    }

    private class Found(val from: Long, val header: Int, val kind: Frame, val sizes: IntArray, val count: Int, val even: Boolean, val tabled: Boolean, val end: Long)

    /** The pages of one surah are cut out of one file, one after another, so what was counted of it is kept for the next. */
    private var last: Triple<String, Pair<Long, Long>, Found?>? = null
    private fun counted(file: File): Found? = synchronized(this) {
        val mark = file.length() to file.lastModified()
        last?.takeIf { it.first == file.absolutePath && it.second == mark }?.let { return@synchronized it.third }
        scan(file).also { last = Triple(file.absolutePath, mark, it) }
    }

    private fun scan(file: File): Found? = RandomAccessFile(file, "r").use { input ->
        val length = input.length()
        val window = ByteArray(1 shl 16)
        var windowAt = -1L
        var windowSize = 0
        fun byte(at: Long): Int {
            if (at !in windowAt until windowAt + windowSize) { input.seek(at); windowAt = at; windowSize = input.read(window).coerceAtLeast(0); if (windowSize == 0) return 0 }
            return window[(at - windowAt).toInt()].toInt() and 0xFF
        }
        fun header(at: Long) = if (at + 4 > length) 0 else byte(at) shl 24 or (byte(at + 1) shl 16) or (byte(at + 2) shl 8) or byte(at + 3)
        var at = 0L
        // Titles and pictures may stand before the sound, one after another.
        while (at + 10 < length && byte(at) == 'I'.code && byte(at + 1) == 'D'.code && byte(at + 2) == '3'.code)
            at += 10 + (byte(at + 6) shl 21 or (byte(at + 7) shl 14) or (byte(at + 8) shl 7) or byte(at + 9))
        val limit = minOf(length, at + 200_000)
        // The first frame is one that three others follow.
        while (at < limit) {
            var next = at
            var good = 0
            while (good < 4) { val one = frame(header(next)) ?: break; next += one.size; good++ }
            if (good == 4) break
            at++
        }
        if (at >= limit) return null
        val start = header(at)
        val kind = checkNotNull(frame(start))
        var from = at
        val side = if (start ushr 19 and 3 == 3) (if (start ushr 6 and 3 == 3) 17 else 32) else if (start ushr 6 and 3 == 3) 9 else 17
        fun written(place: Long) = String(CharArray(4) { byte(place + it).toChar() })
        val tabled = written(at + TABLE_AT) == "VBRI"
        // The frame of a table is not a part of the sound. A table of a hundred places is off by half a minute in a long surah, so it is never believed.
        val hundred = written(at + 4 + side) in setOf("Xing", "Info")
        if (tabled || hundred) from += kind.size
        val bitrate = if (from > at) frame(header(from))?.bitrate ?: kind.bitrate else kind.bitrate
        var sizes = IntArray(16_384)
        var count = 0
        var even = true
        var here = from
        while (here + 4 <= length) {
            val head = header(here)
            val one = frame(head)
            if (one == null || one.rate != kind.rate || one.samples != kind.samples) {
                // A few damaged bytes inside a file, or the titles at its end.
                val again = (here + 1..minOf(length - 4, here + 4_096)).firstOrNull { place -> frame(header(place))?.let { it.rate == kind.rate && it.samples == kind.samples && frame(header(place + it.size)) != null } == true } ?: break
                // What was skipped belongs to the frame before, so every place after it stays right.
                if (count > 0) sizes[count - 1] += (again - here).toInt() else from = again
                even = false
                here = again
                continue
            }
            if (here + one.size > length) break
            if (count == sizes.size) sizes = sizes.copyOf(count * 2)
            sizes[count++] = one.size
            if (one.bitrate != bitrate) even = false
            here += one.size
        }
        Found(from, start, kind, sizes, count, even && !hundred, tabled, here).takeIf { count > 8 }
    }

    /** Copies the frames between two moments into [out], and gives the moment at which the first of them begins. Null for any other kind of file. */
    fun cut(file: File, out: File, fromMs: Long, untilMs: Long): Long? {
        val found = counted(file) ?: return null
        fun index(timeMs: Long) = timeMs * found.kind.rate / 1000 / found.kind.samples
        // A frame may hold its sound in the ones before it, so a few of those are taken as well.
        val first = (index(fromMs) - 4).coerceIn(0, found.count - 1L).toInt()
        val last = (index(untilMs) + 2).coerceIn(first.toLong(), found.count - 1L).toInt()
        var offset = found.from
        for (frame in 0 until first) offset += found.sizes[frame]
        var left = 0L
        for (frame in first..last) left += found.sizes[frame]
        BufferedOutputStream(out.outputStream(), 1 shl 16).use { output -> RandomAccessFile(file, "r").use { input ->
            input.seek(offset)
            val buffer = ByteArray(1 shl 16)
            while (left > 0) { val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt()); if (count < 0) break; output.write(buffer, 0, count); left -= count }
        } }
        write(out)
        return first.toLong() * found.kind.samples * 1000 / found.kind.rate
    }

    /** Writes [file] again with the table before its frames. True where that was done, and false where the file needs none or is no MP3. */
    fun write(file: File): Boolean {
        val found = scan(file) ?: return false
        if (found.even || found.tabled) return false
        // The table has to stand inside one frame, so it is given the largest there is. Fewer places cost nothing: from the nearest one the player counts on.
        val head = found.header and 0xF000.inv() and 0x200.inv() or 0x10000 or 0xE000
        val own = checkNotNull(frame(head))
        val table = ByteArray(own.size)
        val room = (own.size - TABLE_AT - TABLE_HEAD) / ENTRY
        val each = (found.count + room - 1) / room
        val entries = (found.count + each - 1) / each
        fun put(at: Int, value: Int, bytes: Int) { for (index in 0 until bytes) table[at + index] = (value ushr (8 * (bytes - 1 - index))).toByte() }
        put(0, head, 4)
        "VBRI".forEachIndexed { index, letter -> table[TABLE_AT + index] = letter.code.toByte() }
        put(TABLE_AT + 4, 1, 2)
        put(TABLE_AT + 10, (table.size + found.end - found.from).toInt(), 4)
        put(TABLE_AT + 14, entries * each, 4)
        put(TABLE_AT + 18, entries, 2); put(TABLE_AT + 20, 1, 2); put(TABLE_AT + 22, ENTRY, 2); put(TABLE_AT + 24, each, 2)
        var frame = 0
        for (entry in 0 until entries) {
            // Players count from the frame after the table.
            var size = 0
            repeat(each) { if (frame < found.count) size += found.sizes[frame++] }
            put(TABLE_AT + TABLE_HEAD + entry * ENTRY, size, ENTRY)
        }
        val made = File(file.parentFile, "${file.name}.placed")
        try {
            BufferedOutputStream(made.outputStream(), 1 shl 16).use { output ->
                output.write(table)
                RandomAccessFile(file, "r").use { input ->
                    input.seek(found.from)
                    val buffer = ByteArray(1 shl 16)
                    var left = found.end - found.from
                    while (left > 0) { val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt()); if (count < 0) break; output.write(buffer, 0, count); left -= count }
                }
            }
            return made.renameTo(file) || (file.delete() && made.renameTo(file))
        } finally { made.delete() }
    }
}
