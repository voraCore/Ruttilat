package com.ruttilat.studio.design

import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount

internal fun trackCount(count: Int): String = if (count == 0) say(R.string.no_recitations) else sayCount(R.plurals.recitations_count, count)
internal fun sourcesLabel(count: Int): String = sayCount(R.plurals.sources_count, count)
internal fun readersLabel(count: Int): String = sayCount(R.plurals.reciters_count, count)
internal fun surahsLabel(count: Int): String = sayCount(R.plurals.surahs_count, count)
internal fun ayahsLabel(count: Int): String = sayCount(R.plurals.verses_count, count)
