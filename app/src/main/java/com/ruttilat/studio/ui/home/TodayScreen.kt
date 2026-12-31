package com.ruttilat.studio.ui.home

import com.ruttilat.studio.ui.news.NewsCard
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.update.UpdateNotice
import android.icu.util.IslamicCalendar
import android.icu.util.ULocale
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.khatma.Khatma
import com.ruttilat.studio.data.khatma.KhatmaState
import com.ruttilat.studio.data.khatma.Wird
import com.ruttilat.studio.data.khatma.localEpochDay
import com.ruttilat.studio.data.khatma.quartersLabel
import com.ruttilat.studio.data.khatma.standing
import com.ruttilat.studio.data.mushaf.MushafState
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayList
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.HeroSurface
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.ProgressRing
import com.ruttilat.studio.design.ScreenTitle
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.ui.khatma.dayLabel
import com.ruttilat.studio.ui.khatma.wirdRange
import com.ruttilat.studio.ui.listening.action
import com.ruttilat.studio.ui.studio.ProjectCover
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Weekday with the Umm al-Qura date where the system calendar provides it; the civil date elsewhere. */
internal fun todayLabel(now: Date = Date()): String {
    val locale = InterfaceText.language.locale
    val weekday = SimpleDateFormat("EEEE", locale).format(now).replaceFirstChar { it.titlecase(locale) }
    if (Build.VERSION.SDK_INT >= 24) runCatching {
        val hijri = IslamicCalendar(ULocale("ar_SA@calendar=islamic-umalqura")).apply { calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA; time = now }
        return say(R.string.hijri_date, weekday, numeral(hijri.get(Calendar.DAY_OF_MONTH)), sayList(R.array.hijri_months)[hijri.get(Calendar.MONTH)], numeral(hijri.get(Calendar.YEAR)))
    }
    return dayLabel(TimeZone.getDefault().let { now.time + it.getOffset(now.time) }.floorDiv(86_400_000L)).replaceFirstChar { it.titlecase(locale) }
}

/** The first screen answers one question: what do I continue now? */
@Composable
internal fun TodayScreen(
    khatma: KhatmaState, mushaf: MushafState, projects: List<StudioProject>, listeningActive: Boolean,
    onReadWird: (Wird, Int) -> Unit, onListenWird: (Wird) -> Unit, onKhatma: () -> Unit, onNewKhatma: () -> Unit,
    onOpenMushaf: (Int) -> Unit, onPlayer: () -> Unit, onOpenProject: (StudioProject) -> Unit, onNewProject: () -> Unit, onStudio: () -> Unit, onNews: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("today-screen").padding(bottom = 24.dp)) {
        ScreenTitle(say(R.string.ruttilat), supporting = remember(localEpochDay()) { todayLabel() })
        UpdateNotice()
        NewsCard(onNews)
        val active = khatma.active
        if (active == null) KhatmaInvitation(onNewKhatma) else WirdCard(active, onReadWird, onListenWird, onKhatma)
        val page = mushaf.lastPage
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val bookmark = mushaf.marks.firstOrNull()
            Shortcut(Icons.AutoMirrored.Outlined.MenuBook, if (page == null) say(R.string.open_the_mushaf) else say(R.string.resume_reading),
                say(R.string.surah_page, MushafStructure.surahName(mushaf.structure.pageStart(page ?: 1).surah), numeral(page ?: 1)), "today-mushaf", Modifier.weight(1f)) { onOpenMushaf(page ?: 1) }
            if (!listeningActive) Shortcut(Icons.Outlined.Headphones, say(R.string.listen), say(R.string.recitations_from_many_sources), "today-player", Modifier.weight(1f), onPlayer)
            else if (bookmark != null) Shortcut(Icons.Outlined.BookmarkBorder, say(R.string.last_bookmark), say(R.string.verse_reference, MushafStructure.surahName(bookmark.surah), numeral(bookmark.ayah)),
                "today-bookmark", Modifier.weight(1f)) { onOpenMushaf(mushaf.structure.pageOf(bookmark)) }
        }
        GroupLabel(say(R.string.studio), action = say(R.string.all_projects).takeIf { projects.isNotEmpty() }, onAction = onStudio)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            item("new") {
                Plate(Modifier.size(132.dp, 176.dp).testTag("today-new-project"), onNewProject, color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(32.dp), tint = Accent)
                    Spacer(Modifier.weight(1f))
                    Text(say(R.string.new_video), style = MaterialTheme.typography.titleMedium)
                    Text(say(R.string.verses_follow_reciter), style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }
            items(projects.take(8), key = { it.id }) { ProjectCover(it, Modifier.size(132.dp, 176.dp)) { onOpenProject(it) } }
        }
    }
}

