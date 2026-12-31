package com.ruttilat.studio.ui.more

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.ValueRow

/** Asked once, before the narration. The page turns to a language as soon as it is chosen, so it is read before it is accepted. */
@Composable
internal fun LanguageWelcome(onContinue: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).testTag("language-welcome"), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(say(R.string.choose_language), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                Text(say(R.string.language_about), style = MaterialTheme.typography.bodyMedium, color = Muted)
            }
            RowGroup(Modifier.clip(MaterialTheme.shapes.medium)) { LanguageSetting() }
        }
        Button(onContinue, Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(16.dp).heightIn(min = 56.dp).testTag("language-continue")) { Text(say(R.string.continue_button)) }
    }
}

/** One row that shows the language in use and opens onto the five the app is written in. */
@Composable
internal fun LanguageSetting() {
    val activity = LocalActivity.current
    ValueRow(say(R.string.language), AppLanguage.entries.map { it to it.ownName }, InterfaceText.language, "language", icon = Icons.Outlined.Translate, name = { it.tag }) { language ->
        if (language != InterfaceText.language) activity?.speak(language)
    }
}

private fun Activity.speak(language: AppLanguage) {
    if (InterfaceText.choose(this, language)) recreate()
}
