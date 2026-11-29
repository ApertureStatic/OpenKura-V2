package dev.dyzjct.kura.util.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.floor

object PredictUtil {
    enum class MotionMode {
        Position, Velocity
    }

    /**
     * Port of Namida's PredictUtil.getPos:
     * Simulates {@code ticks} ticks of target motion with sub-step collision sweeps,
     * optional 1-block / 2-block stepping, gravity & air drag, and jump continuation.
     */
    fun SafeClientEvent.getPos(
        entity: Player,
        ticks: Int,
        maxMotionY: Double = 0.34,
        simulation: Int = 5,
        step: Boolean = false,
        doubleStep: Boolean = false,
        jump: Boolean = false,
        inBlockPause: Boolean = true,
        motionMode: MotionMode = MotionMode.Position
    ): Vec3 {
        if (ticks <= 0) return entity.position()
        if (inBlockPause && canCollide(entity, entity.boundingBox)) {
            return entity.position()
        }

        val velocityX: Double
        val velocityY: Double
        val velocityZ: Double
        if (motionMode == MotionMode.Position) {
            velocityX = entity.x - entity.xo
            velocityY = (entity.y - entity.yo).coerceAtMost(maxMotionY)
            velocityZ = entity.z - entity.zo
        } else {
            val vel = entity.deltaMovement
            velocityX = vel.x
            velocityY = vel.y
            velocityZ = vel.z
        }

        if (velocityX == 0.0 && velocityY == 0.0 && velocityZ == 0.0) {
            return entity.position()
        }

        val sim = simulation.coerceAtLeast(1)
        val dims = entity.getDimensions(entity.pose)
        val entityBox = entity.boundingBox
        var motionX = velocityX
        var motionY = velocityY
        var motionZ = velocityZ
        var x = entity.x
        var y = entity.y
        var z = entity.z

        fun canStepTo(px: Double, py: Double, pz: Double): Boolean {
            val bx = floor(px)
            val by = floor(py)
            val bz = floor(pz)
            if (bx < entityBox.maxX && bx + 1.0 > entityBox.minX
                && by < entityBox.maxY && by + 1.0 > entityBox.minY
                && bz < entityBox.maxZ && bz + 1.0 > entityBox.minZ
            ) {
                return true
            }
            return !canCollide(entity, dims.makeBoundingBox(px, py, pz))
        }

        for (i in 0 until ticks) {
            val lastPos = Vec3(x, y, z)
            var move = false
            var fall = false

            search@ for (yTime in sim downTo 0) {
                for (xTime in sim downTo 0) {
                    val xFactor = xTime.toDouble() / sim
                    val yFactor = yTime.toDouble() / sim
                    val dx = motionX * xFactor
                    val dy = motionY * yFactor
                    val dz = motionZ * xFactor
                    if (!canStepTo(x + dx, y + dy, z + dz)) continue

                    if (abs(dx) + abs(dz) + abs(dy) <= 0.05) {
                        if (step
                            && !canStepTo(x + velocityX, y, z + velocityZ)
                            && canStepTo(x + velocityX, y + 1.1, z + velocityZ)
                        ) {
                            y += 1.0
                            motionY = 0.03
                            var stepped = false
                            stepLoop@ for (yTime2 in sim downTo 0) {
                                for (xTime2 in sim downTo 0) {
                                    val xFactor2 = xTime2.toDouble() / sim
                                    val yFactor2 = yTime2.toDouble() / sim
                                    val dx2 = motionX * xFactor2
                                    val dy2 = motionY * yFactor2
                                    val dz2 = motionZ * xFactor2
                                    if (canStepTo(x + dx2, y + dy2, z + dz2)) {
                                        move = true
                                        stepped = true
                                        x += dx2
                                        z += dz2
                                        if (yTime2 > 0) {
                                            y += dy2
                                            fall = true
                                        }
                                        break@stepLoop
                                    }
                                }
                            }
                            if (!stepped) return lastPos
                            break@search
                        } else if (doubleStep
                            && !canStepTo(x + velocityX, y, z + velocityZ)
                            && canStepTo(x + velocityX, y + 2.1, z + velocityZ)
                        ) {
                            y += 2.05
                            motionY = 0.03
                            var stepped = false
                            doubleStepLoop@ for (yTime2 in sim downTo 0) {
                                for (xTime2 in sim downTo 0) {
                                    val xFactor2 = xTime2.toDouble() / sim
                                    val yFactor2 = yTime2.toDouble() / sim
                                    val dx2 = motionX * xFactor2
                                    val dy2 = motionY * yFactor2
                                    val dz2 = motionZ * xFactor2
                                    if (canStepTo(x + dx2, y + dy2, z + dz2)) {
                                        move = true
                                        stepped = true
                                        x += dx2
                                        z += dz2
                                        if (yTime2 > 0) {
                                            y += dy2
                                            fall = true
                                        }
                                        break@doubleStepLoop
                                    }
                                }
                            }
                            if (!stepped) return lastPos
                            break@search
                        } else {
                            return lastPos
                        }
                    } else {
                        move = true
                        x += dx
                        z += dz
                        if (yTime > 0) {
                            y += dy
                            fall = true
                        }
                        break@search
                    }
                }
            }

            if (!move) {
                return lastPos
            }

            if (!entity.isFallFlying) {
                motionX *= 0.99
                motionZ *= 0.99
                motionY *= 0.99
                motionY -= 0.05
            }

            if (!fall) {
                if (entity.onGround()) {
                    motionX = velocityX
                    motionZ = velocityZ
                    motionY = 0.0
                } else if (jump) {
                    motionX = velocityX
                    motionZ = velocityZ
                    motionY = 0.333
                } else {
                    motionY = 0.0
                }
            }
        }

        return Vec3(x, y, z)
    }

