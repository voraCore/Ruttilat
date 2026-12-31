package com.ruttilat.studio.ui.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.foundIn
import com.ruttilat.studio.data.QuranTranslationResource
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import java.text.Collator
import java.util.Locale

/** The translations of one language. The publisher spells some languages in two ways, and a reader looks for one. */
internal class TranslationLanguage(val key: String, val name: String, val resources: List<QuranTranslationResource>)

internal fun translationLanguages(resources: List<QuranTranslationResource>): List<TranslationLanguage> {
    val spoken = InterfaceText.language
    val order = Collator.getInstance(spoken.locale)
    return resources.groupBy { translationLanguageKey(it.language) }.map { (key, own) -> TranslationLanguage(key, translationLanguageName(key), own) }
        // The reader's own language leads, and Arabic, which needs no translation, has none to lead with.
        .sortedWith { a, b -> compareValues(languageTags[b.key] == spoken.tag, languageTags[a.key] == spoken.tag).takeIf { it != 0 } ?: order.compare(a.name, b.name) }
}

/** Languages by their names in the interface, each opening in place onto its translators. Searching reads both at once. */
@Composable
internal fun LanguageTranslationPicker(resources: List<QuranTranslationResource>, selectedId: Int?, loading: Boolean,
    error: String?, onRetry: () -> Unit, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val languages = remember(resources) { translationLanguages(resources) }
    val chosen = remember(languages, selectedId) { languages.firstOrNull { group -> group.resources.any { it.id == selectedId } } }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val wanted = query.trim()
    RuttilatSheet(onDismiss, title = say(R.string.translation_language), stays = true) {
        Column(Modifier.imePadding().fillMaxHeight(.9f)) {
            if (resources.isNotEmpty()) SearchField(query, { query = it }, say(R.string.language_or_translator), Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp).testTag("translation-search"))
            when {
                loading -> WorkingLine(say(R.string.loading_list_translations), Modifier.testTag("translation-picker-loading"))
                resources.isEmpty() -> StateNotice(say(R.string.list_translations_did_not_arrive), detail = error ?: say(R.string.list_needs_connection_first_time), icon = Icons.Outlined.CloudOff,
                    action = say(R.string.try_again), onAction = onRetry)
            }
            if (wanted.isEmpty()) LazyColumn(Modifier.weight(1f).testTag("translation-language-list"), contentPadding = PaddingValues(bottom = 24.dp)) {
                chosen?.let { group -> item("chosen") { Translator(group.resources.first { it.id == selectedId }, group.name, true, onDismiss) } }
                items(languages, key = { it.key }) { group ->
                    val single = group.resources.singleOrNull()
                    if (single != null) RuttilatRow(group.name, Modifier.testTag("translation-language-${group.key}"), subtitle = translatorName(single), onClickLabel = say(R.string.choose_translation)) { onSelect(single.id) }
                    else Language(group, open == group.key, selectedId, { open = if (open == group.key) null else group.key }, onSelect)
                }
            } else {
                val found = remember(languages, wanted) { languages.flatMap { group -> group.resources.filter { matchesTranslation(it, group.name, wanted) }.map { it to group.name } } }
                if (found.isEmpty() && resources.isNotEmpty()) StateNotice(say(R.string.no_translation_with_name), detail = say(R.string.search_by_language_or_by_translators), icon = Icons.Outlined.SearchOff,
                    action = say(R.string.clear_search), onAction = { query = "" })
                LazyColumn(Modifier.weight(1f).testTag("translation-results"), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(found, key = { it.first.id }) { (resource, language) -> Translator(resource, language, resource.id == selectedId) { onSelect(resource.id) } }
                }
            }
        }
    }
}

@Composable
private fun Language(group: TranslationLanguage, open: Boolean, selectedId: Int?, onToggle: () -> Unit, onSelect: (Int) -> Unit) {
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "language")
    Column {
        RuttilatRow(group.name, Modifier.testTag("translation-language-${group.key}").semantics { stateDescription = if (open) say(R.string.language_open) else say(R.string.language_collapsed) },
            subtitle = sayCount(R.plurals.translations_count, group.resources.size),
            trailing = { Icon(Icons.Outlined.ExpandMore, null, Modifier.graphicsLayer { rotationZ = turn }, tint = Muted) }, onClick = onToggle)
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 12.dp)) { group.resources.forEach { resource -> Translator(resource, null, resource.id == selectedId) { onSelect(resource.id) } } }
        }
    }
}

