package dev.dyzjct.kura.command.argument.impl

import dev.dyzjct.kura.command.argument.Argument
import dev.dyzjct.kura.util.player.KeyboardUtils

class KeyArgument(index: Int) : Argument<Int>(index) {
    override fun complete(input: String): List<String> {
        return KeyboardUtils.bindNames.filter { it.startsWith(input, ignoreCase = true) }
    }

    override fun convertToType(input: String): Int? = KeyboardUtils.parseToKeyCode(input).takeIf { it >= 0 }

    override fun toString(): String {
        return "[Key]"
    }
}