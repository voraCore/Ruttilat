package com.ruttilat.studio

import com.ruttilat.studio.data.news.NewsJob
import com.ruttilat.studio.update.Updates
import com.ruttilat.studio.studio.ActiveTransfers
import android.content.Context
import com.ruttilat.studio.data.InterfaceText
import android.app.UiModeManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import com.ruttilat.studio.data.AppThemeMode
import com.ruttilat.studio.data.advice.AdviceReminder
import com.ruttilat.studio.data.advice.AdviceStore
import com.ruttilat.studio.data.khatma.KhatmaReminder
import com.ruttilat.studio.design.RuttilatTheme
import com.ruttilat.studio.studio.ListeningPlaybackService
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.action
import com.ruttilat.studio.ui.mushaf.MushafViewModel
import com.ruttilat.studio.ui.shell.RuttilatApp
import com.ruttilat.studio.ui.shell.LaunchTarget

class MainActivity : ComponentActivity() {
    private var launch by mutableStateOf<LaunchTarget?>(null)

    /** The system opens the activity again when the language of the phone or of the app is changed outside it. */
    override fun attachBaseContext(newBase: Context) {
        InterfaceText.open(newBase)
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(InterfaceText.override(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (application as RuttilatApplication).publishTexts()
        if (savedInstanceState == null) launch = intent.launchTarget()
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) leaveSplash()
        // Shared state is created outside composition: a first read inside its snapshot would not see it.
        (application as RuttilatApplication).listening
        val vm = ViewModelProvider(this)[RuttilatViewModel::class.java]
        vm.interfaceSpoken()
        ViewModelProvider(this)[MushafViewModel::class.java]
        val listening = (application as RuttilatApplication).listening
        Updates.guard { vm.editor != null || vm.exportProgress != null || vm.televisionActive || vm.televisionFollows || listening.steadyPlayback.showsPause || ActiveTransfers.state.value.isNotEmpty() }
        setContent {
            val themeMode = vm.themeMode
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                LaunchedEffect(themeMode) {
                    val nightMode = when (themeMode) {
                        AppThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                        AppThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                        AppThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                    }
                    getSystemService(UiModeManager::class.java)?.setApplicationNightMode(nightMode)
                }
            }
            RuttilatTheme(darkTheme = themeMode.usesDarkTheme(isSystemInDarkTheme())) {
                RuttilatApp(vm, launch, onLaunched = { launch = null })
            }
        }
    }

    /** The drawn mark grows into the first screen. The system's own setting decides whether anything moves. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun leaveSplash() = splashScreen.setOnExitAnimationListener { splash ->
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) { splash.remove(); return@setOnExitAnimationListener }
        // A quick start does not cut the ribbon off halfway, and never waits more than a moment for it.
        val shown = splash.iconAnimationStart?.let { System.currentTimeMillis() - it.toEpochMilli() } ?: 0L
        val left = ((splash.iconAnimationDuration?.toMillis() ?: 0L) - shown).coerceIn(0L, 450L)
        val ease = android.view.animation.PathInterpolator(.3f, 0f, .8f, .15f)
        splash.iconView?.animate()?.scaleX(1.35f)?.scaleY(1.35f)?.alpha(0f)?.setStartDelay(left)?.setDuration(260)?.setInterpolator(ease)?.start()
        splash.animate().alpha(0f).setStartDelay(left + 90).setDuration(240).withEndAction { splash.remove() }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.launchTarget()?.let { launch = it }
    }

    /** Only these fixed destinations are read. The one extra names a text of the app, and is used only where there is a text of that name. */
    private fun Intent.launchTarget(): LaunchTarget? = when (action) {
        ListeningPlaybackService.OPEN_PLAYER -> LaunchTarget.PLAYER
        KhatmaReminder.OPEN_WIRD -> LaunchTarget.WIRD
        AppShortcuts.OPEN_MUSHAF -> LaunchTarget.MUSHAF
        AppShortcuts.NEW_PROJECT -> LaunchTarget.PROJECT
        NewsJob.OPEN_NEWS -> LaunchTarget.NEWS
        AdviceReminder.OPEN_REMINDED -> LaunchTarget.REMINDED_ADVICE
        AdviceReminder.OPEN_SHOWN -> { AdviceStore.from(this@MainActivity).touch(getStringExtra(AdviceReminder.ADVICE)); LaunchTarget.ADVICE }
        else -> null
    }

    override fun onStop() {
        (application as RuttilatApplication).listening.savePlaybackPosition()
        super.onStop()
    }
}
