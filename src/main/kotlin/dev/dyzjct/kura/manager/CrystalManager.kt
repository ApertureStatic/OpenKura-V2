package dev.dyzjct.kura.manager

import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator
import dev.dyzjct.kura.util.math.vector.Vec2f
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.phys.Vec3

object CrystalManager : AlwaysListening {
    @Volatile
    var position: Vec3 = Vec3.ZERO
        private set

    @Volatile
    var eyePosition: Vec3 = Vec3.ZERO
        private set

    @Volatile
    var rotation = Vec2f.ZERO
        private set

    private var tickCounter = 0

    fun onInit() {
        safeEventListener<RunGameLoopEvent.Tick>(true) {
            if (++tickCounter and 1 != 0) return@safeEventListener

            for (entity in EntityManager.livingBase) {
                if (!entity.isAlive || entity.isRemoved) continue
                CrystalDamageCalculator.reductionMap[entity] = CrystalDamageCalculator.DamageReduction(entity)
            }
        }

        safeEventListener<PacketEvents.PostSend>(true) {
            if (it.packet !is ServerboundMovePlayerPacket) return@safeEventListener
            if (it.packet.hasPosition()) {
                position = Vec3(it.packet.x, it.packet.y, it.packet.z)
                eyePosition = Vec3(it.packet.x, it.packet.y + player.getEyeHeight(player.pose), it.packet.z)
            }
            if (it.packet.hasRot) {
                rotation = Vec2f(it.packet.yRot, it.packet.xRot)
            }
        }
    }
}
