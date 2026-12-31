package com.ruttilat.studio.ui.sources

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.HeroSurface
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.MetaChip
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.readersLabel
import com.ruttilat.studio.design.sourcesLabel
import com.ruttilat.studio.ui.listening.ListeningCatalogCheck
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningProvider
import com.ruttilat.studio.ui.listening.ListeningSourceStatus
import com.ruttilat.studio.ui.listening.ListeningViewModel
import com.ruttilat.studio.ui.listening.SourceOrderSheet
import com.ruttilat.studio.ui.listening.listeningProviders
import com.ruttilat.studio.ui.listening.rememberPublishedImage
import com.ruttilat.studio.ui.listening.text

private data class ContentOrigin(val title: String, val publisher: String, val detail: String, val url: String, val icon: ImageVector)

private val textOrigins get() = listOf(
    ContentOrigin(say(R.string.quran_text_translations), "Quran.com", say(R.string.uthmanic_reference_text_limits_juz_published), "https://quran.com/ar", Icons.AutoMirrored.Outlined.MenuBook),
    ContentOrigin(say(R.string.mushaf_pages_their_fonts), "Quran Foundation", say(R.string.fonts_madinah_mushaf_pages_coloured_tajwid), "https://quran.foundation", Icons.Outlined.AutoStories),
    ContentOrigin(say(R.string.warsh_azraq), "Quranpedia", say(R.string.warsh_azraq_detail), "https://quranpedia.net/book/27115", Icons.Outlined.AutoStories),
    ContentOrigin(say(R.string.warsh_madinah_script), "Quran.ws · CC BY 4.0", say(R.string.text_with_lines_marks_how_verses), "https://github.com/quran-ws/quran-text", Icons.AutoMirrored.Outlined.MenuBook),
    ContentOrigin(say(R.string.surah_name_fonts), "Tarteel · CC BY 4.0", say(R.string.surah_name_fonts_about), "https://qul.tarteel.ai/resources/font/surah-name-font-v2", Icons.Outlined.TextFields),
    ContentOrigin(say(R.string.al_muyassar), say(R.string.king_fahd_complex), say(R.string.shown_under_verse_mushaf_through_quran), "https://quran.com/ar/1:1/tafsirs/ar-tafsir-muyassar", Icons.AutoMirrored.Outlined.Notes),
)
private val timingOrigins get() = listOf(
    ContentOrigin("Qur'anic Universal Audio", "QUD Technologies", say(R.string.published_word_timing_certain_recordings_riwayat), "https://qud.dev", Icons.Outlined.Timer),
    ContentOrigin("Quran word timings", "Voltarostudio · CC BY 4.0", say(R.string.word_timing_editions_from_mp3quran), "https://huggingface.co/datasets/voltarostudio/quran-word-timings-mp3quran", Icons.Outlined.Timer),
    ContentOrigin("Quran letter timing V10", "enver · Apache 2.0", say(R.string.word_timing_editions_from_everyayah), "https://huggingface.co/datasets/enver/quran-letter-timing-v10-ctc-makhraj", Icons.Outlined.Timer),
)

