package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket

object BetterEat : Module(
    name = "BetterEat",
    category = Category.MISC
) {
    val packetEat by bsetting("PacketEat", true)
    private val switchReset by bsetting("SwitchReset", false)

    init {
        onPacketSend {
            if (it.packet is ServerboundSetCarriedItemPacket && player.isUsingItem && switchReset) {
                player.stopUsingItem()
            }
        }
    }
}