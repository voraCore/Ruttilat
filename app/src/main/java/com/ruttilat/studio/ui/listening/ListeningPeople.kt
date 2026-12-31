package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.SpokenNames
import com.ruttilat.studio.data.spokenName
import com.ruttilat.studio.data.publishedReciterNameKey
import com.ruttilat.studio.data.reciterArabicLetters

internal data class ListeningPerson(
    val key: String,
    val name: String,
    val portraitUrl: String?,
    val readers: List<ListeningReader>,
) {
    val voice: String get() = spokenName(name)
}

/** Keeps older saved tracks and editions without their own photo linked to the same reader. */
internal data class ReciterPortrait(
    val sourceId: String,
    val editionId: String,
    val name: String,
    val personKey: String? = null,
    val url: String? = null,
)

internal fun ListeningTrack.reciterPortrait() = ReciterPortrait(
    id.sourceId, id.readerId, readerName, personKey, portraitUrl,
)

internal fun List<ListeningReader>.listeningPeople(): List<ListeningPerson> =
    groupBy { it.personKey }.map { (key, editions) ->
        val arabic = editions.filter { reciterArabicLetters.containsMatchIn(it.name) }
        ListeningPerson(key, (arabic.firstOrNull { listeningPersonKey(it.name) == key } ?: arabic.firstOrNull())?.name
            ?: editions.first().name, editions.firstNotNullOfOrNull { it.portraitUrl }, editions).also { person -> SpokenNames.learn(person.name, editions.flatMap { it.publishedNames + it.name }) }
    }

/** «مشاري بن راشد» and «مشاري راشد» are one spelled-out name, so the word between father and son does not separate them. */
internal fun listeningPersonKey(name: String): String {
    personKeys[name]?.let { return it }
    val words = publishedReciterNameKey(name).split(' ')
    // The same thousands of names are compared again whenever another publisher answers.
    if (personKeys.size > 24_000) personKeys.clear()
    return words.filterIndexed { index, word -> index == 0 || index == words.lastIndex || word !in sonWords }.joinToString(" ").also { personKeys[name] = it }
}
private val personKeys = java.util.concurrent.ConcurrentHashMap<String, String>()

private val sonWords = setOf("بن", "ابن", "bin", "ibn", "ben")

internal data class PublishedPersonId(val publisher: String, val id: String)

private data class PublisherPerson(
    val scopedKey: String,
    val editions: List<ListeningReader>,
    val names: Set<String>,
    val arabic: String?,
    val primaryKey: String,
)

/** The source's person ID joins its own editions. Only a complete, unambiguous published name can join sources. */
internal fun List<ListeningReader>.withPublishedPeople(): List<ListeningReader> {
    val (indexed, listed) = partition { it.indexed && !it.isArchive }
    val people = listed.joinedByPublishers()
    return if (indexed.isEmpty()) people else people + indexed.following(people)
}

/**
 * The thousands of names of an archive join the people the other publishers already list, and are never asked who is who: among so many names a second
 * «أحمد العجمي» would otherwise part recordings that belong together.
 */
private fun List<ListeningReader>.following(known: List<ListeningReader>): List<ListeningReader> {
    val byName = HashMap<String, String?>()
    val byEnds = HashMap<Pair<String, String>, MutableSet<List<String>>>()
    val firstNames = HashSet<String>()
    for (reader in known) if (!reader.isArchive) for (name in reader.publishedNames + reader.name) {
        val key = listeningPersonKey(name)
        if (key.isBlank()) continue
        byName[key] = if (key in byName && byName[key] != reader.personKey) null else reader.personKey
        val words = key.split(' ')
        firstNames += words.first()
        if (words.size > 1) byEnds.getOrPut(words.first() to words.last()) { mutableSetOf() } += words
    }
    fun person(name: String): String? {
        val key = listeningPersonKey(name)
        if (key in byName) return byName[key]
        val words = key.split(' ')
        if (words.size < 2 || !words.last().startsWith("ال") && words.last() in firstNames) return null
        return byEnds[words.first() to words.last()].orEmpty().filter { other -> if (other.size > words.size) words.appearInOrderIn(other) else other.appearInOrderIn(words) }
            .mapNotNull { byName[it.joinToString(" ")] }.distinct().singleOrNull()
    }
    val (joined, alone) = map { reader -> reader to person(reader.name) }.partition { it.second != null }
    return joined.map { (reader, key) -> reader.copy(personKey = checkNotNull(key)) } + alone.map { it.first.copy(personKey = listeningPersonKey(it.first.name)) }.withShortNamesJoined()
}

