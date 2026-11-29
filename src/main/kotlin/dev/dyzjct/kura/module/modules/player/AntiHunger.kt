package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket

object AntiHunger :
    Module(
        name = "AntiHunger",
        description = "Anti Hunger.",
        category = Category.PLAYER
    ) {
    private val noSprint by bsetting("NoSprint", false)

    init {
        onPacketSend {
            if (it.packet is ServerboundPlayerCommandPacket && noSprint) {
                if (it.packet.mode == ServerboundPlayerCommandPacket.Mode.START_SPRINTING) it.cancel()
            }
            if (it.packet is ServerboundMovePlayerPacket && player.fallDistance < 3.0 && !playerController.isBreakingBlock) {
                it.packet.onGround = false
            }
        }
    }
}