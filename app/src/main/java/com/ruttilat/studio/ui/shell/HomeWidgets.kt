package com.ruttilat.studio.ui.shell

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.ruttilat.studio.R
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.say

/** Whether the home screen takes a widget that is offered from inside an app. */
internal fun canPinWidgets(context: Context): Boolean = Build.VERSION.SDK_INT >= 26 && AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

/** Asks the home screen to take this widget. The phone itself asks the person. */
internal fun pinWidget(context: Context, widget: Class<out AppWidgetProvider>) {
    val asked = Build.VERSION.SDK_INT >= 26 && runCatching { AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, widget), null, null) }.getOrDefault(false)
    if (!asked) Notices.tell(say(R.string.home_takes_no_widgets))
}
