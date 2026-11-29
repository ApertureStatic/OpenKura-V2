package dev.dyzjct.kura.util.player

import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import dev.dyzjct.kura.util.entity.EntityUtils.eyePosition
import dev.dyzjct.kura.util.math.toBlockPos
import dev.dyzjct.kura.util.math.vector.Vec2f
import dev.dyzjct.kura.util.world.getMiningSide
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.module.modules.movement.Blink
import dev.dyzjct.kura.util.extension.toDegree
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.util.RandomSource
import kotlin.math.*

object RotationUtils : AlwaysListening {
    private var actualServerRotation = Rotation.ZERO
    private var theoreticalServerRotation = Rotation.ZERO

    fun calcAbsAngleDiff(a: Float, b: Float): Float {
        return abs(a - b) % 180.0f
    }

    fun calcAngleDiff(a: Float, b: Float): Float {
        val diff = a - b
        return normalizeAngle(diff)
    }

    fun SafeClientEvent.faceEntityClosest(entity: Entity) {
        val rotation = getRotationToEntityClosest(entity)
        player.setRotation(rotation)
    }

    fun SafeClientEvent.getRelativeRotation(entity: Entity): Float {
        return getRelativeRotation(entity.eyePosition)
    }

    fun SafeClientEvent.getRelativeRotation(posTo: Vec3): Float {
        return getRotationDiff(getRotationToVec2f(posTo), Vec2f.ofEntityRotation(player))
    }

    fun getRotationDiff(r1: Vec2f, r2: Vec2f): Float {
        val r1Radians = r1.toRadians()
        val r2Radians = r2.toRadians()
        return acos(
            cos(r1Radians.y) * cos(r2Radians.y) * cos(r1Radians.x - r2Radians.x) + sin(r1Radians.y) * sin(
                r2Radians.y
            )
        ).toDegree()
    }

    fun SafeClientEvent.getRotationToEntityClosest(entity: Entity): Vec2f {
        val box = entity.boundingBox
        val eyePos = player.eyePosition

        if (player.boundingBox.intersects(box)) {
            return getRotationToVec2f(eyePos, box.center)
        }

        val x = eyePos.x.coerceIn(box.minX, box.maxX)
        val y = eyePos.y.coerceIn(box.minY, box.maxY)
        val z = eyePos.z.coerceIn(box.minZ, box.maxZ)

        val hitVec = Vec3(x, y, z)
        return getRotationToVec2f(eyePos, hitVec)
    }

    fun SafeClientEvent.getRotationToEntity(entity: Entity): Vec2f {
        return getRotationToVec2f(entity.position())
    }

    fun SafeClientEvent.fovCheck(pos: Vec3, fov: Float): Boolean {
        return abs(normalizeAngle(player.yRot) - getRotationToVec2f(pos).x) <= fov
    }

    fun SafeClientEvent.getPlayerDirection(): Direction {
        val directionNum = Mth.floor((player.yRot * 4.0f / 360.0f).toDouble() + 0.5) and 3
        if (directionNum == 0) return Direction.SOUTH
        if (directionNum == 1) return Direction.WEST
        if (directionNum == 2) return Direction.NORTH
        return Direction.EAST
    }

    fun SafeClientEvent.resetRotation(rotation: Vec2f?): Vec2f? {
        if (rotation == null) return null
        val yaw: Float = rotation.x + Mth.wrapDegrees(player.yRot - rotation.x)
        val pitch: Float = player.xRot
        return Vec2f(yaw, pitch)
    }

    fun SafeClientEvent.applySensitivityPatch(rotation: Vec2f, previousRotation: Vec2f): Vec2f {
        val mouseSensitivity =
            (mc.options.sensitivity().get() * (1 + Math.random() / 10000000) * 0.6f + 0.2f)
        val multiplier = mouseSensitivity * mouseSensitivity * mouseSensitivity * 8.0f * 0.15
        val yaw =
            previousRotation.x + (((rotation.x - previousRotation.x) / multiplier).roundToInt() * multiplier).toFloat()
        val pitch =
            previousRotation.y + (((rotation.y - previousRotation.y) / multiplier).roundToInt() * multiplier).toFloat()
        return Vec2f(yaw, Mth.clamp(pitch, -90f, 90f))
    }

    fun SafeClientEvent.getRotationToVec2f(posTo: Vec3, side: Boolean = false): Vec2f {
        var posToBetter: Vec3? = null
        if (side) getMiningSide(posTo.toBlockPos())?.let { sideDir ->
            posToBetter = posTo.toBlockPos().relative(sideDir).toVec3dCenter()
                .add(Vec3(sideDir.opposite.step.x * 0.5, sideDir.opposite.step.y * 0.5, sideDir.opposite.step.z * 0.5))
        }
        return getRotationToVec2f(
            player.position().add(0.0, player.getEyeHeight(player.pose).toDouble(), 0.0),
            posToBetter ?: posTo
        )
    }

