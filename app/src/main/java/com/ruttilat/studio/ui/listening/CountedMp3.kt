package com.ruttilat.studio.ui.listening

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.MpegAudioUtil
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp3.Mp3Extractor
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The kinds of files the player knows, with [CountedMp3] in place of its own reader of MP3. */
@OptIn(UnstableApi::class)
internal class SoundExtractors(context: Context) : ExtractorsFactory {
    private val usual = DefaultExtractorsFactory()
    private val moments = File(context.applicationContext.cacheDir, "sound-moments")
    override fun createExtractors(): Array<Extractor> = createExtractors(Uri.EMPTY, emptyMap())
    override fun createExtractors(uri: Uri, headers: Map<String, List<String>>): Array<Extractor> =
        usual.createExtractors(uri, headers).map { if (it is Mp3Extractor) CountedMp3(uri.toString().substringBefore('?'), moments) else it }.toTypedArray()
}

/**
 * Reads an MP3 so that every moment is where it is said to be. The table that comes with such a file knows a hundred places, and in a long surah each of
 * them is off by many seconds: the reader would be heard at one verse and followed at another. So the table is never asked. Where all moments of the file
 * are of one size the place is a sum, and on arrival it is looked at whether a moment really begins there. Where they are not, or the sum was wrong,
 * the moments are counted while the file is read: a jump beyond what was counted reads on up to it, and the places are kept for the next time.
 */
@OptIn(UnstableApi::class)
internal class CountedMp3(private val address: String, private val folder: File) : Extractor {
    private var output: ExtractorOutput? = null
    private val reader = Mp3Extractor()
    private var counts: Counts? = null

    override fun sniff(input: ExtractorInput): Boolean = Mp3Extractor().sniff(input)
    override fun init(output: ExtractorOutput) { this.output = output }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val counts = counts ?: begin(input)
        counts.input = input
        counts.correction()?.let { (place, timeUs) ->
            reader.seek(place, timeUs)
            seekPosition.position = place
            return Extractor.RESULT_SEEK
        }
        return reader.read(input, seekPosition)
    }

    private fun begin(input: ExtractorInput): Counts {
        val kind = try { SoundKind.of(input) } finally { input.resetPeekPosition() }
        return Counts(checkNotNull(output), Moments.of(address, input.length, folder), kind).also { counts = it; reader.init(it) }
    }

    override fun seek(position: Long, timeUs: Long) { reader.seek(position, timeUs); counts?.seek(position, timeUs) }
    override fun release() { reader.release(); counts?.release() }

    private class Counts(private val out: ExtractorOutput, private val moments: Moments, private val kind: SoundKind) : ExtractorOutput, TrackOutput, SeekMap {
        lateinit var input: ExtractorInput
        private lateinit var track: TrackOutput
        private var lengthUs = C.TIME_UNSET
        /** How many bytes one frame has, while a sum still holds for this file. */
        @Volatile private var each = kind.frameBytes
        private var first = 0L
        /** The frame that is read next, the one that was asked for, and where the way to it began. */
        private var frame = 0
        private var wanted = 0
        private var from = 0
        private var wantedUs = 0L
        private var unproven = false
        private val waste = ByteArray(4096)
        private val around = if (kind.certain) SURE_AROUND else AROUND
        private fun timeOf(frame: Int) = frame.toLong() * kind.samples * 1_000_000 / kind.rate
        /** A frame borrows from those before it, so a few of them are given along. */
        private fun frameFor(timeUs: Long) = maxOf(0, (timeUs * kind.rate / 1_000_000 / kind.samples).toInt() - 12)

        override fun track(id: Int, type: Int): TrackOutput { track = out.track(id, type); return this }
        override fun endTracks() = out.endTracks()
        override fun seekMap(map: SeekMap) {
            first = input.position
            moments.note(0, first)
            moments.note(kind.looked, first + kind.lookedBytes)
            val each = each
            lengthUs = if (each != null && kind.table == null && input.length > first) ((input.length - first) / each * kind.samples * 1_000_000 / kind.rate).toLong() else map.durationUs
            out.seekMap(this)
        }

        override fun isSeekable() = true
        override fun getDurationUs() = lengthUs
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val asked = frameFor(timeUs)
            val counted = moments.before(asked) ?: return SeekMap.SeekPoints(SeekPoint.START)
            val each = each
            if (each == null || asked - counted.first <= NEAR) return SeekMap.SeekPoints(SeekPoint(timeOf(counted.first), counted.second))
            return SeekMap.SeekPoints(SeekPoint(timeOf(asked), counted.second + ((asked - counted.first) * each).toLong() - around))
        }

        fun seek(position: Long, timeUs: Long) {
            val counted = moments.at(position)
            val each = each
            unproven = counted == null && each != null && position > first
            frame = counted ?: moments.beforeByte(position)?.takeIf { unproven && each != null }?.let { (known, at) -> known + ((position + around - at) / checkNotNull(each)).roundToInt() } ?: 0
            from = frame; wantedUs = timeUs; wanted = frameFor(timeUs)
            told(null)
        }

        /** After a jump that was a sum: nothing where a frame begins there indeed. Otherwise the counted place from which the file has to be read. */
        fun correction(): Pair<Long, Long>? {
            if (!unproven) return null
            unproven = false
            val proven = try { proven() } finally { input.resetPeekPosition() }
            if (proven) return null
            each = null
            val place = checkNotNull(moments.before(wanted))
            seek(place.second, wantedUs)
            return place.second to wantedUs
        }
        private fun proven(): Boolean {
            val each = each ?: return false
            val block = ByteArray(2 * around + 4 + 3 * (each.toInt() + 2))
            // At the very end of a file there is no more to compare with.
            try { if (!input.peekFully(block, 0, block.size, true)) return true } catch (_: EOFException) { return true }
            val header = MpegAudioUtil.Header()
            val whole = !kind.certain && each == each.toLong().toDouble()
            return (if (whole) around..around else 0..2 * around).any { begins ->
                var at = begins
                (0 until 4).all { at + 4 <= block.size && header.setForHeaderData(ByteBuffer.wrap(block, at, 4).int) && header.sampleRate == kind.rate && header.samplesPerFrame == kind.samples && true.also { at += header.frameSize } }
            }
        }

        override fun format(format: Format) = track.format(format)
        override fun durationUs(durationUs: Long) = track.durationUs(lengthUs)
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, part: Int): Int =
            if (frame >= wanted) track.sampleData(input, length, allowEndOfInput, part) else input.read(waste, 0, minOf(length, waste.size))
        override fun sampleData(data: ParsableByteArray, length: Int, part: Int) { if (frame >= wanted) track.sampleData(data, length, part) else data.skipBytes(length) }
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            moments.note(frame, input.position - size - offset)
            if (frame >= wanted) { track.sampleMetadata(timeOf(frame), flags, size, offset, cryptoData); if (frame == wanted && frame > from) { told(null); moments.save() } }
            else if (wanted - from > TOLD_FROM && (frame - from) % 400 == 0) told((frame - from).toFloat() / (wanted - from))
            frame++
        }
        private var mine = false
        private fun told(part: Float?) { if (part != null || mine) { mine = part != null; shown.value = part } }
        fun release() { told(null); moments.save() }
    }

    companion object {
        /** A place that was counted is taken when it is about ten seconds away. */
        private const val NEAR = 400
        /** How many bytes a sum may be off where a rate does not come out even. */
        private const val AROUND = 2
        /** The same where the file itself confirms the sum for its whole length. It is a thousandth of a second. */
        private const val SURE_AROUND = 24
        /** The way to a place is only shown when it is long: five minutes of the recitation. */
        private const val TOLD_FROM = 12_000
        private val shown = MutableStateFlow<Float?>(null)
        /** How far the way to a moment that was asked for is read, while it has to be read. */
        val finding: StateFlow<Float?> = shown.asStateFlow()
    }
}

