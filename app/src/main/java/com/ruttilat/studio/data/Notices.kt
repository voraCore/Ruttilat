package com.ruttilat.studio.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ruttilat.studio.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One short line about what just happened. */
data class Notice(val text: String, val undoable: Boolean = false)

/**
 * What was done is said once, in one place, wherever it was done. A deletion is said with a way back, and becomes final when the line
 * leaves, when another deletion follows it, or when the app is opened anew.
 */
object Notices {
    private class Offer(val key: String?, val undo: suspend () -> Unit, val forget: suspend () -> Unit)

    private const val READING_MS = 3_600L
    private const val UNDO_MS = 8_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val waiting = ArrayDeque<String>()
    private var offers = emptyList<Offer>()
    private var timer: Job? = null

    var current by mutableStateOf<Notice?>(null); private set

    /** The time the person asked the system to leave a message on the screen. */
    var patience: (ms: Long, hasButton: Boolean) -> Long = { ms, _ -> ms }

    /** May be called from any thread, as a download ends on its own. */
    fun tell(text: String) {
        scope.launch {
            // A way back is not taken from under the finger by news that can wait.
            if (offers.isNotEmpty()) { if (waiting.size < 3 && text !in waiting) waiting += text }
            else show(Notice(text), READING_MS)
        }
    }

    /** Two deletions made by one press share a [key], and are taken back together. */
    fun offer(text: String, key: String? = null, undo: suspend () -> Unit, forget: suspend () -> Unit = {}) {
        val offer = Offer(key, undo, forget)
        if (key != null && offers.any { it.key == key }) offers = offers + offer
        else { settle(); offers = listOf(offer) }
        show(Notice(text, true), UNDO_MS)
    }

    fun undo() {
        val taken = offers.ifEmpty { return }
        offers = emptyList()
        timer?.cancel()
        current = null
        scope.launch {
            val back = taken.asReversed().map { offer ->
                try { offer.undo(); true } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { false }
            }
            tell(say(if (back.all { it }) R.string.put_back else R.string.could_not_put_back))
        }
    }

    /** Ends the way back now. The line itself may still be read. */
    fun settle() {
        val done = offers.ifEmpty { return }
        offers = emptyList()
        current = current?.copy(undoable = false)
        scope.launch { done.forEach { offer -> runCatching { offer.forget() } } }
    }

    private fun show(notice: Notice, ms: Long) {
        current = notice
        timer?.cancel()
        timer = scope.launch { delay(patience(ms, notice.undoable)); settle(); leave() }
    }

    private fun leave() {
        timer?.cancel()
        current = null
        waiting.removeFirstOrNull()?.let { show(Notice(it), READING_MS) }
    }
}
