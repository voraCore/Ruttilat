package com.ruttilat.studio.data

import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.Riwayah

data class PageReciterAvailability(val available: Boolean, val reason: String? = null)

/** A chapter ID is never reused as an ayah ID. Explicit local whole-recording packages remain usable. */
fun pageReciterAvailability(reciter: QuranChapterReciter, requiredChapters: Set<Int> = emptySet(),
    packages: List<OfflinePackage> = emptyList(), riwayah: Riwayah = Riwayah.HAFS): PageReciterAvailability {
    // The narration comes before everything else: a reader may have recorded in both, and a file for each verse does not say which.
    if (chapterRiwayah(reciter.riwayah) != riwayah) return PageReciterAvailability(false, say(R.string.recording_not_riwayah, riwayah.label))
    if (reciter.pageRecitationId != null) return PageReciterAvailability(true)
    val localWholeRecordings = requiredChapters.isNotEmpty() && requiredChapters.all { chapter ->
        packages.any { it.kind == "audio" && it.reciterId == reciter.id && it.surahId == chapter } &&
            packages.any { it.kind == "timing" && it.reciterId == reciter.id && it.surahId == chapter }
    }
    if (localWholeRecordings) return PageReciterAvailability(true)
    reciter.chapterAudioChapters?.let { chapters ->
        if (chapters.isEmpty()) return PageReciterAvailability(false, reciter.chapterAudioUnavailableReason
            ?: say(R.string.no_verse_timing_at_quran_com))
        val missing = requiredChapters - chapters
        if (missing.isNotEmpty()) return PageReciterAvailability(false,
            say(R.string.some_surahs_missing_here, missing.sorted().joinToString(say(R.string.list_separator))))
        return PageReciterAvailability(true)
    }
    return PageReciterAvailability(false, reciter.chapterAudioUnavailableReason
        ?: say(R.string.recordings_unchecked))
}

/** Usable groups come first, while each source variant keeps its exact catalog identity. */
fun pageReciterPresentations(reciters: List<QuranChapterReciter>, selectedId: Int? = null,
    requiredChapters: Set<Int> = emptySet(), packages: List<OfflinePackage> = emptyList(), riwayah: Riwayah = Riwayah.HAFS): List<ReciterPresentation> {
    val byId = reciters.associateBy { it.id }
    return byId.values.map { it.presentation() }.map { option ->
        val availability = pageReciterAvailability(byId.getValue(option.id), requiredChapters, packages, riwayah)
        option.copy(available = availability.available, unavailableReason = availability.reason)
    }.groupBy { it.name }.values.sortedByDescending { variants -> variants.any { it.available } }
        .flatMap { variants -> variants.sortedByDescending { it.available } }
}
