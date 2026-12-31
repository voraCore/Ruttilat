package com.ruttilat.studio

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.ruttilat.studio.data.khatma.KhatmaReminder
import com.ruttilat.studio.data.say
import kotlin.concurrent.thread

/** What a long press on the app icon opens. */
internal object AppShortcuts {
    const val OPEN_MUSHAF = "com.ruttilat.studio.OPEN_MUSHAF"
    const val NEW_PROJECT = "com.ruttilat.studio.NEW_PROJECT"

    fun publish(context: Context) {
        // Asking the launcher crosses processes and may wait, so it never holds the first frame.
        thread(name = "shortcuts", isDaemon = true) {
            fun shortcut(id: String, label: String, icon: Int, action: String) = ShortcutInfoCompat.Builder(context, id).setShortLabel(label)
                .setIcon(IconCompat.createWithResource(context, icon)).setIntent(Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)).build()
            runCatching {
                ShortcutManagerCompat.setDynamicShortcuts(context, listOf(
                    shortcut("wird", say(R.string.wird_shortcut), R.drawable.shortcut_wird, KhatmaReminder.OPEN_WIRD),
                    shortcut("mushaf", say(R.string.continue_reading), R.drawable.shortcut_mushaf, OPEN_MUSHAF),
                    shortcut("project", say(R.string.new_project), R.drawable.shortcut_project, NEW_PROJECT)))
            }
        }
    }
}
