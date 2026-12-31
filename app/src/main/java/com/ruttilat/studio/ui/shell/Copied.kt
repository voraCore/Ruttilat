package com.ruttilat.studio.ui.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import com.ruttilat.studio.R
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.say

/** Copies and says so. From Android 13 the system itself shows what was copied, and saying it twice would only cover it. */
internal fun copyAndTell(context: Context, label: String, text: String, done: String) {
    val copied = runCatching { checkNotNull(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText(label, text)) }.isSuccess
    if (!copied) Notices.tell(say(R.string.could_not_copy)) else if (Build.VERSION.SDK_INT < 33) Notices.tell(done)
}
