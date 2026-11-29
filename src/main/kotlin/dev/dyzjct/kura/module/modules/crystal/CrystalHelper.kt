package dev.dyzjct.kura.module.modules.crystal

import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.world.BlockUtil.canSee
import dev.dyzjct.kura.util.combat.CalcContext
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.toBlockPos
import dev.dyzjct.kura.util.world.noCollision
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.util.extension.fastFloor
import dev.dyzjct.kura.util.extension.sq
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

object CrystalHelper : AlwaysListening {
    val mc = Minecraft.getInstance()
    val EndCrystal.blockPos: BlockPos
        get() = BlockPos(this.position().x.fastFloor(), this.position().y.fastFloor() - 1, this.position().z.fastFloor())

    val LivingEntity.scaledHealth: Float
        get() = this.health + this.absorptionAmount * (this.health / this.maxHealth)

    val LivingEntity.totalHealth: Float
        get() = this.health + this.absorptionAmount

    @JvmStatic
    val LivingEntity.totalHealthStatic: Float
        get() = this.health + this.absorptionAmount

    fun calcCollidingCrystalDamageOld(
        crystals: List<Pair<EndCrystal, CrystalDamage>>,
        placeBox: AABB
    ): Float {
        var max = 0.0f

        for ((crystal, crystalDamage) in crystals) {
            if (!placeBox.intersects(crystal.boundingBox)) continue
            if (crystalDamage.selfDamage > max) {
                max = crystalDamage.selfDamage
            }
        }

        return max
    }

    // The render iterable is backed by Minecraft's live entity map, not a snapshot.
    internal fun SafeClientEvent.crystalCheckEntities(): Iterable<Entity> =
        if (mc.isSameThread) world.entitiesForRendering() else EntityManager.entity

    internal fun SafeClientEvent.calcCollidingCrystalDamage(
        placeBox: AABB, context: CalcContext, mutablePos: BlockPos.MutableBlockPos
    ): Float {
        var maxDamage = 0f
        for (crystal in crystalCheckEntities()) {
            if (crystal !is EndCrystal || crystal.level() !== world || crystal.isRemoved || !crystal.isAlive) continue
            if (!placeBox.intersects(crystal.boundingBox)) continue
            val pos = crystal.position()
            if (player.distanceSqTo(pos) > 6.sq) continue
            val damage = max(context.calcDamage(pos, false, mutablePos), context.calcDamage(pos, true, mutablePos))
            if (damage > maxDamage) maxDamage = damage
        }
        return maxDamage
    }

    @JvmStatic
    fun SafeClientEvent.checkBreakRange(
        entity: EndCrystal,
        breakRange: Float,
        wallCheck: Boolean = false,
        wallRange: Double = 6.0
    ): Boolean {
        return checkBreakRange(
            entity.x,
            entity.y,
            entity.z,
            breakRange,
            wallCheck,
            wallRange
        )
    }

    @JvmStatic
    fun SafeClientEvent.checkBreakRange(
        x: Double,
        y: Double,
        z: Double,
        breakRange: Float,
        wallCheck: Boolean = false,
        wallRange: Double = 6.0
    ): Boolean {
        return player.distanceSqTo(x, y, z) <= breakRange.sq && (canSee(x, y, z) || player.distanceSqTo(
            x,
            y,
            z
        ) <= wallRange.sq || !wallCheck)
    }

    @JvmStatic
    fun SafeClientEvent.isPlaceable(pos: BlockPos, newPlacement: Boolean, mutableBlockPos: BlockPos.MutableBlockPos): Boolean {
        if (!canPlaceCrystalOn(pos)) {
            return false
        }
        val posUp = mutableBlockPos.setAndAdd(pos, 0, 1, 0)
        return if (newPlacement) {
            world.isEmptyBlock(posUp)
        } else {
            isValidMaterial(world.getBlockState(posUp)) && isValidMaterial(
                world.getBlockState(
                    posUp.offset(
                        0,
                        1,
                        0
                    )
                )
            )
        }
    }

    @JvmStatic
    fun BlockPos.MutableBlockPos.setAndAdd(set: BlockPos, add: BlockPos): BlockPos.MutableBlockPos {
        return this.set(set.x + add.x, set.y + add.y, set.z + add.z)
    }

