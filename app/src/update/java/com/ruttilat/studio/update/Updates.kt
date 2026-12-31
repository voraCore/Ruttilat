package com.ruttilat.studio.update

import android.app.Activity
import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal sealed interface UpdateState {
    data object None : UpdateState
    /** The three answers to whoever asked by hand. The app itself asks quietly. */
    data object Looking : UpdateState
    data object Latest : UpdateState
    data object Unreachable : UpdateState
    /** Found on a connection the reader may be paying for, so its size is told and nothing is fetched unasked. */
    data class Offered(val release: Release, val broken: Boolean = false) : UpdateState
    data class Loading(val release: Release, val fraction: Float) : UpdateState
    /** It waits for the reader. [opening] while the installer of the system is in front of the app, and [refused] when it was closed before the end. */
    data class Ready(val release: Release, val file: File, val refused: Boolean = false, val opening: Boolean = false) : UpdateState
}

/**
 * The app brings the file its site announces, and the reader puts it in place: nothing is ever installed out of their sight. Everything about
 * it stands in this folder and in one call from each of the application, the activity and the first screen, so a store that updates apps
 * itself can take its place.
 */
object Updates {
    const val PRESENT = true
    internal const val JOB = 7_402
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val one = Mutex()
    private var busy: (() -> Boolean)? = null
    private var screens = 0
    private var asked = 0L
    /** The system went to ask for its permission instead of installing, so the installer is opened again once it is given. */
    private var permitting = false
    internal var state by mutableStateOf<UpdateState>(UpdateState.None); private set
    /** The app was replaced since it was last open, and has not said so yet. */
    internal var renewed by mutableStateOf(false); private set

    fun attach(application: Application) {
        renewed = UpdateStore(application).renewed()
        scope.launch(Dispatchers.IO) { UpdateStore(application).leaveOldPlace() }
        val scheduler = application.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        if (scheduler.allPendingJobs.none { it.id == JOB }) runCatching {
            scheduler.schedule(JobInfo.Builder(JOB, ComponentName(application, UpdateJob::class.java))
                .setPeriodic(TimeUnit.HOURS.toMillis(12)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build())
        }
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                screens++
                val now = System.currentTimeMillis()
                if (now - asked > TimeUnit.HOURS.toMillis(1)) { asked = now; scope.launch { delay(4_000); look(application, metered = false) } }
            }
            override fun onActivityStopped(activity: Activity) { screens-- }
            // Whoever is back here with the same file still waiting has closed the installer, or it could not finish.
            override fun onActivityResumed(activity: Activity) {
                val ready = (state as? UpdateState.Ready)?.takeIf { it.opening } ?: return
                if (permitting && UpdateInstaller.allowed(activity)) install(activity, ready) else state = ready.copy(opening = false, refused = true)
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Tells whether something would be cut off now: a recitation, an open project, an export or a transfer. */
    fun guard(busy: (() -> Boolean)?) { this.busy = busy }
    internal fun occupied() = busy?.invoke() == true

    /** Asks the site, and fetches what it announces when the connection is free or the reader agreed. [wanted] says that the reader asked. */
    internal suspend fun look(context: Context, metered: Boolean, wanted: Boolean = metered) = one.withLock {
        val store = UpdateStore(context)
        val before = state
        if (wanted && before !is UpdateState.Offered) state = UpdateState.Looking
        val release = withContext(Dispatchers.IO) { runCatching { store.published() } }.getOrElse {
            state = if (!wanted) before else if (before is UpdateState.Offered) before.copy(broken = true) else UpdateState.Unreachable
            return@withLock
        }
        if (release == null) { state = if (wanted) UpdateState.Latest else UpdateState.None; withContext(Dispatchers.IO) { store.clear() }; return@withLock }
        val held = withContext(Dispatchers.IO) { store.ready(release) }
        if (held != null) { state = (before as? UpdateState.Ready)?.takeIf { it.release == release } ?: UpdateState.Ready(release, held); return@withLock }
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (!metered && manager.isActiveNetworkMetered) { state = UpdateState.Offered(release); return@withLock }
        state = UpdateState.Loading(release, 0f)
        val file = withContext(Dispatchers.IO) {
            var shown = 0f
            runCatching { store.download(release, { !isActive }) { share -> if (share - shown > .01f) { shown = share; scope.launch { if (state is UpdateState.Loading) state = UpdateState.Loading(release, share) } } } }
        }
        state = file.fold({ UpdateState.Ready(release, it) }, { if (wanted) UpdateState.Offered(release, broken = true) else UpdateState.None })
    }

    /** The reader pressed. The installer of the system comes to the front, and closes the app only when it is told to go on. */
    internal fun replace(context: Context) {
        val ready = (state as? UpdateState.Ready)?.takeIf { !it.opening } ?: return
        if (occupied()) return
        if (!ready.file.exists()) return fetch(context)
        install(context, ready)
    }

    private fun install(context: Context, ready: UpdateState.Ready) {
        permitting = !UpdateInstaller.allowed(context)
        state = ready.copy(opening = true, refused = false)
        runCatching { UpdateInstaller.open(context, ready.file) }.onFailure { state = ready.copy(opening = false, refused = true) }
    }

    /** Asks because the reader did, and says what came of it. */
    internal fun check(context: Context) {
        if (state is UpdateState.Looking || state is UpdateState.Loading) return
        scope.launch { look(context.applicationContext, metered = false, wanted = true) }
    }

    /** One press brings the file and opens the window that installs it. */
    internal fun fetch(context: Context) {
        scope.launch { look(context.applicationContext, metered = true); if (screens > 0) replace(context) }
    }

    internal fun told(context: Context) { UpdateStore(context).told() }
    internal fun dismissRenewed() { renewed = false }
}

/** Twice a day on a free connection, so the file is already there when the app is opened. It only brings it. */
class UpdateJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch { Updates.look(applicationContext, metered = false); jobFinished(params, false) }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
}