/** Every publisher the app reads from, what it provides, and what its catalogue answered just now. */
@Composable
internal fun SourcesScreen(listening: ListeningViewModel, onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    fun visit(url: String) { failed = runCatching { uri.openUri(url) }.isFailure }
    LaunchedEffect(listening) { listening.loadFullCatalog() }
    val catalog = (listening.catalog as? ListeningLoad.Ready)?.value
    val readers = remember(catalog) { catalog?.readers.orEmpty().groupBy { it.sourceId } }
    BackHandler(onBack = onBack)
    var ordering by remember { mutableStateOf(false) }
    if (ordering) SourceOrderSheet(listening) { ordering = false }
    val providers = listening.sourceOrder.arrange(listening.listeningProviders) { it.id }.map { it to sourceStatus(it, listening, readers[it.id].orEmpty().isNotEmpty()) }
    val ready = providers.count { it.second !in unavailable }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).testTag("sources-screen")) {
        RuttilatTopBar(say(R.string.sources_content), onBack)
        LazyColumn(Modifier.fillMaxSize().testTag("listening-sources-list"), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("intro") {
                HeroSurface(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val checking = listening.catalogPendingSourceIds.isNotEmpty()
                        Text(if (checking) say(R.string.asking_recitation_sources_now) else if (ready == 0) say(R.string.no_source_answers_now) else say(R.string.available_now_recitation, sourcesLabel(ready)), style = MaterialTheme.typography.headlineSmall)
                        if (checking && ready > 0) Text(say(R.string.answered, numeral(ready), numeral(providers.size)), style = MaterialTheme.typography.titleSmall, color = palette.heroGold)
                        Text(say(R.string.sources_about), style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted)
                        if (listening.catalogPendingSourceIds.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.heroGold, trackColor = palette.onHero.copy(alpha = .16f))
                        else if (listening.catalogUnavailableSourceIds.isNotEmpty()) TextButton(listening::retryUnavailableSources, colors = ButtonDefaults.textButtonColors(contentColor = palette.onHero),
                            contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) { Text(say(R.string.check_failed_sources_again)) }
                    }
                }
            }
            if (failed) item("error") { Text(say(R.string.link_could_not_opened_make_sure), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            item("text-label") { GroupLabel(say(R.string.text_pages)) }
            items(textOrigins.size) { OriginRow(textOrigins[it], ::visit) }
            item("audio-label") { GroupLabel(say(R.string.recitations), action = say(R.string.arrange_sources)) { ordering = true } }
            itemsIndexed(providers, key = { _, entry -> entry.first.id }) { index, (provider, status) ->
                val count = readers[provider.id].orEmpty().filterNot { it.isArchive }.distinctBy { it.personKey }.size
                Row(Modifier.fillMaxWidth().arrive(index, "sources").heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).testTag("listening-source-${provider.id}"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SourceMark(provider)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(provider.name, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StatusChip(status)
                            if (count > 0) MetaChip(readersLabel(count), icon = Icons.Outlined.RecordVoiceOver, color = Muted, container = MaterialTheme.colorScheme.surfaceContainerHigh)
                        }
                    }
                    IconButton({ visit(provider.website) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, say(R.string.open_website, provider.name), tint = Muted) }
                }
            }
            item("timing-label") { GroupLabel(say(R.string.word_timing)); Text(say(R.string.timing_used_only_with_recording_published), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = Muted) }
            items(timingOrigins.size) { OriginRow(timingOrigins[it], ::visit) }
        }
    }
}

private val unavailable = setOf(ListeningSourceStatus.UNAVAILABLE, ListeningSourceStatus.REFUSED, ListeningSourceStatus.LOADING, ListeningSourceStatus.UNCHECKED, ListeningSourceStatus.EMPTY)

private fun sourceStatus(provider: ListeningProvider, listening: ListeningViewModel, hasReaders: Boolean): ListeningSourceStatus = when (listening.catalogChecks[provider.id]) {
    null -> if (provider.id in listening.catalogSourceIds) ListeningSourceStatus.UNCHECKED else ListeningSourceStatus.UNAVAILABLE
    ListeningCatalogCheck.LOADING -> ListeningSourceStatus.LOADING
    ListeningCatalogCheck.FAILED -> if (hasReaders) ListeningSourceStatus.CACHED else if (provider.id in listening.catalogRefusedIds) ListeningSourceStatus.REFUSED else ListeningSourceStatus.UNAVAILABLE
    ListeningCatalogCheck.READY -> if (!hasReaders) ListeningSourceStatus.EMPTY else if (provider.id in listening.catalogHeldIds) ListeningSourceStatus.CACHED else provider.status
}

@Composable
private fun StatusChip(status: ListeningSourceStatus) {
    val scheme = MaterialTheme.colorScheme
    when (status) {
        ListeningSourceStatus.AVAILABLE -> MetaChip(status.title, icon = Icons.Outlined.Check, color = scheme.onPrimaryContainer, container = scheme.primaryContainer)
        ListeningSourceStatus.AUDIO_ONLY, ListeningSourceStatus.VERSE_AUDIO, ListeningSourceStatus.SELECTED_RECORDINGS -> MetaChip(status.title, icon = Icons.Outlined.GraphicEq)
        else -> MetaChip(status.title, icon = if (status == ListeningSourceStatus.LOADING) Icons.Outlined.Sync else Icons.Outlined.CloudOff, color = Muted, container = scheme.surfaceContainerHigh)
    }
}

@Composable
private fun OriginRow(origin: ContentOrigin, onVisit: (String) -> Unit) = RuttilatRow(origin.title, subtitle = "${origin.publisher}\n${origin.detail}", leading = { IconSeat(origin.icon) },
    trailing = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(20.dp), tint = Muted) }, onClickLabel = say(R.string.open_page_source)) { onVisit(origin.url) }

@Composable
private fun SourceMark(provider: ListeningProvider) {
    val image = rememberPublishedImage(provider.logoUrl)
    Surface(Modifier.size(44.dp), MaterialTheme.shapes.small, if (image == null) MaterialTheme.colorScheme.secondaryContainer else Color.White, MaterialTheme.colorScheme.onSecondaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            if (image == null) Text(provider.initials, style = MaterialTheme.typography.labelMedium)
            else Image(image, null, Modifier.size(34.dp), contentScale = ContentScale.Fit)
        }
    }
}
