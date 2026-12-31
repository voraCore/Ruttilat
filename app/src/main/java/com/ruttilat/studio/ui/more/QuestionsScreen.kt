package com.ruttilat.studio.ui.more

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppSupport
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.LegalText
import com.ruttilat.studio.data.parseLegalText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.palette

/** The same file for each language as the page of the website, written like the other documents. */
internal fun questions(): LegalText = parseLegalText(InterfaceText.resources().openRawResource(R.raw.questions).bufferedReader().readText())

/** Every question is in sight, and each answer opens under its own. */
@Composable
internal fun QuestionsScreen(onBack: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val text = remember(InterfaceText.language) { questions() }
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("questions"), horizontalAlignment = Alignment.CenterHorizontally) {
        RuttilatTopBar(text.title, onBack = onBack)
        LazyColumn(Modifier.weight(1f).widthIn(max = 720.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)) {
            itemsIndexed(text.sections) { index, question ->
                val shown = open == index
                val turn by animateFloatAsState(if (shown) 180f else 0f, label = "answer")
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                    if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = palette.hairline)
                    Row(Modifier.fillMaxWidth().clickable(onClickLabel = say(if (shown) R.string.hide_answer else R.string.show_answer), role = Role.Button) { open = if (shown) null else index }
                        .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp).testTag("question-$index"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(question.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.Outlined.ExpandMore, null, Modifier.rotate(turn), tint = Muted)
                    }
                    AnimatedVisibility(shown) {
                        SelectionContainer {
                            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).testTag("answer-$index"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                question.paragraphs.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                                question.points.forEach { point ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Box(Modifier.padding(top = 11.dp).size(5.dp).background(Accent, CircleShape))
                                        Text(point, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item("contact") {
                OutlinedButton({ SupportActions.open(context, AppSupport.DISCORD).onFailure { onMessage(say(R.string.support_community_could_not_opened_make)) } },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp).heightIn(min = 48.dp)) { Text(say(R.string.ask_ruttilat_community)) }
            }
        }
    }
}
