package com.ruttilat.studio.ui.khatma

import androidx.core.app.NotificationManagerCompat
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.khatma.*
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.MushafEdition
import android.text.format.DateFormat
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.EmptyPage
import com.ruttilat.studio.design.EmptyScene
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.HeroSurface
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.ProgressRing
import com.ruttilat.studio.design.RuttilatMotion
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.design.fadeThrough
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.shortWindow
import com.ruttilat.studio.ui.listening.text
import com.ruttilat.studio.ui.mushaf.juzName
import com.ruttilat.studio.ui.mushaf.startNumeral
import com.ruttilat.studio.ui.mushaf.verseNumeral
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay

internal fun dayLabel(day: Long): String {
    val locale = InterfaceText.language.locale
    // Each language puts the day and the month in its own order.
    val pattern = if (InterfaceText.language == AppLanguage.ARABIC) "EEEE d MMMM" else DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
    return SimpleDateFormat(pattern, locale).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(day * 86_400_000L)).numerals()
}
internal fun wirdRange(wird: Wird): String = "${MushafStructure.surahName(wird.start.surah)} ${wird.print.structure.startNumeral(wird.start)} — ${MushafStructure.surahName(wird.end.surah)} ${wird.print.structure.verseNumeral(wird.end)}"
internal fun clockLabel(minutes: Int): String {
    val hour = minutes / 60
    val twelve = InterfaceText.language == AppLanguage.ARABIC || InterfaceText.language == AppLanguage.ENGLISH
    val time = String.format(Locale.ROOT, "%d:%02d", if (!twelve) hour else if (hour % 12 == 0) 12 else hour % 12, minutes % 60).numerals()
    return say(if (hour < 12) R.string.clock_morning else R.string.clock_evening, time)
}

/** Builds a plan while showing the exact schedule it produces, so there is nothing to work out later. */
@Composable
internal fun KhatmaSetup(print: MushafEdition, onStart: (Khatma) -> Unit, onBack: () -> Unit) {
    var juz by rememberSaveable { mutableIntStateOf(1) }
    var whole by rememberSaveable { mutableStateOf(true) }
    var byDays by rememberSaveable { mutableStateOf(true) }
    var days by rememberSaveable { mutableIntStateOf(30) }
    var wird by rememberSaveable { mutableIntStateOf(3) }
    val scope = KhatmaScope(juz, whole || juz == 1)
    val length = days.coerceIn(scope.minimumDays, scope.totalQuarters)
    val pace = if (byDays) KhatmaPace.Days(length) else KhatmaPace.Wird(wird)
    val today = remember { localEpochDay() }
    val plan = remember(scope, pace, print) { Khatma.plan(if (juz == 1) say(R.string.khatma_quran) else say(R.string.khatma_from, juzName(juz)), scope, pace, today, print = print) }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).testTag("khatma-setup")) {
        RuttilatTopBar(say(R.string.new_khatma), onBack)
        val choices: @Composable () -> Unit = {
            GroupLabel(say(R.string.starts_from))
            StartMenu(print.structure, juz) { juz = it }
            AnimatedVisibility(juz > 1) {
                ToggleRow(say(R.string.complete_whole_mushaf), whole, { whole = it }, Modifier.testTag("khatma-whole"), subtitle = if (whole) say(R.string.khatma_wraps) else say(R.string.khatma_ends_at_surah_nas))
            }
            GroupLabel(say(R.string.amount))
            PageTabs(listOf(say(R.string.by_time), say(R.string.by_daily_amount)), if (byDays) 0 else 1, { byDays = it == 0 }, Modifier.padding(horizontal = 16.dp), listOf("khatma-by-days", "khatma-by-wird"))
            AnimatedContent(byDays, transitionSpec = { fadeThrough(false) }, label = "pace") { duration ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (duration) {
                        Stepper(say(R.string.less_amount), say(R.string.more_amount), length > scope.minimumDays, length < scope.totalQuarters, { days = length - 1 }, { days = length + 1 }, "khatma-days") {
                            DaysField(length, scope.minimumDays..scope.totalQuarters) { days = it }
                        }
                    } else {
                        val at = wirdPortions.indexOf(wird)
                        Stepper(say(R.string.less_amount), say(R.string.more_amount), at > 0, at < wirdPortions.lastIndex, { wird = wirdPortions[at - 1] }, { wird = wirdPortions[at + 1] }, "khatma-wird") {
                            AnimatedContent(quartersLabel(wird), transitionSpec = { fadeThrough(false) }, label = "step") { Text(it, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
                        }
                    }
                }
            }
        }
        val start: @Composable () -> Unit = {
            Button({ onStart(plan) }, Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 56.dp).testTag("start-khatma")) { Text(say(R.string.start_this_khatma)) }
        }
        // Beside the choices the plan answers every change in sight, and the button takes no height from them.
        if (shortWindow()) Row(Modifier.weight(1f)) {
            Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { choices() }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { PlanPreview(plan) }
                start()
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices()
                PlanPreview(plan)
            }
            start()
        }
    }
}

