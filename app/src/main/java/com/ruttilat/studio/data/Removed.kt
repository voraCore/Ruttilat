package com.ruttilat.studio.data

import android.content.Context
import com.ruttilat.studio.R
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Files that were just deleted. They leave their places at once, so nothing reads them any more, and wait aside until the deletion can no
 * longer be taken back.
 */
internal class Removed private constructor(private val folder: File, private val moved: List<Pair<File, File>>) {
    /** Every file returns to its place. A place that was filled again in the meantime keeps what is there now. */
    fun putBack() {
        moved.forEach { (place, aside) ->
            if (!place.exists()) {
                place.parentFile?.mkdirs()
                if (!aside.renameTo(place)) throw ToldIOException(say(R.string.could_not_put_back))
            }
        }
        folder.deleteRecursively()
    }

    fun forget() { folder.deleteRecursively() }

    companion object {
        private fun root(context: Context) = File(context.applicationContext.noBackupFilesDir, "removed")

        /** Null when none of the places holds anything. When one cannot be moved, the others return and the deletion fails as a whole. */
        fun take(context: Context, places: Collection<File>): Removed? {
            val here = places.filter { it.exists() }.ifEmpty { return null }
            val folder = File(root(context), UUID.randomUUID().toString())
            if (!folder.mkdirs()) throw ToldIOException(say(R.string.download_could_not_deleted))
            val moved = mutableListOf<Pair<File, File>>()
            here.forEachIndexed { index, place ->
                val aside = File(folder, "$index")
                if (!place.renameTo(aside)) {
                    Removed(folder, moved).putBack()
                    throw ToldIOException(say(R.string.download_could_not_deleted))
                }
                moved += place to aside
            }
            return Removed(folder, moved)
        }

        /** What a stopped app left aside can no longer be taken back. */
        fun sweep(context: Context) {
            val left = root(context).listFiles().orEmpty()
            if (left.isNotEmpty()) thread(name = "removed-files") { left.forEach(File::deleteRecursively) }
        }
    }
}
