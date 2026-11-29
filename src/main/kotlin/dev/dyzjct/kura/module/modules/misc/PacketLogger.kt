package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket

object PacketLogger : Module(
    "PacketLogger",
    description = "Draw Packet Name in Chat.",
    category = Category.MISC
) {
    private var jump by bsetting("Jump", false)
    private var move by bsetting("Move", false)
    private var place by bsetting("Place", false)
    private var mine by bsetting("Mine", false)
    private var slot by bsetting("Slot", false)
    private var rotate by bsetting("Rotate", false)
    private var jumped = false
    private var height = 0.0

    init {
        onPacketSend { event ->
            if (event.packet is ServerboundMovePlayerPacket && move) {
                val packetMode =
                    if (event.packet is ServerboundMovePlayerPacket.PosRot) "Full" else if (event.packet is ServerboundMovePlayerPacket.Pos) "PositionAndOnGround" else if (event.packet is ServerboundMovePlayerPacket.Rot) "LookAndOnGround" else "OnGroundOnly"
                ChatUtil.sendMessage("${packetMode}:${event.packet.x.toInt()} ${event.packet.y.toInt()} ${event.packet.z.toInt()}")
            }
            if (event.packet is ServerboundUseItemOnPacket && place) {
                ChatUtil.sendMessage("Pos:" + event.packet.hitResult().blockPos.toString())
            }
            if (event.packet is ServerboundPlayerActionPacket && mine) {
                ChatUtil.sendMessage(event.packet.action.name)
            }
            if (event.packet is ServerboundMovePlayerPacket && jumped && jump) {
                if (player.onGround) {
                    jumped = false
                    height = 0.0
                } else {
                    ChatUtil.sendMessage((event.packet.y - height).toString())
                }
            }
            if (event.packet is ServerboundContainerClickPacket && slot) {
                ChatUtil.sendMessage(event.packet.containerInput().name)
            }
        }

        onMotion {
            if (mc.options.keyJump.isDown && jump) {
                jumped = true
                height = player.y
                ChatUtil.sendMessage("Check Enabled!")
            }
            if (rotate) {
                ChatUtil.sendMessage("${ChatUtil.GREEN}PlayerYaw:${ChatUtil.AQUA} " + player.yRot + " ${ChatUtil.GREEN} PlayerPitch: ${ChatUtil.AQUA}" + player.xRot)
            }
        }
    }
}
