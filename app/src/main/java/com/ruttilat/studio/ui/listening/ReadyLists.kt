package com.ruttilat.studio.ui.listening

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.StartingPoint
import com.ruttilat.studio.design.surahsLabel

/** Surahs that are often kept together. Whoever recites them is chosen next. */
internal enum class ReadyList(@StringRes private val labelId: Int, val chapters: List<Int>) {
    WHOLE(R.string.whole_mushaf, (1..114).toList()),
    MUFASSAL(R.string.from_surah_qaf_nas, (50..114).toList()),
    MUJADILA(R.string.juz_qad_sami, (58..66).toList()),
    MULK(R.string.juz_tabarak, (67..77).toList()),
    AMMA(R.string.juz_amma, (78..114).toList()),
    HAWAMIM(R.string.the_hawamim, (40..46).toList()),
    FIVE(R.string.kahf_yasin_and_others, listOf(18, 36, 55, 56, 67)),
    SHORT(R.string.from_duha_to_nas, (93..114).toList());

    val label: String get() = say(labelId)
}

@Composable
internal fun ReadyListsSheet(onDismiss: () -> Unit, onChosen: (ReadyList) -> Unit) = RuttilatSheet(onDismiss, title = say(R.string.ready_lists), scrolls = true) {
    Text(say(R.string.ready_lists_about), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Muted)
    RowGroup(Modifier.padding(bottom = 16.dp)) {
        ReadyList.entries.forEach { ready -> StartingPoint(Icons.AutoMirrored.Outlined.MenuBook, ready.label, surahsLabel(ready.chapters.size), Modifier.testTag("ready-${ready.name.lowercase()}")) { onChosen(ready) } }
    }
}
