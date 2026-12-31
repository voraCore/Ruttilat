package com.ruttilat.studio.data

import com.ruttilat.studio.data.mushaf.MushafSearch
import java.text.Normalizer

private val between = Regex("[-'’ʼ`_ \u00a0]+")
private val accents = Regex("\\p{Mn}+")

/**
 * Words as a person types them: one alif for all its forms, no hamza, no difference between a closing ha and ta marbuta or between the
 * two ya, no vowels or accents, and one kind of digits. Every search compares both sides by it, and nothing shown ever passes through it.
 */
internal fun searchText(value: String): String = Normalizer.normalize(MushafSearch.normalizeVerse(value.lowercase()), Normalizer.Form.NFD)
    .replace(accents, "").filter { it != 'ء' }.map { it.digitToIntOrNull()?.digitToChar() ?: it }.joinToString("").replace(between, " ").trim()

/** Whether [text] holds what was typed. Spaces do not count, since many names are written both joined and apart. */
internal fun foundIn(text: String, query: String): Boolean = searchText(query).replace(" ", "").let { it.isEmpty() || it in searchText(text).replace(" ", "") }
