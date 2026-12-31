package com.ruttilat.studio.data.advice

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.khatma.KhatmaReminder
import com.ruttilat.studio.data.say
import java.util.Calendar

/** An advice at the times the person chose, and none until they are chosen. It is made on the device from what is already there. */
internal object AdviceReminder {
    const val OPEN_REMINDED = "com.ruttilat.studio.OPEN_REMINDED_ADVICE"
    const val OPEN_SHOWN = "com.ruttilat.studio.OPEN_ADVICE"
    const val ADVICE = "advice"
    internal const val REMIND = "com.ruttilat.studio.ADVICE_REMINDER"
    private const val CHANNEL = "advice"
    private const val NOTIFICATION = 42

    fun schedule(context: Context, settings: AdviceSettings) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(context, 3, Intent(context, AdviceReceiver::class.java).setAction(REMIND), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarms.cancel(intent)
        if (!settings.reminds) return
        val now = Calendar.getInstance()
        settings.times.minOfOrNull { KhatmaReminder.nextOccurrence(it, now) }?.let { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it, intent) }
    }

    /** A picture of the advice, with its words beside it for who hears them read out. */
    internal fun remind(context: Context, advice: Advice) {
        if (!KhatmaReminder.allowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, say(R.string.advice), NotificationManager.IMPORTANCE_DEFAULT))
        val words = advice.plain(InterfaceText.language.tag).lines().filter { it.isNotBlank() }
        val picture = AdvicePicture(context).bitmap(advice, 1080, 720)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context)
        manager.notify(NOTIFICATION, builder.setSmallIcon(R.drawable.ic_ruttilat_small).setContentTitle(words.first()).setContentText(words.drop(1).joinToString(" ").ifEmpty { null })
            .setStyle(Notification.BigPictureStyle().bigPicture(picture).setBigContentTitle(words.first()))
            .setContentIntent(open(context, OPEN_REMINDED)).setAutoCancel(true).build())
    }

    /** [advice] is the one that is seen where it is touched, since widgets of two sizes may show two of them. */
    internal fun open(context: Context, action: String, advice: String? = null, widget: Int = 0): PendingIntent = PendingIntent.getActivity(context, action.hashCode() + widget, Intent(context, MainActivity::class.java).setAction(action).putExtra(ADVICE, advice)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

/** Shows the advice whose time has come and sets the next one. It never starts sound, network or a service. */
class AdviceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = AdviceStore.from(context)
        when (intent.action) {
            AdviceReminder.REMIND -> if (store.state.value.settings.reminds) store.nextReminder()?.let { AdviceReminder.remind(context, it) }
            AdviceWidget.AHEAD -> { store.ahead(); return }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return
        }
        AdviceReminder.schedule(context, store.state.value.settings)
    }
}
