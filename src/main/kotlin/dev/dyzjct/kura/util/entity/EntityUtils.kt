package dev.dyzjct.kura.util.entity

import net.minecraft.world.entity.TamableAnimal
import net.minecraft.world.entity.animal.equine.AbstractHorse
import net.minecraft.world.entity.animal.golem.IronGolem
import net.minecraft.world.entity.animal.pig.Pig
import net.minecraft.world.entity.animal.wolf.Wolf
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.extension.fastFloor
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.toBlockPos
import dev.dyzjct.kura.util.world.BlockUtil.canSeeEntity
import net.minecraft.world.level.block.*
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.monster.Enderman
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.entity.animal.Animal
import net.minecraft.world.entity.player.Player
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
import net.minecraft.world.entity.player.Input
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

object EntityUtils : MinecraftWrapper {
    val SafeClientEvent.baseMoveSpeed: Double
        get() {
            var n = 0.2873
            if (player.hasEffect(MobEffects.SPEED)) {
                player.getEffect(MobEffects.SPEED)?.let {
                    n *= 1.0 + 0.2 * (it.amplifier + 1)
                }
            }
            return n
        }

    val SafeClientEvent.jumpSpeed: Double
        get() {
            var jumpSpeed = 0.3999999463558197
            if (player.hasEffect(MobEffects.JUMP_BOOST)) {
                player.getEffect(MobEffects.JUMP_BOOST)?.let {
                    val amplifier = it.amplifier.toDouble()
                    jumpSpeed += (amplifier + 1) * 0.1
                }
            }
            return jumpSpeed
        }

    val SafeClientEvent.viewEntity get() = mc.cameraEntity ?: player
    val Entity.eyePosition get() = Vec3(this.position().x, this.position().y + this.getEyeHeight(this.pose), this.position().z)
    val Entity.lastTickPos get() = Vec3(this.xOld, this.yOld, this.zOld)
    val Entity.flooredPosition get() = BlockPos(this.position().x.fastFloor(), this.position().y.fastFloor(), this.position().z.fastFloor())
    val Entity.betterPosition
        get() = BlockPos(
            this.position().x.fastFloor(),
            (this.position().y + 0.25).fastFloor(),
            this.position().z.fastFloor()
        )
    val Entity.isTamed: Boolean get() = this is TamableAnimal && this.isTame || this is AbstractHorse && this.isTamed()
    val Entity.isInOrAboveLiquid
        get() = this.isInWater || this.isInLava || level().containsAnyLiquid(
            boundingBox.inflate(
                0.0,
                -1.0,
                0.0
            )
        )
    val Entity.preventEntitySpawning get() = this !is ItemEntity
    val Player.isFriend get() = FriendManager.isFriend(this.name.toString())
    private fun isNeutralMob(entity: Entity) =
        entity is Pig || entity is Zombie || entity is Wolf || entity is Enderman || entity is IronGolem

    /**
     * Find the entities interpolated position
     */
    fun getInterpolatedPos(entity: Entity, ticks: Float): Vec3 =
        entity.lastTickPos.add(getInterpolatedAmount(entity, ticks))

    /**
     * Find the entities interpolated amount
     */
    fun getInterpolatedAmount(entity: Entity, ticks: Float): Vec3 =
        entity.position().subtract(entity.lastTickPos).scale(ticks.toDouble())

    fun isMoving(): Boolean {
        return player?.input?.moveVector?.let { it.x != 0f || it.y != 0f } ?: false
    }

    fun SafeClientEvent.getHealth(): Float {
        val livingBase = player as LivingEntity
        return livingBase.health + livingBase.absorptionAmount
    }

    fun SafeClientEvent.getJumpEffect(): Int {
        return player.getEffect(MobEffects.JUMP_BOOST)?.let {
            it.amplifier + 1
        } ?: 0
    }

