package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.LabelFonts
import com.ruttilat.studio.data.LetterShape
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.lettered
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.ownWords
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.shapeOf
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionField
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.ui.RuttilatViewModel

internal const val ALL_TEXT = "all"

/** Everything that is written in the scene, a person's own words among it. */
internal fun StudioProject.texts(): List<String> = writtenParts() - SceneParts.DIVIDER + ownWords
internal fun StudioProject.textName(part: String): String = mediaLayers.firstOrNull { SceneParts.words(it.id) == part }?.name ?: scenePartName(part)

/** The texts that are changed: everything that is written, or the one that was chosen. The choice stays from one tool to the next. */
internal fun RuttilatViewModel.chosenTexts(p: StudioProject): List<String> = p.texts().let { all -> if (chosenText in all) listOf(chosenText) else all }

@Composable
internal fun WhichText(vm: RuttilatViewModel, p: StudioProject, tag: String) {
    val written = p.texts()
    if (written.size > 1) OptionField(listOf(ALL_TEXT to say(R.string.all_that_is_written)) + written.map { it to p.textName(it) }, vm.chosenText.takeIf { it in written } ?: ALL_TEXT, tag) { vm.chosenText = it }
}

/** The look of the letters of each text: its font, how thick, wide and leaning they are, and the signs around them. */
@Composable
internal fun LettersTool(vm: RuttilatViewModel, p: StudioProject) {
    WhichText(vm, p, "letters-part")
    val parts = vm.chosenTexts(p)
    val shape = p.shapeOf(parts.first())
    val done = vm::commitLiveEdit
    fun change(live: Boolean = false, of: List<String> = parts, change: (LetterShape) -> LetterShape) = vm.edit(live) { it.lettered(of, change) }
    val beside = parts - SceneParts.VERSE
    if (beside.isNotEmpty()) LabelFontShelf(p, beside) { font -> change(of = beside) { it.copy(font = font) } }
    LiveSlider(say(R.string.thickness), shape.weight * 100, 0f..100f, say(R.string.percent_sign), "letters-weight", 5f, onDone = done) { value -> change(true) { it.copy(weight = value / 100) } }
    LiveSlider(say(R.string.width_of_letters), shape.width * 100, 60f..180f, say(R.string.percent_sign), "letters-width", 5f, onDone = done) { value -> change(true) { it.copy(width = value / 100) } }
    LiveSlider(say(R.string.slant), shape.slant * 100, -40f..40f, say(R.string.percent_sign), "letters-slant", 5f, onDone = done) { value -> change(true) { it.copy(slant = value / 100) } }
    // Signs around everything at once would be around every number too, so all together stands for the verse here.
    val bracketed = if (parts.size > 1 && SceneParts.VERSE in parts) SceneParts.VERSE else parts.first()
    Text(say(if (bracketed == SceneParts.VERSE) R.string.brackets_around_verse else R.string.brackets_around), style = MaterialTheme.typography.titleSmall)
    BracketShelf(p.shapeOf(bracketed).brackets) { sign -> change(of = listOf(bracketed)) { it.copy(brackets = sign) } }
    Text(say(R.string.letters_note), style = MaterialTheme.typography.bodySmall, color = Muted)
    AsTheyWere(p, parts, vm)
}

/** The room between words and lines, how strongly the text is seen, and how far it is turned. */
@Composable
internal fun SpacingTool(vm: RuttilatViewModel, p: StudioProject) {
    WhichText(vm, p, "spacing-part")
    val parts = vm.chosenTexts(p)
    val shape = p.shapeOf(parts.first())
    val done = vm::commitLiveEdit
    fun change(change: (LetterShape) -> LetterShape) = vm.edit(true) { it.lettered(parts, change) }
    LiveSlider(say(R.string.between_words), shape.words * 100, 0f..150f, say(R.string.percent_sign), "letters-words", 5f, onDone = done) { value -> change { it.copy(words = value / 100) } }
    LiveSlider(say(R.string.between_lines), shape.lines * 100, 80f..180f, say(R.string.percent_sign), "letters-lines", 5f, onDone = done) { value -> change { it.copy(lines = value / 100) } }
    LiveSlider(say(R.string.opacity_of_text), shape.strength * 100, 10f..100f, say(R.string.percent_sign), "letters-strength", 5f, onDone = done) { value -> change { it.copy(strength = value / 100) } }
    LiveSlider(say(R.string.turning), shape.turn, -90f..90f, "°", "letters-turn", onDone = done) { value -> change { it.copy(turn = value) } }
    AsTheyWere(p, parts, vm)
}

