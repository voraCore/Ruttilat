package com.ruttilat.studio.ui.television

import com.ruttilat.studio.data.FrameShape
import com.ruttilat.studio.data.SceneParts
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.IconButton
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.ui.studio.scenePartName
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TelevisionBackground
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.studio.Backdrop
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.studio.CardGrid
import com.ruttilat.studio.ui.studio.ColorChoice
import com.ruttilat.studio.ui.studio.EffectGrid
import com.ruttilat.studio.ui.studio.EffectStrip
import com.ruttilat.studio.ui.studio.PanelCard
import com.ruttilat.studio.ui.studio.PinRows
import com.ruttilat.studio.ui.studio.WrittenRow
import com.ruttilat.studio.ui.studio.sampleWords
import com.ruttilat.studio.ui.studio.wordStyleAbout
import com.ruttilat.studio.ui.studio.wordStyleNames
import com.ruttilat.studio.data.televisionLook
import com.ruttilat.studio.design.PageTabs
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import com.ruttilat.studio.ui.studio.LivingScene
import com.ruttilat.studio.ui.studio.SceneCard
import com.ruttilat.studio.ui.studio.rememberBackgroundPicture
import com.ruttilat.studio.ui.studio.sceneColors

/** An empty stage, for showing a background where no verse is. */
internal fun TelevisionBackground.stage(portrait: Boolean = false): StudioProject =
    behind(StudioProject(title = "", surahId = 1, startAyah = 1, endAyah = 1, shape = FrameShape.of(portrait), textLayerVisible = false))

private val TelevisionBackground.plain: Boolean get() = !own && scene == "none"
private val TelevisionBackground.black: Boolean get() = plain && color == TelevisionBackground.BLACK

internal val TelevisionBackground.label: String get() = when {
    own -> say(R.string.from_your_device)
    black -> say(R.string.black)
    plain -> sceneColors.firstOrNull { it.first == color }?.second ?: say(R.string.one_colour)
    else -> Backdrop.entries.firstOrNull { it.id == scene }?.label.orEmpty()
}

/**
 * How the television looks: what stands behind the verses, how the recited word stands out, and what is written with them. With [onClose] it lies
 * over the screen itself, where little of the height is free and the verse has to stay in view.
 */
@Composable
internal fun TelevisionLook(vm: RuttilatViewModel, onClose: (() -> Unit)? = null) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val strip = onClose != null
    val tabs: @Composable (Modifier) -> Unit = { modifier ->
        PageTabs(listOf(say(R.string.background), say(R.string.words_tab), say(R.string.details)), page, { page = it }, modifier, listOf("television-look-background", "television-look-words", "television-look-details"))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth > 620.dp
        Column(if (strip) Modifier else Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onClose != null) Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Text(say(R.string.television_look), if (wide) Modifier else Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (wide) Box(Modifier.weight(1f)) { tabs(Modifier.widthIn(max = 460.dp)) }
                IconButton(onClose, Modifier.testTag("television-backgrounds-close")) { Icon(Icons.Outlined.Close, say(R.string.close)) }
            }
            if (!strip || !wide) tabs(Modifier.widthIn(max = 560.dp).padding(horizontal = 16.dp).padding(bottom = 4.dp))
            when (page) {
                0 -> {
                    TelevisionBackgrounds(vm, strip)
                    if (!strip) Text(say(R.string.television_background_about), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                1 -> TelevisionWords(vm, strip)
                else -> TelevisionDetails(vm, strip, brief = strip && wide)
            }
        }
    }
}

