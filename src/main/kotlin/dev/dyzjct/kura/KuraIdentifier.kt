package dev.dyzjct.kura

import net.minecraft.util.Identifier
import java.util.*

typealias KuraIdentifier = Identifier

fun KuraIdentifier(path: String): Identifier {
    return Identifier.of(Kura.MOD_NAME.lowercase(Locale.ROOT), validateKuraPath(path))
}

fun validateKuraPath(path: String): String {
    val ret = StringBuilder()
    for (c in path.lowercase(Locale.ROOT).toCharArray()) {
        if (Identifier.isPathCharacterValid(c)) {
            ret.append(c)
        }
    }
    return ret.toString()
}
