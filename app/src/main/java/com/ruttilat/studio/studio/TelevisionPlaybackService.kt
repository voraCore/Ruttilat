package com.ruttilat.studio.studio

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.RuttilatApplication
import com.ruttilat.studio.data.TelevisionSessionController
import com.ruttilat.studio.data.TelevisionSessionState
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.listening.ReciterPortrait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps the existing local narration queue alive; never creates a second player or network stream.
 * The optional session ends on task removal, explicit stop, range completion or ViewModel release.
 * Android media controls always command the timeline controller, not its decoder directly. */
class TelevisionPlaybackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val portrait by lazy { MediaReciterPortrait(application as RuttilatApplication, scope) }
    private var observation: Job? = null
    private lateinit var session: MediaSession
    private lateinit var wakeLock: PowerManager.WakeLock
    private var observed: Owner? = null
    private var lastNotification: List<Any?>? = null
    private var lastClockUpdate = 0L
    private var wakeLockRenewAt = 0L
    private var shutdownRequested = false

    override fun onCreate() {
        super.onCreate()
        running = this
        createAudioChannel(CHANNEL, say(R.string.quran_television_sound), say(R.string.controls_television_recitation))
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "$packageName:television-audio").apply { setReferenceCounted(false) }
        session = MediaSession(this, "RuttilatTelevision").apply {
            setSessionActivity(openAppIntent())
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { owner?.television?.setPlaying(true) }
                override fun onPause() { owner?.television?.setPlaying(false) }
                override fun onSkipToNext() { owner?.television?.goNext() }
                override fun onSkipToPrevious() { owner?.television?.goPrevious() }
                override fun onFastForward() { owner?.television?.goVerse(1) }
                override fun onRewind() { owner?.television?.goVerse(-1) }
                override fun onStop() { owner?.onStop?.invoke() }
            })
            isActive = true
        }
        // Promote synchronously, including preparation, before accepting background audio focus.
        val current = owner
        startAudioForeground(NOTIFICATION, notification(current, current?.television?.state?.value,
            current?.playback?.state?.value ?: StudioPlaybackState(), null))
        if (current == null) finish() else observe(current)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val current = owner
        if (current == null) { finish(); return START_NOT_STICKY }
        shutdownRequested = false
        if (observed !== current) observe(current)
        when (intent?.action) {
            PLAY -> current.television.setPlaying(true)
            PAUSE -> current.television.setPlaying(false)
            NEXT -> current.television.goNext()
            PREVIOUS -> current.television.goPrevious()
            STOP -> current.onStop()
        }
        return START_NOT_STICKY // Process death must never silently restart an ephemeral TV cycle.
    }

    // Every update uses MediaStyle with this active MediaSession; Android exempts
    // media-session notifications from POST_NOTIFICATIONS (API 33+).
    @SuppressLint("NotificationPermission")
    private fun observe(current: Owner) {
        observation?.cancel()
        observed = current
        lastNotification = null
        observation = scope.launch {
            combine(current.playback.state, current.television.state, snapshotFlow { portrait.bitmap }) { audio, tv, _ ->
                audio to tv
            }.collect { (audio, tv) ->
                if (owner !== current) return@collect
                if (!tv.active || tv.finished) { detach(current.playback); return@collect }
                // Wake only for actual playback or bounded current/successor preparation, never while idle.
                val working = audio.playing || tv.preparing || tv.prefetching
                val now = SystemClock.elapsedRealtime()
                if (working && (!wakeLock.isHeld || now >= wakeLockRenewAt)) {
                    wakeLock.acquire(10 * 60 * 1_000L)
                    wakeLockRenewAt = now + 5 * 60 * 1_000L
                }
                if (!working && wakeLock.isHeld) wakeLock.release()
                val description = current.description(tv)
                portrait.select(tv.configuration?.let { queue ->
                    val reader = queue.studioReciter
                    ReciterPortrait(reader?.sourceId ?: "quran.com", reader?.editionId ?: queue.reciterId.toString(), description.second)
                })
                val art = portrait.bitmap
                val stamp = listOf(description, art, audio.playing, audio.buffering, audio.error, tv.preparing, tv.error, audio.durationMs, tv.item)
                if (stamp != lastNotification || now - lastClockUpdate >= 1_000) {
                    val state = when {
                        tv.error != null || audio.error != null -> PlaybackState.STATE_ERROR
                        tv.preparing || audio.buffering -> PlaybackState.STATE_BUFFERING
                        audio.playing -> PlaybackState.STATE_PLAYING
                        else -> PlaybackState.STATE_PAUSED
                    }
                    session.setPlaybackState(PlaybackState.Builder()
                        .setActions(PlaybackState.ACTION_STOP or if (audio.playing || tv.currentProject != null && !tv.preparing)
                            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND else 0L
                            or (if (current.television.nextItem() != null) PlaybackState.ACTION_SKIP_TO_NEXT else 0L)
                            or (if (current.television.previousItem() != null) PlaybackState.ACTION_SKIP_TO_PREVIOUS else 0L))
                        .setState(state, audio.positionMs, if (audio.playing && !audio.buffering && !tv.preparing) 1f else 0f, now)
                        .setErrorMessage(tv.error ?: audio.error).build())
                    lastClockUpdate = now
                }
                if (stamp != lastNotification) {
                    session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, description.first)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, description.second)
                        .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                        .putLong(MediaMetadata.METADATA_KEY_DURATION, audio.durationMs).build())
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(current, tv, audio, art))
                    lastNotification = stamp
                }
            }
        }
    }

    private fun notification(current: Owner?, tv: TelevisionSessionState?, audio: StudioPlaybackState, art: Bitmap?): Notification {
        val description = if (current != null && tv != null) current.description(tv) else say(R.string.quran_television) to say(R.string.preparing_recitation)
        val detail = tv?.error ?: audio.error ?: when {
            tv?.preparing == true -> tv.status ?: say(R.string.preparing_recitation)
            audio.buffering -> say(R.string.waiting_next_page)
            audio.playing -> description.second.ifBlank { say(R.string.playing) }
            else -> say(R.string.paused_notification)
        }
        val builder = audioNotification(CHANNEL)
            .setSmallIcon(R.drawable.ic_ruttilat_small)
            .setLargeIcon(art)
            .setContentTitle(description.first).setContentText(detail)
            .setContentIntent(openAppIntent()).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT).setOnlyAlertOnce(true).setShowWhen(false)
            .setOngoing(audio.playing || tv?.preparing == true)
        val canToggle = audio.playing || tv?.currentProject != null && !tv.preparing
        val previous = tv != null && current?.television?.previousItem() != null
        val next = tv != null && current?.television?.nextItem() != null
        if (previous) builder.addAction(Notification.Action.Builder(android.R.drawable.ic_media_previous, say(R.string.previous_surah), command(PREVIOUS)).build())
        if (canToggle) builder.addAction(Notification.Action.Builder(
                if (audio.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (audio.playing) say(R.string.pause) else say(R.string.resume), command(if (audio.playing) PAUSE else PLAY)).build())
        if (next) builder.addAction(Notification.Action.Builder(android.R.drawable.ic_media_next, say(R.string.next_surah), command(NEXT)).build())
        val shown = listOf(previous, canToggle, next).count { it }
        return builder.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,
                say(R.string.stop_television), command(STOP)).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(*(if (shown > 0) IntArray(shown) { it } else intArrayOf(0))))
            .build()
    }

    private fun command(action: String): PendingIntent = PendingIntent.getService(this, action.hashCode(),
        Intent(this, TelevisionPlaybackService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun finish() {
        shutdownRequested = true
        observation?.cancel(); observation = null
        if (::wakeLock.isInitialized && wakeLock.isHeld) wakeLock.release()
        androidx.core.app.ServiceCompat.stopForeground(this, androidx.core.app.ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) { owner?.onStop?.invoke(); finish() }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        if (running === this) {
            running = null
            // A system shutdown of the service must not leave unprotected background playback.
            // A deliberate old shutdown must not erase a quickly re-enabled session's new owner.
            if (!shutdownRequested && owner === observed) { owner?.playback?.pause(); owner = null }
        }
        scope.cancel()
        if (::wakeLock.isInitialized && wakeLock.isHeld) wakeLock.release()
        if (::session.isInitialized) session.release()
        super.onDestroy()
    }

    private data class Owner(val playback: StudioPlaybackController, val television: TelevisionSessionController,
        val description: (TelevisionSessionState) -> Pair<String, String>, val onStop: () -> Unit)

    companion object {
        private const val CHANNEL = "ruttilat.television.audio"
        private const val NOTIFICATION = 2101
        private const val PLAY = "com.ruttilat.studio.television.PLAY"
        private const val PAUSE = "com.ruttilat.studio.television.PAUSE"
        private const val NEXT = "com.ruttilat.studio.television.NEXT"
        private const val PREVIOUS = "com.ruttilat.studio.television.PREVIOUS"
        private const val STOP = "com.ruttilat.studio.television.STOP"
        private var owner: Owner? = null
        private var running: TelevisionPlaybackService? = null

        fun isAttached(playback: StudioPlaybackController): Boolean = owner?.playback === playback

        fun attach(context: Context, playback: StudioPlaybackController, television: TelevisionSessionController,
            description: (TelevisionSessionState) -> Pair<String, String>, onStop: () -> Unit): Boolean {
            if (owner?.playback === playback && owner?.television === television) return true
            owner = Owner(playback, television, description, onStop)
            return runCatching {
                ContextCompat.startForegroundService(context, Intent(context, TelevisionPlaybackService::class.java))
                true
            }.getOrElse { owner = null; false }
        }

        fun detach(playback: StudioPlaybackController) {
            if (owner?.playback !== playback) return
            owner = null
            // One that was asked for and has not appeared yet must still reach the foreground, or Android ends the app. It finds no owner and leaves by itself.
            running?.finish()
        }
    }
}
