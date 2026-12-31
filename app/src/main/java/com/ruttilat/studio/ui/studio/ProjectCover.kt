package com.ruttilat.studio.ui.studio

import com.ruttilat.studio.design.whole
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.publisherTokens
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.styleForAyah
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.data.numeral
import kotlinx.coroutines.CancellationException

/** The verse text a cover shows. It is absent until the index is ready, and a cover without it still opens its project. */
internal val LocalQuranText = staticCompositionLocalOf<QuranRepository?> { null }

/** The first picture of the film: its own background and letters, not a coloured card. The verse stands clear of the name written below. */
@Composable
internal fun ProjectCover(project: StudioProject, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val text = LocalQuranText.current
    val frame by produceState<StudioFrame?>(null, text, project.surahId, project.startAyah, project.maxWordsPerFrame) {
        value = if (text == null) null else try {
            val narrated = text.of(project.riwayah)
            narrated.ensureChapter(project.surahId)
            val words = narrated.verse(project.surahId, project.startAyah).publisherTokens()
            val shown = words.take(project.maxWordsPerFrame.coerceIn(2, 5))
            StudioFrame("cover", shown.mapIndexed { index, word -> TimedWord(project.surahId, project.startAyah, index + 1, word, index * 500L, index * 500L + 500, index == words.lastIndex) }, 0, shown.size * 500L)
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    }
    // The opening verse in its own letters, on one line a little above the middle, clear of the name below it.
    val style = project.styleForAyah(project.startAyah)
    val still = project.copy(fontId = style.fontId, fontSize = style.fontSize, textColor = style.textColor, verseStyles = emptyMap(), maxLines = 1,
        textX = 0f, textY = if (project.portrait) -.08f else -.12f, textScale = 1f, textEffects = project.textEffects.copy(wordStyle = "none", entrance = "none"), verseEffects = emptyMap<Int, TextEffects>(),
        metadataDisplay = project.metadataDisplay.copy(showSurah = false, showAyah = false, showReciter = false, showPage = false, showJuz = false, showHizb = false, showRub = false, showRuku = false, showManzil = false))
    val picture = rememberBackgroundPicture(project)
    Plate(modifier.testTag("project-cover-${project.id}"), onClick, onClickLabel = say(R.string.open_project), padding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize().background(Color(project.background.toInt())).clipToBounds()) {
            LivingScene(still, frame, "", picture, Modifier.align(Alignment.Center).let { if (project.portrait) it.fillMaxWidth().aspectRatio(project.shape.ratio, matchHeightConstraintsFirst = false) else it.fillMaxSize() }, playing = false)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .28f), .3f to Color.Transparent, .48f to Color.Transparent, .72f to Color.Black.copy(alpha = .62f), 1f to Color.Black.copy(alpha = .86f))))
            Icon(project.shape.icon, project.shape.label,
                Modifier.padding(12.dp).size(18.dp), tint = Color.White.copy(alpha = .85f))
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                Text(project.title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleSmall.whole())
                Text("${MushafStructure.surahName(project.surahId)} ${numeral(project.startAyah)}–${numeral(project.endAyah)}", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = .8f), maxLines = 1)
            }
        }
    }
}
