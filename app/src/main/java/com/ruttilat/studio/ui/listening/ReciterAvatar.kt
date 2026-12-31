package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.ruttilat.studio.data.ReciterImages

/** A published image from the shared cache; the slot keeps its size while the image is on its way. */
@Composable
internal fun rememberPublishedImage(url: String?): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val bitmap by key(url) {
        produceState(ReciterImages.cached(url)?.asImageBitmap(), context, url) {
            if (url != null) value = ReciterImages.load(context, url)?.asImageBitmap()
        }
    }
    return bitmap
}

@Composable
internal fun ListeningReciterAvatar(portraitUrl: String?, modifier: Modifier = Modifier, variant: Int = 0) {
    val image = rememberPublishedImage(portraitUrl)
    if (image == null) ListeningArtwork(modifier.clip(CircleShape), variant)
    else Image(image, null, modifier.clip(CircleShape), contentScale = ContentScale.Crop)
}
