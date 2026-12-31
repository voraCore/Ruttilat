package com.ruttilat.studio.studio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.ruttilat.studio.R
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.say
import java.io.OutputStream

/** A place that takes several files. What was put in it is taken away again when the whole does not come to an end. */
internal interface ExportRoom {
    fun open(name: String)
    suspend fun put(path: String, mime: String, write: suspend (OutputStream) -> Unit): Uri
    fun finish()
    fun undo()
    /** The folder as a person finds it, where the app chose it. */
    val shown: String? get() = null
}

/** A folder made inside the one that was chosen. */
internal class TreeRoom(private val context: Context, private val chosen: Uri) : ExportRoom {
    private var root: Uri? = null
    private val rooms = HashMap<String, Uri>()

    override fun open(name: String) { root = make(DocumentsContract.buildDocumentUriUsingTree(chosen, DocumentsContract.getTreeDocumentId(chosen)), DocumentsContract.Document.MIME_TYPE_DIR, name) }
    private fun make(inside: Uri, type: String, title: String) = DocumentsContract.createDocument(context.contentResolver, inside, type, title) ?: throw ToldIOException(say(R.string.chosen_place_cannot_opened_choose_another))
    fun create(path: String, mime: String): Uri {
        val inside = path.split('/').dropLast(1).fold("" to checkNotNull(root)) { (above, place), room ->
            "$above/$room" to rooms.getOrPut("$above/$room") { make(place, DocumentsContract.Document.MIME_TYPE_DIR, room) }
        }.second
        return make(inside, mime, path.substringAfterLast('/'))
    }
    override suspend fun put(path: String, mime: String, write: suspend (OutputStream) -> Unit): Uri = create(path, mime).also { place ->
        context.contentResolver.openOutputStream(place, "w")?.buffered()?.use { write(it) } ?: throw ToldIOException(say(R.string.chosen_place_cannot_opened_choose_another))
    }
    override fun finish() = Unit
    override fun undo() { root?.let { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) } } }
}

/** The place of one file, chosen by the person. */
internal class FileRoom(private val context: Context, private val chosen: Uri) : ExportRoom {
    override fun open(name: String) = Unit
    override suspend fun put(path: String, mime: String, write: suspend (OutputStream) -> Unit): Uri = chosen.also {
        context.contentResolver.openOutputStream(it, "w")?.buffered()?.use { out -> write(out) } ?: throw ToldIOException(say(R.string.chosen_place_cannot_opened_choose_another))
    }
    override fun finish() = Unit
    override fun undo() { runCatching { DocumentsContract.deleteDocument(context.contentResolver, chosen) } }
}

/** The folder of this app among the downloads of the phone. */
@RequiresApi(29)
internal class DownloadsRoom(private val context: Context) : ExportRoom {
    private val made = mutableListOf<Uri>()
    override val shown = "${Environment.DIRECTORY_DOWNLOADS}/$HOME"

    override fun open(name: String) = Unit
    private fun folder(path: String) = "$shown/" + path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
    override suspend fun put(path: String, mime: String, write: suspend (OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val place = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, path.substringAfterLast('/')); put(MediaStore.Downloads.MIME_TYPE, mime); put(MediaStore.Downloads.RELATIVE_PATH, folder(path)); put(MediaStore.Downloads.IS_PENDING, 1)
        })?.also(made::add) ?: throw ToldIOException(say(R.string.device_save_failed))
        resolver.openOutputStream(place, "w")?.buffered()?.use { write(it) } ?: throw ToldIOException(say(R.string.device_save_failed))
        return place
    }
    override fun finish() { made.forEach { context.contentResolver.update(it, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) } }
    override fun undo() { made.forEach { runCatching { context.contentResolver.delete(it, null, null) } } }

    private companion object { const val HOME = "Ruttilat" }
}