/** The ways the recited word stands out, at work over the background of the television. */
@Composable
private fun TelevisionWords(vm: RuttilatViewModel, strip: Boolean) {
    val stage = remember(vm.televisionBackground, vm.defaultSettings, vm.televisionLabels) { televisionLook(vm.defaultSettings, vm.televisionBackground, 112, false, labels = vm.televisionLabels) }
    val chosen = stage.textEffects.wordStyle
    val picture = rememberBackgroundPicture(stage)
    fun choose(style: String) = vm.chooseTelevisionLabels(vm.televisionLabels.copy(words = style))
    if (strip) EffectStrip(stage, sampleWords, wordStyleNames, chosen, "television-word", false, picture, { stage.textEffects.copy(wordStyle = it, entrance = "none", fadeInMs = 0, fadeOutMs = 0) }, { choose(it) })
    else Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EffectGrid(stage, sampleWords, wordStyleNames, chosen, "television-word", false, picture, effects = { stage.textEffects.copy(wordStyle = it, entrance = "none", fadeInMs = 0, fadeOutMs = 0) }, onSelect = { choose(it) })
        Text(wordStyleAbout(chosen), style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

/** The name of the reciter, and what stands still while the verses come and go, each by itself. */
@Composable
private fun TelevisionDetails(vm: RuttilatViewModel, strip: Boolean, brief: Boolean) {
    val labels = vm.televisionLabels
    val parts = listOfNotNull(SceneParts.VERSE, SceneParts.DIVIDER, SceneParts.TRANSLATION.takeIf { vm.defaultSettings.translationEnabled }, SceneParts.SURAH, SceneParts.AYAH, SceneParts.RECITER.takeIf { labels.reciter })
    fun pin(which: List<String>, on: Boolean) = vm.chooseTelevisionLabels(labels.copy(pinned = if (on) labels.pinned + which else labels.pinned - which.toSet()))
    if (brief) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            FilterWord(say(R.string.reciters_name), labels.reciter, { vm.chooseTelevisionLabels(labels.copy(reciter = !labels.reciter)) }, Modifier.testTag("television-reciter-name"), if (labels.reciter) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff)
            Text(say(R.string.pinned_on_screen), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge, color = Muted)
            parts.forEach { part -> FilterWord(scenePartName(part), part in labels.pinned, { pin(listOf(part), part !in labels.pinned) }, Modifier.testTag("television-pin-$part"), if (part in labels.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin) }
        }
        return
    }
    Column(Modifier.fillMaxWidth().then(if (strip) Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PanelCard { WrittenRow(say(R.string.show_reciters_name), say(R.string.name_under_the_verse), labels.reciter, "television-reciter-name", { vm.chooseTelevisionLabels(labels.copy(reciter = it)) }, false, "", null) }
        Text(say(R.string.pinned_on_screen), style = MaterialTheme.typography.titleSmall)
        Text(say(R.string.television_pin_note), style = MaterialTheme.typography.bodySmall, color = Muted)
        PanelCard { PinRows(parts, labels.pinned, "television-pin", { which, on -> pin(which, on) }) }
    }
}

/** Every background of the television. One touch changes it, on the screen as well while the recitation goes on. [strip] keeps them in one row. */
@Composable
private fun TelevisionBackgrounds(vm: RuttilatViewModel, strip: Boolean) {
    val context = LocalContext.current
    val chosen = vm.televisionBackground
    var colours by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val video = context.contentResolver.getType(uri)?.startsWith("video/") == true
            vm.chooseTelevisionBackground(chosen.copy(picture = uri.toString().takeIf { !video }, video = uri.toString().takeIf { video }))
        }
    }
    val choices = remember { listOf("own", "black", "colour") + Backdrop.entries.map { it.id } }
    val card: @Composable (String, Dp) -> Unit = { choice, width ->
        when (choice) {
            "own" -> SceneCard(say(R.string.from_your_device), chosen.own, FrameShape.LANDSCAPE, "television-background-own", { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, width) {
                val picture = rememberBackgroundPicture(remember(chosen) { chosen.stage() })
                if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Sign(Icons.Outlined.PermMedia, Color.Transparent)
            }
            "black" -> SceneCard(say(R.string.black), chosen.black, FrameShape.LANDSCAPE, "television-background-black", { vm.chooseTelevisionBackground(TelevisionBackground("none")) }, width) { Sign(null, Color.Black) }
            "colour" -> SceneCard(say(R.string.one_colour), chosen.plain && !chosen.black, FrameShape.LANDSCAPE, "television-background-colour", { colours = true }, width) {
                Sign(Icons.Outlined.Palette, if (chosen.plain && !chosen.black) Color(chosen.color.toInt()) else Color.Transparent)
            }
            else -> SceneCard(Backdrop.entries.first { it.id == choice }.label, !chosen.own && chosen.scene == choice, FrameShape.LANDSCAPE, "television-background-$choice", { vm.chooseTelevisionBackground(TelevisionBackground(choice)) }, width) {
                LivingScene(remember(choice) { TelevisionBackground(choice).stage() }, null, "", null, Modifier.fillMaxSize(), playing = false)
            }
        }
    }
    if (strip) {
        val at = when { chosen.own -> 0; chosen.black -> 1; chosen.plain -> 2; else -> choices.indexOf(chosen.scene) }
        LazyRow(Modifier.testTag("television-backgrounds"), rememberLazyListState((at - 2).coerceAtLeast(0)), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(choices, key = { it }) { card(it, 116.dp) }
        }
    } else CardGrid(choices, Modifier.padding(horizontal = 16.dp).testTag("television-backgrounds")) { choice, width -> card(choice, width) }
    if (colours) RuttilatSheet({ colours = false }, title = say(R.string.background_colour)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // The bright green is for removing a background from a film; nobody reads over it.
            ColorChoice(chosen.takeIf { it.plain }?.label ?: say(R.string.one_colour), if (chosen.plain) chosen.color else TelevisionBackground.BLACK, "television-color", remember { sceneColors.filter { it.first != 0xFF00B140L } + (0xFFF1E6CEL to say(R.string.parchment)) }) { color ->
                vm.chooseTelevisionBackground(TelevisionBackground("none", color = color))
            }
        }
    }
}

@Composable
private fun Sign(icon: ImageVector?, fill: Color) = Box(Modifier.fillMaxSize().background(fill), contentAlignment = Alignment.Center) {
    if (icon != null) Icon(icon, null, Modifier.size(26.dp), tint = if (fill == Color.Transparent) Muted else if (fill.luminance() > .5f) Color.Black else Color.White)
}