    @JvmStatic
    fun BlockPos.MutableBlockPos.setAndAdd(set: BlockPos, x: Int, y: Int, z: Int): BlockPos.MutableBlockPos {
        return this.set(set.x + x, set.y + y, set.z + z)
    }

    @JvmStatic
    private val mutableBlockPos = ThreadLocal.withInitial {
        BlockPos.MutableBlockPos()
    }

    @JvmStatic
            /** Checks colliding with blocks and given entity */
    fun SafeClientEvent.canPlaceCrystalNew(pos: BlockPos, entity: LivingEntity? = null): Boolean {
        return canPlaceCrystalOn(pos)
                && (entity == null || !getCrystalPlacingBB(pos).intersects(entity.boundingBox))
                && hasValidSpaceForCrystal(pos)
    }

    @JvmStatic
            /** Checks if the block is valid for placing crystal */
    fun SafeClientEvent.canPlaceCrystalOn(pos: BlockPos): Boolean {
        val block = world.getBlockState(pos).block
        return block == Blocks.BEDROCK || block == Blocks.OBSIDIAN
    }

    @JvmStatic
    fun SafeClientEvent.hasValidSpaceForCrystal(pos: BlockPos): Boolean {
        val mutableBlockPos = mutableBlockPos.get()
        return isValidMaterial(world.getBlockState(mutableBlockPos.setAndAdd(pos, 0, 1, 0)))
                && isValidMaterial(world.getBlockState(mutableBlockPos.offset(0, 1, 0)))
    }

    @JvmStatic
    fun SafeClientEvent.isValidMaterial(blockState: BlockState): Boolean {
        return !blockState.liquid() && blockState.canBeReplaced()
    }

    @JvmStatic
    fun SafeClientEvent.isReplaceable(block: Block): Boolean {
        return block === Blocks.FIRE || block === Blocks.VINE
    }

    @JvmStatic
    fun SafeClientEvent.getVecDistance(a: BlockPos, x: Double, y: Double, z: Double): Double {
        val x1 = a.x - x
        val y1 = a.y - y
        val z1 = a.z - z
        return sqrt(x1 * x1 + y1 * y1 + z1 * z1)
    }

    @JvmStatic
    fun SafeClientEvent.getVecDistance(pos: BlockPos, entity: Entity): Double {
        return getVecDistance(pos, entity.x, entity.y, entity.z)
    }

    inline val Entity.realSpeed get() = hypot(x - xo, z - zo)

    @JvmStatic
    fun SafeClientEvent.shouldForcePlace(entity: LivingEntity, forcePlaceHealth: Float): Boolean {
        return (entity.health + entity.absorptionAmount) <= forcePlaceHealth
    }

    @JvmStatic
    fun SafeClientEvent.normalizeAngle(angleIn: Double): Double {
        var angle = angleIn
        angle %= 360.0
        if (angle >= 180.0) {
            angle -= 360.0
        }
        if (angle < -180.0) {
            angle += 360.0
        }
        return angle
    }

    @JvmStatic
    fun normalizeAngle(angleIn: Float): Float {
        var angle = angleIn
        angle %= 360f
        if (angle >= 180f) {
            angle -= 360f
        }
        if (angle < -180f) {
            angle += 360f
        }
        return angle
    }

    fun placeBoxIntersectsCrystalBox(placePos: BlockPos, crystal: EndCrystal): Boolean {
        return placeBoxIntersectsCrystalBox(placePos, crystal.x, crystal.y, crystal.z)
    }

    fun placeBoxIntersectsCrystalBox(
        placePos: BlockPos,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double
    ): Boolean {
        return (crystalY.fastFloor() - placePos.y).withIn(0, 1)
                && (crystalX.fastFloor() - placePos.x).withIn(-1, 1)
                && (crystalZ.fastFloor() - placePos.z).withIn(-1, 1)
    }

    @Suppress("NOTHING_TO_INLINE")
    private inline fun Int.withIn(a: Int, b: Int): Boolean {
        return this in a..b
    }

    @JvmStatic
    fun placeBoxIntersectsCrystalBox(placePos: BlockPos, crystalPos: BlockPos): Boolean {
        return crystalPos.y - placePos.y in 0..2
                && abs(crystalPos.x - placePos.x) < 2
                && abs(crystalPos.z - placePos.z) < 2
    }

