package com.ruttilat.studio.data

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** What stays on the device from reading and listening without being asked for. Both hold until the reader refuses them. */
internal data class Keeping(val pages: Boolean = true, val verses: Boolean = true)

internal class KeepingChoice private constructor(private val preferences: SharedPreferences) {
    private val chosen = MutableStateFlow(Keeping(preferences.getBoolean(PAGES, true), preferences.getBoolean(VERSES, true)))
    val state = chosen.asStateFlow()

    fun set(value: Keeping) {
        preferences.edit().putBoolean(PAGES, value.pages).putBoolean(VERSES, value.verses).apply()
        chosen.value = value
    }

    companion object {
        private const val PAGES = "keep.pages"
        private const val VERSES = "keep.verses"
        @Volatile private var shared: KeepingChoice? = null
        fun from(context: Context): KeepingChoice = shared ?: synchronized(this) {
            shared ?: KeepingChoice(context.applicationContext.getSharedPreferences("ruttilat.preferences.v1", Context.MODE_PRIVATE)).also { shared = it }
        }
    }
}

/** How much of what was heard is on the device. */
internal data class KeptAmount(val surahs: Int = 0, val recordings: Int = 0, val bytes: Long = 0) {
    val isEmpty: Boolean get() = surahs == 0 && recordings == 0
}

/**
 * The text of the verses that were heard, their meanings and the times of their words, so they open again at once and without a
 * connection. Sound is never part of it. The publisher stays the reference: an old copy is asked for again, and one that was withdrawn goes.
 */
internal class KeptText(
    private val root: File,
    private val wanted: () -> Boolean,
    private val online: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {
    enum class Kind(val mark: Char, val freshMs: Long) { TEXT('t', 30 * DAY), TIMES('c', 7 * DAY) }

    private val changed = MutableStateFlow(0)
    /** Moves whenever something was kept or deleted. */
    val changes = changed.asStateFlow()

    /** A response that belongs to one surah and does not change from one reciter to the next. Anything else goes straight to its publisher. */
    suspend fun json(path: String, fetch: suspend () -> JSONObject): JSONObject {
        val surah = surahOf(path) ?: return fetch()
        return kept(Kind.TEXT, surah, path, { JSONObject(it) }, { it.toString() }, fetch = fetch)
    }

    suspend fun <T : Any> kept(kind: Kind, surah: Int, key: String, read: (String) -> T, write: (T) -> String?,
        /** Whether what is kept is still as good as what would be kept now. Otherwise it only serves without a connection. */
        good: (String) -> Boolean = { true }, fetch: suspend () -> T): T = withContext(Dispatchers.IO) {
        val file = File(root, "${kind.mark}$surah-${hash(key)}")
        val raw = open(file)
        val held = raw?.let { runCatching { read(it) }.getOrNull() }
        if (held != null && (now() - file.lastModified() in 0..kind.freshMs && good(raw) || !online())) return@withContext held
        val fresh = try {
            if (held == null) fetch() else withTimeoutOrNull(REFRESH_MS) { fetch() } ?: return@withContext held
        } catch (cancel: CancellationException) { throw cancel } catch (gone: QuranAudioSourceException) {
            if (gone.status in setOf(404, 410)) { forget(file); throw gone }
            return@withContext held ?: throw gone
        } catch (error: Exception) { return@withContext held ?: throw error }
        val text = write(fresh)
        if (text == null) forget(file) else if (held != null || wanted()) save(file, text)
        fresh
    }

    suspend fun amount(): KeptAmount = withContext(Dispatchers.IO) {
        val files = files()
        fun surahs(kind: Kind) = files.filter { it.name[0] == kind.mark }.map { it.name.substring(1).substringBefore('-') }
        KeptAmount(surahs(Kind.TEXT).distinct().size, surahs(Kind.TIMES).size, files.sumOf { it.length() })
    }

    suspend fun setAside(context: Context): Removed? = withContext(Dispatchers.IO) { Removed.take(context, files()) }.also { changed.value++ }
    suspend fun putBack(files: Removed) { withContext(Dispatchers.IO) { files.putBack() }; changed.value++ }

    private fun files() = root.listFiles().orEmpty().filter { it.isFile && Regex("[tc]\\d{1,3}-[a-f0-9]{32}").matches(it.name) }
    private fun forget(file: File) { if (file.exists()) { file.delete(); changed.value++ } }

    private fun open(file: File): String? = if (file.length() !in 1..LIMIT) null else runCatching {
        file.inputStream().use { String(GZIPInputStream(it).readBytes(), Charsets.UTF_8) }
    }.getOrNull()

    /** A full device must not stop the verse from being shown. */
    private fun save(file: File, text: String) {
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) } }.toByteArray()
        if (packed.size > LIMIT || !root.isDirectory && !root.mkdirs() && !root.isDirectory) return
        val temporary = File(root, ".${file.name}-${UUID.randomUUID()}")
        try {
            temporary.writeBytes(packed)
            if (temporary.renameTo(file) || file.delete() && temporary.renameTo(file)) changed.value++
        } catch (_: IOException) { } finally { temporary.delete() }
    }

    companion object {
        private const val DAY = 24 * 60 * 60_000L
        private const val REFRESH_MS = 6_000L
        private const val LIMIT = 4L * 1024 * 1024
        private val chapterText = Regex("/verses/by_chapter/(\\d{1,3})\\?.*")
        private val chapterMeaning = Regex("/quran/translations/\\d+\\?(?:.*&)?chapter_number=(\\d{1,3})(?:&.*)?")

        internal fun surahOf(path: String): Int? = (chapterText.matchEntire(path) ?: chapterMeaning.matchEntire(path))?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..114 }
        private fun hash(key: String) = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

        @Volatile private var shared: KeptText? = null
        fun from(context: Context): KeptText = shared ?: synchronized(this) {
            shared ?: context.applicationContext.let { app ->
                val choice = KeepingChoice.from(app)
                val network = app.getSystemService(ConnectivityManager::class.java)
                KeptText(File(app.filesDir, "kept-text-v1"), { choice.state.value.verses }, { network?.activeNetwork != null })
            }.also { shared = it }
        }
    }
}