    fun SafeClientEvent.getPredictedBox(entity: Player, predictedPos: Vec3): AABB =
        entity.getDimensions(entity.pose).makeBoundingBox(predictedPos)

    fun SafeClientEvent.canMove(pos: Vec3, player: Player): Boolean {
        val box = player.getDimensions(player.pose).makeBoundingBox(pos)
        return !canCollide(player, box) || AABB(BlockPos.containing(pos)).intersects(player.boundingBox)
    }

    fun SafeClientEvent.canCollide(entity: Entity?, box: AABB): Boolean =
        world.getBlockCollisions(entity, box).any { !it.isEmpty }

    fun SafeClientEvent.hasSolidFloorBelow(entity: Player, probeDistance: Double = 0.15): Boolean =
        canCollide(entity, entity.boundingBox.move(0.0, -probeDistance, 0.0))

    /**
     * Simulates an airborne / falling player's trajectory tick-by-tick under vanilla air gravity
     * until floor contact, returning the exact landing position, bounding box, ticks until landing,
     * and intermediate path points.
     */
    fun SafeClientEvent.simulateFall(
        entity: Player,
        maxTicks: Int,
        velocityX: Double,
        velocityY: Double,
        velocityZ: Double,
        maxDropHeight: Double = 6.0
    ): FallPrediction? {
        if (maxTicks <= 0) return null
        if (canCollide(entity, entity.boundingBox)) return null
        val onFloor = entity.onGround() && hasSolidFloorBelow(entity, 0.12)
        if (onFloor && velocityY >= -0.04) return null
        if (entity.isFallFlying && velocityY > -0.25) return null

        val dims = entity.getDimensions(entity.pose)
        var x = entity.x
        var y = entity.y
        var z = entity.z
        var mx = velocityX
        var my = if (!onFloor && velocityY == 0.0) -0.08 else velocityY
        var mz = velocityZ

        for (tick in 1..maxTicks) {
            if (mx != 0.0) {
                val nextX = x + mx
                if (!canCollide(entity, dims.makeBoundingBox(nextX, y, z))) {
                    x = nextX
                } else {
                    mx = 0.0
                }
            }
            if (mz != 0.0) {
                val nextZ = z + mz
                if (!canCollide(entity, dims.makeBoundingBox(x, y, nextZ))) {
                    z = nextZ
                } else {
                    mz = 0.0
                }
            }

            if (my < 0.0) {
                val nextY = y + my
                if (canCollide(entity, dims.makeBoundingBox(x, nextY, z))) {
                    var clearY = y
                    var blockedY = nextY
                    repeat(6) {
                        val mid = (clearY + blockedY) * 0.5
                        if (canCollide(entity, dims.makeBoundingBox(x, mid, z))) {
                            blockedY = mid
                        } else {
                            clearY = mid
                        }
                    }
                    val landingPos = Vec3(x, clearY, z)
                    val dropHeight = (entity.y - clearY).coerceAtLeast(0.0)
                    return FallPrediction(
                        landingPos = landingPos,
                        landingBox = dims.makeBoundingBox(landingPos),
                        ticksToLand = tick,
                        dropHeight = dropHeight
                    )
                } else {
                    y = nextY
                }
            } else if (my > 0.0) {
                val nextY = y + my
                if (!canCollide(entity, dims.makeBoundingBox(x, nextY, z))) {
                    y = nextY
                } else {
                    my = 0.0
                }
            }

            if (entity.y - y > maxDropHeight + 2.5) return null

            my = ((my - 0.08) * 0.98).coerceAtLeast(-3.92)
            mx *= 0.98
            mz *= 0.98
        }

        return null
    }

    data class FallPrediction(
        val landingPos: Vec3,
        val landingBox: AABB,
        val ticksToLand: Int,
        val dropHeight: Double
    )
}
