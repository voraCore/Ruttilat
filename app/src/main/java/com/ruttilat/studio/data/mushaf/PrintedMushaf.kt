package com.ruttilat.studio.data.mushaf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.ruttilat.studio.R
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.say
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where a word stands on a printed page: its line, and its two ends as parts of the width of the text. */
class PrintedBox(val line: Int, val left: Float, val right: Float)

/** A page of the print as ink alone, so it takes the colour of the theme. [wide] is the width of the text in heights of a line. */
class PrintedLeaf(val ink: Bitmap, val rows: Int, val wide: Float, val boxes: List<PrintedBox>)

/**
 * The Mushaf of Warsh from Nafi by the way of al-Azraq, shown by the pages of the print itself as its publisher offers them. The app carries
 * only where each page lies in the publisher's file, its fingerprint, and the places of its words; no letter is set anew.
 */
class PrintedMushaf internal constructor(private val table: ByteBuffer) {
    /** One picture inside the file, and the part of it that holds the text. */
    class Scan(val start: Long, val length: Int, val left: Int, val right: Int, val top: Int, val bottom: Int, val rows: Int, val sha256: ByteArray)

    private class Row(val left: IntArray, val right: IntArray, val signs: Int)

    private val scans: List<Scan>
    private val rows: Array<List<Row>>
    /** What is left of the ruled border inside each picture: first and last line of points, first and last column. */
    private val borders: Array<IntArray>

    init {
        fun short() = table.getShort().toInt() and 0xFFFF
        fun byte() = table.get().toInt() and 0xFF
        scans = List(short()) {
            val start = table.getInt().toLong() and 0xFFFFFFFFL
            val length = table.getInt()
            Scan(start, length, short(), short(), short(), short(), byte(), ByteArray(32).also(table::get))
        }
        rows = Array(scans.size) { page ->
            List(scans[page].rows) {
                val count = byte()
                val left = IntArray(count)
                val right = IntArray(count)
                for (at in 0 until count) { left[at] = byte(); right[at] = byte() }
                Row(left, right, table.getInt())
            }
        }
        borders = Array(scans.size) { IntArray(short() * 4) { short() } }
        checkTold(!table.hasRemaining() && scans.size == structure.pages) { say(R.string.text_warsh_mushaf_incomplete_device_reinstall) }
    }

    fun scan(page: Int): Scan = scans[page - 1]

    /** The words of a page in the order of the text, which is that of the digital Warsh; the two prints have the same words. */
    fun page(number: Int, text: WarshMushaf): MushafPage {
        val words = words(number, text)
        val lines = mutableListOf<MushafLine?>()
        var at = 0
        // A decorated page has seven lines, and its heading stands in the ornament above them.
        if (rows[number - 1].size < FULL && words.first().let { it.position == 1 && it.ref.ayah <= 1 }) lines += MushafLine.Title(words.first().ref.surah)
        rows[number - 1].forEach { row ->
            if (row.left.isEmpty()) lines += null
            else lines += MushafLine.Words(List(row.left.size) { place ->
                if (row.signs ushr place and 1 == 0) words[at++]
                else words[at - 1].let { last -> MushafWord(last.ref, last.position + 1, "", "", true) }
            })
        }
        check(at == words.size)
        return MushafPage(number, MushafEdition.WARSH_AZRAQ, lines)
    }

    fun boxes(number: Int): List<PrintedBox> = rows[number - 1].flatMapIndexed { line, row ->
        List(row.left.size) { PrintedBox(line, row.left[it] / 255f, row.right[it] / 255f) }
    }

    private fun words(number: Int, text: WarshMushaf): List<MushafWord> {
        val first = structure.pageStart(number)
        val end = structure.pageEnd(number)
        val madinah = Riwayah.WARSH.mushaf
        val all = (madinah.pageOf(first)..madinah.lastPageOf(end)).flatMap { text.page(it).words }.filter { !it.endMark }
        val until = if (number < structure.pages && structure.continues(number + 1)) structure.opensAt(number + 1) else null
        return all.filter { word ->
            (if (number == 1) word.ref.surah == 1 else word.ref > first || word.ref == first && word.position >= structure.opensAt(number)) &&
                (word.ref < end || word.ref == end && (until == null || word.position < until))
        }
    }

