package dev.dyzjct.kura.util.combat

import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.util.entity.EntityUtils
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import dev.dyzjct.kura.util.interfaces.tickDelta
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.Level

class MotionTracker(val entity: Entity) {
    private val motionLog = ArrayDeque<Vec3>()

    var prevMotion = Vec3(0.0, 0.0, 0.0); private set
    var motion = Vec3(0.0, 0.0, 0.0); private set

    private fun isExcluded(): Boolean = FriendManager.isTeammate(entity)

    fun reset() {
        synchronized(this) {
            motionLog.clear()
            prevMotion = Vec3.ZERO
            motion = Vec3.ZERO
        }
    }

    fun tick() {
        synchronized(this) {
            if (isExcluded()) {
                motionLog.clear()
                prevMotion = Vec3.ZERO
                motion = Vec3.ZERO
                return
            }

            val world = MinecraftWrapper.world
            val actualMotion = calcActualMotion(entity)
            if (actualMotion.lengthSqr() > MAX_STEP_SQ || (world != null && hasBlockCollision(world, entity.boundingBox))) {
                motionLog.clear()
                prevMotion = Vec3.ZERO
                motion = Vec3.ZERO
                return
            }

            motionLog.add(actualMotion)
            while (motionLog.size > 5) motionLog.removeFirstOrNull()
            prevMotion = motion
            motion = calcAverageMotion()
        }
    }

    /**
     * Calculate the actual motion of given entity
     *
     * @param entity The entity for motion calculation
     * @return Actual motion vector
     */
    private fun calcActualMotion(entity: Entity): Vec3 {
        return Vec3(
            entity.x - entity.xo,
            entity.y - entity.yo,
            entity.z - entity.zo
        )
    }

    /**
     * Calculate the average motion
     *
     * @return Average motion vector
     */
    private fun calcAverageMotion(): Vec3 {
        var sumX = 0.0
        var sumY = 0.0
        var sumZ = 0.0

        for (motion in motionLog) {
            sumX += motion.x
            sumY += motion.y
            sumZ += motion.z
        }

        return Vec3(sumX, sumY, sumZ).scale(1.0 / motionLog.size)
    }

    /**
     * Calculate the predicted position of the target entity based on [calcAverageMotion]
     *
     * @param [ticksAhead] Amount of prediction ahead
     * @param [interpolation] Whether to return interpolated position or not, default value is false (no interpolation)
     * @return Predicted position of the target entity
     */
    fun calcPosAhead(ticksAhead: Int, interpolation: Boolean = false): Vec3 {
        val relativePos = calcRelativePosAhead(ticksAhead, interpolation)
        val partialTicks = if (interpolation) MinecraftWrapper.minecraft.tickDelta else 1.0f
        return EntityUtils.getInterpolatedPos(entity, partialTicks).add(relativePos)
    }

    /**
     * Calculate the predicted moved vector of the target entity based on [calcAverageMotion]
     *
     * @param [ticksAhead] Amount of prediction ahead
     * @param [interpolation] Whether to return interpolated position or not, default value is false (no interpolation)
     * @return Predicted moved vector of the target entity
     */
    fun calcRelativePosAhead(ticksAhead: Int, interpolation: Boolean = false): Vec3 {
        if (ticksAhead <= 0 || isExcluded()) return Vec3.ZERO
        val world = MinecraftWrapper.world ?: return Vec3.ZERO
        val bbox = entity.boundingBox
        if (hasBlockCollision(world, bbox)) return Vec3.ZERO
        val partialTicks = if (interpolation) MinecraftWrapper.minecraft.tickDelta else 1.0f

        val averageMotion = synchronized(this) {
            prevMotion.add(motion.subtract(prevMotion).scale(partialTicks.toDouble()))
        }
        if (averageMotion.lengthSqr() < 1.0E-8) return Vec3.ZERO
        var movedVec = Vec3.ZERO

        for (ticks in 1..ticksAhead) {
            movedVec = if (canMove(
                    world,
                    bbox,
                    movedVec.add(averageMotion)
                )
            ) { // Attempt to move with full motion
                movedVec.add(averageMotion)
            } else if (canMove(
                    world,
                    bbox,
                    movedVec.add(averageMotion.x, 0.0, averageMotion.z)
                )
            ) { // Attempt to move horizontally
                movedVec.add(averageMotion.x, 0.0, averageMotion.z)
            } else if (canMove(world, bbox, movedVec.add(0.0, averageMotion.y, 0.0))) {
                movedVec.add(0.0, averageMotion.y, 0.0)
            } else {
                break
            }
        }

        return movedVec
    }

    private fun canMove(world: Level, bbox: AABB, offset: Vec3): Boolean {
        return !hasBlockCollision(world, bbox.move(offset))
    }

    private fun hasBlockCollision(world: Level, box: AABB): Boolean {
        return world.getBlockCollisions(entity, box.deflate(1.0E-4)).iterator().hasNext()
    }

    companion object {
        private const val MAX_STEP_SQ = 4.0
    }
}
