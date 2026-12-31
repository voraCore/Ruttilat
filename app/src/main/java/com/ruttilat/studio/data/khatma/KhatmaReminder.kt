package com.ruttilat.studio.data.khatma

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.say
import java.util.Calendar

/** One inexact daily alarm, set only after the reader turns the reminder on. Nothing leaves the device. */
object KhatmaReminder {
    const val OPEN_WIRD = "com.ruttilat.studio.OPEN_WIRD"
    internal const val REMIND = "com.ruttilat.studio.KHATMA_REMINDER"
    private const val CHANNEL = "khatma-reminder"
    private const val NOTIFICATION = 41

    fun allowed(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun schedule(context: Context, minutes: Int?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, KhatmaReminderReceiver::class.java).setAction(REMIND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarms.cancel(intent)
        if (minutes == null) return
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextOccurrence(minutes, Calendar.getInstance()), intent)
    }

    internal fun nextOccurrence(minutes: Int, now: Calendar): Long {
        val next = now.clone() as Calendar
        next.set(Calendar.HOUR_OF_DAY, minutes / 60)
        next.set(Calendar.MINUTE, minutes % 60)
        next.set(Calendar.SECOND, 0)
        next.set(Calendar.MILLISECOND, 0)
        if (next.timeInMillis <= now.timeInMillis) next.add(Calendar.DATE, 1)
        return next.timeInMillis
    }

    internal fun remind(context: Context, khatma: Khatma) {
        val wird = khatma.current ?: return
        if (!allowed(context) || khatma.finishedToday(localEpochDay())) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(CHANNEL, say(R.string.daily_reading_reminder), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java).setAction(OPEN_WIRD)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context)
        manager.notify(NOTIFICATION, builder.setSmallIcon(R.drawable.ic_ruttilat_small)
            .setContentTitle(say(R.string.todays_reading, quartersLabel(wird.size)))
            .setContentText(say(R.string.starts_from_surah, MushafStructure.surahName(wird.start.surah)))
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

/** Reads the saved plan and re-arms the next day. It never starts audio, network or a service. */
class KhatmaReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WirdWidget.refresh(context)
        val khatma = KhatmaStore.from(context).state.value.active ?: return
        when (intent.action) {
            KhatmaReminder.REMIND -> KhatmaReminder.remind(context, khatma)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return
        }
        KhatmaReminder.schedule(context, khatma.reminderMinutes.takeUnless { khatma.complete })
    }
}
