package com.ruttilat.studio.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

/** Lends the checked file, and nothing else, to the installer of the system. */
class UpdateFiles : FileProvider()

/**
 * Opens the installer of the system over the checked file. It asks, shows how far it is and says when it is done, so the reader sees an update
 * from its beginning to its end. Projects and settings belong to the app, and an update leaves them in place.
 */
internal object UpdateInstaller {
    fun open(context: Context, file: File) = context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(address(context, file), "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))

    /** Whether the reader lets this app hand a file to the installer. The system asks for it once, and earlier versions have one switch for all. */
    fun allowed(context: Context) = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** The installer of Android 6 reads files by their path alone, so there this one is made readable where it lies. */
    @SuppressLint("SetWorldReadable")
    private fun address(context: Context, file: File): Uri =
        if (Build.VERSION.SDK_INT >= 24) FileProvider.getUriForFile(context, "${context.packageName}.update", file)
        else { generateSequence(file.parentFile) { it.parentFile }.takeWhile { it != context.filesDir.parentFile }.forEach { it.setExecutable(true, false) }; file.setReadable(true, false); Uri.fromFile(file) }
}
