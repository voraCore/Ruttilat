package com.ruttilat.studio.data.news

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.khatma.KhatmaReminder
import com.ruttilat.studio.data.say
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Looks for news a few times a day while the app is closed, for whoever asked to be told of them. It reads the public list and says nothing about the phone. */
class NewsJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val store = NewsStore.from(this)
        if (!store.state.value.notifies) return false
        work = scope.launch {
            val read = store.renew(HOUR_MS)
            if (read) store.untold()?.let { tell(this@NewsJob, it) }
            jobFinished(params, !read)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    internal companion object {
        const val OPEN_NEWS = "com.ruttilat.studio.OPEN_NEWS"
        private const val JOB = 43
        private const val NOTIFICATION = 43
        private const val CHANNEL = "news"
        private const val HOUR_MS = 3_600_000L

        fun schedule(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            val planned = jobs.allPendingJobs.any { it.id == JOB }
            if (!on) { if (planned) jobs.cancel(JOB) }
            else if (!planned) runCatching { jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, NewsJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6 * HOUR_MS).setPersisted(true).build()) }
        }

        internal fun tell(context: Context, news: AppNews) {
            if (!KhatmaReminder.allowed(context)) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(CHANNEL, say(R.string.app_news), NotificationManager.IMPORTANCE_DEFAULT))
            val language = InterfaceText.language.tag
            val open = PendingIntent.getActivity(context, NOTIFICATION, Intent(context, MainActivity::class.java).setAction(OPEN_NEWS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context)
            manager.notify(NOTIFICATION, builder.setSmallIcon(R.drawable.ic_ruttilat_small).setContentTitle(news.title(language)).setContentText(news.body(language)).setStyle(Notification.BigTextStyle().bigText(news.body(language)))
                .setContentIntent(open).setAutoCancel(true).build())
        }
    }
}