/** Where the khatma begins, as a closed field that opens over the page with every juz and the verse it starts at. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartMenu(mushaf: MushafStructure, juz: Int, onSelect: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    val turn by animateFloatAsState(if (open) 180f else 0f, RuttilatMotion.gentle(), label = "menu")
    ExposedDropdownMenuBox(open, { open = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).heightIn(min = 76.dp).testTag("khatma-start").padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AnimatedContent(juz, Modifier.weight(1f), transitionSpec = { fadeThrough(false) }, label = "start") { StartLine(mushaf, it, MaterialTheme.typography.titleLarge, false) }
            Icon(Icons.Outlined.ExpandMore, null, Modifier.graphicsLayer { rotationZ = turn }, tint = Muted)
        }
        // The chosen juz is in sight as soon as the menu opens.
        val scroll = rememberScrollState(with(density) { ((juz - 3).coerceAtLeast(0) * 64).dp.roundToPx() })
        ExposedDropdownMenu(open, { open = false }, Modifier.heightIn(max = 380.dp).testTag("khatma-start-menu"), scrollState = scroll, shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            (1..30).forEach { value ->
                val chosen = value == juz
                Row(Modifier.fillMaxWidth().background(if (chosen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(chosen, role = Role.RadioButton) { onSelect(value); open = false }.height(64.dp).testTag("khatma-start-$value").padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { StartLine(mushaf, value, MaterialTheme.typography.titleMedium, chosen) }
                    if (chosen) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
private fun StartLine(mushaf: MushafStructure, juz: Int, style: TextStyle, selected: Boolean) {
    val start = mushaf.juzStart(juz)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        KhatimBadge(numeral(juz), size = 42.dp, selected = selected)
        Column(Modifier.weight(1f)) {
            Text(if (juz == 1) say(R.string.start_mushaf) else juzName(juz), style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(say(R.string.verse_page, MushafStructure.surahName(start.surah), mushaf.startNumeral(start), numeral(mushaf.pageOf(start))), style = MaterialTheme.typography.bodySmall, color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The daily portions one after another: a quarter to seven quarters, then whole juz up to ten. A portion is one of them, never a mixture. */
internal val wirdPortions: List<Int> = (1..7) + (1..MAX_WIRD_QUARTERS / 8).map { it * 8 }

@Composable
private fun Stepper(less: String, more: String, canLess: Boolean, canMore: Boolean, onLess: () -> Unit, onMore: () -> Unit, tag: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        StepButton(Icons.Outlined.Remove, less, canLess, "$tag-less", onLess)
        Box(Modifier.weight(1f).testTag(tag).semantics { liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) { value() }
        StepButton(Icons.Outlined.Add, more, canMore, "$tag-more", onMore)
    }
}

