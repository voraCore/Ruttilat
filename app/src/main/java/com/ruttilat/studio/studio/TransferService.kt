package com.ruttilat.studio.studio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount
import com.ruttilat.studio.data.numerals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Work someone asked for and may leave the app during: a download, or a film being written. [pause] is null where stopping would lose it. */
internal class Transfer(val title: String, val done: Int, val total: Int, val pause: (() -> Unit)?) {
    fun same(other: Transfer?) = other != null && title == other.title && done == other.done && total == other.total
}

/** Downloads in progress, whoever owns them. While there is one, the service keeps it alive outside the app. */
internal object ActiveTransfers {
    private val current = MutableStateFlow<Map<String, Transfer>>(emptyMap())
    val state = current.asStateFlow()
    @Volatile private var application: Context? = null
    @Volatile var kept = false; internal set

    fun attach(context: Context) { application = context.applicationContext }

    fun set(key: String, transfer: Transfer?) {
        val before = current.value
        if (transfer == null && key !in before || transfer?.same(before[key]) == true) return
        current.update { if (transfer == null) it - key else it + (key to transfer) }
        if (transfer != null && !kept) application?.let { context ->
            // Refused when the app is already in the background; the owner then pauses as it leaves the screen.
            kept = runCatching { ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java)) }.isSuccess
        }
    }

    fun pauseAll() = state.value.values.forEach { it.pause?.invoke() }
}

/** Shows the downloads being kept and stops with the last of them. It holds no download itself. */
internal class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, say(R.string.downloads), NotificationManager.IMPORTANCE_LOW).apply { description = say(R.string.progress_recitation_mushaf_downloads); setShowBadge(false) })
        scope.launch { ActiveTransfers.state.sample(500).collect { transfers -> if (transfers.isEmpty()) finish() else getSystemService(NotificationManager::class.java).notify(ID, notification(transfers.values.toList())) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PAUSE) { ActiveTransfers.pauseAll(); return START_NOT_STICKY }
        val shown = runCatching {
            ServiceCompat.startForeground(this, ID, notification(ActiveTransfers.state.value.values.toList()), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.isSuccess
        ActiveTransfers.kept = shown
        if (!shown || ActiveTransfers.state.value.isEmpty()) finish()
        return START_NOT_STICKY
    }

    /** The system allows a limited time a day. What has arrived stays, and the person continues when they like. */
    override fun onTimeout(startId: Int, fgsType: Int) { ActiveTransfers.pauseAll(); finish() }

    override fun onDestroy() {
        ActiveTransfers.kept = false
        scope.cancel()
        super.onDestroy()
    }

    private fun finish() {
        ActiveTransfers.kept = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(transfers: List<Transfer>): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE)
        val total = transfers.sumOf { it.total }
        val done = transfers.sumOf { it.done }
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_ruttilat_small).setContentTitle(transfers.singleOrNull()?.title ?: if (transfers.isEmpty()) say(R.string.downloads) else sayCount(R.plurals.running_downloads, transfers.size))
            .setContentText(when { transfers.any { it.pause == null } -> say(R.string.percent, done * 100 / total.coerceAtLeast(1)).numerals(); total > 1 -> say(R.string.count_of_total, done, total).numerals(); else -> say(R.string.downloading_downloads) }).setProgress(total, done, total <= 1).setContentIntent(open)
            .apply { if (transfers.any { it.pause != null }) addAction(0, say(R.string.pause_download), pause) }.setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED).build()
    }

    private companion object { const val CHANNEL = "transfers"; const val ID = 7_301; const val PAUSE = "com.ruttilat.studio.PAUSE_TRANSFERS" }
}
