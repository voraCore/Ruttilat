package com.ruttilat.studio.data

/**
 * The publishers in the order the listener wants them, wherever a reciter is looked for. The [pinned] ones stand first, the rest follow [order], and a
 * publisher in neither keeps its usual place after them.
 */
internal data class SourceOrder(val pinned: List<String> = emptyList(), val order: List<String> = emptyList()) {
    val isUsual: Boolean get() = pinned.isEmpty() && order.isEmpty()

    fun rank(id: String): Int {
        val first = pinned.indexOf(id)
        if (first >= 0) return first
        val next = order.indexOf(id)
        return if (next >= 0) BEHIND_PINNED + next else UNPLACED
    }

    fun <T> arrange(all: Iterable<T>, id: (T) -> String): List<T> = all.sortedBy { rank(id(it)) }

    fun toggled(id: String): SourceOrder = if (id in pinned) copy(pinned = pinned - id) else copy(pinned = pinned + id)

    /** [from] takes the place of [to] in the list that is [shown]. A pinned publisher only moves among the pinned ones, and the others among themselves. */
    fun moved(shown: List<String>, from: String, to: String): SourceOrder {
        if (from == to || (from in pinned) != (to in pinned)) return this
        fun List<String>.swept(): List<String> = indexOf(to).let { at -> if (at < 0 || from !in this) this else toMutableList().apply { remove(from); add(at, from) } }
        if (from in pinned) return copy(pinned = pinned.swept())
        val rest = shown.filter { it !in pinned }
        return copy(order = rest.swept() + order.filter { it !in rest })
    }

    fun encode(): String = listOf(pinned, order).joinToString("\n") { it.joinToString(" ") }

    companion object {
        private const val BEHIND_PINNED = 1_000
        const val UNPLACED = 2_000
        private val name = Regex("[a-z0-9.-]{2,60}")

        fun decode(text: String?): SourceOrder {
            val lists = text.orEmpty().split('\n').map { line -> line.split(' ').filter { it.matches(name) }.distinct().take(200) }
            return SourceOrder(lists.getOrElse(0) { emptyList() }, lists.getOrElse(1) { emptyList() })
        }
    }
}
