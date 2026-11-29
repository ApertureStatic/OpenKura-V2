package dev.dyzjct.kura.manager

import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.player.PlayerMotionEvent
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.math.vector.Vec2f
import dev.dyzjct.kura.util.player.RotationUtils.getRotationToVec2f
import net.minecraft.world.level.block.Blocks
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

object RotationManager : AlwaysListening {
    private val rotationMap = ConcurrentHashMap<Vec2f, Boolean>()
    private val spoofMap = CopyOnWriteArrayList<Vec2f>()
    private var stop = false

    var lastRotationYaw: Float? = null

    fun onInit() {
        safeEventListener<PlayerMotionEvent>(Int.MAX_VALUE) { event ->
            lastRotationYaw = null
            if (stop) return@safeEventListener
            val block = world.getBlockState(player.blockPosition()).block
            rotationMap.entries.sortedBy { it.value }.forEach { (rotation, _) ->
                event.setRotation(rotation.x, rotation.y)
                lastRotationYaw = rotation.x
                if (block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN) {
                    spoofMap.add(rotation)
                    return@forEach
                }
                rotationMap.remove(rotation)
            }
        }

        safeEventListener<PacketEvents.Send>(Int.MAX_VALUE) { event ->
            if (stop) return@safeEventListener
            val packet = event.packet as? ServerboundMovePlayerPacket ?: return@safeEventListener
            spoofMap.forEach { rotation ->
                packet.yRot = rotation.x
                packet.xRot = rotation.y
                spoofMap.remove(rotation)
                rotationMap.remove(rotation)
            }
        }
    }

    fun stopRotation() {
        stop = true
    }

    fun startRotation() {
        stop = false
    }

    fun <T> withoutRotation(action: () -> T): T {
        val wasStopped = stop
        stop = true
        return try {
            action()
        } finally {
            stop = wasStopped
        }
    }

    fun rotateImmediately(yaw: Float, pitch: Float) {
        runSafe {
            val wasStopped = stop
            stop = true
            try {
                connection.send(ServerboundMovePlayerPacket.Rot(yaw, pitch, player.onGround(), player.horizontalCollision))
                lastRotationYaw = yaw
            } finally {
                stop = wasStopped
            }
        }
    }

    fun rotateImmediately(pos: Vec3) {
        runSafe {
            val rotation = getRotationToVec2f(pos)
            rotateImmediately(rotation.x, rotation.y)
        }
    }

    @JvmStatic
    fun addRotations(yaw: Float, pitch: Float, prio: Boolean = false) {
        rotationMap[Vec2f(yaw, pitch)] = prio
    }

    @JvmStatic
    fun addRotations(rotation: Vec2f, prio: Boolean = false) {
        rotationMap[rotation] = prio
    }

    @JvmStatic
    fun addRotations(blockPos: BlockPos, prio: Boolean = false, side: Boolean = false) {
        runSafe {
            rotationMap[getRotationToVec2f(blockPos.toVec3dCenter(), side)] = prio
        }
    }

    @JvmStatic
    fun addRotations(vec3d: Vec3, prio: Boolean = false, side: Boolean = false) {
        runSafe {
            rotationMap[getRotationToVec2f(vec3d, side)] = prio
        }
    }
}
