package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.entity.EntityUtils.getHealth
import com.mojang.authlib.GameProfile
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.RemotePlayer
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.entity.Entity
import java.util.*

object Blink : Module(name = "Blink", category = Category.MOVEMENT) {
    private val healthCheck by bsetting("HealthCheck", false)
    private val health by isetting("Health", 5, 1, 32).isTrue { healthCheck }

    var packets: Queue<Packet<*>> = LinkedList()
    private var clonedPlayer: RemotePlayer? = null

    override fun onDisable() {
        runSafe {
            while (packets.isNotEmpty()) {
                connection.send(packets.poll())
            }
        }
        val clone = clonedPlayer ?: return
        clonedPlayer = null
        val level = clone.level() as ClientLevel
        if (level.getEntity(clone.id) === clone) {
            level.removeEntity(clone.id, Entity.RemovalReason.DISCARDED)
        }
    }

    override fun onEnable() {
        runSafe {
            var entityId = -1
            while (world.getEntity(entityId) != null) entityId--

            val clone = RemotePlayer(
                world,
                GameProfile(UUID.fromString("60569353-f22b-42da-b84b-d706a65c5ddf"), player.name.string)
            ).apply {
                id = entityId
                copyPosition(player)
                for (potionEffect in player.activeEffects) {
                    addEffect(net.minecraft.world.effect.MobEffectInstance(potionEffect))
                }
                health = player.health
                inventory.replaceWith(player.inventory)
                yRot = player.yRot
            }
            world.addEntity(clone)
            clonedPlayer = clone
        }
    }

    init {
        safeEventListener<PacketEvents.Send> {
            if (isEnabled && (it.packet is ServerboundMovePlayerPacket)) {
                it.cancelled = true
                packets.add(it.packet)
            }
        }
        onMotion {
            if (healthCheck) {
                if (getHealth() <= health) disable()
            }
        }
    }

    override fun getHudInfo(): String {
        return packets.size.toString()
    }
}
