package com.ruttilat.studio.ui.studio

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CropPortrait
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.StayCurrentLandscape
import androidx.compose.material.icons.outlined.StayCurrentPortrait
import androidx.compose.ui.graphics.vector.ImageVector
import com.ruttilat.studio.R
import com.ruttilat.studio.data.FrameShape
import com.ruttilat.studio.data.say

internal val FrameShape.label: String get() = say(when (this) {
    FrameShape.PORTRAIT -> R.string.portrait_9_16
    FrameShape.POST -> R.string.post_4_5
    FrameShape.SQUARE -> R.string.square_1_1
    FrameShape.LANDSCAPE -> R.string.landscape_16_9
})
internal val FrameShape.icon: ImageVector get() = when (this) {
    FrameShape.PORTRAIT -> Icons.Outlined.StayCurrentPortrait
    FrameShape.POST -> Icons.Outlined.CropPortrait
    FrameShape.SQUARE -> Icons.Outlined.CropSquare
    FrameShape.LANDSCAPE -> Icons.Outlined.StayCurrentLandscape
}
