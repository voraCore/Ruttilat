package com.ruttilat.studio.ui.more

import com.ruttilat.studio.data.news.NewsStore
import com.ruttilat.studio.data.advice.AdviceWidget
import com.ruttilat.studio.data.khatma.WirdWidget
import com.ruttilat.studio.studio.PlayerWidget
import com.ruttilat.studio.ui.shell.canPinWidgets
import com.ruttilat.studio.ui.shell.pinWidget
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.ui.shell.copyAndTell
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.*
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.ScreenTitle
import com.ruttilat.studio.design.depthTransition
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.files.DeviceFilesScreen
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.catalog
import com.ruttilat.studio.ui.mushaf.RiwayahSheet
import com.ruttilat.studio.update.UpdateEntry

private const val ROOT = ""
private const val DEFAULTS = "defaults"
private const val DOWNLOADS = "downloads"
private const val QUESTIONS = "questions"

@Composable
internal fun MoreScreen(vm: RuttilatViewModel, repo: QuranRepository?, edition: MushafEdition, onRiwayah: (MushafEdition) -> Unit, readerKey: String?, onChooseReader: () -> Unit, onSources: () -> Unit, onAdvice: () -> Unit, onNews: () -> Unit) {
    val reduced = LocalReducedMotion.current
    var page by rememberSaveable { mutableStateOf(ROOT) }
    BackHandler(page != ROOT) { page = ROOT }
    AnimatedContent(page, Modifier.fillMaxSize(), transitionSpec = { depthTransition(targetState != ROOT, reduced) }, label = "more") { shown ->
        val document = AppLegalDocument.entries.firstOrNull { it.name == shown }
        when {
            shown == QUESTIONS -> QuestionsScreen(onBack = { page = ROOT }, onMessage = { vm.message = it })
            document != null -> LegalDocumentScreen(document, onBack = { page = ROOT }, onMessage = { vm.message = it })
            shown == DEFAULTS -> DefaultSettingsScreen(vm, edition.riwayah, onBack = { page = ROOT })
            shown == DOWNLOADS && repo != null -> DeviceFilesScreen(vm, repo, onBack = { page = ROOT })
            else -> MoreRoot(vm, repo, edition, onRiwayah, readerKey, onChooseReader, onSources, onAdvice, onNews) { page = it }
        }
    }
}

