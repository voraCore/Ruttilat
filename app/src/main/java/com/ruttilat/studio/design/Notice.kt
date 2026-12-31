package com.ruttilat.studio.design

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.shadow
import com.ruttilat.studio.R
import com.ruttilat.studio.data.Notice
import com.ruttilat.studio.data.say

/** One short line about what just happened, over the bottom of the page, with the way back beside it while there is one. */
@Composable
fun NoticeBar(notice: Notice?, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(notice, modifier, transitionSpec = { riseIn(reduced) togetherWith sinkOut(reduced) }, label = "notice", contentAlignment = Alignment.BottomCenter, contentKey = { it?.text }) { shown ->
        if (shown == null) Spacer(Modifier.fillMaxWidth())
        // A plain box and not a Surface, which would keep every touch from the page: only the way back is there to be touched.
        else Box(Modifier.padding(horizontal = Space.l, vertical = Space.s).widthIn(max = 560.dp).fillMaxWidth().testTag("notice-bar").shadow(6.dp, MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.inverseSurface, MaterialTheme.shapes.medium)) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.inverseOnSurface) {
            Row(Modifier.heightIn(min = 56.dp).padding(start = Space.l, end = Space.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Text(shown.text, Modifier.weight(1f).padding(vertical = Space.m).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                if (shown.undoable) TextButton(onUndo, Modifier.heightIn(min = 48.dp).testTag("notice-undo")) { Text(say(R.string.undo), color = MaterialTheme.colorScheme.inversePrimary) }
            }
        } }
    }
}