@Composable
private fun WirdCard(khatma: Khatma, onRead: (Wird, Int) -> Unit, onListen: (Wird) -> Unit, onDetails: () -> Unit) {
    val today = localEpochDay()
    val wird = khatma.current
    // Whoever is late may go on reading today.
    val doneToday = khatma.finishedToday(today) && khatma.daysBehind(today) == 0
    HeroSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("today-wird")) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(khatma.title, style = MaterialTheme.typography.labelLarge, color = palette.onHeroMuted)
                    Text(when { wird == null -> say(R.string.khatma_accepted); doneToday -> say(R.string.todays_reading_done); khatma.finishedToday(today) -> say(R.string.next_reading, quartersLabel(wird.size)); else -> say(R.string.todays_reading, quartersLabel(wird.size)) }, style = MaterialTheme.typography.headlineSmall)
                    khatma.standing(today)?.let { Text(it, Modifier.testTag("today-khatma-standing"), style = MaterialTheme.typography.titleSmall, color = palette.heroGold) }
                    if (wird != null) Text(if (doneToday) say(R.string.next, wirdRange(wird)) else wirdRange(wird), style = MaterialTheme.typography.bodySmall, color = palette.onHeroMuted)
                }
                ProgressRing(khatma.progress, Modifier.size(84.dp).semantics { contentDescription = say(R.string.percent_khatma_done, numeral((khatma.progress * 100).toInt())) }) {
                    Text(say(R.string.percent, numeral((khatma.progress * 100).toInt())), style = MaterialTheme.typography.titleMedium)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val gold = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04))
                val quiet = ButtonDefaults.textButtonColors(contentColor = palette.onHero)
                if (wird != null && !doneToday) {
                    Button({ onRead(wird, khatma.resumePage ?: wird.pages.first()) }, Modifier.heightIn(min = 48.dp).testTag("today-read-wird"), colors = gold) { Text(if (khatma.resumePage != null) say(R.string.resume_wird) else say(R.string.read_now)) }
                    TextButton({ onListen(wird) }, Modifier.heightIn(min = 48.dp), colors = quiet) { Icon(Icons.Outlined.Headphones, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(say(R.string.listen)) }
                }
                TextButton(onDetails, Modifier.heightIn(min = 48.dp).testTag("today-khatma-details"), colors = quiet) { Text(say(R.string.khatma_plan)) }
            }
        }
    }
}

@Composable
private fun KhatmaInvitation(onStart: () -> Unit) {
    HeroSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("today-khatma-invitation")) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(say(R.string.start_khatma_with_daily_reading), style = MaterialTheme.typography.headlineMedium)
            Text(say(R.string.khatma_invitation), style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted)
            Button(onStart, Modifier.heightIn(min = 52.dp).testTag("today-new-khatma"), colors = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04))) { Text(say(R.string.choose_reading)) }
        }
    }
}

@Composable
private fun Shortcut(icon: ImageVector, title: String, detail: String, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Plate(modifier.testTag(tag), onClick) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val words: @Composable () -> Unit = {
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, autoSize = MaterialTheme.typography.titleMedium.whole())
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
            if (maxWidth > 240.dp) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { IconSeat(icon); words() }
            else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { IconSeat(icon); words() }
        }
    }
}
