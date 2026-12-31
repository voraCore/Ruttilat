package com.ruttilat.studio.data

import android.util.AtomicFile
import java.io.File

/**
 * Small files that are replaced whole. Android's atomic file throws away a write in progress when the same file is opened meanwhile, and
 * different parts of the app read the same lists. So one of them at a time, for each file, wherever it is asked for.
 */
internal object SafeFile {
    private val locks = Array(64) { Any() }

    private inline fun <T> alone(file: File, block: (AtomicFile) -> T): T =
        synchronized(locks[Math.floorMod(file.absolutePath.hashCode(), locks.size)]) { block(AtomicFile(file)) }

    fun read(file: File): ByteArray = alone(file) { it.readFully() }

    fun write(file: File, bytes: ByteArray) = alone(file) { target ->
        val stream = target.startWrite()
        try {
            stream.write(bytes)
            target.finishWrite(stream)
        } catch (error: Exception) {
            target.failWrite(stream)
            throw error
        }
    }

    fun delete(file: File) = alone(file) { it.delete() }
}