    @JvmStatic
    fun placeBoxIntersectsCrystalBox(placePos: Vec3, crystalPos: BlockPos): Boolean {
        return crystalPos.y - placePos.y in 0.0..2.0
                && abs(crystalPos.x - placePos.x) < 2.0
                && abs(crystalPos.z - placePos.z) < 2.0
    }

    @JvmStatic
    fun placeBoxIntersectsCrystalBox(
        placeX: Double,
        placeY: Double,
        placeZ: Double,
        crystalPos: BlockPos
    ): Boolean {
        return crystalPos.y - placeY in 0.0..2.0
                && abs(crystalPos.x - placeX) < 2.0
                && abs(crystalPos.z - placeZ) < 2.0
    }

    @JvmStatic
    fun placeBoxIntersectsCrystalBox(
        placeX: Double,
        placeY: Double,
        placeZ: Double,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double
    ): Boolean {
        return crystalY - placeY in 0.0..2.0
                && abs(crystalX - placeX) < 2.0
                && abs(crystalZ - placeZ) < 2.0
    }

    @JvmStatic
    fun SafeClientEvent.getCrystalPlacingBB(pos: BlockPos): AABB {
        return getCrystalPlacingBB(pos.x, pos.y, pos.z)
    }

    @JvmStatic
    fun getCrystalPlacingBB(x: Int, y: Int, z: Int): AABB {
        return AABB(
            x + 0.001, y + 1.0, z + 0.001,
            x + 0.999, y + 3.0, z + 0.999
        )
    }

    @JvmStatic
    fun SafeClientEvent.getCrystalPlacingBB(pos: Vec3): AABB {
        return getCrystalPlacingBB(pos.x, pos.y, pos.z)
    }

    @JvmStatic
    fun SafeClientEvent.getCrystalPlacingBB(x: Double, y: Double, z: Double): AABB {
        return AABB(
            x - 0.499, y, z - 0.499,
            x + 0.499, y + 2.0, z + 0.499
        )
    }

    @JvmStatic
    fun getCrystalBB(pos: BlockPos): AABB {
        return getCrystalBB(pos.x, pos.y, pos.z)
    }

    @JvmStatic
    fun getCrystalBB(x: Int, y: Int, z: Int): AABB {
        return AABB(
            x - 0.5, y + 1.0, z - 0.5,
            x + 1.5, y + 3.0, z + 1.5
        )
    }

    fun checkPlaceCollision(placeInfo: BlockPos): Boolean {
        return EntityManager.entity.asSequence()
            .filterIsInstance<EndCrystal>()
            .filter { it.isAlive }
            .filter { CrystalUtils.crystalPlaceBoxIntersectsCrystalBox(placeInfo, it) }
            .none()
    }

    fun SafeClientEvent.getPredictedTarget(target: Entity, ticks: Int, ignoreBox: Boolean = false): Vec3 {
        if (ticks <= 0) return Vec3.ZERO
        val motionX = (target.x - target.xOld).coerceIn(-0.6, 0.6)
        val motionY = (target.y - target.yOld).coerceIn(-0.5, 0.5)
        val motionZ = (target.z - target.zOld).coerceIn(-0.6, 0.6)
        val entityBox = target.boundingBox
        var targetBox = entityBox
        for (tick in 0..ticks) {
            targetBox = if (!ignoreBox) {
                canMove(targetBox, motionX, motionY, motionZ)
                    ?: canMove(targetBox, motionX, 0.0, motionZ)
                    ?: canMove(targetBox, 0.0, motionY, 0.0)
                    ?: break
            } else {
                targetBox.move(motionX, motionY, motionZ)
            }
        }
        val offsetX = targetBox.minX - entityBox.minX
        val offsetY = targetBox.minY - entityBox.minY
        val offsetZ = targetBox.minZ - entityBox.minZ
        return Vec3(offsetX, offsetY, offsetZ)
    }

    fun SafeClientEvent.getPredictedPos(target: Entity, ticks: Int, ignoreBox: Boolean = false): Vec3 {
        if (ticks <= 0) return target.position()
        val motion = getPredictedTarget(target, ticks, ignoreBox)
        return target.position().add(motion)
    }

    fun SafeClientEvent.canMove(box: AABB, x: Double, y: Double, z: Double): AABB? {
        synchronized(this) {
            runCatching {
                return box.move(x, y, z).takeIf { world.noCollision(it.center.toBlockPos()) }
            }
            return null
        }
    }
}