private fun List<ListeningReader>.joinedByPublishers(): List<ListeningReader> {
    val keys = mutableMapOf<String, String>()
    fun nameKey(name: String) = keys.getOrPut(name) { listeningPersonKey(name) }
    val people = filterNot { it.isArchive }.groupBy { reader ->
        reader.publisherPersonId?.let { "${it.publisher}:person:${it.id}" } ?: "${reader.sourceId}:edition:${reader.id}"
    }.map { (scopedKey, editions) ->
        val labels = editions.flatMap { listOf(it.name) + it.publishedNames }.distinct()
        val arabic = labels.firstOrNull(reciterArabicLetters::containsMatchIn)
        PublisherPerson(scopedKey, editions, labels.map(::nameKey).filter(String::isNotBlank).toSet(),
            arabic, nameKey(arabic ?: editions.first().name))
    }
    val claims = people.flatMap { person -> person.names.map { it to person } }.groupBy({ it.first }, { it.second })
    val homonyms = claims.filterValues { owners ->
        owners.mapNotNull { it.editions.first().publisherPersonId }
            .groupBy { it.publisher }.any { (_, ids) -> ids.size > 1 }
    }.keys
    fun primaryId(person: PublisherPerson) = if (person.primaryKey.isBlank() || person.primaryKey in homonyms)
        person.scopedKey else person.primaryKey
    val arabicByName = claims.mapValues { (_, owners) ->
        owners.filter { it.arabic != null }.distinctBy(::primaryId)
    }
    val resolved = mutableMapOf<String, ListeningReader>()
    for (person in people) {
        val matches = person.names.filterNot { it in homonyms }.flatMap { arabicByName[it].orEmpty() }.distinctBy(::primaryId)
        val translation = matches.singleOrNull()?.takeIf { person.primaryKey !in homonyms }
        val key = when {
            person.arabic != null -> primaryId(person)
            translation != null -> primaryId(translation)
            matches.size > 1 -> person.scopedKey
            else -> primaryId(person)
        }
        for (reader in person.editions) {
            val display = if (reciterArabicLetters.containsMatchIn(reader.name)) reader.name
                else person.arabic ?: translation?.arabic ?: reader.name
            resolved[reader.key] = if (display == reader.name) reader.copy(personKey = key) else
                reader.copy(name = display, personKey = key, searchName = "${reader.searchName} $display",
                    publishedNames = reader.publishedNames + reader.name)
        }
    }
    return map { resolved[it.key] ?: it }.withShortNamesJoined()
}

/**
 * «مشاري العفاسي» and «مشاري راشد العفاسي» are one person whom publishers name at different length. The names join only when exactly
 * one longer name in the whole directory begins and ends the same, no publisher lists the two as separate people, and the last word is
 * a family name: when it is also somebody's first name, the longer form may well be another person.
 */
internal fun List<ListeningReader>.withShortNamesJoined(): List<ListeningReader> {
    val people = filterNot { it.isArchive }.groupBy { it.personKey }.filterKeys { ':' !in it }
    val words = people.keys.associateWith { it.split(' ') }
    val firstNames = words.values.mapTo(HashSet()) { it.first() }
    val sameEnds = words.keys.groupBy { words.getValue(it).first() to words.getValue(it).last() }
    fun ids(key: String) = people.getValue(key).mapNotNull { it.publisherPersonId }.groupBy({ it.publisher }, { it.id }).mapValues { it.value.toSet() }
    val fullNames = buildMap {
        for ((short, parts) in words) {
            val family = parts.last()
            if (parts.size < 2 || !family.startsWith("ال") && family in firstNames) continue
            val full = sameEnds.getValue(parts.first() to family)
                .filter { words.getValue(it).size > parts.size && parts.appearInOrderIn(words.getValue(it)) }.singleOrNull() ?: continue
            val other = ids(full)
            if (ids(short).none { (publisher, own) -> other[publisher].let { it != null && it != own } }) put(short, full)
        }
    }
    return map { reader -> fullNames[reader.personKey]?.let { reader.copy(personKey = it) } ?: reader }
}

private fun List<String>.appearInOrderIn(longer: List<String>): Boolean {
    val rest = longer.iterator()
    return all { word -> generateSequence { if (rest.hasNext()) rest.next() else null }.any { it == word } }
}

/** Keys saved before a fuller name appeared still find their person. */
internal fun List<ListeningReader>.currentPersonKeys(saved: Collection<String>): Map<String, String> {
    val known = mapTo(HashSet()) { it.personKey }
    val missing = saved.filterNot { it in known }.toSet()
    if (missing.isEmpty()) return emptyMap()
    return filterNot { it.isArchive }.map { listeningPersonKey(it.name) to it.personKey }.filter { it.first in missing }.distinct()
        .groupBy({ it.first }, { it.second }).filterValues { it.size == 1 }.mapValues { it.value.single() }
}

/** Saved playlists include the edition ID even when their old display key or the publisher's spelling has changed. */
internal fun List<ListeningReader>.publishedPortrait(reciter: ReciterPortrait): String? {
    val editionKey = "${reciter.sourceId}:${reciter.editionId}"
    val exact = firstOrNull { !it.isArchive && (it.key == editionKey || it.ownsEditionKey(editionKey)) }
    if (exact != null) return exact.portraitUrl ?: reciter.url
    reciter.url?.let { return it }
    val nameKey = listeningPersonKey(reciter.name)
    val byName = filter { !it.isArchive && (it.personKey == nameKey ||
        (it.publishedNames + it.name).any { name -> listeningPersonKey(name) == nameKey }) }
    // Earlier versions stored the normalized Arabic key without spaces.
    val matches = byName.ifEmpty {
        val saved = reciter.personKey ?: return null
        filter { !it.isArchive && (it.personKey == saved || listeningPersonKey(it.name).filter(Char::isLetterOrDigit) == saved) }
    }
    return if (matches.distinctBy { it.personKey }.size == 1) matches.firstNotNullOfOrNull { it.portraitUrl } else null
}
