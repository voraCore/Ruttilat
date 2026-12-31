package com.ruttilat.studio.data

import java.io.IOException
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

/** A failure explained in the words of the interface. What a library says of itself has no such mark and is never shown. */
interface Told

open class ToldIOException(message: String, cause: Throwable? = null) : IOException(message, cause), Told
open class ToldStateException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause), Told
open class ToldArgumentException(message: String) : IllegalArgumentException(message), Told

internal fun Throwable.told(): String? = message?.takeIf { this is Told && it.isNotBlank() }

internal fun tell(message: String): Nothing = throw ToldStateException(message)

@OptIn(ExperimentalContracts::class)
internal inline fun checkTold(value: Boolean, message: () -> String) {
    contract { returns() implies value }
    if (!value) tell(message())
}

@OptIn(ExperimentalContracts::class)
internal inline fun requireTold(value: Boolean, message: () -> String) {
    contract { returns() implies value }
    if (!value) throw ToldArgumentException(message())
}

@OptIn(ExperimentalContracts::class)
internal inline fun <T : Any> requireNotNullTold(value: T?, message: () -> String): T {
    contract { returns() implies (value != null) }
    return value ?: throw ToldArgumentException(message())
}
