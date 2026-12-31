package com.ruttilat.studio.data.advice

import android.content.Context
import android.content.SharedPreferences
import com.ruttilat.studio.data.AppSupport
import com.ruttilat.studio.data.SafeFile
import com.ruttilat.studio.data.khatma.localEpochDay
import com.ruttilat.studio.data.readPublisherBytes
import com.ruttilat.studio.data.withPublisherResponse
import com.ruttilat.studio.ui.listening.objects
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** When an advice is shown. Nothing is announced until the person asks for it. [times] are minutes of the day, and [changeHours] is how long one stays in the widget. */
internal data class AdviceSettings(val reminds: Boolean = false, val times: List<Int> = listOf(8 * 60 + 30), val changeHours: Int = 6)

/**
 * The advices that came with the app or were added since on its site, those the person wrote, and when they are shown. The list on the site is asked for
 * only when the app is open, and says nothing about who asks.
 */
internal class AdviceStore private constructor(private val context: Context) {
    private val kept: SharedPreferences = context.getSharedPreferences("advice-v1", Context.MODE_PRIVATE)
    private val folder = File(context.filesDir, "advice")
    private val renewed = File(folder, "advice.txt")
    private val written = File(folder, "own.json")

    class State(val published: List<Advice>, val own: List<Advice>, val settings: AdviceSettings) {
        /** Those of today. A text of a season is among them only when its time is near. */
        val all: List<Advice> get() = localEpochDay().let { today -> own + published.filter { it.season?.isDue(today) != false } }
    }
    private val current = MutableStateFlow(State(readPublished().items, readOwn(), readSettings()))
    val state: StateFlow<State> = current.asStateFlow()

    private fun readPublished(): AdviceList {
        val mine = checkNotNull(AdviceList.read(context.assets.open("advice/advice.txt").bufferedReader().use { it.readText() }))
        val later = runCatching { AdviceList.read(SafeFile.read(renewed).toString(Charsets.UTF_8)) }.getOrNull()
        return if (later != null && later.version >= mine.version) later else mine
    }
    private fun readOwn(): List<Advice> = runCatching { own(JSONArray(SafeFile.read(written).toString(Charsets.UTF_8))) }.getOrDefault(emptyList())
    private fun readSettings() = AdviceSettings(kept.getBoolean("reminds", false),
        kept.getString("times", null)?.split(',')?.mapNotNull { it.toIntOrNull()?.takeIf { time -> time in 0 until 24 * 60 } }?.distinct()?.sorted()?.take(MOST_TIMES)?.ifEmpty { null } ?: AdviceSettings().times,
        kept.getInt("change", 6).takeIf { it in CHANGES } ?: 6)

    fun set(settings: AdviceSettings) {
        val next = settings.copy(times = settings.times.distinct().sorted().take(MOST_TIMES))
        kept.edit().putBoolean("reminds", next.reminds).putString("times", next.times.joinToString(",")).putInt("change", next.changeHours).apply()
        current.update { State(it.published, it.own, next) }
        AdviceReminder.schedule(context, next)
        AdviceWidget.refresh(context)
    }

    /** Keeps the person's own words, in place of what [id] said before or as a new advice, and tells its id. */
    suspend fun write(id: String?, text: String, scene: AdviceScene): String {
        val made = Advice(id ?: "own-${UUID.randomUUID()}", scene, mapOf("ar" to text.trim().take(AdviceList.LONGEST)), own = true)
        changeOwn { all -> if (all.any { it.id == made.id }) all.map { if (it.id == made.id) made else it } else listOf(made) + all }
        return made.id
    }
    suspend fun remove(id: String) = changeOwn { all -> all.filterNot { it.id == id } }
    /** Puts back what was removed, or what a backup holds. */
    suspend fun restore(items: List<Advice>) = changeOwn { all -> all + items.filter { new -> all.none { it.id == new.id } } }

    private suspend fun changeOwn(change: (List<Advice>) -> List<Advice>) {
        withContext(Dispatchers.IO) {
            val next = change(current.value.own)
            folder.mkdirs()
            SafeFile.write(written, stored(next).toString().toByteArray())
            current.update { State(it.published, next, it.settings) }
        }
        AdviceWidget.refresh(context)
    }

    /** What the widget shows now, and what comes when the person asks for another. Where only some of them can be read, it is one of those that [fits]. */
    fun shown(nowMs: Long = System.currentTimeMillis(), fits: (Advice) -> Boolean = { true }): Advice? = current.value.let { state ->
        val all = state.all
        all.filter { it.own || fits(it) }.ifEmpty { all }.inTurn(slot(nowMs, state.settings.changeHours) + kept.getInt("ahead", 0))
    }
    fun ahead() { kept.edit().putInt("ahead", kept.getInt("ahead", 0) + 1).commit(); AdviceWidget.refresh(context) }
    private fun slot(nowMs: Long, hours: Int): Long = Math.floorDiv(nowMs + java.util.TimeZone.getDefault().getOffset(nowMs), hours * 3_600_000L)

    /** The next one to be announced. It is remembered, so that touching it opens the same one. */
    fun nextReminder(): Advice? {
        val turn = kept.getLong("turn", 0)
        val next = current.value.all.inTurn(turn) ?: return null
        kept.edit().putLong("turn", turn + 1).putString("reminded", next.id).commit()
        return next
    }
    val reminded: String? get() = kept.getString("reminded", null)

    /** The one that was touched on the home screen. */
    @Volatile var touched: String? = null; private set
    fun touch(id: String?) { touched = id?.takeIf { asked -> current.value.all.any { it.id == asked } } }

    /** What a phone may have dropped is set again, and the list is renewed for who sees it outside the app. */
    suspend fun appOpened() {
        val reminds = current.value.settings.reminds
        if (reminds) AdviceReminder.schedule(context, current.value.settings)
        if (reminds || AdviceWidget.placed(context)) renew()
    }

    /** Asks the site for advices that were added since, once a day at most. */
    suspend fun renew() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - kept.getLong("asked", 0) in 0 until 20 * 3_600_000L) return@withContext
        try {
            val text = withPublisherResponse("${AppSupport.WEBSITE}advice.txt", readTimeoutMs = 12_000) { connection, code -> if (code == 200) connection.readPublisherBytes(LARGEST).toString(Charsets.UTF_8) else null } ?: return@withContext
            kept.edit().putLong("asked", now).apply()
            if (AdviceList.read(text) == null) return@withContext
            folder.mkdirs()
            SafeFile.write(renewed, text.toByteArray())
            val published = readPublished().items
            if (published != current.value.published) { current.update { State(published, it.own, it.settings) }; AdviceWidget.refresh(context) }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* What is there stays. It is asked for again the next time the app is opened. */ }
    }

    companion object {
        const val MOST_TIMES = 4
        val CHANGES = listOf(3, 6, 12, 24)
        private const val LARGEST = 512 * 1024
        @Volatile private var only: AdviceStore? = null
        fun from(context: Context): AdviceStore = only ?: synchronized(this) { only ?: AdviceStore(context.applicationContext).also { only = it } }

        fun stored(items: List<Advice>) = JSONArray(items.map { JSONObject().put("id", it.id).put("scene", it.scene.stored).put("text", it.texts.getValue("ar")) })
        fun own(rows: JSONArray): List<Advice> = rows.objects().mapNotNull { row ->
            val text = row.optString("text").trim().take(AdviceList.LONGEST)
            val id = row.optString("id").take(60)
            if (text.isEmpty() || !id.startsWith("own-")) null else Advice(id, AdviceScene.of(row.optString("scene"), id), mapOf("ar" to text), own = true)
        }
    }
}
