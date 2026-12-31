package com.ruttilat.studio.data

/** Search spelling: marks, letter variants and the two shapes of a final taa never separate a name from its query. */
internal fun searchKey(text: String): String = publishedReciterNameKey(text).replace('ة', 'ه')

/** Family names share the article, so it says nothing about how close two of them are. */
internal fun String.withoutArticle(): String = if (startsWith("ال") && length > 4) drop(2) else this

internal class ReciterQuery(text: String) {
    val normalized = searchKey(text)
    val terms = normalized.split(' ').filter(String::isNotEmpty)
}

/** Search tolerates small spelling differences. Publisher identities and displayed names stay exact. */
internal class ReciterNameSearch(text: String) {
    private val normalized = searchKey(text)
    private val words = normalized.split(' ').distinct()

    fun matches(query: ReciterQuery): Boolean = query.normalized.isEmpty() || score(query) > 0

    /** Zero when a term is missing. Whole names lead, then beginnings, then parts of a name, then near spellings. */
    fun score(query: ReciterQuery): Int {
        if (query.terms.isEmpty()) return 0
        var total = 0
        for (term in query.terms) {
            val best = words.maxOf { score(it, term) }
            if (best == 0) return if (normalized.contains(query.normalized)) PART else 0
            total += best
        }
        val together = when {
            normalized == query.normalized -> 30
            normalized.startsWith(query.normalized) -> 14
            query.terms.size > 1 && normalized.contains(query.normalized) -> 10
            else -> 0
        }
        return total / query.terms.size + together
    }

    private fun score(word: String, term: String): Int {
        val bareWord = word.withoutArticle()
        val bareTerm = term.withoutArticle()
        return when {
            word == term || bareWord == bareTerm -> 60
            word.startsWith(term) || bareWord.startsWith(term) || bareWord.startsWith(bareTerm) && term != bareTerm -> 44
            term.length >= 3 && word.contains(term) -> PART
            closeSpelling(bareWord, bareTerm) -> 8
            else -> 0
        }
    }

    private fun closeSpelling(word: String, term: String): Boolean {
        if (term.length !in 5..40 || word.take(2) != term.take(2)) return false
        val limit = if (term.length >= 7) 2 else 1
        if (kotlin.math.abs(word.length - term.length) > limit) return false
        var previous = IntArray(term.length + 1) { it }
        var next = IntArray(term.length + 1)
        for (i in word.indices) {
            next[0] = i + 1
            for (j in term.indices) {
                val substitution = previous[j] + if (word[i] == term[j]) 0 else 1
                next[j + 1] = minOf(next[j] + 1, previous[j + 1] + 1, substitution)
            }
            if (next.min() > limit) return false
            val swap = previous
            previous = next
            next = swap
        }
        return previous.last() <= limit
    }

    private companion object { const val PART = 20 }
}
