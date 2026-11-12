@file:Suppress("FunctionName")

package dev.dyzjct.kura.util.extension

import dev.dyzjct.kura.util.interfaces.DisplayEnum
import java.util.*

inline fun <reified K : Enum<K>, V> EnumMap(): EnumMap<K, V> {
    return EnumMap<K, V>(K::class.java)
}

inline fun <reified E : Enum<E>> EnumSet(): EnumSet<E> {
    return EnumSet.noneOf(E::class.java)
}

fun <E : Enum<E>> E.next(): E = declaringJavaClass.enumConstants.run { get((ordinal + 1) % size) }

fun Enum<*>.readableName() =
    (this as? DisplayEnum)?.displayName
        ?: name.mapEach('_') { it.lowercase().capitalize() }.joinToString(" ")
