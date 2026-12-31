package com.ruttilat.studio.data.mushaf

import com.ruttilat.studio.data.AppLanguage
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A marked verse, in the count of the narration it was marked in. */
data class MushafBookmark(val ref: AyahRef, val savedAt: Long, val riwayah: Riwayah = Riwayah.HAFS) {
    fun placeIn(target: Riwayah): AyahRef = VerseMap.place(ref, riwayah, target)

    fun encode(): JSONObject = JSONObject().put("ref", ref.key).put("at", savedAt).put("riwayah", riwayah.storageValue)

    companion object {
        fun decode(row: JSONObject): MushafBookmark {
            val riwayah = Riwayah.from(row.optString("riwayah")) ?: Riwayah.HAFS
            return MushafBookmark(checkNotNull(AyahRef.parse(row.getString("ref"), riwayah)), row.getLong("at"), riwayah)
        }
    }
}

data class MushafState(
    val lastPage: Int? = null,
    val lastOpenedAt: Long = 0,
    val bookmarks: List<MushafBookmark> = emptyList(),
    /** Null until the reader chooses; nothing is chosen for them. */
    val chosen: Riwayah? = null,
    /** The drawing kept for Hafs while another narration is open. */
    val hafsEdition: MushafEdition = MushafEdition.MADANI,
    /** The print kept for Warsh, likewise. */
    val warshEdition: MushafEdition = MushafEdition.WARSH_AZRAQ,
    val followRecitation: Boolean = true,
    val keepScreenOn: Boolean = true,
    /** The verse that led to [lastPage] from another print, as long as that page stays open. It leads back to the very page it came from. */
    val held: AyahRef? = null,
    /** The narration that is open for as long as its recitation is followed. The reader's own one stays chosen and comes back after it. */
    val guest: Riwayah? = null,
) {
    val riwayah: Riwayah get() = chosen ?: Riwayah.HAFS
    val edition: MushafEdition get() = if (riwayah == Riwayah.WARSH) warshEdition else hafsEdition
    /** The pages of the print that is open. [lastPage] is one of them. */
    val structure: MushafStructure get() = edition.structure
    /** The marks where the open narration has the same words. */
    val marks: Set<AyahRef> by lazy { bookmarks.mapTo(linkedSetOf()) { it.placeIn(riwayah) } }
}