@Composable
private fun Translator(resource: QuranTranslationResource, language: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 56.dp).testTag("translation-resource-${resource.id}")
        .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, null)
        Column(Modifier.weight(1f)) {
            Text(translatorName(resource), style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
            if (language != null) Text(language, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

internal fun matchesTranslation(resource: QuranTranslationResource, language: String, query: String): Boolean =
    listOf(language, resource.language, resource.name).any { foundIn(it, query) }

/** «Russian Translation ( Elmir Kuliev )» names the language twice; the translator is what tells it from the others. */
private val translatorInside = Regex("""^.*\btranslation *\( *(.+?) *\)$""", RegexOption.IGNORE_CASE)
internal fun translatorName(resource: QuranTranslationResource): String = if (resource.name.equals("Transliteration", true)) say(R.string.arabic_sounds_latin_letters)
    else translatorInside.find(resource.name)?.groupValues?.get(1) ?: resource.name

/** «divehi, dhivehi, maldivian» and «divehi» are one language, as are «Dutch» and «dutch». */
private fun translationLanguageKey(language: String): String = language.substringBefore(',').trim().lowercase(Locale.ROOT)

internal fun translationLanguageName(language: String): String = translationLanguageKey(language).let { key ->
    val spoken = InterfaceText.language
    val name = if (spoken == AppLanguage.ARABIC) arabicLanguageNames[key]
        else languageTags[key]?.let { tag -> Locale.forLanguageTag(tag).getDisplayLanguage(spoken.locale).takeIf { it.isNotBlank() && it != tag }?.replaceFirstChar { it.titlecase(spoken.locale) } }
    name ?: key.replaceFirstChar { it.titlecase(Locale.ROOT) }
}

private val arabicLanguageNames = mapOf(
    "albanian" to "الألبانية", "amazigh" to "الأمازيغية", "amharic" to "الأمهرية", "arabic" to "العربية", "assamese" to "الأسامية", "azeri" to "الأذرية",
    "bambara" to "البامبارا", "bengali" to "البنغالية", "bosnian" to "البوسنية", "bulgarian" to "البلغارية", "central khmer" to "الخميرية", "chechen" to "الشيشانية",
    "chinese" to "الصينية", "czech" to "التشيكية", "danish" to "الدنماركية", "dari" to "الدرية", "divehi" to "المالديفية", "dutch" to "الهولندية",
    "english" to "الإنجليزية", "finnish" to "الفنلندية", "french" to "الفرنسية", "ganda" to "اللوغندية", "german" to "الألمانية", "greek" to "اليونانية",
    "gujarati" to "الغوجاراتية", "hausa" to "الهوسا", "hebrew" to "العبرية", "hindi" to "الهندية", "hungarian" to "المجرية", "indonesian" to "الإندونيسية",
    "italian" to "الإيطالية", "japanese" to "اليابانية", "kannada" to "الكنادية", "kazakh" to "الكازاخية", "kinyarwanda" to "الكينيارواندية", "korean" to "الكورية",
    "kurdish" to "الكردية", "kyrgyz" to "القيرغيزية", "macedonian" to "المقدونية", "malay" to "الملايوية", "malayalam" to "المالايالامية", "maranao" to "المارانو",
    "marathi" to "الماراثية", "nepali" to "النيبالية", "norwegian" to "النرويجية", "oromo" to "الأورومية", "pashto" to "البشتوية", "persian" to "الفارسية",
    "polish" to "البولندية", "portuguese" to "البرتغالية", "punjabi" to "البنجابية", "romanian" to "الرومانية", "russian" to "الروسية", "serbian" to "الصربية",
    "sindhi" to "السندية", "sinhala" to "السنهالية", "somali" to "الصومالية", "spanish" to "الإسبانية", "swahili" to "السواحيلية", "swedish" to "السويدية",
    "tagalog" to "التاغالوغية", "tajik" to "الطاجيكية", "tamil" to "التاميلية", "tatar" to "التترية", "telugu" to "التيلوغوية", "thai" to "التايلاندية",
    "turkish" to "التركية", "uighur" to "الأويغورية", "ukrainian" to "الأوكرانية", "urdu" to "الأردية", "uzbek" to "الأوزبكية", "vietnamese" to "الفيتنامية",
    "yau" to "الياو", "yoruba" to "اليوروبا", "zulu" to "الزولو",
)

/** What the publisher calls a language, by its code. The system names it in the language of the interface. */
private val languageTags = mapOf(
    "albanian" to "sq", "amazigh" to "ber", "amharic" to "am", "arabic" to "ar", "assamese" to "as", "azeri" to "az", "bambara" to "bm", "bengali" to "bn", "bosnian" to "bs",
    "bulgarian" to "bg", "central khmer" to "km", "chechen" to "ce", "chinese" to "zh", "czech" to "cs", "danish" to "da", "divehi" to "dv", "dutch" to "nl", "english" to "en",
    "finnish" to "fi", "french" to "fr", "ganda" to "lg", "german" to "de", "greek" to "el", "gujarati" to "gu", "hausa" to "ha", "hebrew" to "he", "hindi" to "hi",
    "hungarian" to "hu", "indonesian" to "id", "italian" to "it", "japanese" to "ja", "kannada" to "kn", "kazakh" to "kk", "kinyarwanda" to "rw", "korean" to "ko", "kurdish" to "ku",
    "kyrgyz" to "ky", "macedonian" to "mk", "malay" to "ms", "malayalam" to "ml", "marathi" to "mr", "nepali" to "ne", "norwegian" to "no", "oromo" to "om", "pashto" to "ps",
    "persian" to "fa", "polish" to "pl", "portuguese" to "pt", "punjabi" to "pa", "romanian" to "ro", "russian" to "ru", "serbian" to "sr", "sindhi" to "sd", "sinhala" to "si",
    "somali" to "so", "spanish" to "es", "swahili" to "sw", "swedish" to "sv", "tagalog" to "tl", "tajik" to "tg", "tamil" to "ta", "tatar" to "tt", "telugu" to "te",
    "thai" to "th", "turkish" to "tr", "uighur" to "ug", "ukrainian" to "uk", "urdu" to "ur", "uzbek" to "uz", "vietnamese" to "vi", "yoruba" to "yo", "zulu" to "zu",
)
