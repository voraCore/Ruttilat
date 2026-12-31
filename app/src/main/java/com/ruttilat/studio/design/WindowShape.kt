package com.ruttilat.studio.design

import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

/** A phone on its side, a small desktop window or an emulator: wide enough for two columns, too short for bars above and below the content. */
@Composable
internal fun shortWindow(): Boolean {
    val window = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { window.height.toDp() < 540.dp && window.width.toDp() >= 640.dp }
}

/** A narrow screen, or type large enough to make any screen narrow: names keep their width, and what stands beside them becomes a mark. */
@Composable
internal fun tightRow(limit: Dp = 300.dp): Boolean {
    val density = LocalDensity.current
    val width = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    return width / density.fontScale < limit
}