/** One step for a touch. Held down it goes on at a pace the eye can follow, and stops at the end of the range. */
@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, tag: String, onStep: () -> Unit) {
    val step by rememberUpdatedState(onStep)
    val able by rememberUpdatedState(enabled)
    val haptic = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        held = false
        delay(500)
        var pause = 280L
        while (able) {
            held = true
            step()
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            delay(pause)
            pause = (pause - 6).coerceAtLeast(170)
        }
    }
    FilledTonalIconButton({ if (held) held = false else step() }, Modifier.size(48.dp).testTag(tag), enabled = enabled, shape = MaterialTheme.shapes.small, interactionSource = source) { Icon(icon, label) }
}

/** Up to three digits, written as the interface writes them. */
private object DayDigits : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val written = asCharSequence().toString()
        val digits = written.filter(Char::isDigit).take(3).map { Character.digit(it, 10) }.joinToString("").numerals()
        if (digits != written) { replace(0, length, digits); placeCursorAtEnd() }
    }
}

/** The number of days, written by hand as well. What is out of range is corrected when the field is left, and says so meanwhile. */
@Composable
private fun DaysField(days: Int, allowed: IntRange, onChange: (Int) -> Unit) {
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    val field = rememberTextFieldState(numeral(days))
    val number = field.text.toString().asNumber()
    val outside = editing && field.text.isNotEmpty() && number !in allowed
    val change by rememberUpdatedState(onChange)
    val range by rememberUpdatedState(allowed)
    LaunchedEffect(days, editing) { if (!editing && field.text.toString() != numeral(days)) field.setTextAndPlaceCursorAtEnd(numeral(days)) }
    LaunchedEffect(Unit) { snapshotFlow { field.text.toString() }.collect { text -> if (editing) text.asNumber()?.takeIf { it in range }?.let(change) } }
    Column(Modifier.fillMaxWidth().semantics { if (outside) error(say(R.string.from_to, numeral(allowed.first), numeral(allowed.last))) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicTextField(field, Modifier.width(IntrinsicSize.Min).widthIn(min = 40.dp).heightIn(min = 48.dp).wrapContentHeight().testTag("khatma-days-input").semantics { contentDescription = say(R.string.number_days) }.onFocusChanged {
                if (it.isFocused && !editing) { editing = true; field.edit { selectAll() } }
                else if (!it.isFocused && editing) { field.text.toString().asNumber()?.let { value -> onChange(value.coerceIn(allowed)) }; editing = false }
            }, inputTransformation = DayDigits, textStyle = MaterialTheme.typography.titleLarge.copy(color = if (outside) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center),
                lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done), onKeyboardAction = { focus.clearFocus() })
            Text(dayUnit(if (editing) number ?: days else days), style = MaterialTheme.typography.titleLarge)
            if (!editing) Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = Muted)
        }
        if (outside) Text(say(R.string.from_to, numeral(allowed.first), numeral(allowed.last)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}

private fun String.asNumber(): Int? = map { Character.digit(it, 10) }.takeIf { it.isNotEmpty() && it.all { digit -> digit >= 0 } }?.fold(0) { total, digit -> total * 10 + digit }

private fun dayUnit(count: Int): String = sayCount(R.plurals.day_unit, count)

@Composable
private fun PlanPreview(plan: Khatma) {
    val shares = plan.ends.indices.map { plan.wird(it).size }
    HeroSurface(Modifier.fillMaxWidth().padding(16.dp).testTag("khatma-preview")) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(say(R.string.khatma_khatma), style = MaterialTheme.typography.labelLarge, color = palette.onHeroMuted)
            Text(say(R.string.amount_a_day, daysLabel(plan.days), if (shares.min() == shares.max()) quartersLabel(shares.max()) else say(R.string.from_to, quartersLabel(shares.min()), quartersLabel(shares.max()))), style = MaterialTheme.typography.headlineSmall)
            Text(say(R.string.ends, dayLabel(plan.lastDay)), style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted)
            HorizontalDivider(color = palette.onHero.copy(alpha = .16f))
            Text(say(R.string.first_day_pages, wirdRange(plan.wird(0)), numeral(plan.wird(0).pages.size)), style = MaterialTheme.typography.bodySmall, color = palette.onHeroMuted)
        }
    }
}

