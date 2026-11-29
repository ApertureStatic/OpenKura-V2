package dev.dyzjct.kura.command.argument.impl

import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.command.argument.Argument
import net.minecraft.world.entity.player.Player

class PlayerArgument(index: Int) : Argument<Player>(index) {
    override fun complete(input: String): List<String> {
        return EntityManager.players
            .map { it.name.string }
            .filter { it.startsWith(input, true) }
    }

    override fun convertToType(input: String): Player? {
        return EntityManager.players
            .firstOrNull { it.name.string.equals(input, true) }
    }

    override fun toString(): String {
        return "[Player]"
    }
}