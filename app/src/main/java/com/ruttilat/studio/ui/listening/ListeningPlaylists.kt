package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.SafeFile
import android.content.Context
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class ListeningPlaylist(val id: String, val name: String, val tracks: List<ListeningTrack> = emptyList())

/** Moves the chosen entries one place, keeping their distances. Those already at the edge stay where they are. */
internal fun <T> List<T>.nudged(chosen: Set<T>, up: Boolean): List<T> {
    val moved = (if (up) this else asReversed()).toMutableList()
    for (index in 1 until moved.size) if (moved[index] in chosen && moved[index - 1] !in chosen) moved.add(index - 1, moved.removeAt(index))
    return if (up) moved else moved.asReversed().toList()
}

/** The order of the Mushaf, then of the range inside a surah. Recordings of no known surah keep their places at the end. */
internal fun List<ListeningTrack>.inMushafOrder(): List<ListeningTrack> =
    sortedWith(compareBy({ it.id.chapterId.chapterOrdinal() ?: Int.MAX_VALUE }, { it.id.ayahs?.first ?: 0 }, { it.id.ayahs?.last ?: Int.MAX_VALUE }))

internal class ListeningPlaylistStore(context: Context) {
    private val application = context.applicationContext
    private val file = File(application.filesDir, "listening-playlists.json")

    suspend fun load(): List<ListeningPlaylist> = withContext(Dispatchers.IO) {
        val bytes = try { SafeFile.read(file) } catch (error: FileNotFoundException) {
            if (file.exists()) throw error
            return@withContext emptyList()
        }
        decodeListeningPlaylists(bytes.toString(Charsets.UTF_8))
    }

    suspend fun save(playlists: List<ListeningPlaylist>) = withContext(Dispatchers.IO) {
        val bytes = encodeListeningPlaylists(playlists).toByteArray(Charsets.UTF_8)
        SafeFile.write(file, bytes)
        check(SafeFile.read(file).contentEquals(bytes))
        com.ruttilat.studio.data.DeviceRecordingChanges.changed()
        com.ruttilat.studio.studio.PlayerWidget.refresh(application, lists = true)
    }
}

internal fun encodeListeningTracks(tracks: List<ListeningTrack>) = JSONArray(tracks.map { track -> JSONObject().apply {
    put("source", track.id.sourceId)
    put("reader", track.id.readerId)
    put("chapter", track.id.chapterId)
    track.id.ayahs?.let {
        put("firstAyah", it.first)
        put("lastAyah", it.last)
    }
    put("title", track.title)
    put("readerName", track.readerName)
    put("readerDetail", track.readerDetail)
    put("sourceName", track.sourceName)
    put("portraitUrl", track.portraitUrl)
    put("personKey", track.personKey)
} })

internal fun decodeListeningTracks(rows: JSONArray): List<ListeningTrack> = List(rows.length()) { index ->
    val track = rows.getJSONObject(index)
    val ayahs = if (track.has("firstAyah") || track.has("lastAyah")) {
        ListeningAyahRange(track.getInt("firstAyah"), track.getInt("lastAyah"))
    } else null
    ListeningTrack(
        ListeningTrackId(track.getString("source"), track.getString("reader"), track.getString("chapter"), ayahs),
        track.getString("title"), track.getString("readerName"), track.text("readerDetail"), track.getString("sourceName"),
        track.text("portraitUrl")?.let(::httpsListeningUrl), track.text("personKey"),
    )
}

internal fun encodeListeningPlaylists(playlists: List<ListeningPlaylist>): String = JSONObject().apply {
    put("version", 1)
    put("playlists", JSONArray(playlists.map { playlist -> JSONObject().apply {
        put("id", playlist.id)
        put("name", playlist.name)
        put("tracks", encodeListeningTracks(playlist.tracks))
    } }))
}.toString()

internal fun decodeListeningPlaylists(text: String): List<ListeningPlaylist> {
    val document = JSONObject(text)
    require(document.getInt("version") == 1)
    val playlists = document.getJSONArray("playlists")
    return List(playlists.length()) { index ->
        val list = playlists.getJSONObject(index)
        ListeningPlaylist(list.getString("id"), list.getString("name"), decodeListeningTracks(list.getJSONArray("tracks")))
    }
}
