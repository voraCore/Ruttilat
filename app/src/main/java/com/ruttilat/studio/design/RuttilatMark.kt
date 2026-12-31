package com.ruttilat.studio.design

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import com.ruttilat.studio.R

/** The word itself, with no ground. Its tones follow the surface behind it, which may differ from the system's own day or night. */
@Composable
fun RuttilatMark(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = LocalConfiguration.current
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val mark = remember(context, settings, dark) {
        val shown = Configuration(settings).apply {
            uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        val themed = context.createConfigurationContext(shown)
        ImageVector.vectorResource(themed.theme, themed.resources, R.drawable.ruttilat_mark)
    }
    Image(mark, null, modifier)
}