/** What the first seconds of an MP3 say of the rest: the table it brings, and how many bytes every frame has where they are all alike. */
@OptIn(UnstableApi::class)
internal class SoundKind(val table: String?, val frameBytes: Double?, val samples: Int, val rate: Int, val looked: Int = 0, val lookedBytes: Long = 0,
    /** The table says of the whole file what the first seconds say. */
    val certain: Boolean = false) {
    companion object {
        /** Some files find their rate only after the first few seconds, so the second half of what is looked at decides. */
        private const val LOOKED_AT = 600
        private val unknown = SoundKind(null, null, 1152, 44_100)

        fun of(input: ExtractorInput): SoundKind {
            val head = ByteArray(10)
            fun peek(count: Int) = input.peekFully(head, 0, count, true)
            // Titles and pictures may stand before the sound, one after another.
            while (true) {
                if (!peek(10)) return unknown
                if (head[0] != 'I'.code.toByte() || head[1] != 'D'.code.toByte() || head[2] != '3'.code.toByte()) break
                if (!input.advancePeekPosition(head[6].toInt() and 127 shl 21 or (head[7].toInt() and 127 shl 14) or (head[8].toInt() and 127 shl 7) or (head[9].toInt() and 127), true)) return unknown
            }
            val header = MpegAudioUtil.Header()
            var word = ByteBuffer.wrap(head).int
            // The six bytes that were read beyond the first header belong to what comes next.
            val ahead = ArrayDeque(head.drop(4))
            fun next(): Int? = ahead.removeFirstOrNull()?.toInt()?.and(255) ?: if (peek(1)) head[0].toInt() and 255 else null
            var passed = 0
            while (!header.setForHeaderData(word)) { word = word shl 8 or (next() ?: return unknown); if (++passed > 100_000) return unknown }
            val samples = header.samplesPerFrame; val rate = header.sampleRate
            val rest = ByteArray(header.frameSize - 4)
            for (at in rest.indices) { if (ahead.isEmpty()) { if (!input.peekFully(rest, at, rest.size - at, true)) return unknown; break }; rest[at] = ahead.removeFirst() }
            val side = if (samples == 1152) (if (header.channels == 1) 17 else 32) else if (header.channels == 1) 9 else 17
            val text = String(rest, Charsets.ISO_8859_1)
            val table = text.drop(side).take(4).takeIf { it == "Xing" || it == "Info" } ?: "VBRI".takeIf { text.drop(32).startsWith(it) }
            val sizes = ArrayList<Int>(LOOKED_AT)
            var bitrate = 0
            if (table == null) { sizes += header.frameSize; bitrate = header.bitrate }
            while (sizes.size < LOOKED_AT) {
                if (!peek(4) || !header.setForHeaderData(ByteBuffer.wrap(head).int) || header.sampleRate != rate) break
                if (bitrate == 0) bitrate = header.bitrate
                if (header.bitrate != bitrate) return SoundKind(table, null, samples, rate)
                if (!input.advancePeekPosition(header.frameSize - 4, true)) break
                sizes += header.frameSize
            }
            if (sizes.size < 8) return SoundKind(table, null, samples, rate)
            val even = samples / 8.0 * bitrate / rate
            val settled = sizes.subList(sizes.size / 2, sizes.size)
            // Some writers add a byte now and then, so that the rate comes out even. Others never do, and in an hour the difference is many seconds.
            val each = if (abs(settled.sum() - settled.size * even) <= 3) even else if (settled.all { it == settled[0] }) settled[0].toDouble() else null
            // The table also says how long the whole is. Where that does not agree with the first seconds, the rest is of another size.
            var certain = false
            if (each != null && table != null && table != "VBRI" && rest.size > side + 16) {
                val said = ByteBuffer.wrap(rest, side + 4, 12)
                val flags = said.int; val all = said.int; val total = said.int.toLong() and 0xFFFFFFFFL
                if (flags and 3 == 3 && all > 0 && abs(total.toDouble() / all - each) > each / 100) return SoundKind(table, null, samples, rate)
                certain = flags and 3 == 3 && abs(total - all * each) < 2 * each
            }
            return SoundKind(table, each, samples, rate, sizes.size, sizes.sumOf { it.toLong() }, certain)
        }
    }
}

