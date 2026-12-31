package com.ruttilat.studio.ui.listening

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.carriedBy
import com.ruttilat.studio.design.carryHandle
import com.ruttilat.studio.design.readersLabel
import com.ruttilat.studio.design.rememberReorderState

/** How many reciters of a source stand under its name before the source itself is opened. */
internal const val PER_SOURCE = 5

/** Holds the first place of a list. What a source answers later may stand above the others, and a list that nobody has moved then still shows it. */
internal fun LazyListScope.beginning() = item(key = "beginning") { Spacer(Modifier.height(1.dp)) }

@Composable
internal fun SourcePin(name: String, pinned: Boolean, tag: String, onPin: () -> Unit) {
    val said = say(if (pinned) R.string.unpin_source else R.string.pin_source, name)
    IconToggleButton(pinned, { onPin() }, Modifier.size(48.dp).testTag(tag).semantics { contentDescription = said }) {
        Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, Modifier.size(20.dp), tint = if (pinned) Accent else Muted)
    }
}

/** The name of a source above a few of its reciters. Touching it opens the whole list. */
@Composable
internal fun SourceHeading(id: String, name: String, detail: String?,
    /** Null for what is no source and has no place among them. */
    pinned: Boolean?, onPin: () -> Unit, modifier: Modifier = Modifier, onOpen: (() -> Unit)?) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).then(if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = say(R.string.show_all_reciters), onClick = onOpen)).testTag("open-source-$id")
            .heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content))
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            if (onOpen != null) ForwardMark()
        }
        if (pinned != null) SourcePin(name, pinned, "pin-source-$id", onPin)
    }
}

@Composable
internal fun SourceOrderSheet(model: ListeningViewModel, onDismiss: () -> Unit) {
    val order = model.sourceOrder
    val readers = (model.catalog as? ListeningLoad.Ready)?.value?.readers.orEmpty()
    val counts = remember(readers) { readers.filterNot { it.isArchive }.groupBy { it.sourceId }.mapValues { (_, own) -> own.distinctBy { it.personKey }.size } }
    val active = remember(model.catalogSourceIds) { model.listeningProviders.filter { it.id in model.catalogSourceIds } }
    val shown = order.arrange(active) { it.id }
    val ids = shown.map { it.id }
    val list = rememberLazyListState()
    val reorder = rememberReorderState(list, movable = { from, to -> to in ids && (from in order.pinned) == (to in order.pinned) }, onMove = { from, to -> model.arrangeSources(model.sourceOrder.moved(ids, from as String, to as String)) }, onDropped = {})
    var touched by rememberSaveable { mutableStateOf<String?>(null) }
    RuttilatSheet(onDismiss, title = say(R.string.arrange_sources), stays = true) {
        LazyColumn(Modifier.fillMaxWidth().testTag("source-order"), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("about") {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(say(R.string.arrange_sources_about), style = MaterialTheme.typography.bodyMedium)
                    Text(say(R.string.arrange_sources_how), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
            if (order.pinned.any { it in ids }) item("pinned") { GroupLabel(say(R.string.pinned_sources)) }
            items(shown, key = { it.id }) { provider ->
                val own = ids.filter { (it in order.pinned) == (provider.id in order.pinned) }
                val at = own.indexOf(provider.id)
                val carried = reorder.carried == provider.id
                val fill by animateColorAsState(if (carried) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, label = "carried")
                Column((if (carried) Modifier.carriedBy(reorder, provider.id) else Modifier.animateItem()).fillMaxWidth().background(fill).testTag("source-place-${provider.id}")) {
                    if (at == 0 && provider.id !in order.pinned && order.pinned.any { it in ids }) GroupLabel(say(R.string.other_sources))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(56.dp).carryHandle(reorder, provider.id).testTag("carry-source-${provider.id}"), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.DragHandle, say(R.string.move_source, provider.name), tint = Muted)
                        }
                        Column(Modifier.weight(1f).clickable { touched = if (touched == provider.id) null else provider.id }.heightIn(min = 56.dp).padding(vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                            Text(provider.name, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content))
                            counts[provider.id]?.let { Text(readersLabel(it), style = MaterialTheme.typography.bodySmall, color = Muted) }
                        }
                        SourcePin(provider.name, provider.id in order.pinned, "order-pin-${provider.id}") { model.pinSource(provider.id) }
                    }
                    AnimatedVisibility(touched == provider.id) {
                        Row(Modifier.padding(start = 48.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            fun put(to: Int) = model.arrangeSources(model.sourceOrder.moved(ids, provider.id, own[to]))
                            TextButton({ put(at - 1) }, Modifier.heightIn(min = 48.dp).testTag("source-up-${provider.id}"), at > 0) { Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(18.dp)); Text(say(R.string.move_up), Modifier.padding(start = 6.dp)) }
                            TextButton({ put(at + 1) }, Modifier.heightIn(min = 48.dp).testTag("source-down-${provider.id}"), at < own.lastIndex) { Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(18.dp)); Text(say(R.string.move_down), Modifier.padding(start = 6.dp)) }
                        }
                    }
                }
            }
            if (!order.isUsual) item("usual") {
                TextButton({ model.arrangeSources(com.ruttilat.studio.data.SourceOrder()) }, Modifier.padding(start = 8.dp, top = 8.dp).heightIn(min = 48.dp).testTag("usual-source-order")) { Text(say(R.string.usual_order)) }
            }
        }
    }
}
