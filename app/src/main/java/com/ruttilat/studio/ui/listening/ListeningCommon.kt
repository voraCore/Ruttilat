package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.data.foundIn
import com.ruttilat.studio.data.searchText
import com.ruttilat.studio.design.RuttilatTopBar

@Composable
internal fun ListeningPageTitle(title: String, onBack: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) =
    RuttilatTopBar(title, onBack) { trailing?.invoke() }

@Composable
internal fun ListeningArtwork(modifier: Modifier = Modifier, variant: Int = 0) {
    val colors = MaterialTheme.colorScheme
    val tone = Math.floorMod(variant, 3)
    Box(
        modifier.clip(MaterialTheme.shapes.small)
            .background(Brush.linearGradient(listOf(colors.primaryContainer,
                if (tone == 0) colors.surfaceContainerHigh else colors.surfaceContainerHighest))),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val weights = listOf(.2f, .36f, .58f, .83f, .62f, .42f, .24f)
            weights.forEachIndexed { index, height ->
                val x = size.width * (.14f + index * .12f)
                val half = (height * if ((index + tone) % 2 == 0) .43f else .35f) * size.height
                drawLine(colors.primary.copy(alpha = .27f), Offset(x, center.y - half), Offset(x, center.y + half),
                    strokeWidth = (size.width * .027f).coerceAtLeast(1f), cap = StrokeCap.Round)
            }
        }
        Box(Modifier.clip(CircleShape).background(colors.primaryContainer).padding(6.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Headphones, null, tint = colors.onPrimaryContainer, modifier = Modifier.size(22.dp))
        }
    }
}

internal fun matchesListeningSearch(haystack: String, query: String, reference: String? = null): Boolean =
    reference != null && searchText(query) == reference || foundIn(haystack, query)

/** Fills a tile with the published portrait, or with the drawn artwork while none exists. */
@Composable
internal fun PortraitTile(portraitUrl: String?, variant: Int, modifier: Modifier = Modifier) {
    val image = rememberPublishedImage(portraitUrl)
    if (image == null) ListeningArtwork(modifier, variant)
    else androidx.compose.foundation.Image(image, null, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
}
