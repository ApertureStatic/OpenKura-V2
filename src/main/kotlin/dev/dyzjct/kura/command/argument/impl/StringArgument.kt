package dev.dyzjct.kura.command.argument.impl

import dev.dyzjct.kura.command.argument.Argument
import dev.dyzjct.kura.util.interfaces.Alias

class StringArgument(
    index: Int,
    override val name: String,
    override val alias: Array<out String>,
    private val ignoreCase: Boolean
) : Argument<String>(index), Alias {
    override fun complete(input: String): List<String>? {
        return buildList {
            if (name.startsWith(input, ignoreCase)) {
                add(name)
            }
            alias.filterTo(this) {
                it.startsWith(input, ignoreCase)
            }
        }
    }

    override fun convertToType(input: String): String? {
        return if (input.equals(name, ignoreCase) || alias.any { it.equals(input, ignoreCase) }) {
            input
        } else {
            null
        }
    }

    override fun toString(): String {
        return name
    }
}