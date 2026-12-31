package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranFontOption
import com.ruttilat.studio.data.QuranFonts
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet

/** The letters the verses are shown in while listening, each font shown by what it writes. */
@Composable
internal fun ListeningAyahFontSetting(font: QuranFontOption, onChange: (QuranFontOption) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    RuttilatRow(say(R.string.font_verses), Modifier.testTag("listening-ayah-font"), subtitle = font.label, trailing = { ForwardMark() }) { choosing = true }
    if (choosing) RuttilatSheet({ choosing = false }, title = say(R.string.font_verses)) {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            QuranFonts.bundledOptions.forEach { option ->
                val selected = option == font
                Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { onChange(option); choosing = false }.heightIn(min = 68.dp).testTag("listening-ayah-font-${option.id}")
                    .padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected, null)
                    Text(option.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text("ٱلرَّحۡمَٰنِ", style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily(Font(option.resource)), fontSize = 24.sp, lineHeight = 44.sp), color = Ink)
                }
            }
        }
    }
}
