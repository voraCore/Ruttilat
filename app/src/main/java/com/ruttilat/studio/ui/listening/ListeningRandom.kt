package com.ruttilat.studio.ui.listening

import kotlin.random.Random

internal fun randomListeningAyahs(
    available: Set<Int>,
    chapterLength: Int,
    random: Random,
): ListeningAyahRange? {
    val first = available.filter { it in 1..chapterLength }.randomOrNull(random) ?: return null
    val maxLast = minOf(chapterLength, first + 5, if (first == 1) chapterLength - 1 else chapterLength)
    val possibleEnds = generateSequence(first) { next ->
        (next + 1).takeIf { it <= maxLast && it in available }
    }.toList()
    return ListeningAyahRange(first, possibleEnds.random(random))
}
