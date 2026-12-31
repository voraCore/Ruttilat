package com.ruttilat.studio.data

import androidx.annotation.StringRes
import com.ruttilat.studio.R

enum class DefaultSetting(val storageKey: String, @StringRes private val labelId: Int) {
    RECITER("reciterId", R.string.reciter), BASMALAH("includeBasmalah", R.string.opening_basmalah),
    TRANSLATION_RESOURCE("translationResourceId", R.string.translation_source),
    TRANSLATION_ENABLED("translationEnabled", R.string.show_translation), TRANSLATION_MODE("translationMode", R.string.translation_style),
    FONT("fontId", R.string.font), FONT_SIZE("fontSize", R.string.text_size), WORD_LIMIT("wordLimitEnabled", R.string.word_limit),
    MAX_WORDS("maxWordsPerFrame", R.string.words_each_frame), MAX_LINES("maxLines", R.string.lines_frame),
    VERSE_NUMBER("verseNumberStyle", R.string.shape_verse_number),
    PREVIEW_RESOLUTION("previewResolution", R.string.preview_quality),
    EXPORT_RESOLUTION("exportResolution", R.string.export_quality), EXPORT_FRAME_RATE("exportFrameRate", R.string.export_frame_rate),
    LEAD_IN("leadInMs", R.string.before_recitation), TAIL_OUT("tailOutMs", R.string.after_recitation);

    val label: String get() = say(labelId)

    companion object {
        fun fromStorage(key: String): DefaultSetting? = entries.firstOrNull { it.storageKey == key }
    }
}