    /** The picture of a page as ink on nothing, at [width] pixels across the text. */
    fun leaf(number: Int, picture: ByteArray, width: Int): PrintedLeaf {
        val scan = scan(number)
        val whole = checkNotNull(BitmapFactory.decodeByteArray(picture, 0, picture.size, BitmapFactory.Options().apply { inScaled = false }))
        checkTold(whole.width >= scan.right && whole.height >= scan.bottom) { say(R.string.page_incomplete) }
        val across = scan.right - scan.left
        val down = scan.bottom - scan.top
        val pixels = IntArray(across * down)
        whole.getPixels(pixels, 0, across, scan.left, scan.top, across, down)
        whole.recycle()
        val height = (width.toLong() * down / across).toInt()
        val points = inkOf(pixels)
        val border = borders[number - 1]
        for (at in border.indices step 4) for (y in border[at]..border[at + 1]) points.fill(0f, y * across + border[at + 2], y * across + border[at + 3] + 1)
        val sharp = sharpen(enlarge(points, across, down, width, height))
        val ink = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        val held = ByteArray(ink.rowBytes * height)
        for (row in 0 until height) System.arraycopy(sharp, row * width, held, row * ink.rowBytes, width)
        ink.copyPixelsFromBuffer(ByteBuffer.wrap(held))
        return PrintedLeaf(ink, scan.rows, across.toFloat() * scan.rows / down, boxes(number))
    }

    companion object {
        /** The lines of a page without ornament. */
        const val FULL = 13
        const val FILE = "https://files.quranpedia.net/attachments/documents/BOOK_27115_1.pdf"
        /** The page the publisher's file leaves out comes with the app. */
        const val LOST_PICTURE = "quran/warsh-azraq-694.png"
        val structure: MushafStructure get() = MushafStructure.azraq

        @Volatile private var shared: PrintedMushaf? = null
        fun from(context: Context): PrintedMushaf = shared ?: synchronized(this) {
            shared ?: PrintedMushaf(ByteBuffer.wrap(context.applicationContext.assets.open("quran/warsh-azraq.bin").use { it.readBytes() })).also { shared = it }
        }

        /** How far each point is from the paper towards the darkest ink of the page, between 0 and 1. */
        internal fun inkOf(pixels: IntArray): FloatArray {
            val grey = IntArray(pixels.size) { val color = pixels[it]; (color shr 16 and 0xFF) + (color shr 8 and 0xFF) + (color and 0xFF) }
            val many = IntArray(766)
            grey.forEach { many[it]++ }
            fun share(part: Float): Int { var left = (pixels.size * part).toInt(); return many.indices.first { left -= many[it]; left < 0 } }
            val paper = share(.85f)
            val dark = share(.01f)
            val reach = (paper - dark).coerceAtLeast(1).toFloat()
            return FloatArray(pixels.size) { ((paper - grey[it]) / reach).coerceIn(0f, 1f) }
        }

        private const val REACH = 3
        private fun kernel(distance: Double): Double = if (distance == 0.0) 1.0 else if (distance <= -REACH || distance >= REACH) 0.0
            else sin(PI * distance) / (PI * distance) * sin(PI * distance / REACH) / (PI * distance / REACH)

        /** Lanczos in both directions: it keeps the edges of the letters where a plain enlargement blurs them. */
        internal fun enlarge(from: FloatArray, across: Int, down: Int, width: Int, height: Int): FloatArray {
            fun plan(size: Int, target: Int): Pair<IntArray, FloatArray> {
                val at = IntArray(target * REACH * 2)
                val weight = FloatArray(at.size)
                for (index in 0 until target) {
                    val center = (index + .5) * size / target - .5
                    val base = floor(center).toInt()
                    val row = DoubleArray(REACH * 2) { kernel(center - (base + it - REACH + 1)) }
                    val sum = row.sum()
                    for (tap in row.indices) { at[index * REACH * 2 + tap] = (base + tap - REACH + 1).coerceIn(0, size - 1); weight[index * REACH * 2 + tap] = (row[tap] / sum).toFloat() }
                }
                return at to weight
            }
            val taps = REACH * 2
            val (columns, columnWeights) = plan(across, width)
            val wide = FloatArray(width * down)
            for (y in 0 until down) for (x in 0 until width) {
                var sum = 0f
                for (tap in x * taps until x * taps + taps) sum += from[y * across + columns[tap]] * columnWeights[tap]
                wide[y * width + x] = sum
            }
            val (lines, lineWeights) = plan(down, height)
            val out = FloatArray(width * height)
            for (y in 0 until height) for (tap in y * taps until y * taps + taps) {
                val source = lines[tap] * width
                val weight = lineWeights[tap]
                val target = y * width
                for (x in 0 until width) out[target + x] += wide[source + x] * weight
            }
            return out
        }

        /** Grey edges are drawn together, so the letters stand as clean at the size of the screen as they do on paper. */
        internal fun sharpen(ink: FloatArray): ByteArray {
            fun curve(value: Float) = 1f / (1f + exp(-(value - .42f) * 14f))
            val least = curve(0f)
            val most = curve(1f)
            val steps = ByteArray(1025) { ((curve(it / 1024f) - least) / (most - least) * 255f).roundToInt().toByte() }
            return ByteArray(ink.size) { steps[(ink[it] * 1024f).toInt().coerceIn(0, 1024)] }
        }
    }
}