/** Places of one file that were counted: a frame, and the byte it begins at. They stay on the device as long as the system leaves them there. */
internal class Moments private constructor(private val kept: File) {
    private var frames = IntArray(256)
    private var bytes = LongArray(256)
    private var count = 0
    private var changed = false

    @Synchronized fun note(frame: Int, position: Long) {
        if (count > 0 && frame < frames[count - 1] + APART) return
        if (count == frames.size) { frames = frames.copyOf(count * 2); bytes = bytes.copyOf(count * 2) }
        frames[count] = frame; bytes[count++] = position; changed = true
    }
    /** The last place that is not after [frame]. */
    @Synchronized fun before(frame: Int): Pair<Int, Long>? {
        val at = frames.binarySearch(frame, 0, count).let { if (it >= 0) it else -it - 2 }
        return if (count == 0) null else maxOf(at, 0).let { frames[it] to bytes[it] }
    }
    @Synchronized fun beforeByte(position: Long): Pair<Int, Long>? {
        val at = bytes.binarySearch(position, 0, count).let { if (it >= 0) it else -it - 2 }
        return if (at < 0) null else frames[at] to bytes[at]
    }
    @Synchronized fun at(position: Long): Int? = bytes.binarySearch(position, 0, count).takeIf { it >= 0 }?.let { frames[it] }

    @Synchronized fun save() {
        if (!changed) return
        changed = false
        runCatching {
            val folder = checkNotNull(kept.parentFile).also { it.mkdirs() }
            val made = File(folder, "${kept.name}.new")
            DataOutputStream(made.outputStream().buffered()).use { out -> out.writeInt(count); repeat(count) { out.writeInt(frames[it]); out.writeLong(bytes[it]) } }
            made.renameTo(kept)
            folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MOST).forEach(File::delete)
        }
    }
    private fun read() {
        if (!kept.isFile) return
        runCatching { DataInputStream(kept.inputStream().buffered()).use { from ->
            val size = from.readInt().also { require(it in 0..200_000) }
            val f = IntArray(maxOf(size, 16)); val b = LongArray(maxOf(size, 16))
            repeat(size) { f[it] = from.readInt(); b[it] = from.readLong(); require(it == 0 || f[it] > f[it - 1] && b[it] > b[it - 1]) }
            frames = f; bytes = b; count = size
        } }.onFailure { kept.delete() }
    }

    companion object {
        /** About three seconds. */
        private const val APART = 120
        private const val MOST = 300
        private val open = object : LinkedHashMap<String, Moments>(16, .75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Moments>) = size > 8 }

        /** The length is a part of the name, so another file at the same address begins anew. */
        fun of(address: String, length: Long, folder: File): Moments {
            val name = MessageDigest.getInstance("SHA-256").digest("$address\n$length".toByteArray()).joinToString("") { "%02x".format(it) }.take(40)
            return synchronized(open) { open.getOrPut(name) { Moments(File(folder, name)).also { it.read() } } }
        }
    }
}
