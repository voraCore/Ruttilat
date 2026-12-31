package com.ruttilat.studio.ui.advice

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.advice.Advice
import com.ruttilat.studio.data.advice.AdviceList
import com.ruttilat.studio.data.advice.AdvicePicture
import com.ruttilat.studio.data.advice.AdviceScene
import com.ruttilat.studio.data.advice.AdviceStore
import com.ruttilat.studio.data.advice.AdviceWidget
import com.ruttilat.studio.data.khatma.KhatmaReminder
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.ui.khatma.ReminderTime
import com.ruttilat.studio.ui.khatma.clockLabel
import com.ruttilat.studio.ui.khatma.openNotificationSettings
import com.ruttilat.studio.ui.shell.canPinWidgets
import com.ruttilat.studio.ui.shell.copyAndTell
import com.ruttilat.studio.ui.shell.pinWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The advices one after another, and where and when they are shown. [asked] is the one that was touched outside the app. */
@Composable
internal fun AdvicePage(asked: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { AdviceStore.from(context) }
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val all = state.all
    val language = InterfaceText.language.tag
    val pager = rememberPagerState(all.indexOfFirst { it.id == asked }.coerceAtLeast(0)) { all.size }
    // The one that was touched outside, or was just written. It is gone to once, as soon as it is among them.
    var wanted by remember(asked) { mutableStateOf(asked) }
    LaunchedEffect(wanted, all) { all.indexOfFirst { it.id == wanted }.takeIf { it >= 0 }?.let { pager.scrollToPage(it); wanted = null } }
    LaunchedEffect(store) { store.renew() }
    var writing by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> denied = !granted; if (granted) store.set(store.state.value.settings.copy(reminds = true)) }
    val settings = state.settings
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).testTag("advice-page")) {
        RuttilatTopBar(say(R.string.advice), onBack) { IconButton({ writing = "" }, Modifier.testTag("write-advice")) { Icon(Icons.Outlined.Add, say(R.string.write_advice)) } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val screen = LocalConfiguration.current
            val height = (screen.screenHeightDp * .58f).dp.coerceIn(260.dp, 560.dp)
            HorizontalPager(pager, Modifier.widthIn(max = 752.dp).fillMaxWidth().testTag("advice-pager"), contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 12.dp, key = { all.getOrNull(it)?.id ?: it }) { index ->
                all.getOrNull(index)?.let { AdviceCard(it, Modifier.fillMaxWidth().height(height)) }
            }
            val here = all.getOrNull(pager.currentPage)
            Row(Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(say(R.string.count_of_total, numeral(pager.currentPage + 1), numeral(all.size)), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = Muted)
                IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, Modifier.testTag("previous-advice"), enabled = pager.currentPage > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, say(R.string.previous_advice)) }
                IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.testTag("next-advice"), enabled = pager.currentPage < all.lastIndex) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, say(R.string.another_advice)) }
                if (here != null) {
                    if (here.own) {
                        IconButton({ writing = here.id }, Modifier.testTag("edit-advice")) { Icon(Icons.Outlined.Edit, say(R.string.edit_advice)) }
                        IconButton({ scope.launch { store.remove(here.id); Notices.offer(say(R.string.advice_deleted), undo = { store.restore(listOf(here)); wanted = here.id }) } }, Modifier.testTag("delete-advice")) { Icon(Icons.Outlined.Delete, say(R.string.delete)) }
                    }
                    IconButton({ copyAndTell(context, say(R.string.advice), here.plain(language), say(R.string.text_copied)) }, Modifier.testTag("copy-advice")) { Icon(Icons.Outlined.ContentCopy, say(R.string.copy_text)) }
                    IconButton({ scope.launch { share(context, here) } }, Modifier.testTag("share-advice")) { Icon(Icons.Outlined.Share, say(R.string.share)) }
                }
            }
            Column(Modifier.widthIn(max = 720.dp)) {
                GroupLabel(say(R.string.notifications))
                RowGroup {
                    val blocked = settings.reminds && !KhatmaReminder.allowed(context)
                    ToggleRow(say(R.string.advice_notifications), settings.reminds, { on ->
                        if (!on) store.set(settings.copy(reminds = false)) else if (KhatmaReminder.allowed(context)) store.set(settings.copy(reminds = true))
                        else if (Build.VERSION.SDK_INT >= 33) request.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }, Modifier.testTag("advice-notifications"), say(if (denied || blocked) R.string.allow_ruttilats_notifications_phone_settings_use else R.string.advice_notifications_about), Icons.Outlined.NotificationsNone)
                    if (denied || blocked) RuttilatRow(say(R.string.notification_settings), Modifier.testTag("advice-phone-settings"), onClick = { openNotificationSettings(context) })
                    if (settings.reminds) {
                        settings.times.forEach { time ->
                            RuttilatRow(clockLabel(time), Modifier.testTag("advice-time-$time"), leading = { Icon(Icons.Outlined.Schedule, null, Modifier.padding(10.dp).size(24.dp), tint = Muted) }, onClick = { picking = time },
                                trailing = { if (settings.times.size > 1) IconButton({ store.set(settings.copy(times = settings.times - time)) }) { Icon(Icons.Outlined.Close, say(R.string.delete_named, clockLabel(time)), tint = Muted) } })
                        }
                        if (settings.times.size < AdviceStore.MOST_TIMES) RuttilatRow(say(R.string.add_time), Modifier.testTag("add-advice-time"), leading = { Icon(Icons.Outlined.Add, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.primary) }, onClick = { picking = -1 })
                    }
                }
                GroupLabel(say(R.string.home_screen_widget))
                RowGroup {
                    if (canPinWidgets(context)) RuttilatRow(say(R.string.put_widget_on_home), Modifier.testTag("pin-advice-widget"), say(R.string.advice_widget_about), leading = { com.ruttilat.studio.design.IconSeat(Icons.Outlined.Widgets) }, onClick = { pinWidget(context, AdviceWidget::class.java) })
                    ValueRow(say(R.string.advice_changes), AdviceStore.CHANGES.map { it to if (it == 24) say(R.string.every_day) else sayCount(R.plurals.every_hours, it) }, settings.changeHours, "advice-changes", icon = Icons.Outlined.Autorenew) { store.set(settings.copy(changeHours = it)) }
                }
            }
        }
    }
    picking?.let { from ->
        ReminderTime(if (from < 0) 20 * 60 else from, { picking = null }) { time -> picking = null; store.set(settings.copy(times = settings.times - from + time)) }
    }
    writing?.let { id -> AdviceEditor(state.own.firstOrNull { it.id == id }, { writing = null }) { text, scene -> scope.launch { wanted = store.write(id.ifEmpty { null }, text, scene); writing = null } } }
}

