package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.SafeFile
import com.ruttilat.studio.data.QuranWordAudioTiming
import com.ruttilat.studio.data.RecitationOpening
import com.ruttilat.studio.data.TruerWordTimes
import com.ruttilat.studio.data.mushaf.Riwayah
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Optional publisher clocks live alongside the exact media that they describe. */
internal fun saveDownloadedVerseTiming(folder: File, timings: List<ListeningVerseTiming>, heard: Boolean = false) {
    if (timings.isNotEmpty()) SafeFile.write(File(folder, "timing.json"), verseTimingText(timings, heard).toByteArray(Charsets.UTF_8))
}

/** The reciters whose words were once written before they are heard. What was kept of them without [heard] is asked for again. */
private val ListeningTrackId.wasEarly: Boolean get() = sourceId == "quran.com" && ayahs == null && readerId.toIntOrNull()?.let(TruerWordTimes::exist) == true
internal fun ListeningTrackId.wordsAreHeard(): Boolean = wasEarly && TruerWordTimes.given(readerId.toInt(), chapterId.toIntOrNull() ?: 0)
internal fun ListeningTrackId.wordsAreEarly(kept: String): Boolean = wasEarly && runCatching { !JSONObject(kept).optBoolean("heard") }.getOrDefault(true)
internal fun ListeningTrackId.wordsAreEarly(folder: File): Boolean = wasEarly && File(folder, "timing.json").let { it.length() in 1..2_000_000L && wordsAreEarly(String(SafeFile.read(it))) }

/** [heard] tells that the words were already moved to where the voice says them. */
internal fun verseTimingText(timings: List<ListeningVerseTiming>, heard: Boolean = false): String {
    val rows = JSONArray()
    timings.forEach { verse ->
        val words = JSONArray()
        verse.words.forEach { word -> words.put(JSONArray(listOf(word.wordIndex, word.startMs, word.endMs))) }
        rows.put(JSONObject().put("ayah", verse.number).put("start", verse.startMs)
            .put("end", verse.endMs).put("part", verse.mediaItemIndex)
            .put("qua", verse.usesQuaTiming).put("opening", verse.openingBoundaryMs).put("openingText", verse.embeddedOpeningText)
            .put("recordingOpening", verse.recordingOpening?.toJson()).put("riwayah", verse.riwayah?.storageValue).put("words", words))
    }
    return JSONObject().put("version", 2).put("verses", rows).apply { if (heard) put("heard", true) }.toString()
}

internal fun downloadedVerseTiming(folder: File, sourceId: String): List<ListeningVerseTiming> {
    val file = File(folder, "timing.json")
    if (file.length() !in 1..2_000_000L) return emptyList()
    return runCatching { readVerseTiming(String(SafeFile.read(file)), sourceId) }.getOrDefault(emptyList())
}

internal fun readVerseTiming(raw: String, sourceId: String): List<ListeningVerseTiming> {
    val rows = if (raw.trimStart().startsWith("[")) {
        // Early downloads could pair website-only clocks with a different performance.
        // The body is still the complete recording; recheck its saved origin on playback.
        if (sourceId == "quran.com") return emptyList()
        JSONArray(raw)
    } else JSONObject(raw).also { require(it.getInt("version") == 2) }.getJSONArray("verses")
    return List(rows.length()) { index ->
        val row = rows.getJSONObject(index)
        val words = row.getJSONArray("words")
        val start = row.getLong("start").also { require(it in 0 until 86_400_000L) }
        val end = if (row.isNull("end")) null else row.getLong("end").also { require(it in start + 1..86_400_000L) }
        ListeningVerseTiming(row.getInt("ayah"), start, end, row.getInt("part"),
            List(words.length()) { i -> words.getJSONArray(i).let {
                QuranWordAudioTiming(it.getInt(0), it.getLong(1), it.getLong(2)).also { word ->
                    require(word.wordIndex in 1..1_000 && word.startMs >= 0 && word.endMs in word.startMs + 1..86_400_000L)
                }
            } }, row.optBoolean("qua"), row.optLong("opening", -1).takeIf { it > 0 }, row.text("openingText"),
            RecitationOpening.read(row.optJSONObject("recordingOpening")), Riwayah.from(row.optString("riwayah")))
    }
}
