package com.ruttilat.studio.data

import androidx.annotation.StringRes
import com.ruttilat.studio.R

enum class AppThemeMode(val storageValue: String, @StringRes private val labelId: Int) {
    SYSTEM("system", R.string.system), LIGHT("light", R.string.light), DARK("dark", R.string.dark);

    val label: String get() = say(labelId)

    fun usesDarkTheme(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromStorage(value: String?): AppThemeMode = entries.firstOrNull { it.storageValue == value } ?: DARK
    }
}