@Composable
private fun AsTheyWere(p: StudioProject, parts: List<String>, vm: RuttilatViewModel) {
    if (parts.any { p.shapeOf(it) != LetterShape() }) TextButton({ vm.edit { it.lettered(parts) { LetterShape() } } }, Modifier.heightIn(min = 48.dp).testTag("letters-reset")) { Text(say(R.string.letters_as_they_were)) }
}

/** The fonts for names and details, each one writing what is changed. */
@Composable
internal fun LabelFontShelf(p: StudioProject, parts: List<String>, onSelect: (String) -> Unit) {
    val chosen = parts.map { p.shapeOf(it).font }.distinct().singleOrNull()
    val sample = p.mediaLayers.firstOrNull { SceneParts.words(it.id) == parts.first() }?.words?.text?.lineSequence()?.first()?.take(18) ?: say(R.string.surah_named, MushafStructure.surahName(p.surahId))
    val fonts = LabelFonts.writing(sample)
    if (fonts.size < 2) return
    Text(say(R.string.font), style = MaterialTheme.typography.titleSmall)
    LazyRow(Modifier.fillMaxWidth().selectableGroup().testTag("label-fonts"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(fonts, key = { it.id }) { font ->
            SampleCard(font.label, font.id == chosen, "label-font-${font.id.ifEmpty { "app" }}", { onSelect(font.id) }) { Text(sample, fontFamily = remember(font.id) { FontFamily(Font(font.resource)) }, fontSize = if (font.id == "thuluth") 28.sp else 21.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, color = Ink) }
        }
    }
}

@Composable
private fun BracketShelf(selected: String, onSelect: (String) -> Unit) {
    val signs = listOf(LetterShape.NONE to R.string.brackets_none, "ornate" to R.string.brackets_ornate, "naskh" to R.string.brackets_naskh, "light" to R.string.brackets_light, "round" to R.string.brackets_round, "quotes" to R.string.brackets_quotes)
    LazyRow(Modifier.fillMaxWidth().selectableGroup().testTag("brackets"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(signs, key = { it.first }) { (id, name) ->
            val font = when (id) { "ornate" -> R.font.amiri_quran; "naskh" -> R.font.quran; "light" -> R.font.scheherazade_new; else -> R.font.arabic }
            SampleCard(say(name), id == selected, "brackets-$id", { onSelect(id) }) {
                Text(when (id) { LetterShape.NONE -> "—"; "round" -> "( )"; "quotes" -> "« »"; else -> "\uFD3F \uFD3E" }, fontFamily = remember(id) { FontFamily(Font(font)) }, fontSize = if (id == "ornate") 19.sp else 22.sp, maxLines = 1, color = Ink,
                    // The first sign is the one on the right, whatever the direction of the interface is.
                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Rtl))
            }
        }
    }
}

@Composable
internal fun SampleCard(name: String, chosen: Boolean, tag: String, onSelect: () -> Unit, sample: @Composable () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.small).background(if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(role = Role.RadioButton, onClick = onSelect).testTag(tag).semantics { this.selected = chosen }.widthIn(min = 92.dp, max = 240.dp).height(92.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // The fonts stand differently in their lines, and the cards are of one height all the same.
        Box(Modifier.weight(1f).wrapContentHeight(unbounded = true), Alignment.Center) { sample() }
        Text(name, style = MaterialTheme.typography.labelMedium, color = if (chosen) Accent else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
