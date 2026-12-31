package com.ruttilat.studio.data.khatma

import android.content.Context
import com.ruttilat.studio.data.mushaf.MushafEdition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

/** Local calendar days, counted without java.time so Android 6 needs no desugaring. */
fun localEpochDay(calendar: Calendar = Calendar.getInstance()): Long =
    (calendar.timeInMillis + calendar.timeZone.getOffset(calendar.timeInMillis)).floorDiv(86_400_000L)

/** One owner for the active khatma, shared by the activity and the reminder receiver. */
class KhatmaStore private constructor(context: Context) {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences("ruttilat.khatma.v1", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(KhatmaCodec.decode(preferences.getString("state", null)))
    val state = mutableState.asStateFlow()

    @Synchronized private fun change(transform: (KhatmaState) -> KhatmaState) {
        val next = transform(mutableState.value)
        if (next == mutableState.value) return
        mutableState.value = next
        preferences.edit().putString("state", KhatmaCodec.encode(next)).apply()
        WirdWidget.refresh(context)
    }

    fun start(khatma: Khatma) {
        change { it.copy(active = khatma) }
        KhatmaReminder.schedule(context, khatma.reminderMinutes)
    }

    /** Adds a saved plan only where none is under way. Finished khatmas join the list once. */
    fun restore(saved: KhatmaState) {
        change { state -> KhatmaState(state.active ?: saved.active, (state.finished + saved.finished).distinctBy { it.title to it.startedOn }.sortedByDescending { it.finishedOn }.take(100)) }
        KhatmaReminder.schedule(context, state.value.active?.takeUnless { it.complete }?.reminderMinutes)
    }

    private fun update(transform: (Khatma) -> Khatma) = change { state -> state.copy(active = state.active?.let(transform)) }

    /** Returns true when this wird closed the khatma. */
    fun finishWird(today: Long = localEpochDay()): Boolean {
        val before = state.value.active ?: return false
        if (before.complete) return false
        update { it.finishWird(today) }
        if (state.value.active?.complete == true) KhatmaReminder.schedule(context, null)
        return state.value.active?.complete == true
    }

    fun undoWird() {
        update(Khatma::undoWird)
        KhatmaReminder.schedule(context, state.value.active?.reminderMinutes)
    }
    fun setPrint(print: MushafEdition) = update { it.inPrint(print) }
    fun shiftToToday(today: Long = localEpochDay()) = update { it.shiftToToday(today) }
    fun mergeMissed(today: Long = localEpochDay()) = update { it.mergeMissed(today) }
    fun rememberPage(page: Int) = update { if (it.current?.pages?.contains(page) == true) it.copy(resumePage = page) else it }

    fun setReminder(minutes: Int?) {
        update { it.copy(reminderMinutes = minutes) }
        KhatmaReminder.schedule(context, minutes.takeIf { state.value.active != null })
    }

    fun archive() {
        change { state ->
            val done = state.active?.takeIf { it.complete } ?: return@change state
            KhatmaState(null, (listOf(FinishedKhatma(done.title, done.startedOn, done.finishedOn.last(), done.days)) + state.finished).take(100))
        }
        KhatmaReminder.schedule(context, null)
    }

    /** A khatma that was ended by mistake goes on, unless another one has begun. */
    fun takeUp(khatma: Khatma) {
        change { if (it.active == null) it.copy(active = khatma) else it }
        KhatmaReminder.schedule(context, state.value.active?.takeUnless { it.complete }?.reminderMinutes)
    }

    fun abandon() {
        change { it.copy(active = null) }
        KhatmaReminder.schedule(context, null)
    }

    companion object {
        @Volatile private var shared: KhatmaStore? = null
        fun from(context: Context): KhatmaStore = shared ?: synchronized(this) { shared ?: KhatmaStore(context).also { shared = it } }
    }
}
