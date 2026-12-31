package com.ruttilat.studio.data

import com.ruttilat.studio.update.Updates
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import com.ruttilat.studio.R

/** [points] are short facts that read better one under another than as a paragraph. */
class LegalSection(val title: String, val paragraphs: List<String>, val points: List<String>)
class LegalText(val title: String, val updated: String, val summary: List<String>, val sections: List<LegalSection>)

/** Each document is one plain file for each language. The website is built from the same files, so the two always say the same thing. */
enum class AppLegalDocument(@StringRes private val titleId: Int, val tag: String, @RawRes private val file: Int) {
    PRIVACY(R.string.privacy_policy, "privacy-policy", R.raw.legal_privacy),
    TERMS(R.string.terms_use, "terms-of-use", R.raw.legal_terms),
    DATA_AND_PERMISSIONS(R.string.data_permissions, "data-and-permissions", R.raw.legal_data);

    val title: String get() = say(titleId)
    fun text(): LegalText = parseLegalText(InterfaceText.resources().openRawResource(file).bufferedReader().readText())
}

/** `# title`, `@ date`, `## section`, `- point`, and anything else is a paragraph. Points before the first section are the summary. */
/** A line that opens with «~» is about the app updating itself, and is read only where it does. */
internal fun parseLegalText(source: String, updates: Boolean = Updates.PRESENT): LegalText {
    class Part(val title: String) { val paragraphs = mutableListOf<String>(); val points = mutableListOf<String>() }
    var title = ""
    var updated = ""
    val parts = mutableListOf(Part(""))
    source.lineSequence().map(String::trim).filter(String::isNotEmpty).forEach { line ->
        when {
            line.startsWith("## ") -> parts += Part(line.drop(3))
            line.startsWith("# ") -> title = line.drop(2)
            line.startsWith("@ ") -> updated = line.drop(2)
            line.startsWith("- ") -> parts.last().points += line.drop(2)
            line.startsWith("~ ") -> if (updates) parts.last().points += line.drop(2)
            else -> parts.last().paragraphs += line
        }
    }
    return LegalText(title, updated, parts.first().points, parts.drop(1).map { LegalSection(it.title, it.paragraphs, it.points) })
}
