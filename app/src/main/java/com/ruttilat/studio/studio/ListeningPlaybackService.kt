package com.ruttilat.studio.studio

import com.ruttilat.studio.ui.listening.voice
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
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.core.content.ContextCompat
import com.ruttilat.studio.MainActivity
import com.ruttilat.studio.R
import com.ruttilat.studio.RuttilatApplication
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningPlayback
import com.ruttilat.studio.ui.listening.ayahLabel
import com.ruttilat.studio.ui.listening.reciterPortrait
import com.ruttilat.studio.ui.listening.surahTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/** Publishes the same queue and controls that the activity uses on Android's media surfaces. */
internal class ListeningPlaybackService : Service() {
    private val model get() = (application as RuttilatApplication).listening
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val portrait by lazy { MediaReciterPortrait(application as RuttilatApplication, scope) }
    private lateinit var session: MediaSession
    private lateinit var preparationLock: PowerManager.WakeLock
    private lateinit var openPlayer: PendingIntent
    private var pausedTimeout: Job? = null
    private var closing = false
    private var published: ListeningPlayback? = null
    private var publishedArt: Bitmap? = null
    private var clockPublishedAt = 0L
    /** A touch outside the app came before the player was there. What it asked for is being made ready. */
    private var waiting = false
    private var following: Job? = null
    /** Only a drawn screen tells who waits for a state that it was written. A touch on the home screen begins this service where no screen was drawn, so it tells it itself. */
    private val telling = java.util.concurrent.atomic.AtomicBoolean()
    private val written = Snapshot.registerGlobalWriteObserver {
        if (telling.compareAndSet(false, true)) scope.launch(Dispatchers.Main) { telling.set(false); Snapshot.sendApplyNotifications() }
    }