@Composable
internal fun KhatmaScreen(store: KhatmaStore, onRead: (Wird, Int) -> Unit, onListen: (Wird) -> Unit, onNew: () -> Unit, onBack: () -> Unit) {
    val state by store.state.collectAsState()
    val khatma = state.active
    val today = localEpochDay()
    var abandoning by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    var requested by rememberSaveable { mutableIntStateOf(-1) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted && requested >= 0) store.setReminder(requested)
        requested = -1
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).testTag("khatma-screen")) {
        RuttilatTopBar(khatma?.title ?: say(R.string.khatma), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (khatma == null) EmptyPage(EmptyScene.RING, say(R.string.no_khatma_yet), say(R.string.khatma_about)) {
                Button(onNew, Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(say(R.string.new_khatma)) }
            }
            else {
                HeroSurface(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ProgressRing(khatma.progress, Modifier.size(168.dp).semantics { contentDescription = say(R.string.percent_done, numeral((khatma.progress * 100).toInt())) }, 12.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(say(R.string.percent, numeral((khatma.progress * 100).toInt())), style = MaterialTheme.typography.displaySmall)
                                Text(say(R.string.readings_khatma, numeral(khatma.done), numeral(khatma.days)), style = MaterialTheme.typography.labelMedium, color = palette.onHeroMuted)
                            }
                        }
                        val wird = khatma.current
                        if (wird == null) {
                            Text(say(R.string.khatma_accepted), style = MaterialTheme.typography.headlineMedium)
                            Button({ store.archive(); onNew() }, colors = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04)), modifier = Modifier.heightIn(min = 52.dp).testTag("archive-khatma")) { Text(say(R.string.start_another_khatma)) }
                        } else {
                            Text(if (khatma.finishedToday(today) || khatma.daysBehind(today) > 0) say(R.string.next_reading, quartersLabel(wird.size)) else say(R.string.todays_reading, quartersLabel(wird.size)), style = MaterialTheme.typography.titleLarge)
                            Text(wirdRange(wird), style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted, textAlign = TextAlign.Center)
                            if (khatma.daysAhead(today) > 0) Text(khatma.standing(today).orEmpty(), Modifier.testTag("khatma-ahead"), style = MaterialTheme.typography.titleSmall, color = palette.heroGold, textAlign = TextAlign.Center)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button({ onRead(wird, khatma.resumePage ?: wird.pages.first()) }, colors = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04)), modifier = Modifier.heightIn(min = 52.dp).testTag("read-wird")) { Text(if (khatma.resumePage != null) say(R.string.continue_reading) else say(R.string.read_now)) }
                                OutlinedButton({ onListen(wird) }, colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.onHero), modifier = Modifier.heightIn(min = 52.dp).testTag("listen-wird")) { Text(say(R.string.listen_to_it)) }
                            }
                        }
                    }
                }
                AnimatedVisibility(khatma.daysBehind(today) > 0) { MissedDays(khatma, today, store::mergeMissed, store::shiftToToday) }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Figure(numeral(khatma.streak(today)), say(R.string.days_row), Modifier.weight(1f))
                    Figure(numeral((khatma.days - khatma.done).coerceAtLeast(0)), say(R.string.readings_left), Modifier.weight(1f))
                    Figure(dayLabel(khatma.lastDay).substringAfter(' '), say(R.string.end_date), Modifier.weight(1f))
                }
                ToggleRow(say(R.string.daily_reminder), khatma.reminderMinutes != null, { on ->
                    if (!on) store.setReminder(null) else if (KhatmaReminder.allowed(context)) store.setReminder(20 * 60)
                    else if (Build.VERSION.SDK_INT >= 33) { requested = 20 * 60; permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
                }, Modifier.testTag("khatma-reminder"), subtitle = khatma.reminderMinutes?.let { say(R.string.around, clockLabel(it)) } ?: if (denied) say(R.string.allow_ruttilats_notifications_phone_settings_use) else say(R.string.one_notification_only_when_have_not), icon = Icons.Outlined.NotificationsNone)
                // Refused for good, the system asks no more and only its own page can allow it again.
                if ((denied || khatma.reminderMinutes != null) && !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                    if (khatma.reminderMinutes != null) Text(say(R.string.allow_ruttilats_notifications_phone_settings_use), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    TextButton({ openNotificationSettings(context) }, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp).testTag("notification-settings")) { Text(say(R.string.notification_settings)) }
                }
                if (khatma.reminderMinutes != null) RuttilatRow(say(R.string.reminder_time), trailing = { Text(clockLabel(khatma.reminderMinutes), color = Accent, style = MaterialTheme.typography.titleMedium) }, modifier = Modifier.testTag("khatma-reminder-time")) { picking = true }
                if (khatma.done > 0) RuttilatRow(say(R.string.take_back_last_reading), subtitle = say(R.string.if_marked_by_mistake), leading = { IconSeat(Icons.AutoMirrored.Outlined.Undo) }, modifier = Modifier.testTag("undo-wird")) { store.undoWird() }
                GroupLabel(say(R.string.readings))
                val from = (khatma.done - 2).coerceAtLeast(0)
                (from until (khatma.done + 7).coerceAtMost(khatma.days)).forEach { index ->
                    val wird = khatma.wird(index)
                    val done = index < khatma.done
                    RuttilatRow(wirdRange(wird), subtitle = "${quartersLabel(wird.size)} · ${if (done) say(R.string.read_on, dayLabel(khatma.finishedOn[index])) else dayLabel(khatma.dueDay(index))}",
                        leading = { if (done) IconSeat(Icons.Outlined.Check) else KhatimBadge(numeral(index + 1), selected = index == khatma.done) }) { onRead(wird, wird.pages.first()) }
                }
                if (!khatma.complete) TextButton({ abandoning = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("abandon-khatma")) { Text(say(R.string.end_this_khatma), color = MaterialTheme.colorScheme.error) }
            }
            if (state.finished.isNotEmpty()) {
                GroupLabel(say(R.string.past_khatmas))
                state.finished.forEach { RuttilatRow(it.title, subtitle = say(R.string.completed, daysLabel(it.days), dayLabel(it.finishedOn)), leading = { IconSeat(Icons.Outlined.TaskAlt, tint = Gold, container = palette.goldContainer) }) }
            }
        }
    }
    if (abandoning) AlertDialog({ abandoning = false }, title = { Text(say(R.string.end_khatma_question)) }, text = { Text(say(R.string.end_khatma_about, khatma?.title.orEmpty())) },
        confirmButton = { TextButton({
            abandoning = false
            khatma?.let { ended -> store.abandon(); Notices.offer(say(R.string.khatma_ended, ended.title), undo = { store.takeUp(ended) }) }
        }) { Text(say(R.string.end), color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ abandoning = false }) { Text(say(R.string.cancel)) } })
    if (picking && khatma?.reminderMinutes != null) ReminderTime(khatma.reminderMinutes, { picking = false }) { picking = false; store.setReminder(it) }
}

