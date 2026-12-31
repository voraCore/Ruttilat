package com.ruttilat.studio.data.news

import android.content.Context
import android.content.SharedPreferences
import com.ruttilat.studio.BuildConfig
import com.ruttilat.studio.data.AppSupport
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.SafeFile
import com.ruttilat.studio.data.readPublisherBytes
import com.ruttilat.studio.data.withPublisherResponse
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** The news of the app as they were last read, what of them was seen, and whether the phone takes part in the count of those who use it. */
internal class NewsStore private constructor(private val context: Context) {
    private val kept: SharedPreferences = context.getSharedPreferences("news-v1", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "news.json")

    data class State(val items: List<AppNews> = emptyList(), val seen: Set<String> = emptySet(), val closed: Set<String> = emptySet(), val notifies: Boolean = false, val counted: Boolean = true) {
        /** What stands on the first page: the newest that is not over and was not put away. */
        fun first(nowMs: Long = System.currentTimeMillis()): AppNews? = items.firstOrNull { it.isDue(nowMs) && it.id !in closed }
        fun due(nowMs: Long = System.currentTimeMillis()): List<AppNews> = items.filter { it.isDue(nowMs) }
        fun unseen(nowMs: Long = System.currentTimeMillis()): Int = items.count { it.isDue(nowMs) && it.id !in seen }
    }
    private val current = MutableStateFlow(State(runCatching { AppNews.read(SafeFile.read(file).toString(Charsets.UTF_8)) }.getOrNull().orEmpty(),
        kept.getStringSet("seen", null).orEmpty().toSet(), kept.getStringSet("closed", null).orEmpty().toSet(), kept.getBoolean("notifies", false), kept.getBoolean("counted", true)))
    val state: StateFlow<State> = current.asStateFlow()

    private fun keep(change: (State) -> State) {
        current.update(change)
        val now = current.value
        // Only what can still be shown has to be remembered.
        val known = now.items.mapTo(hashSetOf()) { it.id }
        kept.edit().putStringSet("seen", now.seen intersect known).putStringSet("closed", now.closed intersect known).putBoolean("notifies", now.notifies).putBoolean("counted", now.counted).apply()
    }
    fun seen() = keep { it.copy(seen = it.seen + it.due().map(AppNews::id)) }
    fun close(id: String) = keep { it.copy(closed = it.closed + id, seen = it.seen + id) }
    fun setNotifies(on: Boolean) {
        // What stands there already was read here, so it is not announced once more.
        kept.edit().putStringSet("told", current.value.items.mapTo(hashSetOf()) { it.id }).apply()
        keep { it.copy(notifies = on) }
        NewsJob.schedule(context, on)
    }
    fun setCounted(on: Boolean) = keep { it.copy(counted = on) }

    suspend fun appOpened() {
        NewsJob.schedule(context, current.value.notifies)
        renew(EVERY_MS)
        count()
    }

    /** Reads the news again when the last time is longer ago than [every], and tells whether they could be read. */
    suspend fun renew(every: Long): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - kept.getLong("asked", 0) in 0 until every) return@withContext true
        try {
            val text = withPublisherResponse("${AppSupport.WEBSITE}news.json", readTimeoutMs = 12_000) { connection, code -> if (code == 200) connection.readPublisherBytes(LARGEST).toString(Charsets.UTF_8) else null } ?: return@withContext false
            val items = AppNews.read(text) ?: return@withContext false
            SafeFile.write(file, text.toByteArray())
            kept.edit().putLong("asked", now).apply()
            keep { it.copy(items = items) }
            true
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { false }
    }

    /** Once a day, and only when the app itself was opened. It is not said again before the site has answered that it was heard. */
    private suspend fun count() = withContext(Dispatchers.IO) {
        if (!current.value.counted) return@withContext
        val now = System.currentTimeMillis()
        val report = UseReport.due(kept.getLong("day", NEVER).takeIf { it != NEVER }, now) ?: return@withContext
        val channel = if (BuildConfig.BUILD_TYPE == "release") "github" else BuildConfig.BUILD_TYPE
        val said = report.written(BuildConfig.VERSION_NAME, channel, InterfaceText.language.tag).toByteArray()
        try {
            val heard = withPublisherResponse("${AppSupport.WEBSITE}api/pulse", readTimeoutMs = 12_000, method = "POST", configure = {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(said.size)
                outputStream.use { it.write(said) }
            }) { _, code -> code == 204 }
            if (heard) kept.edit().putLong("day", UseReport.day(now)).apply()
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* The next opening says it. */ }
    }

    /** What came since the last notification, for whoever asked to be told. Old news are not worth a sound. */
    fun untold(nowMs: Long = System.currentTimeMillis()): AppNews? {
        val told = kept.getStringSet("told", null).orEmpty()
        val fresh = current.value.due(nowMs).filter { it.id !in told && it.id !in current.value.seen && nowMs - it.atMs < FRESH_MS }
        kept.edit().putStringSet("told", current.value.items.mapTo(hashSetOf()) { it.id }).apply()
        return fresh.firstOrNull()
    }

    companion object {
        private const val EVERY_MS = 4 * 3_600_000L
        private const val FRESH_MS = 14 * 86_400_000L
        private const val LARGEST = 256 * 1024
        private const val NEVER = Long.MIN_VALUE
        @Volatile private var only: NewsStore? = null
        fun from(context: Context): NewsStore = only ?: synchronized(this) { only ?: NewsStore(context.applicationContext).also { only = it } }
    }
}
