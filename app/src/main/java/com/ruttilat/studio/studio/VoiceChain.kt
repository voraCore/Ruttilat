package com.ruttilat.studio.studio

import com.ruttilat.studio.data.VoiceTone
import com.ruttilat.studio.data.decibels
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One filter of the second order, by the formulas of Robert Bristow-Johnson. It keeps a memory for each channel. */
internal class Filter(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double, channels: Int) {
    private val one = DoubleArray(channels)
    private val two = DoubleArray(channels)
    fun pass(value: Float, channel: Int): Float {
        val out = b0 * value + one[channel]
        one[channel] = b1 * value - a1 * out + two[channel]
        two[channel] = b2 * value - a2 * out
        return out.toFloat()
    }
    fun clear() { one.fill(0.0); two.fill(0.0) }

    /** How much of a tone passes, in decibels. */
    fun answer(hertz: Float, rate: Int): Float {
        val w = 2 * PI * hertz / rate
        fun size(c0: Double, c1: Double, c2: Double): Double { val re = c0 + c1 * cos(w) + c2 * cos(2 * w); val im = -c1 * sin(w) - c2 * sin(2 * w); return re * re + im * im }
        return (10 * log10(size(b0, b1, b2) / size(1.0, a1, a2))).toFloat()
    }

    companion object {
        private fun made(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double, channels: Int) = Filter(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0, channels)
        fun highPass(hertz: Float, rate: Int, channels: Int): Filter {
            val w = 2 * PI * hertz / rate; val alpha = sin(w) / sqrt(2.0); val c = cos(w)
            return made((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha, channels)
        }
        fun bell(hertz: Float, gain: Float, width: Double, rate: Int, channels: Int): Filter {
            val a = 10.0.pow(gain / 40.0); val w = 2 * PI * hertz / rate; val alpha = sin(w) / (2 * width); val c = cos(w)
            return made(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a, channels)
        }
        fun shelf(hertz: Float, gain: Float, high: Boolean, rate: Int, channels: Int): Filter {
            val a = 10.0.pow(gain / 40.0); val w = 2 * PI * hertz / rate; val c = cos(w) * if (high) -1 else 1; val root = 2 * sqrt(a) * sin(w) / 2 * sqrt(2.0)
            val turn = if (high) -1 else 1
            return made(a * (a + 1 - (a - 1) * c + root), turn * 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - root), a + 1 + (a - 1) * c + root, turn * -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - root, channels)
        }

        /** What the five bands and the cut are made of, leaving out all that changes nothing. */
        fun of(tone: VoiceTone, rate: Int, channels: Int): List<Filter> = buildList {
            fun fits(hertz: Int) = hertz < rate * .45f
            // Twice, so that the hum goes and the voice above it stays.
            if (tone.lowCut > 0) repeat(2) { add(highPass(tone.lowCut.toFloat(), rate, channels)) }
            tone.bands.forEachIndexed { index, gain ->
                val hertz = VoiceTone.BANDS[index]
                if (gain != 0f && fits(hertz)) add(when (index) { 0 -> shelf(hertz.toFloat(), gain, false, rate, channels); VoiceTone.BANDS.lastIndex -> shelf(hertz.toFloat(), gain, true, rate, channels); else -> bell(hertz.toFloat(), gain, .9, rate, channels) })
            }
        }
    }
}

/** A hall behind the voice: eight echoes that fade beside each other and four that scatter them, after the public Freeverb of Jezar. */
private class Hall(rate: Int, channels: Int) {
    private class Echo(size: Int) {
        val line = FloatArray(size); var at = 0; var dull = 0f
        fun pass(value: Float, back: Float, damp: Float): Float {
            val out = line[at]
            dull = out * (1 - damp) + dull * damp
            line[at] = value + dull * back
            if (++at == line.size) at = 0
            return out
        }
        fun scatter(value: Float): Float {
            val held = line[at]
            line[at] = value + held * .5f
            if (++at == line.size) at = 0
            return held - value
        }
        fun clear() { line.fill(0f); dull = 0f }
    }
    // The second ear hears a little later, which is what gives the hall its width.
    private val echoes = Array(channels) { channel -> Array(8) { Echo(((ECHOES[it] + channel * 23) * rate / 44_100f).toInt().coerceAtLeast(1)) } }
    private val scatters = Array(channels) { channel -> Array(4) { Echo(((SCATTERS[it] + channel * 23) * rate / 44_100f).toInt().coerceAtLeast(1)) } }
    fun pass(value: Float, channel: Int, size: Float): Float {
        var sum = 0f
        val back = .7f + .27f * size
        for (echo in echoes[channel]) sum += echo.pass(value * .03f, back, .35f)
        for (scatter in scatters[channel]) sum = scatter.scatter(sum)
        return sum
    }
    fun clear() { echoes.forEach { all -> all.forEach { it.clear() } }; scatters.forEach { all -> all.forEach { it.clear() } } }
    private companion object { val ECHOES = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617); val SCATTERS = intArrayOf(556, 441, 341, 225) }
}