/** Says how late the reading is, then what each way back would do to the wird and to the last day. */
@Composable
private fun MissedDays(khatma: Khatma, today: Long, onMerge: () -> Unit, onShift: () -> Unit) {
    val folded = khatma.mergeable(today)
    Plate(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("khatma-late"), color = palette.goldContainer) {
        Text(khatma.standing(today).orEmpty(), style = MaterialTheme.typography.titleMedium)
        Text(say(R.string.what_have_read_saved_can_read), style = MaterialTheme.typography.bodySmall, color = Muted)
        if (folded > 0) {
            val after = khatma.mergeMissed(today)
            val left = after.daysBehind(today)
            WayBack(sayCount(R.plurals.merge_missed, folded), buildString {
                append(say(R.string.reading_becomes_end_stays, wirdSizes(after), dayLabel(after.lastDay)))
                if (left > 0) append(sayCount(R.plurals.still_late, left))
            }, "khatma-merge", onMerge)
        }
        if (khatma.daysBehind(today) > folded) Text(when {
            khatma.mergeLimit == 0 -> say(R.string.short_khatma_has_no_room_merge)
            khatma.merged >= khatma.mergeLimit -> sayCount(R.plurals.merged_to_limit, khatma.merged)
            folded == khatma.mergeLimit - khatma.merged -> say(R.string.up_quarter_khatmas_days_can_merged, numeral(khatma.mergeLimit), numeral(khatma.days + khatma.merged))
            else -> say(R.string.days_reading_does_not_go_beyond)
        }, Modifier.testTag("khatma-merge-limit"), style = MaterialTheme.typography.bodySmall, color = Muted)
        WayBack(say(R.string.go_with_same_amount_from_today), say(R.string.end_moves, dayLabel(khatma.shiftToToday(today).lastDay)), "khatma-shift", onShift)
    }
}

