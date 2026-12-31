package com.ruttilat.studio.data.khatma

import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.sayCount
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.numerals

internal class WirdCard(val label: String, val title: String, val detail: String, val progress: Float?)

/** What the home screen says today. It reads the saved plan only. */
internal fun wirdCard(state: KhatmaState, today: Long): WirdCard {
    val khatma = state.active ?: return WirdCard(say(R.string.ruttilat), say(R.string.start_khatma), say(R.string.choose_where_begins_how_much_read), null)
    val counted = say(R.string.readings_khatma, khatma.done, khatma.days).numerals()
    val wird = khatma.current ?: return WirdCard(khatma.title, say(R.string.khatma_complete), counted, 1f)
    val streak = khatma.streak(today).takeIf { it > 1 }?.let { sayCount(R.plurals.streak_suffix, it) }.orEmpty()
    val standing = khatma.standing(today)
    if (khatma.finishedToday(today) && khatma.daysBehind(today) == 0) return WirdCard(standing ?: say(R.string.todays_reading_done), say(R.string.next_from, MushafStructure.surahName(wird.start.surah), wird.start.ayah).numerals(), counted + streak, khatma.progress)
    val label = standing ?: say(R.string.todays_reading, quartersLabel(wird.size))
    return WirdCard(label, say(R.string.from, MushafStructure.surahName(wird.start.surah), wird.start.ayah, MushafStructure.surahName(wird.end.surah), wird.end.ayah).numerals(), counted + streak, khatma.progress)
}

/** Today's wird on the home screen. Tapping it opens the page where reading stopped. */
class WirdWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = manager.updateAppWidget(ids, views(context))

    companion object {
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val placed = manager.getAppWidgetIds(ComponentName(context, WirdWidget::class.java))
            if (placed.isNotEmpty()) manager.updateAppWidget(placed, views(context))
        }

        private fun views(context: Context): RemoteViews {
            val card = wirdCard(KhatmaStore.from(context).state.value, localEpochDay())
            return RemoteViews(context.packageName, R.layout.widget_wird).apply {
                setInt(R.id.wird_root, "setLayoutDirection", if (InterfaceText.language.rightToLeft) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
                setTextViewText(R.id.wird_label, card.label)
                setTextViewText(R.id.wird_title, card.title)
                setTextViewText(R.id.wird_detail, card.detail)
                setViewVisibility(R.id.wird_progress, if (card.progress == null) View.GONE else View.VISIBLE)
                setProgressBar(R.id.wird_progress, 1_000, ((card.progress ?: 0f) * 1_000).toInt(), false)
                setOnClickPendingIntent(R.id.wird_root, PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java).setAction(KhatmaReminder.OPEN_WIRD)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
        }
    }
}
