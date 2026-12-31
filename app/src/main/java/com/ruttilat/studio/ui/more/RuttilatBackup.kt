package com.ruttilat.studio.ui.more

import com.ruttilat.studio.R
import com.ruttilat.studio.data.EarlierName
import com.ruttilat.studio.data.DownloadedTelevisionCycle
import com.ruttilat.studio.data.StudioDefaults
import com.ruttilat.studio.data.StudioLook
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.StudioProjectCodec
import com.ruttilat.studio.data.TelevisionBackground
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.SourceOrder
import com.ruttilat.studio.data.TelevisionLabels
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TelevisionCycleCodec
import com.ruttilat.studio.data.TelevisionPlace
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.khatma.KhatmaCodec
import com.ruttilat.studio.data.khatma.KhatmaState
import com.ruttilat.studio.data.mushaf.MushafBookmark
import com.ruttilat.studio.data.advice.Advice
import com.ruttilat.studio.data.advice.AdviceStore
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.listening.ListeningPlaylist
import com.ruttilat.studio.ui.listening.decodeListeningPlaylists
import com.ruttilat.studio.ui.listening.encodeListeningPlaylists
import org.json.JSONArray
import org.json.JSONObject

/** One readable file with what a person made in Ruttilat. Recordings, pages and media stay out: they are large and can be fetched or linked again. */
internal data class RuttilatBackup(
    val createdAt: Long,
    val projects: List<StudioProject> = emptyList(),
    val khatma: KhatmaState = KhatmaState(),
    val bookmarks: List<MushafBookmark> = emptyList(),
    val lastPage: Int? = null,
    val riwayah: Riwayah? = null,
    val playlists: List<ListeningPlaylist> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val defaults: StudioDefaults? = null,
    /** What the television goes through, without its files, and where each cycle stopped. */
    val television: List<DownloadedTelevisionCycle> = emptyList(),
    val televisionPlaces: Map<String, TelevisionPlace> = emptyMap(),
    val televisionBackground: TelevisionBackground? = null,
    val televisionLabels: TelevisionLabels? = null,
    val looks: List<StudioProject> = emptyList(),
    val advice: List<Advice> = emptyList(),
    val sources: SourceOrder = SourceOrder(),
) {
    fun encode(): String = JSONObject().put("format", FORMAT).put("version", 1).put("created", createdAt)
        .put("projects", JSONArray(StudioProjectCodec.encodeList(projects)))
        .put("khatma", JSONObject(KhatmaCodec.encode(khatma)))
        .put("bookmarks", JSONArray(bookmarks.map(MushafBookmark::encode)))
        .put("lastPage", lastPage ?: JSONObject.NULL).put("riwayah", riwayah?.storageValue ?: JSONObject.NULL)
        .put("playlists", JSONObject(encodeListeningPlaylists(playlists)))
        .put("favorites", JSONArray(favorites.toList()))
        .apply { defaults?.let { put("defaults", JSONObject(it.json())) } }
        .put("television", JSONArray(television.map { JSONObject(TelevisionCycleCodec.encode(it.settingsOnly)) }))
        .put("televisionPlaces", TelevisionCycleCodec.places(televisionPlaces))
        .apply { televisionBackground?.let { put("televisionBackground", JSONObject().put("scene", it.scene).put("color", it.color)) } }
        .apply { televisionLabels?.let { put("televisionLabels", JSONObject().put("reciter", it.reciter).put("pinned", JSONArray(it.pinned.sorted())).put("words", it.words)) } }
        .put("looks", JSONArray(StudioProjectCodec.encodeList(looks))).put("advice", AdviceStore.stored(advice))
        .put("sources", sources.encode())
        .toString(2)

    companion object {
        const val LIMIT = 48 * 1024 * 1024
        private const val FORMAT = "ruttilat-backup"

        /** Every part is read by the same strict readers that open it from storage. A damaged part is left out; a foreign file is refused. */
        fun decode(text: String): RuttilatBackup {
            val root = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.optString("format") in setOf(FORMAT, EarlierName.BACKUP) } ?: throw ToldIOException(say(R.string.file_not_ruttilat_backup))
            if (root.optInt("version") != 1) throw ToldIOException(say(R.string.backup_made_by_newer_ruttilat_update))
            val rows = root.optJSONArray("bookmarks") ?: JSONArray()
            val keys = root.optJSONArray("favorites") ?: JSONArray()
            val cycles = root.optJSONArray("television") ?: JSONArray()
            return RuttilatBackup(root.optLong("created"),
                StudioProjectCodec.decodeList(root.optJSONArray("projects")?.toString() ?: "[]").map(StudioProject::awayFromItsMedia),
                KhatmaCodec.decode(root.optJSONObject("khatma")?.toString()),
                (0 until minOf(rows.length(), 500)).mapNotNull { index -> rows.optJSONObject(index)?.let { row -> runCatching { MushafBookmark.decode(row) }.getOrNull() } }.distinctBy { it.riwayah to it.ref },
                root.optInt("lastPage").takeIf { it > 0 },
                Riwayah.from(root.optString("riwayah")),
                runCatching { decodeListeningPlaylists(root.getJSONObject("playlists").toString()) }.getOrDefault(emptyList()),
                (0 until minOf(keys.length(), 1_000)).map(keys::optString).filter { it.length in 1..200 }.toSet(),
                root.optJSONObject("defaults")?.toString()?.let(StudioDefaults::decode),
                (0 until minOf(cycles.length(), 200)).mapNotNull { index -> cycles.optJSONObject(index)?.toString()?.let(TelevisionCycleCodec::decode)?.settingsOnly }.distinctBy { it.id },
                TelevisionCycleCodec.places(root.optJSONObject("televisionPlaces")),
                root.optJSONObject("televisionBackground")?.let { row -> TelevisionBackground(row.optString("scene"), color = row.optLong("color", TelevisionBackground.BLACK)) }
                    ?.takeIf { it.scene == "none" || StudioLook.all.any { look -> look.scene == it.scene } },
                root.optJSONObject("televisionLabels")?.let { row -> TelevisionLabels(row.optBoolean("reciter"), row.optJSONArray("pinned")?.let { list -> (0 until list.length()).map(list::optString).filterTo(mutableSetOf()) { it in SceneParts.all } }
                    ?: if (row.optBoolean("fixed")) TelevisionLabels.together else emptySet(), row.optString("words").takeIf { it in TextEffects.wordStyles }) },
                StudioProjectCodec.decodeList(root.optJSONArray("looks")?.toString() ?: "[]").map(StudioProject::awayFromItsMedia),
                AdviceStore.own(root.optJSONArray("advice") ?: JSONArray()).distinctBy { it.id }.take(500),
                SourceOrder.decode(root.optString("sources")))
        }
    }
}

/** A project opened from a file keeps its scene and timing. Files of another device are linked again by the person. */
internal fun StudioProject.awayFromItsMedia(): StudioProject = copy(audioUri = null, timingAudioUri = null,
    sourceAudioPages = sourceAudioPages.map { it.copy(uri = "") }, sourceAudioComplete = false, heldAudio = emptySet(),
    backgroundNeedsRelink = backgroundImageUri != null || backgroundVideoUri != null || backgroundNeedsRelink,
    backgroundImageUri = null, backgroundVideoUri = null, mediaLayers = mediaLayers.map { if (it.words != null) it else it.copy(uri = "", needsRelink = true) },
    mix = mix.copy(tracks = mix.tracks.map { it.copy(uri = "", needsRelink = true) }))
