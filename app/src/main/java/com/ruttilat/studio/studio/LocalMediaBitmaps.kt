package com.ruttilat.studio.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.ruttilat.studio.R
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A bounded, correctly oriented software bitmap for both the editor and the exporter. */
internal fun decodeLocalBitmap(context: Context, uri: Uri, maxEdge: Int): Bitmap {
    require(maxEdge > 0)
    return decodeLocalBitmap(context, uri) { wide, tall -> maxEdge.toFloat() / maxOf(wide, tall) }
}

/** What one picture may take of the memory. A cut of a large photograph is still sharp in it. */
private const val MOST_PIXELS = 24_000_000f

private fun kept(wide: Int, tall: Int, wanted: (Int, Int) -> Float): Float = minOf(1f, wanted(wide, tall), sqrt(MOST_PIXELS / wide / tall))

/** [wanted] tells from the sides of the picture, as it is seen, how much of its size is needed. It is never made larger than it is. */
internal fun decodeLocalBitmap(context: Context, uri: Uri, wanted: (Int, Int) -> Float): Bitmap {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = kept(info.size.width, info.size.height, wanted)
            decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1))
        }
    }
    return decodeLegacyBitmap(context, uri, wanted)
}

internal fun decodeLegacyBitmap(context: Context, uri: Uri, wanted: (Int, Int) -> Float): Bitmap {
    fun stream() = context.contentResolver.openInputStream(uri) ?: throw ToldIOException(say(R.string.picture_could_not_opened))
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    stream().use { BitmapFactory.decodeStream(it, null, bounds) }
    requireTold(bounds.outWidth > 0 && bounds.outHeight > 0) { say(R.string.picture_could_not_read) }
    val orientation = try { stream().use { ExifInterface(it).let { info -> info.rotationDegrees to info.isFlipped } } }
        catch (_: IOException) { 0 to false }
    val lying = orientation.first % 180 != 0
    val whole = if (lying) kept(bounds.outHeight, bounds.outWidth, wanted) else kept(bounds.outWidth, bounds.outHeight, wanted)
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (whole * inSampleSize * 2 <= 1f) inSampleSize *= 2
    }
    val bitmap = stream().use { BitmapFactory.decodeStream(it, null, options) } ?: throw ToldIOException(say(R.string.picture_could_not_read))
    val scale = minOf(1f, whole * bounds.outWidth / bitmap.width)
    val transform = Matrix().apply {
        setScale(if (orientation.second) -scale else scale, scale)
        postRotate(orientation.first.toFloat())
    }
    if (transform.isIdentity) return bitmap
    return try { Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true) }
        finally { bitmap.recycle() }
}

internal fun MediaMetadataRetriever.boundedFrameAt(timeUs: Long, width: Int, height: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= 27) return getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, width, height)
    val original = getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
    val scale = minOf(width.toFloat() / original.width, height.toFloat() / original.height)
    if (scale >= 1f) return original
    return try { Bitmap.createScaledBitmap(original, (original.width * scale).roundToInt().coerceAtLeast(1),
        (original.height * scale).roundToInt().coerceAtLeast(1), true) } finally { original.recycle() }
}
