package com.ruttilat.studio.data.advice

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import kotlin.math.max

/** An advice on the home screen. It changes by itself, or when the person asks for another. */
class AdviceWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { show(context, manager, it) }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = show(context, manager, id)

    companion object {
        internal const val AHEAD = "com.ruttilat.studio.NEXT_ADVICE"

        fun placed(context: Context): Boolean = AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, AdviceWidget::class.java))?.isNotEmpty() == true

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            manager.getAppWidgetIds(ComponentName(context, AdviceWidget::class.java)).forEach { show(context, manager, it) }
        }

        private fun show(context: Context, manager: AppWidgetManager, id: Int) {
            val options = manager.getAppWidgetOptions(id)
            val upright = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            val density = context.resources.displayMetrics.density
            // The launcher says the narrowest and the widest it may become. Which of them is shown depends on how the phone is held.
            fun side(option: String, otherwise: Int) = options.getInt(option, otherwise).takeIf { it > 0 } ?: otherwise
            val width = side(if (upright) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 280) * density
            val height = side(if (upright) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180) * density
            val less = (MOST / max(width, height)).coerceAtMost(1f)
            val corner = if (Build.VERSION.SDK_INT >= 31) context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) else 24 * density
            val wide = (width * less).toInt().coerceAtLeast(120)
            val high = (height * less).toInt().coerceAtLeast(80)
            val notes = height > 200 * density
            val drawing = AdvicePicture(context)
            // A long text stays on the page where the widget is too small for it.
            val advice = AdviceStore.from(context).shown { drawing.legible(it, wide, high, density * less, notes) } ?: return
            val picture = drawing.bitmap(advice, wide, high, corner * less, notes)
            manager.updateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_advice).apply {
                setImageViewBitmap(R.id.advice_picture, picture)
                setContentDescription(R.id.advice_picture, advice.plain(InterfaceText.language.tag))
                setContentDescription(R.id.advice_next, say(R.string.another_advice))
                setOnClickPendingIntent(R.id.advice_picture, AdviceReminder.open(context, AdviceReminder.OPEN_SHOWN, advice.id, id))
                setOnClickPendingIntent(R.id.advice_next, PendingIntent.getBroadcast(context, 4, Intent(context, AdviceReceiver::class.java).setAction(AHEAD), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            })
        }
        /** The longest side of the picture, so that it always fits in what may be sent to the launcher. */
        private const val MOST = 1000f
    }
}
