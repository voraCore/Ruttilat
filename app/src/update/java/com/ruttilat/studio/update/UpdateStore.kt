package com.ruttilat.studio.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.ruttilat.studio.BuildConfig
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The description on the site, the file it names, and the checks a file passes before anything is installed. */
internal class UpdateStore(private val context: Context, private val address: String = BuildConfig.UPDATE_ADDRESS) {
    private val folder = File(context.filesDir, "update")

    /** What is installed now: its version and the moment it was built. */
    fun installed(): Pair<Long, Long> = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_META_DATA).let { it.code() to it.build() }

    private val seen = File(context.noBackupFilesDir, "update-seen")

    /** Whether this build took the place of an earlier one and has not said so. An app installed afresh has nothing to say. */
    fun renewed(): Boolean = runCatching {
        val own = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_META_DATA)
        val last = seen.takeIf(File::exists)?.readText()?.trim()?.toLongOrNull()
        if (last == null && own.lastUpdateTime <= own.firstInstallTime) { told(); false } else own.build() > (last ?: 0)
    }.getOrDefault(false)
    fun told() { runCatching { seen.writeText(installed().second.toString()) } }

    fun published(): Release? {
        val text = connect(address).run { try { inputStream.use { it.readBytes(limit = 16_384).decodeToString() } } finally { disconnect() } }
        val (code, build) = installed()
        return Release.parse(text, address)?.takeIf { it.newerThan(code, build) }
    }

    fun file(release: Release) = File(folder, "${release.sha256}.apk")
    fun ready(release: Release): File? = file(release).takeIf { it.length() == release.size && accepts(it, release) }

    /** Continues what arrived earlier, and keeps the file only after every check. */
    fun download(release: Release, stopped: () -> Boolean, progress: (Float) -> Unit): File {
        ready(release)?.let { return it }
        folder.mkdirs()
        val target = file(release); val part = File(folder, "${release.sha256}.part")
        folder.listFiles()?.filter { it != part && it != target }?.forEach(File::delete)
        if (part.length() > release.size) part.delete()
        if (part.length() < release.size) {
            val held = part.length()
            val connection = connect(release.url, held)
            try {
                val continued = held > 0 && connection.responseCode == HttpURLConnection.HTTP_PARTIAL
                java.io.FileOutputStream(part, continued).use { out ->
                    var written = if (continued) held else 0L
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (stopped()) throw IOException("stopped")
                            val count = input.read(buffer); if (count < 0) break
                            written += count
                            if (written > release.size) throw IOException("longer than published")
                            out.write(buffer, 0, count); progress(written.toFloat() / release.size)
                        }
                    }
                    out.fd.sync()
                }
            } finally { connection.disconnect() }
        }
        if (part.length() != release.size) throw IOException("incomplete")
        if (!accepts(part, release)) { part.delete(); throw IOException("not the published file") }
        if (!part.renameTo(target)) throw IOException("cannot keep the file")
        return target
    }

    fun clear() { folder.deleteRecursively() }
    /** Files were kept elsewhere before the installer of the system had to read them. */
    fun leaveOldPlace() { File(context.noBackupFilesDir, "update").deleteRecursively() }

    /** The fingerprint, then what the file says of itself: the same app, the same signature, and exactly the build that was announced. */
    fun accepts(file: File, release: Release): Boolean = runCatching { file.sha256() == release.sha256 && describes(file, release) }.getOrDefault(false)

    private fun describes(file: File, release: Release): Boolean {
        val manager = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val incoming = manager.getPackageArchiveInfo(file.path, PackageManager.GET_META_DATA or signatures) ?: return false
        val own = manager.getPackageInfo(context.packageName, PackageManager.GET_META_DATA or signatures)
        return incoming.packageName == own.packageName && incoming.code() == release.versionCode && incoming.build() == release.build &&
            release.newerThan(own.code(), own.build()) && incoming.signers().let { it.isNotEmpty() && it == own.signers() }
    }

    private fun connect(address: String, from: Long = 0): HttpURLConnection = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000; useCaches = false
        setRequestProperty("Cache-Control", "no-cache")
        if (from > 0) setRequestProperty("Range", "bytes=$from-")
        if (responseCode !in 200..299) { disconnect(); throw IOException("answer $responseCode") }
    }
}

private fun java.io.InputStream.readBytes(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(4_096)
    while (true) { val count = read(buffer); if (count < 0) break; out.write(buffer, 0, count); if (out.size() > limit) throw IOException("too long") }
    return out.toByteArray()
}

internal fun File.sha256(): String = MessageDigest.getInstance("SHA-256").also { digest ->
    inputStream().use { input -> val buffer = ByteArray(64 * 1024); while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) } }
}.digest().joinToString("") { "%02x".format(it) }

private fun PackageInfo.code(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else @Suppress("DEPRECATION") versionCode.toLong()
private fun PackageInfo.build(): Long = applicationInfo?.metaData?.getInt("com.ruttilat.studio.BUILD", 0)?.toLong() ?: 0
private fun PackageInfo.signers(): Set<String> {
    val signed = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") signatures
    return signed.orEmpty().mapTo(mutableSetOf()) { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { byte -> "%02x".format(byte) } }
}
