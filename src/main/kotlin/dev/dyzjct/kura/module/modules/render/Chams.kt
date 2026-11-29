package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.player.Player
import java.awt.Color

object Chams : Module(name = "Chams", category = Category.RENDER) {
    var players by bsetting("PLayers", true)
    private var playerColor by csetting("PlayerColor", Color(132, 123, 54, 120))
    private var friendColor by csetting("FriendColor", Color(0, 255, 255, 120))
    var crystals by bsetting("Crystals", true)
    private var crystalColor by csetting("CrystalColor", Color(231, 51, 251, 120))

    fun getEntityColor(entity: Entity): Color {
        return when (entity) {
            is Player -> {
                if (FriendManager.isFriend(entity)) {
                    friendColor
                } else playerColor
            }

            is EndCrystal -> {
                crystalColor
            }

            else -> {
                Color.WHITE
            }
        }
    }
}