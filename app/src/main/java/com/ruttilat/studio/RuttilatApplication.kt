package com.ruttilat.studio

import com.ruttilat.studio.update.Updates
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.Removed
import com.ruttilat.studio.data.SpokenNames
import com.ruttilat.studio.data.advice.AdviceWidget
import com.ruttilat.studio.data.khatma.WirdWidget
import com.ruttilat.studio.studio.ActiveTransfers
import com.ruttilat.studio.studio.PlayerWidget
import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.ruttilat.studio.data.LegacyPublisherTls
import com.ruttilat.studio.ui.listening.ListeningViewModel

class RuttilatApplication : Application() {
    private val listeningStore = ViewModelStore()

    override fun onCreate() {
        super.onCreate()
        InterfaceText.open(this)
        SpokenNames.attach(this)
        Removed.sweep(this)
        LastStop.watch(this)
        LegacyPublisherTls.install(this)
        ActiveTransfers.attach(this)
        publishTexts()
        Updates.attach(this)
    }

    private var published: AppLanguage? = null

    /** What stands outside the app's own screens is written again when the language changes. */
    internal fun publishTexts() {
        if (published == InterfaceText.language) return
        published = InterfaceText.language
        AppShortcuts.publish(this)
        WirdWidget.refresh(this)
        AdviceWidget.refresh(this)
        PlayerWidget.refresh(this, lists = true)
    }

    // The player and queue have one owner shared by the activity and the playback service.
    internal val listening by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider.create(listeningStore, ViewModelProvider.AndroidViewModelFactory.getInstance(this))[
            ListeningViewModel::class,
        ]
    }
}