    fun getRotationToVec2f(posFrom: Vec3, posTo: Vec3): Vec2f {
        return getRotationTo(posTo.subtract(posFrom))
    }

    fun getRotationTo(posTo: Vec3): Vec2f {
        val x = posTo.x
        val y = posTo.y
        val z = posTo.z

        val diffXZ = sqrt(x * x + z * z)

        val yaw = normalizeAngle(Math.toDegrees(atan2(z, x)) - 90.0)
        val pitch = normalizeAngle(Math.toDegrees(-atan2(y, diffXZ)))

        return Vec2f(yaw.toFloat(), pitch.toFloat())
    }

    fun normalizeAngle(angleIn: Double): Double {
        var angle = angleIn
        angle %= 360.0
        if (angle >= 180.0) angle -= 360.0
        if (angle < -180.0) angle += 360.0
        return angle
    }

    fun normalizeAngle(angleIn: Float): Float {
        var angle = angleIn
        angle %= 360.0f
        if (angle >= 180.0f) angle -= 360.0f
        else if (angle < -180.0f) angle += 360.0f
        return angle
    }

    fun normalizeAnglePitch(angleIn: Float): Float {
        var angle = angleIn
        angle %= 180.0f
        if (angle >= 90.0f) angle -= 180.0f
        else if (angle < -90.0f) angle += 180.0f
        return angle
    }

    fun LocalPlayer.setRotation(rotation: Vec2f) {
        this.setYaw(rotation.x)
        this.setPitch(rotation.y)
    }

    fun LocalPlayer.setYaw(yaw: Float) {
        this.yRot += normalizeAngle(yaw - this.yRot)
    }

    fun LocalPlayer.setPitch(pitch: Float) {
        this.xRot = (this.xRot + normalizeAngle(pitch - this.xRot)).coerceIn(-90.0f, 90.0f)
    }

    fun LocalPlayer.legitRotation(rotation: Vec2f): Vec2f {
        return Vec2f(legitYaw(rotation.x), legitPitch(rotation.y))
    }

    fun LocalPlayer.legitYaw(yaw: Float): Float {
        return this.yRot + normalizeAngle(yaw - this.yRot)
    }

    fun LocalPlayer.legitPitch(pitch: Float): Float {
        return (this.xRot + normalizeAngle(pitch - this.xRot)).coerceIn(-90.0f, 90.0f)
    }

    val Direction.yaw: Float
        get() = when (this) {
            Direction.NORTH -> -180.0f
            Direction.SOUTH -> 0.0f
            Direction.EAST -> -90.0f
            Direction.WEST -> 90.0f
            else -> 0.0f
        }

    val gcd: Double
        get() {
            val f = MinecraftWrapper.mc.options.sensitivity().get() * 0.6F.toDouble() + 0.2F.toDouble()
            return f * f * f * 8.0 * 0.15F
        }

    val serverRotation: Rotation
        get() = if (Blink.packets.isNotEmpty()) theoreticalServerRotation else actualServerRotation

    init {
        safeEventListener<PacketEvents.Send> {
            val rotation = when (val packet = it.packet) {
                is ServerboundMovePlayerPacket -> {
                    if (!packet.hasRot) return@safeEventListener
                    Rotation(packet.getYRot(player.yRot), packet.getXRot(player.xRot))
                }
                is ClientboundPlayerPositionPacket -> Rotation(packet.change().yRot(), packet.change().xRot())
                else -> return@safeEventListener
            }

            if (!it.cancelled) {
                actualServerRotation = rotation
            }
            theoreticalServerRotation = rotation
        }
    }

    fun rotMove(target: Float, current: Float, diff: Float): Float {
        return rotMoveNoRandom(target, current, diff)
    }

    fun rotMoveNoRandom(target: Float, current: Float, diff: Float): Float {
        var delta: Float
        if (target > current) {
            val dist1 = target - current
            val dist2 = current + 360 - target
            delta = if (dist1 > dist2) -current - 360 + target else dist1
        } else if (target < current) {
            val dist1 = current - target
            val dist2 = target + 360 - current
            delta = if (dist1 > dist2) current + 360 + target else -dist1
        } else {
            return current
        }

        delta = normalizeAngle(delta)

        return if (abs(delta.toDouble()) < 0.1 * Math.random() + 0.1) {
            current
        } else if (abs(delta.toDouble()) <= diff) {
            current + delta
        } else {
            if (delta < 0) current - diff
            else if (delta > 0) current + diff
            else current
        }
    }
}