/** The same drawing as in the widget and the notification, at the size of the card. */
@Composable
private fun AdviceCard(advice: Advice, modifier: Modifier) {
    val context = LocalContext.current
    val density = LocalContext.current.resources.displayMetrics.density
    val words = advice.plain(InterfaceText.language.tag)
    BoxWithConstraints(modifier.clip(MaterialTheme.shapes.large).background(Color(0xFF05080B)).semantics { contentDescription = words }.testTag("advice-${advice.id}")) {
        val wide = (maxWidth.value * density).toInt()
        val high = (maxHeight.value * density).toInt()
        val picture by produceState<Bitmap?>(null, advice, wide, high) { value = withContext(Dispatchers.Default) { AdvicePicture(context).bitmap(advice, wide, high) } }
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

/** A person's own words. What is chosen in them is made golden, and the card shows it as it will be seen. */
@Composable
private fun AdviceEditor(edited: Advice?, onDismiss: () -> Unit, onSave: (String, AdviceScene) -> Unit) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(edited?.texts?.getValue("ar").orEmpty())) }
    var scene by rememberSaveable { mutableStateOf(edited?.scene ?: AdviceScene.SEA) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val changed = text.text.trim() != edited?.texts?.getValue("ar").orEmpty() || edited != null && scene != edited.scene
    RuttilatSheet({ if (changed) leaving = true else onDismiss() }, Modifier.testTag("advice-editor"), say(if (edited == null) R.string.write_advice else R.string.edit_advice), stays = true) {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (text.text.isNotBlank()) AdviceCard(Advice("own-shown", scene, mapOf("ar" to text.text.trim()), own = true), Modifier.fillMaxWidth().height(220.dp))
            TextField(text, { next -> if (next.text.length <= AdviceList.LONGEST) text = next }, Modifier.fillMaxWidth().testTag("advice-text"), placeholder = { Text(say(R.string.advice_hint), color = Muted) }, minLines = 3, shape = MaterialTheme.shapes.small,
                colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(say(R.string.golden_about), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Muted)
                TextButton({ text = text.goldened() }, Modifier.heightIn(min = 48.dp).testTag("advice-golden"), enabled = !text.selection.collapsed) { Text(say(R.string.golden)) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdviceScene.entries.forEach { one ->
                    val context = LocalContext.current
                    val small = remember(one) { AdvicePicture.scene(context, one, 200).asImageBitmap() }
                    Image(small, one.label, Modifier.size(72.dp, 88.dp).clip(MaterialTheme.shapes.small).then(if (one == scene) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small) else Modifier)
                        .clickable(role = Role.RadioButton) { scene = one }.semantics { selected = one == scene }.testTag("advice-scene-${one.stored}"), contentScale = ContentScale.Crop)
                }
            }
            Button({ onSave(text.text, scene) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save-advice"), enabled = text.text.isNotBlank() && changed) { Text(say(R.string.save)) }
        }
    }
    if (leaving) AlertDialog({ leaving = false }, title = { Text(say(R.string.leave_text_unsaved)) }, confirmButton = { TextButton({ leaving = false }) { Text(say(R.string.go_on)) } }, dismissButton = { TextButton(onDismiss, Modifier.testTag("drop-advice")) { Text(say(R.string.discard)) } })
}

private val AdviceScene.label: String get() = say(when (this) { AdviceScene.SEA -> R.string.scene_sea; AdviceScene.FOREST -> R.string.scene_forest; AdviceScene.SHORE -> R.string.scene_shore; AdviceScene.LAKE -> R.string.scene_lake; AdviceScene.RAIN -> R.string.scene_rain; AdviceScene.STARS -> R.string.scene_stars })

/** Puts the chosen words between stars, or takes the stars away where they already stand around them. Stars never cross a line. */
internal fun TextFieldValue.goldened(): TextFieldValue {
    val from = selection.min
    val until = selection.max
    val chosen = text.substring(from, until)
    if (chosen.isBlank()) return this
    if (from > 0 && until < text.length && text[from - 1] == '*' && text[until] == '*') return copy(text.removeRange(until, until + 1).removeRange(from - 1, from), TextRange(from - 1, until - 1))
    val made = chosen.replace("*", "").split('\n').joinToString("\n") { line -> if (line.isBlank()) line else line.takeWhile { it == ' ' } + "*${line.trim()}*" + line.takeLastWhile { it == ' ' } }
    return copy(text.replaceRange(from, until, made), TextRange(from + made.length))
}

/** The advice as a picture among those of the phone, handed to the app that is chosen. Before Android 10 a picture would need a permission, so the words are sent. */
private suspend fun share(context: Context, advice: Advice) {
    val send = Intent(Intent.ACTION_SEND)
    try {
        if (Build.VERSION.SDK_INT >= 29) {
            val picture = withContext(Dispatchers.IO) { keep(context, AdvicePicture(context).bitmap(advice, 1080, 1350)) }
            send.setType("image/png").putExtra(Intent.EXTRA_STREAM, picture).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, advice.plain(InterfaceText.language.tag))
        context.startActivity(Intent.createChooser(send, say(R.string.share)))
    } catch (cancel: CancellationException) { throw cancel }
    catch (_: Exception) { Notices.tell(say(R.string.device_save_failed)) }
}

private fun keep(context: Context, picture: Bitmap): Uri {
    val resolver = context.contentResolver
    val place = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "Ruttilat-${System.currentTimeMillis()}.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Ruttilat")
    }))
    try { check(resolver.openOutputStream(place)?.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } == true) }
    catch (failure: Exception) { resolver.delete(place, null, null); throw failure }
    return place
}
