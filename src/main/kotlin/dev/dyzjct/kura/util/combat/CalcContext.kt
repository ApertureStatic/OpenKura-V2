package dev.dyzjct.kura.util.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.system.render.graphic.mask.DirectionMask
import dev.dyzjct.kura.util.extension.fastFloor
import dev.dyzjct.kura.util.math.distanceTo
import dev.dyzjct.kura.util.world.FastRayTraceAction
import dev.dyzjct.kura.util.world.fastRaytrace
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.Difficulty
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ServerExplosion
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class CalcContext(
    private val event: SafeClientEvent,
    val entity: LivingEntity,
    val predictPos: Vec3
) {
    val currentPos = entity.position()
    val currentBox = getBoundingBox(entity, currentPos)
    val predictBox = getBoundingBox(entity, predictPos)

    private val predicting = currentPos.distanceToSqr(predictPos) > 0.01
    private val isPlayer = entity is Player
    private val difficulty = event.world.difficulty
    private val reduction = DamageReduction(entity)

    private val exposureSample = ExposureSample.getExposureSample(entity.bbWidth, entity.bbHeight)
    private val samplePoints = exposureSample.offset(currentBox.minX, currentBox.minY, currentBox.minZ)
    private val samplePointsPredict = exposureSample.offset(predictBox.minX, predictBox.minY, predictBox.minZ)

    fun calcDamageWithTerrain(pos: Vec3): Float {
        if (difficulty == Difficulty.PEACEFUL) return 0.0f
        val distance = currentPos.distanceTo(pos) / 12.0
        if (distance > 1.0) return 0.0f
        // A crystal inside the player's box still needs exposure checks when the player is burrowed.
        val exposure = ServerExplosion.getSeenPercent(pos, entity).toDouble()
        val impact = (1.0 - distance) * exposure
        val damage = ((impact * impact + impact) * 42.0 + 1.0).toFloat()
        return reduction.calcDamage(calcDifficultyDamage(damage), true)
    }

    fun checkColliding(pos: Vec3): Boolean {
        val box = AABB(
            pos.x - 0.499, pos.y, pos.z - 0.499,
            pos.x + 0.499, pos.y + 2.0, pos.z + 0.499
        )

        return !box.intersects(currentBox)
                && (!predicting && !box.intersects(predictBox))
    }

    fun calcDamage(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        predict: Boolean,
        mutableBlockPos: BlockPos.MutableBlockPos,
    ) = calcDamage(crystalX, crystalY, crystalZ, predict, 6.0f, mutableBlockPos)

    fun calcDamage(
        pos: Vec3,
        predict: Boolean,
        mutableBlockPos: BlockPos.MutableBlockPos,
    ) = calcDamage(pos, predict, 6.0f, mutableBlockPos)

    fun calcDamage(
        pos: Vec3,
        predict: Boolean,
        size: Float,
        mutableBlockPos: BlockPos.MutableBlockPos
    ) = calcDamage(pos.x, pos.y, pos.z, predict, size, mutableBlockPos)

    fun calcMaxDamage(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos
    ): Float {
        val current = calcDamage(crystalX, crystalY, crystalZ, false, 6.0f, mutableBlockPos, defaultRaytraceAction)
        if (!predicting) return current
        val predicted = calcDamage(crystalX, crystalY, crystalZ, true, 6.0f, mutableBlockPos, defaultRaytraceAction)
        return max(current, predicted)
    }

    fun calcMaxDamage(
        pos: Vec3,
        mutableBlockPos: BlockPos.MutableBlockPos
    ): Float = calcMaxDamage(pos.x, pos.y, pos.z, mutableBlockPos)

    fun calcMaxDamage(
        pos: Vec3,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float {
        val current = calcDamage(pos.x, pos.y, pos.z, false, 6.0f, mutableBlockPos, function)
        if (!predicting) return current
        val predicted = calcDamage(pos.x, pos.y, pos.z, true, 6.0f, mutableBlockPos, function)
        return max(current, predicted)
    }

    fun calcDamage(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        predict: Boolean,
        size: Float,
        mutableBlockPos: BlockPos.MutableBlockPos
    ) = calcDamage(crystalX, crystalY, crystalZ, predict, size, mutableBlockPos, defaultRaytraceAction)

    fun calcDamage(
        pos: Vec3,
        predict: Boolean,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ) = calcDamage(pos, predict, 6.0f, mutableBlockPos, function)

    fun calcDamage(
        pos: Vec3,
        predict: Boolean,
        size: Float,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ) = calcDamage(pos.x, pos.y, pos.z, predict, size, mutableBlockPos, function)

    fun calcDamage(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        predict: Boolean,
        size: Float,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float = calcDamageIn(event.world, crystalX, crystalY, crystalZ, predict, size, mutableBlockPos, function)

    internal fun calcDamageIn(
        terrain: BlockGetter,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        predict: Boolean,
        size: Float,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float = with(terrain) {
        if (difficulty == Difficulty.PEACEFUL) return 0.0f
        val entityPos = if (predict) predictPos else currentPos
        val damage = if (crystalY - entityPos.y > exposureSample.maxY && CrystalUtils.isResistant(
                getBlockState(mutableBlockPos.set(crystalX.fastFloor(), crystalY.fastFloor() - 1, crystalZ.fastFloor()))
            )
        ) 1.0f else calcRawDamage(crystalX, crystalY, crystalZ, size, predict, mutableBlockPos, function)
        return reduction.calcDamage(calcDifficultyDamage(damage), true)
    }

    private fun calcDifficultyDamage(damage: Float) =
        if (isPlayer) {
            when (difficulty) {
                Difficulty.EASY -> {
                    min(damage * 0.5f + 1.0f, damage)
                }

                Difficulty.HARD -> {
                    damage * 1.5f
                }

                else -> {
                    damage
                }
            }
        } else {
            damage
        }

    private fun BlockGetter.calcRawDamage(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        size: Float,
        predict: Boolean,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float {
        val entityPos = if (predict) predictPos else currentPos
        val doubleSize = size * 2.0f
        val dx = entityPos.x - crystalX
        val dy = entityPos.y - crystalY
        val dz = entityPos.z - crystalZ
        val distSq = dx * dx + dy * dy + dz * dz
        val doubleSizeD = doubleSize.toDouble()
        if (distSq > doubleSizeD * doubleSizeD) return 0.0f
        val scaledDist = (sqrt(distSq) / doubleSizeD).toFloat()

        val factor =
            (1.0f - scaledDist) * getExposureAmount(crystalX, crystalY, crystalZ, predict, mutableBlockPos, function)
        return floor((factor * factor + factor) * doubleSize * 3.5f + 1.0f)
    }

    private fun BlockGetter.getExposureAmount(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        predict: Boolean,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float {
        val box = if (predict) predictBox else currentBox
        if (box.isInside(crystalX, crystalY, crystalZ)) return 1.0f

        val array = if (predict) samplePointsPredict else samplePoints
        return countSamplePoints(array, crystalX, crystalY, crystalZ, mutableBlockPos, function)
    }

    private fun BlockGetter.countSamplePoints(
        samplePoints: Array<Vec3>,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        blockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float {
        var count = 0

        for (i in samplePoints.indices) {
            val samplePoint = samplePoints[i]
            if (!fastRaytrace(samplePoint, crystalX, crystalY, crystalZ, 20, blockPos, function)) {
                count++
            }
        }

        return count.toFloat() / samplePoints.size
    }

    private fun BlockGetter.countSamplePointsOptimized(
        samplePoints: Array<Vec3>,
        box: AABB,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos,
        function: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float {
        var count = 0
        var total = 0

        val sideMask = getSideMask(box, crystalX, crystalY, crystalZ)
        for (i in samplePoints.indices) {
            val pointMask = exposureSample.getMask(i)
            if (sideMask and pointMask == 0x00) {
                continue
            }

            total++
            val samplePoint = samplePoints[i]
            if (!fastRaytrace(samplePoint, crystalX, crystalY, crystalZ, 20, mutableBlockPos, function)) {
                count++
            }
        }

        return count.toFloat() / total.toFloat()
    }

    private fun getSideMask(
        box: AABB,
        posX: Double,
        posY: Double,
        posZ: Double
    ): Int {
        var mask = 0x00

        if (posX < box.minX) {
            mask = DirectionMask.WEST
        } else if (posX > box.maxX) {
            mask = DirectionMask.EAST
        }

        if (posY < box.minY) {
            mask = mask or DirectionMask.DOWN
        } else if (posY > box.maxY) {
            mask = mask or DirectionMask.UP
        }

        if (posZ < box.minZ) {
            mask = mask or DirectionMask.NORTH
        } else if (posZ > box.maxZ) {
            mask = mask or DirectionMask.SOUTH
        }

        return mask
    }

    private fun AABB.isInside(
        x: Double,
        y: Double,
        z: Double
    ): Boolean {
        return x >= this.minX && x <= this.maxX
                && y >= this.minY && y <= this.maxY
                && z >= this.minZ && z <= this.maxZ
    }

    private fun getBoundingBox(entity: LivingEntity, pos: Vec3): AABB {
        val halfWidth = min(entity.bbWidth.toDouble(), 2.0) / 2.0
        val height = min(entity.bbHeight.toDouble(), 3.0)

        return AABB(
            pos.x - halfWidth, pos.y, pos.z - halfWidth,
            pos.x + halfWidth, pos.y + height, pos.z + halfWidth
        )
    }

    companion object {
        private val defaultRaytraceAction: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction = { _, blockState ->
            if (!blockState.isAir && CrystalUtils.isResistant(blockState)) {
                FastRayTraceAction.CALC
            } else {
                FastRayTraceAction.SKIP
            }
        }
    }
}
