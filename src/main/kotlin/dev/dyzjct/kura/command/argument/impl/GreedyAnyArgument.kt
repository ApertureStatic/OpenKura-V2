package dev.dyzjct.kura.command.argument.impl

import dev.dyzjct.kura.command.argument.Argument

class GreedyAnyArgument(index: Int) : Argument<String>(index) {
    override fun complete(input: String): List<String>? = null

    override fun convertToType(input: String): String? {
        return input.ifBlank { null }
    }

    override fun toString(): String {
        return "[Component...]"
    }
}
