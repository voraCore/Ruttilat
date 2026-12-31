package com.ruttilat.studio.design

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/** Carries one row of a lazy list under the finger. The others make room as it passes, and the list follows at its edges. */
@Stable
class ReorderState internal constructor(private val list: LazyListState, private val edge: Float) {
    /** Whether the first may take the place of the second. */
    internal var movable: (Any, Any) -> Boolean = { _, _ -> true }
    internal var onMove: (Any, Any) -> Unit = { _, _ -> }
    internal var onDropped: () -> Unit = {}
    var carried by mutableStateOf<Any?>(null)
        private set
    internal var offset by mutableFloatStateOf(0f)
        private set
    private var leaving = -1

    internal fun lift(key: Any) { carried = key; offset = 0f; leaving = -1 }

    internal fun drag(by: Float) { offset += by; settle() }

    internal fun drop() {
        if (carried == null) return
        carried = null
        offset = 0f
        onDropped()
    }

    private fun settle() {
        val key = carried ?: return
        val rows = list.layoutInfo.visibleItemsInfo
        val own = rows.firstOrNull { it.key == key } ?: return
        // The previous move is not laid out yet.
        if (own.index == leaving) return
        leaving = -1
        val middle = own.offset + offset + own.size / 2f
        val over = rows.firstOrNull { it.key != key && movable(key, it.key) && middle >= it.offset && middle < it.offset + it.size } ?: return
        val down = over.index > own.index
        val slot = if (down) over.offset + over.size - own.size else over.offset
        // Rows of different height change places only once the carried one fits where the other was.
        if (if (down) own.offset + offset < slot - own.size / 2f else own.offset + offset > slot + own.size / 2f) return
        val first = list.firstVisibleItemIndex
        if (own.index == first || over.index == first) list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        leaving = own.index
        offset += own.offset - slot
        onMove(key, over.key)
    }

    internal suspend fun follow() {
        while (carried != null) {
            withFrameNanos { }
            // A quick finger passes several rows and rests before the first change is laid out.
            settle()
            val own = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == carried } ?: continue
            val top = own.offset + offset
            val past = top + own.size - (list.layoutInfo.viewportEndOffset - edge)
            val before = top - (list.layoutInfo.viewportStartOffset + edge)
            val push = when { past > 0 -> past * .16f; before < 0 -> before * .16f; else -> continue }
            offset += list.scrollBy(push)
            settle()
        }
    }
}

@Composable
fun rememberReorderState(list: LazyListState, movable: (Any, Any) -> Boolean, onMove: (Any, Any) -> Unit, onDropped: () -> Unit): ReorderState {
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val state = remember(list, edge) { ReorderState(list, edge) }
    val move by rememberUpdatedState(onMove)
    val dropped by rememberUpdatedState(onDropped)
    val can by rememberUpdatedState(movable)
    state.onMove = { from, to -> move(from, to) }
    state.onDropped = { dropped() }
    state.movable = { from, to -> can(from, to) }
    LaunchedEffect(state.carried) { state.follow() }
    return state
}

/** The row itself: it rises a little while carried. */
fun Modifier.carriedBy(state: ReorderState, key: Any): Modifier = if (state.carried != key) this else
    zIndex(1f).graphicsLayer { translationY = state.offset; shadowElevation = 10.dp.toPx() }

/** The part of the row that is held to carry it. */
fun Modifier.carryHandle(state: ReorderState, key: Any): Modifier = pointerInput(state, key) {
    detectDragGestures(onDragStart = { state.lift(key) }, onDragEnd = state::drop, onDragCancel = state::drop) { change, amount ->
        change.consume()
        state.drag(amount.y)
    }
}
