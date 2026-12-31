package com.ruttilat.studio.data

import android.content.Context
import androidx.annotation.StringRes
import com.ruttilat.studio.R

/** The orders a list may be shown in. Each list offers the ones that mean something for it, its usual one first. */
internal enum class ListOrder(@StringRes private val labelId: Int) {
    RECENT(R.string.order_recent), NAME(R.string.order_name), SURAH(R.string.order_surah),
    PUBLISHED(R.string.order_published), PUBLISHER(R.string.order_publisher), SOURCES(R.string.order_sources), KIND(R.string.order_kind), SIZE(R.string.order_size);

    val label: String get() = say(labelId)

    companion object {
        val projects = listOf(RECENT, NAME, SURAH)
        val reciters = listOf(PUBLISHER, NAME, SOURCES)
        val recordings = listOf(PUBLISHED, SURAH, NAME)
        val downloads = listOf(KIND, NAME, SIZE)

        private fun store(context: Context) = context.applicationContext.getSharedPreferences("ruttilat.lists.v1", Context.MODE_PRIVATE)
        fun of(context: Context, list: String, offered: List<ListOrder>): ListOrder =
            store(context).getString(list, null).let { saved -> offered.firstOrNull { it.name == saved } } ?: offered.first()
        fun keep(context: Context, list: String, order: ListOrder) = store(context).edit().putString(list, order.name).apply()
    }
}

/** Titles of a person's own are ordered as they are searched, so hamza and vowels do not scatter them. */
internal fun List<StudioProject>.ordered(order: ListOrder): List<StudioProject> = when (order) {
    ListOrder.NAME -> sortedWith(compareBy({ searchText(it.title) }, { it.surahId }, { it.startAyah }))
    ListOrder.SURAH -> sortedWith(compareBy({ it.surahId }, { it.startAyah }, { it.endAyah }))
    else -> sortedByDescending { it.updatedAt }
}
