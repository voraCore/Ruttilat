package com.ruttilat.studio.ui.more

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppLegalDocument
import com.ruttilat.studio.data.AppSupport
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionField
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RuttilatTopBar
import kotlinx.coroutines.launch

/** What matters comes first, every section can be reached directly, and the text can be copied. */
@Composable
fun LegalDocumentScreen(document: AppLegalDocument, onBack: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val text = remember(document) { document.text() }
    val reduced = LocalReducedMotion.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val read by remember { derivedStateOf {
        val info = list.layoutInfo
        if (info.totalItemsCount == 0 || !list.canScrollForward) if (list.canScrollBackward) 1f else 0f
        else list.firstVisibleItemIndex.toFloat() / info.totalItemsCount
    } }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag(document.tag), horizontalAlignment = Alignment.CenterHorizontally) {
        RuttilatTopBar(document.title, onBack = onBack)
        LinearProgressIndicator(progress = { read }, modifier = Modifier.fillMaxWidth().heightIn(max = 2.dp).clearAndSetSemantics { })
        LazyColumn(Modifier.weight(1f).widthIn(max = 720.dp), list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            item("summary") {
                Plate(Modifier.fillMaxWidth().testTag("${document.tag}-summary")) {
                    Text(say(R.string.short_length), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        text.summary.forEach { fact ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Outlined.Check, null, Modifier.padding(top = 3.dp).size(18.dp), tint = Accent)
                                Text(fact, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    Text(say(R.string.last_updated, text.updated), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
                }
            }
            item("index") {
                OptionField(text.sections.mapIndexed { index, section -> "$index" to section.title }, null, "${document.tag}-index", name = say(R.string.on_this_page)) { chosen ->
                    val at = chosen.toInt() + 2
                    scope.launch { if (reduced) list.scrollToItem(at) else list.animateScrollToItem(at) }
                }
            }
            itemsIndexed(text.sections) { index, section ->
                SelectionContainer {
                    Column(Modifier.testTag("${document.tag}-section-$index"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(section.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        section.paragraphs.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        section.points.forEach { point ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.padding(top = 11.dp).size(5.dp).background(Accent, CircleShape))
                                Text(point, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
            item("contact") {
                OutlinedButton({ SupportActions.open(context, AppSupport.DISCORD).onFailure { onMessage(say(R.string.support_community_could_not_opened_make)) } },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("legal-contact-support")) { Text(say(R.string.ask_ruttilat_community)) }
            }
        }
    }
}