    override fun onCreate() {
        super.onCreate()
        createAudioChannel(CHANNEL, say(R.string.player_channel))
        preparationLock = getSystemService(PowerManager::class.java).newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, "$packageName:listening-preparation",
        ).apply { setReferenceCounted(false) }
        openPlayer = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).setAction(OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PENDING_FLAGS)
        session = MediaSession(this, "RuttilatListening").apply {
            setSessionActivity(openPlayer)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = model.resumePlayback()
                override fun onPause() = model.pausePlayback()
                override fun onStop() = model.stopPlayback()
                override fun onSkipToPrevious() = model.previous()
                override fun onSkipToNext() = model.next()
                override fun onSeekTo(pos: Long) = model.seek(pos)
                override fun onCustomAction(action: String, extras: Bundle?) {
                    if (action == STOP) model.stopPlayback()
                }
            })
        }
        promote()
    }

    /** The player is followed from the first command on: only then is it known whether something is still to come. */
    private fun follow() {
        if (following != null) return
        following = scope.launch {
            snapshotFlow { Triple(model.playback, portrait.bitmap, model.usesMediaService) }.collect { (state, _, enabled) ->
                if (!enabled || state.track == null || state.phase == ListeningPhase.ENDED || state.phase == ListeningPhase.ERROR) {
                    if (!waiting) finish()
                } else if (!closing) {
                    portrait.select(state.track.reciterPortrait())
                    publish(state, portrait.bitmap)
                    val preparing = state.phase == ListeningPhase.LOADING && state.willPlay
                    if (preparing && !preparationLock.isHeld) preparationLock.acquire(45_000L)
                    if (!preparing && preparationLock.isHeld) preparationLock.release()
                    updatePauseTimeout(state.showsPause || state.willPlay)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (closing && model.playback.track != null && model.playback.willPlay) promote()
        val action = intent?.action
        val list = intent?.getStringExtra(LIST_ID)
        if (action == LIST && list != null) prepare { startList(list) }
        else if (action in setOf(PLAY, NEXT, PREVIOUS) && model.playback.track == null) prepare { resume(checkNotNull(action)) }
        else when (action) {
            PLAY -> model.resumePlayback()
            PAUSE -> model.pausePlayback()
            PREVIOUS -> model.previous()
            NEXT -> model.next()
            STOP -> model.stopPlayback()
        }
        follow()
        return START_NOT_STICKY
    }

    /** What was touched on the home screen is found first, and the service stays for as long as that takes. */
    private fun prepare(work: suspend () -> Unit) {
        waiting = true
        scope.launch {
            try { withTimeoutOrNull(20_000) { work() } } finally { waiting = false }
            if (model.playback.track == null) finish()
        }
    }
    private suspend fun resume(action: String) {
        snapshotFlow { model.loadingResume }.first { !it }
        if (model.playback.track == null) return
        when (action) { NEXT -> model.next(); PREVIOUS -> model.previous() }
        model.resumePlayback()
    }
    private suspend fun startList(id: String) {
        snapshotFlow { model.loadingResume }.first { !it }
        // The list that is in hand is paused and continued. One that came to its end begins again.
        if (model.playingSavedPlaylistId == id && model.playback.track != null && model.playback.phase !in setOf(ListeningPhase.ENDED, ListeningPhase.ERROR)) { model.playPause(); return }
        model.enter()
        snapshotFlow { model.playlists }.first { it is ListeningLoad.Ready || it is ListeningLoad.Error }
        model.playSavedPlaylist(id)
    }

    private fun promote() {
        closing = false
        startingOrRunning = true
        published = null
        portrait.select(model.playback.track?.reciterPortrait())
        session.isActive = true
        startAudioForeground(NOTIFICATION_ID, notification(model.playback, portrait.bitmap))
    }

    private fun updatePauseTimeout(playing: Boolean) {
        if (playing) {
            pausedTimeout?.cancel()
            pausedTimeout = null
        } else if (pausedTimeout == null) {
            pausedTimeout = scope.launch {
                delay(5 * 60 * 1_000L)
                finish()
            }
        }
    }

    // Notifications attached to an active media session are exempt from the Android 13 permission.
    @SuppressLint("NotificationPermission")
    private fun publish(state: ListeningPlayback, art: Bitmap?) {
        val track = state.track ?: return
        val last = published
        val changed = state.copy(positionMs = 0) != last?.copy(positionMs = 0) || art !== publishedArt
        val now = SystemClock.elapsedRealtime()
        if (!changed && state.phase == ListeningPhase.PLAYING && now - clockPublishedAt < 1_000) return
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (state.hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (state.hasPrevious || state.canSeek) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (state.canSeek) actions = actions or PlaybackState.ACTION_SEEK_TO

        val platformState = when (state.phase) {
            ListeningPhase.LOADING -> if (state.willPlay) PlaybackState.STATE_BUFFERING else PlaybackState.STATE_PAUSED
            ListeningPhase.PLAYING -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        if (last?.track != track || last?.durationMs != state.durationMs || last?.canSeek != state.canSeek || art !== publishedArt) {
            session.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.surahTitle)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, track.surahTitle)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, listOfNotNull(track.ayahLabel, track.voice).joinToString(" · "))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.voice)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track.sourceName)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, if (state.canSeek) state.durationMs else -1)
                .build())
        }
        session.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(platformState, if (state.canSeek) state.positionMs else PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                if (state.phase == ListeningPhase.PLAYING) 1f else 0f, now)
            .addCustomAction(STOP, say(R.string.stop_recitation), android.R.drawable.ic_menu_close_clear_cancel)
            .build())
        if (changed) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(state, art))
        PlayerWidget.tell(this, track, state.showsPause, state.hasNext, model.playingSavedPlaylistId)
        clockPublishedAt = now
        published = state
        publishedArt = art
    }

    private fun notification(state: ListeningPlayback, art: Bitmap?): Notification {
        val track = state.track
        val builder = audioNotification(CHANNEL)
            .setSmallIcon(R.drawable.ic_ruttilat_small)
            .setLargeIcon(art)
            .setContentTitle(track?.surahTitle ?: say(R.string.player_channel))
            .setContentText(if (state.phase == ListeningPhase.LOADING) say(R.string.preparing_recitation)
                else listOfNotNull(track?.ayahLabel, track?.voice).joinToString(" · "))
            .setContentIntent(openPlayer)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(state.showsPause)
        val controls = buildList {
            if (state.hasPrevious || state.canSeek) add(control(PREVIOUS, android.R.drawable.ic_media_previous, say(R.string.previous_recitation)))
            add(if (state.showsPause) control(PAUSE, android.R.drawable.ic_media_pause, say(R.string.pause))
                else control(PLAY, android.R.drawable.ic_media_play, say(R.string.continue_recitation_player)))
            if (state.hasNext) add(control(NEXT, android.R.drawable.ic_media_next, say(R.string.next_recitation)))
        }
        controls.forEach(builder::addAction)
        return builder.addAction(control(STOP, android.R.drawable.ic_menu_close_clear_cancel, say(R.string.stop_recitation)))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(*controls.indices.toList().toIntArray()))
            .build()
    }

    private fun control(action: String, icon: Int, label: String): Notification.Action =
        Notification.Action.Builder(icon, label, PendingIntent.getService(this, action.hashCode(),
            Intent(this, ListeningPlaybackService::class.java).setAction(action), PENDING_FLAGS)).build()

    private fun finish() {
        if (closing) return
        closing = true
        startingOrRunning = false
        pausedTimeout?.cancel()
        pausedTimeout = null
        if (preparationLock.isHeld) preparationLock.release()
        session.isActive = false
        PlayerWidget.tell(this, null, playing = false, next = false, list = null)
        androidx.core.app.ServiceCompat.stopForeground(this, androidx.core.app.ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        model.taskRemoved()
        finish()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (!closing) {
            startingOrRunning = false
            model.pausePlayback()
        }
        written.dispose()
        scope.cancel()
        if (preparationLock.isHeld) preparationLock.release()
        session.release()
        super.onDestroy()
    }

    companion object {
        const val OPEN_PLAYER = "com.ruttilat.studio.listening.OPEN"
        private const val CHANNEL = "ruttilat.listening.audio"
        private const val NOTIFICATION_ID = 2102
        private const val PENDING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        /** A touch on the home screen. It begins the player where nothing of the app runs yet. */
        fun touched(context: Context, action: String, filled: Boolean = false): PendingIntent {
            val intent = Intent(context, ListeningPlaybackService::class.java).setAction(action)
            // The launcher adds which row was touched, and can change nothing else: the intent names its only receiver.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (!filled) PendingIntent.FLAG_IMMUTABLE else if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            return if (android.os.Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(context, action.hashCode(), intent, flags) else PendingIntent.getService(context, action.hashCode(), intent, flags)
        }
        const val PLAY = "com.ruttilat.studio.listening.PLAY"
        const val PAUSE = "com.ruttilat.studio.listening.PAUSE"
        const val PREVIOUS = "com.ruttilat.studio.listening.PREVIOUS"
        const val NEXT = "com.ruttilat.studio.listening.NEXT"
        const val LIST = "com.ruttilat.studio.listening.LIST"
        const val LIST_ID = "list"
        private const val STOP = "com.ruttilat.studio.listening.STOP"
        private var startingOrRunning = false

        fun start(context: Context): Boolean {
            if (startingOrRunning) return true
            return runCatching {
                ContextCompat.startForegroundService(context, Intent(context, ListeningPlaybackService::class.java))
                startingOrRunning = true
            }.isSuccess
        }
    }
}
