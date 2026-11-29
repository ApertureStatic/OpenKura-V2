package dev.dyzjct.kura.system.render.graphic

import net.minecraft.resources.Identifier
import java.util.*

typealias Texture = Identifier

fun Texture(path: String): Identifier {
    return Identifier.fromNamespaceAndPath("base", validateTexturePath(path))
}

fun Texture(i: Identifier): Identifier {
    return i
}

fun validateTexturePath(path: String): String {
    val ret = StringBuilder()
    for (c in path.lowercase(Locale.ROOT).toCharArray()) {
        if (Identifier.validPathChar(c)) {
            ret.append(c)
        }
    }
    return ret.toString()
}