    fun autoCenter() {
        runSafe {
            val centerPos = player.blockPosition()
            val y = centerPos.y.toDouble()
            var x = centerPos.x.toDouble()
            var z = centerPos.z.toDouble()
            val plusPlus = Vec3(x + 0.5, y, z + 0.5)
            val plusMinus = Vec3(x + 0.5, y, z - 0.5)
            val minusMinus = Vec3(x - 0.5, y, z - 0.5)
            val minusPlus = Vec3(x - 0.5, y, z + 0.5)
            if (getDst(plusPlus) < getDst(
                    plusMinus
                ) && getDst(plusPlus) < getDst(
                    minusMinus
                ) && getDst(plusPlus) < getDst(
                    minusPlus
                )
            ) {
                x = centerPos.x + 0.5
                z = centerPos.z + 0.5
                centerPlayer(x, y, z)
            }
            if (getDst(plusMinus) < getDst(
                    plusPlus
                ) && getDst(plusMinus) < getDst(
                    minusMinus
                ) && getDst(plusMinus) < getDst(
                    minusPlus
                )
            ) {
                x = centerPos.x + 0.5
                z = centerPos.z - 0.5
                centerPlayer(x, y, z)
            }
            if (getDst(minusMinus) < getDst(
                    plusPlus
                ) && getDst(minusMinus) < getDst(
                    plusMinus
                ) && getDst(minusMinus) < getDst(
                    minusPlus
                )
            ) {
                x = centerPos.x - 0.5
                z = centerPos.z - 0.5
                centerPlayer(x, y, z)
            }
            if (getDst(minusPlus) < getDst(
                    plusPlus
                ) && getDst(minusPlus) < getDst(
                    plusMinus
                ) && getDst(minusPlus) < getDst(
                    minusMinus
                )
            ) {
                x = centerPos.x - 0.5
                z = centerPos.z + 0.5
                centerPlayer(x, y, z)
            }
        }
    }

    fun SafeClientEvent.isInBurrow(target: Entity = player): Boolean {
        return (isBurrowBlock(target.blockPosition(), target) || isBurrowBlock(
            target.position().add(0.3, 0.0, 0.3).toBlockPos(), target
        ) || isBurrowBlock(target.position().add(-0.3, 0.0, 0.3).toBlockPos(), target) || isBurrowBlock(
            target.position().add(
                -0.3,
                0.0,
                -0.3
            ).toBlockPos(), target
        ) || isBurrowBlock(target.position().add(0.3, 0.0, -0.3).toBlockPos(), target))
    }

    fun SafeClientEvent.isBurrowBlock(pos: BlockPos, target: Entity = player): Boolean {
        return (world.getBlockState(pos).block == Blocks.OBSIDIAN || world.getBlockState(pos).block == Blocks.CRYING_OBSIDIAN || world.getBlockState(
            pos
        ).block == Blocks.BEDROCK) && target.boundingBox.intersects(
            AABB(pos)
        )
    }

    fun SafeClientEvent.isInBox(pos: BlockPos, target: Entity = player): Boolean {
        return target.boundingBox.intersects(AABB(pos))
    }

