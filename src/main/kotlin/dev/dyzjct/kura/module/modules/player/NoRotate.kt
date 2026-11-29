package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.entity.Relative

object NoRotate : Module(name = "NoRotate",  category = Category.PLAYER) {
    init {
        onPacketReceive { event ->
            val packet = event.packet as? ClientboundPlayerPositionPacket ?: return@onPacketReceive
            val change = packet.change()
            val relative = packet.relatives()
            val yaw = if (Relative.Y_ROT in relative) 0f else player.yRot
            val pitch = if (Relative.X_ROT in relative) 0f else player.xRot
            event.replacement = ClientboundPlayerPositionPacket.of(
                packet.id(), PositionMoveRotation(change.position(), change.deltaMovement(), yaw, pitch), relative
            )
        }
    }
}
