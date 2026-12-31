package com.ruttilat.studio.update

import org.json.JSONObject
import java.net.URL

/** One published file of the app, as the site describes it. */
internal data class Release(val versionName: String, val versionCode: Long, val build: Long, val url: String, val size: Long, val sha256: String) {
    /** A higher version, or the same version from a later build. Never an older one. */
    fun newerThan(code: Long, ownBuild: Long): Boolean = versionCode > code || versionCode == code && build > ownBuild

    companion object {
        private const val LARGEST = 400L * 1024 * 1024

        /** Anything unexpected in the description means there is no update. */
        fun parse(text: String, address: String): Release? = runCatching {
            val json = JSONObject(text)
            Release(json.getString("versionName"), json.getLong("versionCode"), json.getLong("build"), json.getString("url"), json.getLong("size"), json.getString("sha256").lowercase())
        }.getOrNull()?.takeIf { release ->
            runCatching { URL(release.url) }.getOrNull()?.let { file ->
                val site = URL(address)
                // The file comes from the official releases or from the site that described it.
                file.protocol == "https" && file.host == "github.com" && file.path.startsWith("/voraCore/Ruttilat/releases/") || file.protocol == site.protocol && file.authority == site.authority
            } == true &&
                release.versionCode > 0 && release.build > 0 && release.size in 1..LARGEST && Regex("[0-9a-f]{64}").matches(release.sha256)
        }
    }
}
