package com.ruttilat.studio.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** How a picture, a film or words over the video come and go. */
object LayerMoves {
    const val NONE = "none"
    const val FADE = "fade"
    val all = listOf(NONE, FADE, "rise", "fall", "from-right", "from-left", "grow", "shrink", "turn")
}

/** Where a layer is at one moment of its own time. Between two of them it moves on its own. */
data class LayerKey(
    /** Counted from the moment the layer comes in, so the movement goes with it wherever it is taken. */
    val atMs: Long,
    val x: Float, val y: Float, val scale: Float, val turn: Float, val opacity: Float,
    /** How it leaves this place for the next one. */
    val pace: String = SMOOTH,
) {
    companion object {
        const val SMOOTH = "smooth"
        const val STEADY = "steady"
        const val JUMP = "jump"
        const val SPRING = "spring"
        val paces = listOf(SMOOTH, STEADY, JUMP, SPRING)
        const val MOST = 60
        /** Two places closer than this are one and the same. */
        const val NEAR_MS = 60L

        fun eased(pace: String, part: Float): Float = when (pace) {
            STEADY -> part
            JUMP -> if (part >= 1f) 1f else 0f
            SPRING -> if (part >= 1f) 1f else 1f - 2f.pow(-9f * part) * cos(part * 2.4f * PI.toFloat())
            else -> part * part * (3f - 2f * part)
        }
    }
}

/** The layer as it stands at [timeMs] of the video by the places it was given, before it comes in or goes out. */
fun StudioMedia.placedAt(timeMs: Long): StudioMedia {
    if (keys.isEmpty()) return this
    val time = timeMs - startMs
    val next = keys.indexOfFirst { it.atMs > time }
    fun stand(key: LayerKey) = copy(x = key.x, y = key.y, scale = key.scale, turn = key.turn, opacity = key.opacity)
    if (next == 0) return stand(keys.first())
    if (next < 0) return stand(keys.last())
    val from = keys[next - 1]
    val to = keys[next]
    val part = LayerKey.eased(from.pace, (time - from.atMs).toFloat() / (to.atMs - from.atMs).coerceAtLeast(1))
    fun between(a: Float, b: Float) = a + (b - a) * part
    return copy(x = between(from.x, to.x), y = between(from.y, to.y), scale = between(from.scale, to.scale).coerceAtLeast(.01f), turn = between(from.turn, to.turn), opacity = between(from.opacity, to.opacity).coerceIn(0f, 1f))
}

/**
 * The layer as it is seen at [timeMs]. [reach] is how far it travels when it comes from a side, in parts of the scene. What is there from the first
 * moment of the video to its last neither comes nor goes.
 */
fun StudioMedia.seenAt(timeMs: Long, project: StudioProject, lengthMs: Long): StudioMedia {
    val stands = placedAt(timeMs)
    if (enters == LayerMoves.NONE && leaves == LayerMoves.NONE) return stands
    val end = effectiveEnd(project)
    val span = minOf(moveMs.toLong(), (end - startMs) / 2).coerceAtLeast(1)
    val comes = if (enters == LayerMoves.NONE || startMs <= 0 && enters == LayerMoves.FADE && words != null) 1f else ((timeMs - startMs).toFloat() / span).coerceIn(0f, 1f)
    val goes = if (leaves == LayerMoves.NONE || end >= lengthMs && leaves == LayerMoves.FADE && words != null) 1f else ((end - timeMs).toFloat() / span).coerceIn(0f, 1f)
    if (comes >= 1f && goes >= 1f) return stands
    val (way, part) = if (comes < 1f) enters to comes else leaves to goes
    // It arrives gently and leaves the same way it would have come.
    val near = sin(part * PI.toFloat() / 2)
    val far = 1f - near
    return when (way) {
        "rise" -> stands.copy(y = stands.y + .12f * far, opacity = stands.opacity * near)
        "fall" -> stands.copy(y = stands.y - .12f * far, opacity = stands.opacity * near)
        "from-right" -> stands.copy(x = stands.x + 1.1f * far)
        "from-left" -> stands.copy(x = stands.x - 1.1f * far)
        "grow" -> stands.copy(scale = stands.scale * (.6f + .4f * near), opacity = stands.opacity * near)
        "shrink" -> stands.copy(scale = stands.scale * (1.4f - .4f * near), opacity = stands.opacity * near)
        "turn" -> stands.copy(turn = stands.turn - 60f * far, scale = stands.scale * (.7f + .3f * near), opacity = stands.opacity * near)
        else -> stands.copy(opacity = stands.opacity * part)
    }
}

/** Changes where a layer stands. One that moves by places of its own gets the change at the moment that is seen, and keeps the others. */
fun StudioMedia.changedAt(timeMs: Long, change: (StudioMedia) -> StudioMedia): StudioMedia {
    val next = change(placedAt(timeMs))
    if (keys.isEmpty()) return next
    return next.copy(x = x, y = y, scale = scale, turn = turn, opacity = opacity).keyedAt(timeMs, next)
}

/** Keeps the place of [as] at this moment. A place that is there already is replaced. */
fun StudioMedia.keyedAt(timeMs: Long, like: StudioMedia = placedAt(timeMs)): StudioMedia {
    val time = (timeMs - startMs).coerceAtLeast(0)
    val old = keyNear(timeMs)
    if (old == null && keys.size >= LayerKey.MOST) return this
    val key = LayerKey(old?.atMs ?: time, like.x, like.y, like.scale, like.turn, like.opacity, old?.pace ?: keys.lastOrNull { it.atMs < time }?.pace ?: LayerKey.SMOOTH)
    return copy(keys = (keys.filterNot { it.atMs == key.atMs } + key).sortedBy { it.atMs })
}

fun StudioMedia.keyNear(timeMs: Long): LayerKey? = keys.minByOrNull { kotlin.math.abs(it.atMs - (timeMs - startMs)) }?.takeIf { kotlin.math.abs(it.atMs - (timeMs - startMs)) <= LayerKey.NEAR_MS }

/** Without its last place a layer stands where that place was. */
fun StudioMedia.withoutKey(atMs: Long): StudioMedia {
    val left = keys.filterNot { it.atMs == atMs }
    val gone = keys.firstOrNull { it.atMs == atMs }
    return if (left.isEmpty() && gone != null) copy(keys = left, x = gone.x, y = gone.y, scale = gone.scale, turn = gone.turn, opacity = gone.opacity) else copy(keys = left)
}