@Composable
private fun MoreRoot(vm: RuttilatViewModel, repo: QuranRepository?, edition: MushafEdition, onRiwayah: (MushafEdition) -> Unit, readerKey: String?, onChooseReader: () -> Unit, onSources: () -> Unit, onAdvice: () -> Unit, onNews: () -> Unit, onPage: (String) -> Unit) {
    val context = LocalContext.current
    var support by rememberSaveable { mutableStateOf(false) }
    var fonts by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    var backup by rememberSaveable { mutableStateOf(false) }
    var narrating by rememberSaveable { mutableStateOf(false) }
    var widgets by rememberSaveable { mutableStateOf(false) }
    val version = remember(context) { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: say(R.string.not_available) }
    fun visit(url: String, name: String) { SupportActions.open(context, url).onFailure { vm.message = say(R.string.could_not_opened_make_sure_there, name) } }
    Column(Modifier.fillMaxSize().testTag("more-screen").verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        ScreenTitle(say(R.string.more))
        Group(say(R.string.display_and_language)) {
            ValueRow(say(R.string.appearance), AppThemeMode.entries.map { it to it.shortLabel }, vm.themeMode, "theme", icon = Icons.Outlined.Contrast, name = { it.storageValue }) { vm.setThemeMode(it) }
            LanguageSetting()
        }
        Group(say(R.string.reading_listening)) {
            Entry(Icons.AutoMirrored.Outlined.MenuBook, say(R.string.riwayah), "riwayah-setting", say(R.string.mushaf_khatma_studio, edition.label)) { narrating = true }
            val reader = (vm.listening.catalog as? ListeningLoad.Ready)?.value?.readers?.firstOrNull { it.key == readerKey }
            Entry(Icons.Outlined.RecordVoiceOver, say(R.string.mushaf_reciter), "default-mushaf-reader", when { readerKey == null -> say(R.string.asked_at_first_listening); reader == null -> say(R.string.saved_reciter); else -> "${reader.voice} · ${reader.sourceName}" }, onClick = onChooseReader)
        }
        Group(say(R.string.kept_while_used)) {
            val keeping by vm.keeping.state.collectAsState()
            ToggleRow(say(R.string.keep_pages), keeping.pages, { vm.keeping.set(keeping.copy(pages = it)) }, Modifier.testTag("keep-pages"), say(R.string.keep_pages_about), Icons.AutoMirrored.Outlined.MenuBook)
            ToggleRow(say(R.string.keep_verses), keeping.verses, { vm.keeping.set(keeping.copy(verses = it)) }, Modifier.testTag("keep-verses"), say(R.string.keep_verses_about), Icons.Outlined.Lyrics)
        }
        Group(say(R.string.content)) {
            Entry(Icons.Outlined.FormatQuote, say(R.string.advice), "open-advice", say(R.string.advice_about), onClick = onAdvice)
            if (canPinWidgets(context)) Entry(Icons.Outlined.Widgets, say(R.string.home_screen_widgets), "home-widgets", listOf(R.string.player_widget, R.string.advice, R.string.widget_label).joinToString(say(R.string.list_separator)) { say(it) }) { widgets = true }
            Entry(Icons.Outlined.DownloadForOffline, say(R.string.manage_downloads), "offline-downloads", if (repo == null) say(R.string.available_once_list_surahs_loaded) else say(R.string.mushafs_recitations_studio_surahs), enabled = repo != null) { onPage(DOWNLOADS) }
            Entry(Icons.Outlined.Hub, say(R.string.sources_content), "sources-and-licenses", say(R.string.publishers_text_recitations_timing_how_each), onClick = onSources)
            Entry(Icons.Outlined.SaveAlt, say(R.string.backup), "backup", say(R.string.keep_projects_khatma_bookmarks_file_restore)) { backup = true }
        }
        Group(say(R.string.studio)) {
            Entry(Icons.Outlined.Tune, say(R.string.settings_new_projects), "default-settings", say(R.string.reciter_font_effects_every_project_starts)) { onPage(DEFAULTS) }
            Entry(Icons.Outlined.TextFields, say(R.string.available_fonts), "available-quran-fonts") { fonts = true }
        }
        Group(say(R.string.ruttilat)) {
            Entry(Icons.Outlined.Info, say(R.string.about_app_more), "about-ruttilat", say(R.string.version, version)) { about = true }
            UpdateEntry()
            val news by NewsStore.from(context).state.collectAsState()
            Entry(Icons.Outlined.Campaign, say(R.string.app_news), "open-news", say(if (news.unseen() > 0) R.string.app_news_unseen else R.string.app_news_about), onClick = onNews)
            Entry(Icons.AutoMirrored.Outlined.HelpOutline, say(R.string.questions_answers), "open-questions", say(R.string.questions_about)) { onPage(QUESTIONS) }
            RuttilatRow(say(R.string.share_app), Modifier.testTag("share-app"), subtitle = AppSupport.HOME.removePrefix("https://").trimEnd('/'), leading = { IconSeat(Icons.Outlined.Share) }, onClick = {
                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, say(R.string.share_app_text, AppSupport.HOME)), say(R.string.share_app))) }
            }, trailing = { IconButton({ copyAndTell(context, say(R.string.ruttilat), AppSupport.HOME, say(R.string.link_copied)) }, Modifier.testTag("copy-app-link")) { Icon(Icons.Outlined.ContentCopy, say(R.string.copy_link), tint = Muted) } })
            Entry(Icons.Outlined.FavoriteBorder, say(R.string.support_development_ruttilat), "support-ruttilat") { support = true }
            Entry(SupportIcons.Discord, say(R.string.ruttilat_community_discord), "contact-discord", external = true) { visit(AppSupport.DISCORD, "Discord") }
            Entry(SupportIcons.Instagram, say(R.string.developers_account), "contact-instagram", "Instagram", external = true) { visit(AppSupport.INSTAGRAM, "Instagram") }
            Entry(Icons.Outlined.Language, say(R.string.official_website), "open-ruttilat-website", external = true) { visit(AppSupport.HOME, say(R.string.website)) }
            Entry(Icons.Outlined.Code, say(R.string.source_code), "open-ruttilat-github", "voraCore/Ruttilat", external = true) { visit(AppSupport.GITHUB, "GitHub") }
        }
        Group(say(R.string.privacy_use)) {
            val counting by NewsStore.from(context).state.collectAsState()
            ToggleRow(say(R.string.count_me), counting.counted, NewsStore.from(context)::setCounted, Modifier.testTag("count-me"), say(R.string.count_me_about), Icons.Outlined.Groups)
            Entry(Icons.Outlined.PrivacyTip, say(R.string.privacy_policy), "open-privacy-policy") { onPage(AppLegalDocument.PRIVACY.name) }
            Entry(Icons.Outlined.VerifiedUser, say(R.string.data_permissions), "open-data-and-permissions") { onPage(AppLegalDocument.DATA_AND_PERMISSIONS.name) }
            Entry(Icons.Outlined.Description, say(R.string.terms_use), "open-terms-of-use") { onPage(AppLegalDocument.TERMS.name) }
        }
    }
    if (about) RuttilatSheet({ about = false }, scrolls = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp).testTag("about-ruttilat-dialog"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AboutRuttilatIcon()
            Text(say(R.string.ruttilat), style = MaterialTheme.typography.headlineLarge)
            Text(say(R.string.version_android_6_0_later_developer, version, AppSupport.DEVELOPER), style = MaterialTheme.typography.bodySmall, color = Muted)
            Text(say(R.string.about_app), style = MaterialTheme.typography.bodyLarge)
            TextButton({ visit(AppSupport.DISCORD, say(R.string.ruttilat_community)) }, Modifier.heightIn(min = 48.dp).testTag("report-ruttilat-issue")) { Text(say(R.string.report_problem)) }
        }
    }
    if (widgets) RuttilatSheet({ widgets = false }, Modifier.testTag("home-widgets-sheet"), say(R.string.home_screen_widgets), scrolls = true) {
        fun pin(widget: Class<out android.appwidget.AppWidgetProvider>) { widgets = false; pinWidget(context, widget) }
        Column(Modifier.padding(bottom = 24.dp)) {
            Entry(Icons.Outlined.Headphones, say(R.string.player_widget), "pin-player", say(R.string.player_widget_about)) { pin(PlayerWidget::class.java) }
            Entry(Icons.Outlined.FormatQuote, say(R.string.advice), "pin-advice", say(R.string.advice_widget_about)) { pin(AdviceWidget::class.java) }
            Entry(Icons.Outlined.EventAvailable, say(R.string.widget_label), "pin-wird", say(R.string.widget_description)) { pin(WirdWidget::class.java) }
        }
    }
    if (narrating) RiwayahSheet(edition, onRiwayah) { narrating = false }
    if (backup) BackupSheet(vm) { backup = false }
    if (support) SupportDialog(onDismiss = { support = false }, onMessage = { vm.message = it })
    if (fonts) RuttilatSheet({ fonts = false }, title = say(R.string.studio_fonts)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(say(R.string.fonts_about), color = Muted)
            QuranFonts.options.forEach { option ->
                Column {
                    Text(option.label, style = MaterialTheme.typography.titleMedium)
                    QuranFonts.unavailableReason(option.id)?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodySmall) }
                }
            }
            TextButton({
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://api-docs.quran.com/docs/tutorials/fonts/font-rendering/".toUri())) }.onFailure { vm.message = say(R.string.page_about_fonts_could_not_opened) }
            }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.about_fonts_their_terms)) }
        }
    }
}

private val AppThemeMode.shortLabel get() = when (this) { AppThemeMode.SYSTEM -> say(R.string.automatic); AppThemeMode.LIGHT -> say(R.string.light); AppThemeMode.DARK -> say(R.string.dark) }

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    GroupLabel(title)
    RowGroup(content = content)
}

@Composable
private fun Entry(icon: ImageVector, title: String, tag: String, subtitle: String? = null, enabled: Boolean = true, external: Boolean = false, onClick: () -> Unit) =
    RuttilatRow(title, Modifier.testTag(tag), subtitle, leading = { IconSeat(icon) }, enabled = enabled, onClickLabel = if (external) say(R.string.opens_outside_app) else null, onClick = onClick,
        trailing = { if (external) Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp), tint = Muted) else ForwardMark() })