/** Narration, reading position, bookmarks and page preferences. Verse text is not duplicated here. */
class MushafStore private constructor(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("ruttilat.mushaf.v1", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(read())
    /** What was open before a visit to another narration. It is what stays written on the device. */
    private var home: MushafState? = null
    val state = mutableState.asStateFlow()

    private fun read(): MushafState {
        val rows = runCatching { JSONArray(preferences.getString("bookmarks", "[]")) }.getOrDefault(JSONArray())
        val chosen = Riwayah.from(preferences.getString("riwayah", null))
        val state = MushafState(
            null,
            preferences.getLong("openedAt", 0),
            (0 until rows.length()).mapNotNull { index -> runCatching { MushafBookmark.decode(rows.getJSONObject(index)) }.getOrNull() }.distinctBy { it.riwayah to it.ref },
            chosen,
            MushafEdition.from(preferences.getString("edition", null)),
            MushafEdition.from(preferences.getString("warshEdition", null), Riwayah.WARSH),
            preferences.getBoolean("follow", true),
            preferences.getBoolean("keepScreenOn", true),
        )
        // Before there was a second print of Warsh the page was one of the Madinah Mushaf.
        val counted = MushafEdition.entries.firstOrNull { it.storageValue == preferences.getString("pageOf", null) }?.takeIf { it.riwayah == state.riwayah } ?: MushafEdition.madinah(state.riwayah)
        return state.copy(lastPage = preferences.getInt("page", 0).takeIf { it in 1..counted.structure.pages }?.let { VerseMap.page(it, counted, state.edition) })
    }

    @Synchronized private fun change(transform: (MushafState) -> MushafState) {
        val next = transform(mutableState.value)
        if (next == mutableState.value) return
        mutableState.value = next
        write(home?.let { own -> next.copy(chosen = own.chosen, lastPage = own.lastPage, lastOpenedAt = own.lastOpenedAt, held = own.held) } ?: next)
    }

    private fun write(next: MushafState) {
        preferences.edit().putInt("page", next.lastPage ?: 0).putLong("openedAt", next.lastOpenedAt)
            .putString("bookmarks", JSONArray().apply { next.bookmarks.forEach { put(it.encode()) } }.toString()).putString("riwayah", next.chosen?.storageValue)
            .putString("edition", next.hafsEdition.storageValue).putString("warshEdition", next.warshEdition.storageValue).putString("pageOf", next.edition.storageValue).putBoolean("follow", next.followRecitation).putBoolean("keepScreenOn", next.keepScreenOn).apply()
    }

    fun rememberPage(page: Int) = change { if (page in 1..it.structure.pages) it.copy(lastPage = page, lastOpenedAt = System.currentTimeMillis(), held = it.held.takeIf { _ -> page == it.lastPage }) else it }
    fun toggleBookmark(ref: AyahRef) = change { state ->
        if (ref in state.marks) state.copy(bookmarks = state.bookmarks.filterNot { it.placeIn(state.riwayah) == ref })
        else state.copy(bookmarks = (listOf(MushafBookmark(ref, System.currentTimeMillis(), state.riwayah)) + state.bookmarks).take(500))
    }

    /** Opens another narration on the page that holds the same words. */
    fun choose(riwayah: Riwayah) = synchronized(this) { home = null; change { it.turnedTo(it.copy(chosen = riwayah, guest = null)) } }

    /** Opens the Mushaf of the recitation that is heard without choosing it. Null goes back to the reader's own one, on the page it was left. */
    fun visit(riwayah: Riwayah?) = synchronized(this) {
        val own = home ?: state.value
        when {
            riwayah != null && riwayah != own.riwayah -> { home = own; change { it.turnedTo(it.copy(chosen = riwayah, guest = riwayah)) } }
            home != null -> { home = null; change { it.copy(chosen = own.chosen, lastPage = own.lastPage, lastOpenedAt = own.lastOpenedAt, held = own.held, guest = null) } }
        }
    }

    private fun MushafState.turnedTo(next: MushafState): MushafState {
        if (next.structure === structure || lastPage == null) return next
        val place = VerseMap.place(held ?: structure.anchor(lastPage), riwayah, next.riwayah)
        return next.copy(lastPage = next.structure.pageOf(place), held = place)
    }

    /** Joins a saved copy to what is here. Its page is one of the Madinah Mushaf in [saved], and that narration is taken only where none was chosen. */
    fun restore(bookmarks: List<MushafBookmark>, lastPage: Int?, saved: Riwayah?) {
        if (saved != null && state.value.chosen == null) choose(saved)
        change { state -> state.copy(
            bookmarks = (state.bookmarks + bookmarks).distinctBy { it.riwayah to it.ref }.sortedByDescending { it.savedAt }.take(500),
            lastPage = state.lastPage ?: lastPage?.takeIf { it in 1..MushafStructure.PAGES }?.let { VerseMap.page(it, MushafEdition.madinah(saved ?: Riwayah.HAFS), state.edition) }) }
    }
    fun setEdition(edition: MushafEdition) {
        if (edition.unavailableReason == null) change { it.turnedTo(if (edition.riwayah == Riwayah.HAFS) it.copy(hafsEdition = edition) else it.copy(warshEdition = edition)) }
    }
    fun setFollowRecitation(value: Boolean) = change { it.copy(followRecitation = value) }
    /** The translator read under a verse, kept for each language of the interface. */
    fun translator(language: AppLanguage): Int? = preferences.getInt("translator.${language.tag}", 0).takeIf { it > 0 }
    fun setTranslator(language: AppLanguage, id: Int) = preferences.edit().putInt("translator.${language.tag}", id).apply()
    fun setKeepScreenOn(value: Boolean) = change { it.copy(keepScreenOn = value) }

    companion object {
        @Volatile private var shared: MushafStore? = null
        fun from(context: Context): MushafStore = shared ?: synchronized(this) { shared ?: MushafStore(context).also { shared = it } }
    }
}
