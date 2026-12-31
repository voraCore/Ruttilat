package com.ruttilat.studio.studio

import android.media.MediaExtractor
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile

/**
 * Reads the sound of a file from a moment on. In an MP3 the device looks the moment up in the table of the file, or guesses it, and in a long surah it can
 * begin many seconds away and still say that it is there. The moment is therefore found by counting, and the reading begins at that very frame.
 */
internal class SoundReader private constructor(val extractor: MediaExtractor, private val laterUs: Long) {
    /** The moment of the whole file that is read next, or a negative number at its end. */
    val timeUs: Long get() = extractor.sampleTime.let { if (it < 0) it else it + laterUs }

    companion object {
        /** [opened] has its track chosen already. It is given back, or released where another one takes its place. */
        fun at(opened: MediaExtractor, mime: String, file: File?, timeUs: Long): SoundReader {
            val place = if (mime == "audio/mpeg" && timeUs > 0 && file != null) Mp3Places.at(file, timeUs) else null
            if (place == null || file == null) {
                opened.seekTo(timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                return SoundReader(opened, 0)
            }
            opened.release()
            val here = MediaExtractor()
            try {
                RandomAccessFile(file, "r").use { here.setDataSource(it.fd, place.offset, file.length() - place.offset) }
                here.selectTrack(0)
                return SoundReader(here, place.timeUs - here.sampleTime)
            } catch (error: Throwable) { here.release(); throw error }
        }

        /** The file behind an address, where it is one of the device's own. */
        fun file(address: String): File? = Uri.parse(address).takeIf { it.scheme == "file" }?.path?.let(::File)
    }
}
