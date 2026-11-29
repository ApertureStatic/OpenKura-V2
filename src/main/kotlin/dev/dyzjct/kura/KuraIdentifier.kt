package dev.dyzjct.kura

import net.minecraft.resources.Identifier
import java.util.*

typealias KuraIdentifier = Identifier

fun KuraIdentifier(path: String): Identifier {
    return Identifier.fromNamespaceAndPath(Kura.MOD_NAME.lowercase(Locale.ROOT), validateKuraPath(path))
}

fun validateKuraPath(path: String): String {
    val ret = StringBuilder()
    for (c in path.lowercase(Locale.ROOT).toCharArray()) {
        if (Identifier.validPathChar(c)) {
            ret.append(c)
        }
    }
    return ret.toString()
}
