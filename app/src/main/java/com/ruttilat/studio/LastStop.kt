package com.ruttilat.studio

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Why the app last stopped by itself, kept on the device only. Some phones and desktop emulators hide the system's message, and the app
 * then seems to leave without a reason. Nothing is sent: the person reads it on the next start and decides what to do with it.
 */
internal object LastStop {
    private const val LINES = 48
    private const val FROZEN_MS = 8_000L
    private const val MESSAGE_MS = 10_000L
    @Volatile private var place = "start"
    @Volatile private var visible = false
    @Volatile private var stopped = false
    private val places = Regex("""(?:file|content|https?)://\S+|/(?:data|storage|sdcard|mnt)/\S+""")

    fun watch(application: Application) {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            stopped = true
            runCatching { write(application, thread.name, error) }
            // The system waits here for an answer to its message. Where that message stays hidden, the app could not be opened again until it was cleared by hand.
            Thread({ Thread.sleep(MESSAGE_MS); Process.killProcess(Process.myPid()) }, "ruttilat-end").apply { isDaemon = true }.start()
            system?.uncaughtException(thread, error)
        }
        val open = File(application.filesDir, "last-open.txt")
        // The app was on the screen in this same run of the system and ended without a word: a stop inside the system's own libraries.
        runCatching {
            val before = open.takeIf(File::isFile)?.readText()?.split('|')
            if (before != null && before[0] == run(application) && read(application) == null) unexplained(application)?.let { reason ->
                write(application, "native", IllegalStateException("$reason in ${before.getOrNull(1)}"))
            }
        }
        open.delete()
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private val disk = Executors.newSingleThreadExecutor()
            override fun onActivityStarted(activity: Activity) { visible = true; val now = "${run(application)}|$place"; disk.execute { runCatching { open.writeText(now) } } }
            override fun onActivityStopped(activity: Activity) { visible = false; disk.execute { open.delete() } }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        watchForFreezing(application)
    }

    /** Which part of the app is open, for a stop that carries no other explanation. */
    fun at(context: Context, name: String) {
        if (name == place) return
        place = name
        if (visible) runCatching { File(context.filesDir, "last-open.txt").writeText("${run(context)}|$name") }
    }

    /** Newer systems say why the app ended. Closing it by hand or needing its memory is not a fault, so only a fault is reported. */
    private fun unexplained(context: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return "stopped without an exception"
        val last = context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 1)?.firstOrNull() ?: return null
        return when (last.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash (${last.status})"
            ApplicationExitInfo.REASON_ANR -> "no answer to the system"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
            else -> null
        }
    }

    /**
     * One value for each start of the system and each installed copy. Closing a desktop emulator, or installing a newer copy over an open one, is
     * not a stop of the app.
     */
    private fun run(context: Context): String {
        val system = if (Build.VERSION.SDK_INT >= 24) Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong()
            else (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        return "$system-$installed"
    }

    /** Where the screen was stuck, written while it still is. A screen that comes back by itself clears its record. */
    private fun watchForFreezing(context: Context) {
        val main = Handler(Looper.getMainLooper())
        Thread({
            while (!stopped) {
                val answered = CountDownLatch(1)
                main.post { answered.countDown() }
                if (!answered.await(FROZEN_MS, TimeUnit.MILLISECONDS) && visible && !stopped) {
                    val stuck = Looper.getMainLooper().thread
                    runCatching { write(context, "frozen in $place", IllegalStateException("no answer for ${FROZEN_MS / 1_000} s").apply { stackTrace = stuck.stackTrace }) }
                    answered.await()
                    runCatching { forget(context) }
                }
                Thread.sleep(4_000)
            }
        }, "ruttilat-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    fun read(context: Context): String? = runCatching { file(context).readFully().toString(Charsets.UTF_8).takeIf(String::isNotBlank) }.getOrNull()

    fun forget(context: Context) { file(context).delete() }

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "last-stop.txt"))

    private fun write(context: Context, thread: String, error: Throwable) {
        val target = file(context)
        val stream = target.startWrite()
        try {
            stream.write(describe(thread, error).toByteArray())
            target.finishWrite(stream)
        } catch (failure: Exception) { target.failWrite(stream) }
    }

    /** Names of files, addresses and media never enter the record. */
    internal fun describe(thread: String, error: Throwable): String = buildString {
        append("Ruttilat ").append(BuildConfig.VERSION_NAME).append(" · Android ").append(Build.VERSION.RELEASE).append(" (").append(Build.VERSION.SDK_INT).append(") · ")
        append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" · ").append(Build.SUPPORTED_ABIS.firstOrNull().orEmpty()).append('\n')
        append(thread).append('\n')
        var cause: Throwable? = error
        val seen = mutableSetOf<Throwable>()
        while (cause != null && seen.add(cause)) {
            if (seen.size > 1) append("← ")
            append(cause.javaClass.name).append(": ").append(cause.message.orEmpty().replace(places, "…").take(300)).append('\n')
            cause.stackTrace.take(LINES / seen.size).forEach { append("  ").append(it.className).append('.').append(it.methodName).append(':').append(it.lineNumber).append('\n') }
            cause = cause.cause
        }
    }
}