@Composable
private fun WayBack(title: String, result: String, tag: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface.copy(alpha = .55f)).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp).testTag(tag)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Accent)
        Text(result, style = MaterialTheme.typography.bodySmall)
    }
}

/** The wirds still to be read, as one amount or as the two they alternate between. */
private fun wirdSizes(khatma: Khatma): String = (khatma.done until khatma.days).map { khatma.wird(it).size }.let { sizes ->
    if (sizes.min() == sizes.max()) quartersLabel(sizes.max()) else say(R.string.between, quartersLabel(sizes.min()), quartersLabel(sizes.max()))
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier) {
    Plate(modifier, padding = PaddingValues(12.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Muted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderTime(minutes: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    val time = rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = false)
    AlertDialog(onDismiss, title = { Text(say(R.string.reminder_time)) }, text = { TimeInput(time) },
        confirmButton = { TextButton({ onSelect(time.hour * 60 + time.minute) }) { Text(say(R.string.save)) } }, dismissButton = { TextButton(onDismiss) { Text(say(R.string.cancel)) } })
}

/** A short, quiet close to the day's reading; the ring moves from yesterday's place to today's. */
@Composable
internal fun WirdFinished(khatma: Khatma, onDetails: () -> Unit, onDismiss: () -> Unit) {
    var shown by remember { mutableFloatStateOf(((khatma.done - 1).coerceAtLeast(0)).toFloat() / khatma.days) }
    LaunchedEffect(khatma.done) { shown = khatma.progress }
    RuttilatSheet(onDismiss, Modifier.testTag("wird-finished"), scrolls = true) {
        HeroSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ProgressRing(shown, Modifier.size(144.dp), 12.dp, track = palette.hairline, color = palette.gold) { Icon(Icons.Outlined.Check, null, Modifier.size(56.dp), tint = palette.gold) }
                Text(if (khatma.complete) say(R.string.have_completed_quran) else say(R.string.todays_reading_done), style = MaterialTheme.typography.headlineLarge)
                val next = khatma.current
                Text(if (next == null) say(R.string.may_allah_accept_from) else sayCount(R.plurals.readings_left, khatma.days - khatma.done, MushafStructure.surahName(next.start.surah), numeral(next.start.ayah)),
                    style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted, textAlign = TextAlign.Center)
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onDetails, Modifier.weight(1f).heightIn(min = 52.dp)) { Text(say(R.string.khatma_plan)) }
            Button(onDismiss, Modifier.weight(1f).heightIn(min = 52.dp).testTag("close-wird-finished")) { Text(say(R.string.done)) }
        }
    }
}

/** The page of this app in the settings of the phone. Android 6 and 7 have it only inside the page of the whole app. */
internal fun openNotificationSettings(context: android.content.Context) {
    val own = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(own) }.recoverCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
}