    fun SafeClientEvent.isInWeb(entity: Entity): Boolean {
        val box = entity.boundingBox.inflate(-1.0e-4)
        val minX = kotlin.math.floor(box.minX).toInt()
        val maxX = kotlin.math.floor(box.maxX).toInt()
        val minY = kotlin.math.floor(box.minY).toInt()
        val maxY = kotlin.math.floor(box.maxY).toInt()
        val minZ = kotlin.math.floor(box.minZ).toInt()
        val maxZ = kotlin.math.floor(box.maxZ).toInt()
        val mutable = BlockPos.MutableBlockPos()
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    if (world.getBlockState(mutable.set(x, y, z)).block is WebBlock) {
                        return true
                    }
                }
            }
        }
        return false
    }

    fun SafeClientEvent.boxCheck(box: AABB, item: Boolean = false, crystal: Boolean = true): Boolean {
        return world.entitiesForRendering().none {
            ((it !is ItemEntity || !item) && it.isAlive && it.boundingBox.intersects(box)) || (!crystal && it is EndCrystal)
        }
    }

    fun SafeClientEvent.getDst(vec: Vec3): Double {
        return player.position().distanceTo(vec)
    }

    private fun SafeClientEvent.centerPlayer(x: Double, y: Double, z: Double) {
        connection.send(ServerboundMovePlayerPacket.PosRot(x, y, z, player.yRot, player.xRot, true, player.horizontalCollision))
        player.setPos(x, y, z)
    }

    fun isSafe(entity: Entity, height: Int, floor: Boolean, face: Boolean): Boolean {
        return getUnsafeBlocks(entity, height, floor, face).isEmpty()
    }

    fun getUnsafeBlocks(entity: Entity, height: Int, floor: Boolean, face: Boolean): List<Vec3?> {
        return getUnsafeBlocksFromVec3d(entity.position(), height, floor, face)
    }

    fun getUnsafeBlocksFromVec3d(pos: Vec3, height: Int, floor: Boolean, face: Boolean): List<Vec3?> {
        val vec3ds = ArrayList<Vec3?>()
        for (vector in getOffsets(height, floor, face)) {
            val targetPos = pos.toBlockPos().offset(vector.x.toInt(), vector.y.toInt(), vector.z.toInt())
            val block = mc.level!!.getBlockState(targetPos).block
            if (block !is AirBlock && block !is LiquidBlock && block !is DoublePlantBlock && block !is FireBlock && block !is DryVegetationBlock && block !is SnowLayerBlock) continue
            vec3ds.add(vector)
        }
        return vec3ds
    }

    fun getOffsets(y: Int, floor: Boolean, face: Boolean): Array<Vec3> {
        val offsets = getOffsetList(y, floor, face)
        return offsets.toTypedArray()
    }

    fun getOffsetList(y: Int, floor: Boolean, face: Boolean): List<Vec3> {
        val offsets = ArrayList<Vec3>()
        if (face) {
            offsets.add(Vec3(-1.0, y.toDouble(), 0.0))
            offsets.add(Vec3(1.0, y.toDouble(), 0.0))
            offsets.add(Vec3(0.0, y.toDouble(), -1.0))
            offsets.add(Vec3(0.0, y.toDouble(), 1.0))
        } else {
            offsets.add(Vec3(-1.0, y.toDouble(), 0.0))
        }
        if (floor) {
            offsets.add(Vec3(0.0, (y - 1).toDouble(), 0.0))
        }
        return offsets
    }

    fun SafeClientEvent.isntValid(
        entity: Player,
        range: Double,
        wallCheck: Boolean = false,
        wallRange: Double = 6.0
    ): Boolean {
        return entity === player
                || entity.level() !== world
                || !entity.isAlive
                || entity.isRemoved
                || entity.isSpectator
                || FriendManager.isTeammate(entity)
                || player.distanceSqTo(entity.position()) > range.sq || (!canSeeEntity(entity) && player.distanceSqTo(entity.position()) > wallRange.sq && wallCheck)
    }

    fun getClosestEnemy(distance: Double): Player? {
        return runSafe {
            var closest: Player? = null
            for (player in EntityManager.players) {
                if (isntValid(player, distance)) continue
                if (closest == null) {
                    closest = player
                    continue
                }
                if (player.distanceSqTo(player.position()) >= player.distanceSqTo(
                        closest.position()
                    )
                ) continue
                closest = player
            }
            closest
        }
    }

    @Volatile
    var spoofingSneak = false

    inline fun LocalPlayer.spoofSneak(block: () -> Unit) {
        val previous = input.keyPresses
        val wasShiftDown = isShiftKeyDown
        val sneaking = Input(previous.forward(), previous.backward(), previous.left(), previous.right(), previous.jump(), true, previous.sprint())
        spoofingSneak = true
        input.keyPresses = sneaking
        isShiftKeyDown = true
        if (!previous.shift()) connection.send(ServerboundPlayerInputPacket(sneaking))
        try {
            block()
        } finally {
            spoofingSneak = false
            input.keyPresses = previous
            isShiftKeyDown = wasShiftDown
            if (!previous.shift()) connection.send(ServerboundPlayerInputPacket(previous))
        }
    }
}
