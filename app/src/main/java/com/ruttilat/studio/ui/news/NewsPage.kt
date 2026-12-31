package com.ruttilat.studio.ui.news

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Upcoming
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.khatma.KhatmaReminder
import com.ruttilat.studio.ui.khatma.dayLabel
import com.ruttilat.studio.data.news.AppNews
import com.ruttilat.studio.data.news.NewsStore
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.ui.more.SupportActions

private val AppNews.icon get() = when (kind) { AppNews.SOON -> Icons.Outlined.Upcoming; AppNews.UPDATE -> Icons.Outlined.SystemUpdate; else -> Icons.Outlined.Campaign }
private val AppNews.sort: String get() = say(when (kind) { AppNews.SOON -> R.string.news_soon; AppNews.UPDATE -> R.string.news_update; else -> R.string.news_plain })
private fun AppNews.day() = dayLabel(Math.floorDiv(atMs + java.util.TimeZone.getDefault().getOffset(atMs), 86_400_000L))

/** The newest news on the first page, until it is read or put away. */
@Composable
internal fun NewsCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val store = NewsStore.from(LocalContext.current)
    val state by store.state.collectAsState()
    val news = state.first()?.takeIf { it.id !in state.seen }
    // It keeps its words while it goes.
    var last by rememberSaveable { mutableStateOf("") }
    val shown = news ?: state.items.firstOrNull { it.id == last }
    if (news != null) last = news.id
    AnimatedVisibility(news != null, modifier) {
        if (shown != null) Plate(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("news-card"), onOpen, padding = PaddingValues(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconSeat(shown.icon)
                Column(Modifier.weight(1f).align(Alignment.CenterVertically)) {
                    Text(shown.sort, style = MaterialTheme.typography.labelMedium, color = Accent)
                    Text(shown.title(InterfaceText.language.tag), style = MaterialTheme.typography.titleMedium)
                    Text(shown.body(InterfaceText.language.tag), style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton({ store.close(shown.id) }, Modifier.testTag("news-close")) { Icon(Icons.Outlined.Close, say(R.string.put_news_away), Modifier.size(20.dp), tint = Muted) }
            }
        }
    }
}

/** Everything that is told now, and whether the phone should say it when something new comes. */
@Composable
internal fun NewsPage(onMessage: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = NewsStore.from(context)
    val state by store.state.collectAsState()
    var denied by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> denied = !granted; if (granted) store.setNotifies(true) }
    LaunchedEffect(Unit) { failed = !store.renew(60_000) }
    LaunchedEffect(state.items) { store.seen() }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).testTag("news-page")) {
        RuttilatTopBar(say(R.string.app_news), onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RowGroup {
                ToggleRow(say(R.string.tell_me_news), state.notifies && KhatmaReminder.allowed(context), { on ->
                    if (!on) store.setNotifies(false) else if (KhatmaReminder.allowed(context)) store.setNotifies(true) else if (Build.VERSION.SDK_INT >= 33) request.launch(Manifest.permission.POST_NOTIFICATIONS)
                }, Modifier.testTag("news-notify"), say(if (denied) R.string.news_denied else R.string.tell_me_news_about), Icons.Outlined.NotificationsNone)
            }
            val items = state.due()
            if (items.isEmpty()) StateNotice(say(if (failed) R.string.news_unreachable else R.string.no_news), Modifier, say(if (failed) R.string.news_unreachable_about else R.string.no_news_about))
            items.forEach { news ->
                Plate(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("news-${news.id}")) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconSeat(news.icon)
                            Column { Text(news.sort, style = MaterialTheme.typography.labelLarge, color = Accent); Text(news.day(), style = MaterialTheme.typography.bodySmall, color = Muted) }
                        }
                        Text(news.title(InterfaceText.language.tag), style = MaterialTheme.typography.titleLarge)
                        Text(news.body(InterfaceText.language.tag), style = MaterialTheme.typography.bodyLarge)
                        news.button(InterfaceText.language.tag)?.let { words ->
                            TextButton({ news.link?.let { SupportActions.open(context, it).onFailure { onMessage(say(R.string.could_not_opened_make_sure_there, news.host.orEmpty())) } } }, Modifier.heightIn(min = 48.dp).testTag("news-link")) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("$words · ${news.host.orEmpty()}")
                            }
                        }
                    }
                }
            }
        }
    }
}