/**
 * What a [VoiceTone] does to the voice, one sample after another: the cut, the five bands, the evening, the hall, and at the end a hand that never lets
 * it be louder than the file can hold. The same is used for what is heard while a video is made and for what is written into it.
 */
internal class VoiceChain(val rate: Int, val channels: Int) {
    private var tone = VoiceTone.NONE
    private var filters = emptyList<Filter>()
    private val hall = Hall(rate, channels)
    private val frame = FloatArray(channels)
    private var loud = 0f
    private var held = 1f
    private var strength = Float.NaN
    private val rises = 1f - exp(-1f / (rate * .006f))
    private val falls = 1f - exp(-1f / (rate * .28f))
    private val opens = 1f - exp(-1f / (rate * .12f))
    private val turns = 1f - exp(-1f / (rate * .012f))
    private var threshold = 1f
    private var slope = 0f
    private var lifted = 1f
    /** The strongest sample that came out since it was last asked, and whether it had to be held back. */
    @Volatile var peak = 0f; private set
    @Volatile var heldBack = 1f; private set
    fun readPeak(): Float { val now = peak; peak = 0f; return now }

    fun wear(next: VoiceTone) {
        if (next == tone) return
        if (next.lowCut != tone.lowCut || next.bands != tone.bands) filters = Filter.of(next, rate, channels)
        if (next.hall == 0f) hall.clear()
        tone = next
        // The more it is asked for, the earlier it begins and the firmer it holds. What it takes from the strong is given back to all.
        val begins = -16f - 14f * next.even
        val firm = 1f + 3.5f * next.even
        threshold = decibels(begins)
        slope = 1f / firm - 1f
        lifted = if (next.even == 0f) 1f else decibels(-(begins + 10f) * (1f - 1f / firm) * .85f)
    }
    fun clear() { filters.forEach { it.clear() }; hall.clear(); loud = 0f; held = 1f; strength = Float.NaN }

    /** Works on [samples] in place, frame after frame. [strengthAt] tells the strength wanted at a frame of this piece. */
    fun work(samples: FloatArray, frames: Int, strengthAt: (Int) -> Float) {
        val level = decibels(tone.level)
        val wet = tone.hall
        var wanted = 1f
        var most = 0f
        var hardest = 1f
        for (index in 0 until frames) {
            if (index and 31 == 0) wanted = strengthAt(index) * level
            strength = if (strength.isNaN()) wanted else strength + (wanted - strength) * turns
            var sum = 0f
            for (channel in 0 until channels) {
                var value = samples[index * channels + channel]
                for (filter in filters) value = filter.pass(value, channel)
                frame[channel] = value
                sum += value * value
            }
            var gain = strength
            if (tone.even > 0f) {
                val power = sum / channels
                loud += (power - loud) * if (power > loud) rises else falls
                val now = sqrt(loud)
                gain *= lifted * if (now > threshold) exp(ln(now / threshold) * slope) else 1f
            }
            var top = 0f
            for (channel in 0 until channels) {
                val dry = frame[channel] * gain
                val value = if (wet > 0f) dry * (1f - wet * .35f) + hall.pass(dry, channel, tone.hallSize) * wet * 1.9f else dry
                frame[channel] = value
                top = maxOf(top, abs(value))
            }
            // It takes hold at once and lets go slowly.
            held = minOf(1f, held + (1f - held) * opens, if (top > CEILING) CEILING / top else 1f)
            if (held < hardest) hardest = held
            for (channel in 0 until channels) { val out = frame[channel] * held; samples[index * channels + channel] = out; if (abs(out) > most) most = abs(out) }
        }
        if (most > peak) peak = most
        heldBack = hardest
    }

    companion object { const val CEILING = .97f }
}
