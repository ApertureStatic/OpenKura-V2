package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.inventory.armorItems
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.PosRot
import net.minecraft.world.item.Items

object NoFall : Module(
    name = "NoFall",
    description = "Prevents fall damage",
    category = Category.PLAYER
) {
    private val mode = msetting("Mode", NoFallMode.Packet)
    private val distance = dsetting("Distance", 3.0, 0.0, 8.0, 0.1)

    init {
        // Nyx resets the fall distance at the start of the client tick. Kura's
        // TickEvent.Pre runs before the player tick as well.
        safeEventListener<TickEvent.Pre> {
            if (mode.value != NoFallMode.Grim) return@safeEventListener
            if (!isFalling()) return@safeEventListener
            connection.send(
                PosRot(
                    player.x,
                    player.y + 1.0E-9,
                    player.z,
                    player.yRot,
                    player.xRot,
                    false,
                    false
                )
            )
            player.resetFallDistance()
        }

        onPacketSend { event ->
            if (hasElytra()) return@onPacketSend
            if (mode.value != NoFallMode.Packet) return@onPacketSend
            val packet = event.packet as? ServerboundMovePlayerPacket ?: return@onPacketSend
            if (player.fallDistance >= distance.value) packet.onGround = true
        }
    }

    private fun SafeClientEvent.hasElytra(): Boolean = player.armorItems.any { it.item == Items.ELYTRA }

    private fun SafeClientEvent.isFalling(): Boolean =
        player.fallDistance > player.maxFallDistance && !player.onGround() && !player.isFallFlying

    private enum class NoFallMode { Packet, Grim }
}
