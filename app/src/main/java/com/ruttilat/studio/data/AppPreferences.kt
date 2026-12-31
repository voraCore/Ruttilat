package com.ruttilat.studio.data

import androidx.annotation.StringRes
import android.content.Context
import android.content.SharedPreferences
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.Riwayah
import org.json.JSONArray
import org.json.JSONObject

internal enum class ListeningWordHighlight(val storedValue: String, @StringRes private val labelId: Int) {
    BLOOM("bloom", R.string.effect_bloom),
    COLOR("color", R.string.word_colour),
    BACKGROUND("background", R.string.word_background);

    val label: String get() = say(labelId)
}

class AppPreferences internal constructor(private val preferences: SharedPreferences) {
    init {
        // Keep settings and word references, never a persistent local copy of Quran source text.
        val raw = preferences.getString("projects", "[]") ?: "[]"
        val (read, unread) = StudioProjectCodec.sort(raw)
        // What an earlier start could not read is tried again, since the app may have been updated in between.
        val aside = unreadProjects().associateWith(StudioProjectCodec::record)
        val back = aside.values.filterNotNull().filter { one -> read.none { it.id == one.id } && !isProjectDeleted(one.id) }.distinctBy { it.id }
        val sanitized = StudioProjectCodec.encodeList((read + back).sortedByDescending { it.updatedAt })
        val kept = (aside.filterValues { it == null }.keys + unread).distinct()
        if (preferences.getInt("storage.version", 0) < 3 || raw != sanitized || kept != aside.keys.toList()) {
            preferences.edit().apply {
                putString("projects", sanitized)
                if (kept.isEmpty()) remove("projects.unread") else putString("projects.unread", JSONArray(kept).toString())
                preferences.all.keys.filter { it.startsWith("dhikr.") || it.startsWith("reader.") || it.startsWith("bookmark.") }.forEach(::remove)
                putInt("storage.version", 3)
            }.apply()
        }
        // The dock replaced the question asked on leaving the player.
        if (preferences.contains("listening.exitBehavior")) preferences.edit().remove("listening.exitBehavior").apply()
    }
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("ruttilat.preferences.v1", Context.MODE_PRIVATE),
    )

    /** Projects that this version cannot read, such as those of a later one. They are never written over, and come back when they can be read. */
    internal fun unreadProjects(): List<String> = runCatching { JSONArray(preferences.getString("projects.unread", "[]")).let { all -> List(all.length(), all::getString) } }.getOrDefault(emptyList())
    fun projects(): List<StudioProject> =
        StudioProjectCodec.decodeList(preferences.getString("projects", "[]") ?: "[]")
    fun isProjectDeleted(id:String):Boolean=preferences.getBoolean("deleted.project.$id",false)
    fun defaultSettings():StudioDefaults=StudioDefaults.decode(preferences.getString("studio.defaults","{}") ?: "{}")
    fun setDefaultSettings(value:StudioDefaults) { require(value.valid()); preferences.edit().putString("studio.defaults",value.json()).apply() }
    fun tapLead(): Int = preferences.getInt("timing.tapLead", 60).coerceIn(0, 300)
    fun setTapLead(value: Int) = preferences.edit().putInt("timing.tapLead", value).apply()
    /** Whether reciters whose verses nobody timed are listed for a video as well. */
    fun showsUntimed(): Boolean = preferences.getBoolean("studio.showsUntimed", false)
    fun setShowsUntimed(value: Boolean) = preferences.edit().putBoolean("studio.showsUntimed", value).apply()
    fun timingFollows(): Boolean = preferences.getBoolean("timing.follows", true)
    fun setTimingFollows(value: Boolean) = preferences.edit().putBoolean("timing.follows", value).apply()
    fun timingAdvances(): Boolean = preferences.getBoolean("timing.advances", true)
    fun setTimingAdvances(value: Boolean) = preferences.edit().putBoolean("timing.advances", value).apply()
    fun tapsGoOn(): Boolean = preferences.getBoolean("timing.tapsGoOn", true)
    fun setTapsGoOn(value: Boolean) = preferences.edit().putBoolean("timing.tapsGoOn", value).apply()
    fun themeMode(): AppThemeMode = AppThemeMode.fromStorage(preferences.getString("appearance.theme", null))
    fun setThemeMode(value: AppThemeMode) { preferences.edit().putString("appearance.theme", value.storageValue).apply() }
    /** The system asks about notifications once, when the first recitation starts. */
    fun askedAboutNotifications(): Boolean = preferences.getBoolean("notifications.asked", false)
    fun setAskedAboutNotifications() { preferences.edit().putBoolean("notifications.asked", true).apply() }
    fun televisionKeepScreenOn(): Boolean = preferences.getBoolean("television.keepScreenOn", true)
    fun setTelevisionKeepScreenOn(enabled: Boolean) { preferences.edit().putBoolean("television.keepScreenOn", enabled).apply() }
    fun televisionBackground(): TelevisionBackground = TelevisionBackground(preferences.getString("television.scene", null) ?: TelevisionBackground().scene,
        preferences.getString("television.picture", null), preferences.getString("television.video", null), preferences.getLong("television.color", TelevisionBackground.BLACK))
    fun setTelevisionBackground(value: TelevisionBackground) {
        preferences.edit().putString("television.scene", value.scene).putString("television.picture", value.picture).putString("television.video", value.video).putLong("television.color", value.color).apply()
    }
    /** The looks a person kept, the newest first. */
    internal fun ownLooks(): List<StudioProject> = StudioProjectCodec.decodeList(preferences.getString("studio.looks", "[]") ?: "[]").take(MAX_LOOKS)
    internal fun setOwnLooks(value: List<StudioProject>) { preferences.edit().putString("studio.looks", StudioProjectCodec.encodeList(value.take(MAX_LOOKS))).apply() }
    fun safeArea(): Boolean = preferences.getBoolean("studio.safe-area", false)
    fun setSafeArea(value: Boolean) { preferences.edit().putBoolean("studio.safe-area", value).apply() }
    fun televisionLabels(): TelevisionLabels = TelevisionLabels(preferences.getBoolean("television.reciter", false),
        preferences.getStringSet("television.pinned", null)?.filterTo(mutableSetOf()) { it in SceneParts.all } ?: if (preferences.getBoolean("television.fixed", false)) TelevisionLabels.together else emptySet(),
        preferences.getString("television.words", null)?.takeIf { it in TextEffects.wordStyles })
    fun setTelevisionLabels(value: TelevisionLabels) { preferences.edit().putBoolean("television.reciter", value.reciter).putStringSet("television.pinned", value.pinned).putString("television.words", value.words).remove("television.fixed").apply() }
    fun hasTelevisionLabels(): Boolean = preferences.contains("television.pinned") || preferences.contains("television.fixed")
    /** Where each cycle of the television stopped, so it can go on from there. */
    fun televisionPlaces(): Map<String, TelevisionPlace> = TelevisionCycleCodec.places(runCatching { JSONObject(preferences.getString("television.places", "{}") ?: "{}") }.getOrNull())
    fun setTelevisionPlaces(places: Map<String, TelevisionPlace>) = preferences.edit().putString("television.places", TelevisionCycleCodec.places(places).toString()).apply()
    /** Whether the scene behind the television was ever chosen here. */
    fun hasTelevisionBackground(): Boolean = preferences.contains("television.scene")
    internal fun listeningAyahFont(): QuranFontOption {
        val savedId = preferences.getString("listening.ayahFont", null)
        return QuranFonts.bundledOptions.firstOrNull { it.id == savedId } ?: defaultListeningAyahFont
    }
    internal fun setListeningAyahFont(font: QuranFontOption) {
        require(font in QuranFonts.bundledOptions)
        preferences.edit().putString("listening.ayahFont", font.id).apply()
    }
    internal fun listeningWordHighlight(): ListeningWordHighlight =
        ListeningWordHighlight.entries.firstOrNull { it.storedValue == preferences.getString("listening.wordHighlight", null) }
            ?: ListeningWordHighlight.BLOOM
    internal fun setListeningWordHighlight(mode: ListeningWordHighlight) {
        preferences.edit().putString("listening.wordHighlight", mode.storedValue).apply()
    }
    internal fun underlineListeningWord(): Boolean = preferences.getBoolean("listening.underlineWord", true)
    internal fun setUnderlineListeningWord(value: Boolean) {
        preferences.edit().putBoolean("listening.underlineWord", value).apply()
    }
    internal fun forceListeningVerseFollow(): Boolean = preferences.getBoolean("listening.forceVerseFollow", false)
    internal fun setForceListeningVerseFollow(enabled: Boolean) {
        preferences.edit().putBoolean("listening.forceVerseFollow", enabled).apply()
    }
    /** The reciters whose publisher names them and has nothing of theirs, as found when they were opened. They are asked about again after two weeks. */
    internal fun silentReciters(now: Long = System.currentTimeMillis()): Set<String> = silent().filterValues { now - it in 0..SILENT_MS }.keys
    internal fun setSilentReciter(key: String, silent: Boolean, now: Long = System.currentTimeMillis()) {
        val known = silent().filterValues { now - it in 0..SILENT_MS }
        val next = if (silent) known + (key to now) else known - key
        if (next != known) preferences.edit().putString("listening.silentReciters", next.entries.joinToString("\n") { "${it.value} ${it.key}" }).apply()
    }
    private fun silent(): Map<String, Long> = preferences.getString("listening.silentReciters", "").orEmpty().lines()
        .mapNotNull { line -> line.substringBefore(' ').toLongOrNull()?.let { line.substringAfter(' ') to it } }.toMap()
    internal fun favoriteReciters(): Set<String> = preferences.getStringSet("listening.favoriteReciters", emptySet()).orEmpty().toSet()
    internal fun setFavoriteReciters(keys: Set<String>) { preferences.edit().putStringSet("listening.favoriteReciters", keys.toSet()).apply() }
    internal fun sourceOrder(): SourceOrder = SourceOrder.decode(preferences.getString("listening.sourceOrder", null))
    internal fun setSourceOrder(order: SourceOrder) { preferences.edit().putString("listening.sourceOrder", order.encode()).apply() }
    internal fun recentReciters(): List<String> = preferences.getString("listening.recentReciters", null).orEmpty().split('\n').filter(String::isNotBlank)
    internal fun setRecentReciters(keys: List<String>) { preferences.edit().putString("listening.recentReciters", keys.joinToString("\n")).apply() }
    internal fun indexListeningReaderKey(riwayah: Riwayah): String? = preferences.getString(indexReader(riwayah), null)
    private fun indexReader(riwayah: Riwayah) = "listening.indexReader" + if (riwayah == Riwayah.HAFS) "" else ".${riwayah.storageValue}"
    internal fun setIndexListeningReaderKey(riwayah: Riwayah, key: String?) {
        preferences.edit().putString(indexReader(riwayah), key).apply()
    }

    fun saveProject(project: StudioProject) {
        synchronized(projectLock) {
        if(preferences.getBoolean("deleted.project.${project.id}",false))return
        require(QuranStructure.isValid(project)) { "Invalid studio project" }
        val saved = project.copy(updatedAt = System.currentTimeMillis())
        val projects = listOf(saved) + projects().filterNot { it.id == saved.id }
        preferences.edit().putString("projects", StudioProjectCodec.encodeList(projects)).apply()
        }
    }

    /** Adds projects that are not here, with the dates they were last edited. */
    internal fun restoreProjects(saved: List<StudioProject>): Int = synchronized(projectLock) {
        val present = projects()
        val added = saved.filter { project -> QuranStructure.isValid(project) && present.none { it.id == project.id } }
        if (added.isNotEmpty()) preferences.edit().putString("projects", StudioProjectCodec.encodeList((present + added).sortedByDescending { it.updatedAt }))
            .apply { added.forEach { remove("deleted.project.${it.id}") } }.apply()
        added.size
    }

    fun deleteProject(id: String) {
        synchronized(projectLock) {
        preferences.edit().putString(
            "projects", StudioProjectCodec.encodeList(projects().filterNot { it.id == id }),
        ).putBoolean("deleted.project.$id",true).apply()
        }
    }
    companion object {
        const val MAX_LOOKS = 40; private const val SILENT_MS = 14 * 24 * 60 * 60_000L
        private val projectLock = Any()
        private val defaultListeningAyahFont = QuranFonts.bundledOptions.first { it.id == "uthmanic" }
    }

}
