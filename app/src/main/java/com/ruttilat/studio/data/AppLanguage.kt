package com.ruttilat.studio.data

import android.annotation.SuppressLint
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.ArrayRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/** The languages the whole interface is written in. Each is named in itself, so whoever reads it knows it. */
enum class AppLanguage(val tag: String, val ownName: String) {
    ARABIC("ar", "العربية"), ENGLISH("en", "English"), FRENCH("fr", "Français"), SPANISH("es", "Español"), RUSSIAN("ru", "Русский");

    val locale: Locale get() = Locale.forLanguageTag(tag)
    val rightToLeft: Boolean get() = this == ARABIC

    companion object {
        fun from(tag: String?): AppLanguage? = entries.firstOrNull { it.tag == tag?.substringBefore('-') }
    }
}

/**
 * The words of the interface, in the language its reader chose. Screens, notifications, the widget and the messages of the data layer
 * all read them here, so no two of them can speak different languages.
 */
object InterfaceText {
    private const val STORE = "ruttilat.language"
    private const val KEY = "language"
    private const val KEY_SEEN = "system"
    private const val KEY_ANSWERED = "answered"
    private var spoken: Resources? = null

    var language: AppLanguage = AppLanguage.ARABIC
        private set

    /** Whether the first question of the app has been answered. */
    fun answered(context: Context): Boolean = store(context).getBoolean(KEY_ANSWERED, false)

    /** Keeps the language on show as the reader's own. */
    fun answer(context: Context) {
        store(context).edit().putBoolean(KEY_ANSWERED, true).apply()
        choose(context, language)
    }

    /** Null while the language still follows the phone. */
    fun chosen(context: Context): AppLanguage? = AppLanguage.from(store(context).getString(KEY, null))

    fun open(context: Context) {
        val store = store(context)
        // Android 13 lets a reader set the language of one app in the system settings too. Whichever was changed last is kept.
        if (Build.VERSION.SDK_INT >= 33) system(context)?.let { wanted ->
            if (wanted.tag != store.getString(KEY_SEEN, null)) store.edit().putString(KEY_SEEN, wanted.tag).putString(KEY, wanted.tag).apply()
        }
        language = chosen(context) ?: ofDevice()
        spoken = wrap(context.applicationContext).resources
    }

    /** Returns whether the activity still has to be opened again for its own texts. */
    @SuppressLint("ApplySharedPref")
    fun choose(context: Context, wanted: AppLanguage): Boolean {
        val same = wanted == language
        store(context).edit().putString(KEY, wanted.tag).putString(KEY_SEEN, wanted.tag).commit()
        language = wanted
        spoken = wrap(context.applicationContext).resources
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(LocaleManager::class.java)
            // The system opens the activity again by itself when this differs from what it was showing.
            if (manager != null && manager.applicationLocales != LocaleList(wanted.locale)) { manager.applicationLocales = LocaleList(wanted.locale); return false }
        }
        return !same
    }

    fun wrap(base: Context): Context = base.createConfigurationContext(override(base))

    /** The language alone. Whatever else is written here would stay as it is now, even after the phone is turned or its letters are enlarged. */
    fun override(base: Context): Configuration = Configuration().apply {
        val wanted = chosen(base) ?: ofDevice()
        fontScale = 0f
        setLocale(wanted.locale)
        setLayoutDirection(wanted.locale)
    }

    internal fun resources(): Resources = checkNotNull(spoken) { "InterfaceText is opened with the application" }

    private fun store(context: Context) = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    @androidx.annotation.RequiresApi(33)
    private fun system(context: Context): AppLanguage? = context.getSystemService(LocaleManager::class.java)?.applicationLocales
        ?.let { if (it.isEmpty) null else AppLanguage.from(it[0].toLanguageTag()) }

    /** Before the first answer: the first language of the phone that the app also speaks, and Arabic where there is none. */
    private fun ofDevice(): AppLanguage {
        val configuration = Resources.getSystem().configuration
        val tags = if (Build.VERSION.SDK_INT >= 24) (0 until configuration.locales.size()).map { configuration.locales[it].toLanguageTag() }
            else @Suppress("DEPRECATION") listOf(configuration.locale.toLanguageTag())
        return tags.firstNotNullOfOrNull(AppLanguage::from) ?: AppLanguage.ARABIC
    }
}

/** A text of the interface. */
fun say(@StringRes id: Int, vararg values: Any?): String = InterfaceWords.text(id, values)

/** A counted phrase. Its number is written inside it in the digits of the language, and each language bends the words in its own way. */
fun sayCount(@PluralsRes id: Int, count: Int, vararg values: Any?): String = InterfaceWords.counted(id, count, arrayOf(numeral(count), *values))

fun sayList(@ArrayRes id: Int): List<String> = InterfaceWords.list(id)

private const val EASTERN = "٠١٢٣٤٥٦٧٨٩"

/** The number inside a verse mark. It is part of the Mushaf and is written the same in every language. */
internal fun ayahNumeral(ayah: Int): String = ayah.toString().map { EASTERN[it - '0'] }.joinToString("")

/** A number of the interface: Eastern Arabic digits in Arabic and Western ones elsewhere. */
fun numeral(value: Int): String = value.toString().numerals()

/** System formats often return Western digits, whatever the language. */
fun String.numerals(): String = if (InterfaceText.language != AppLanguage.ARABIC) this else map { if (it in '0'..'9') EASTERN[it - '0'] else it }.joinToString("")
