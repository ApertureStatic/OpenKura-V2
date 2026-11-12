@file:Suppress("NOTHING_TO_INLINE")

package dev.dyzjct.kura.util.extension

fun String.max(max: Int) = this.substring(0, this.length.coerceAtMost(max))

inline fun String.max(max: Int, suffix: String): String {
    return if (this.length > max) {
        this.max(max - suffix.length) + suffix
    } else {
        this.max(max)
    }
}

inline fun String.surroundedBy(
    prefix: CharSequence,
    suffix: CharSequence,
    ignoreCase: Boolean = false
) = this.startsWith(prefix, ignoreCase) && this.endsWith(suffix, ignoreCase)

inline fun String.surroundedBy(prefix: Char, suffix: Char, ignoreCase: Boolean = false) =
    this.startsWith(prefix, ignoreCase) && this.endsWith(suffix, ignoreCase)

inline fun String.mapEach(vararg delimiters: Char, transformer: (String) -> String) =
    split(*delimiters).map(transformer)

inline fun String.capitalize(): String {
    return this.replaceFirstChar { if (it.isLowerCase()) it.titlecaseChar() else it }
}

inline fun String.normalizeCase(): String {
    return this.mapIndexed { (i, char) ->
        if (i == 0) {
            char.titlecaseChar()
        } else {
            char.lowercaseChar()
        }
    }
}

inline fun String.mapIndexed(transformer: (IndexedValue<Char>) -> Char): String {
    val charArray = CharArray(this.length)
    for (it in this.withIndex()) {
        charArray[it.index] = transformer.invoke(it)
    }
    return String(charArray)
}
