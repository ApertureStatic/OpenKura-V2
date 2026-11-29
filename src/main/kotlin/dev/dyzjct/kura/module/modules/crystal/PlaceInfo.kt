package dev.dyzjct.kura.module.modules.crystal

import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.util.interfaces.Wrapper
import dev.dyzjct.kura.util.math.vector.Vec3f
import dev.dyzjct.kura.util.world.getHitVecOffset
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.module.modules.crystal.AutoCrystalLite.getPlaceSide
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

open class PlaceInfo(
    open val target: LivingEntity,
    open val blockPos: BlockPos,
    open val selfDamage: Float,
    open val targetDamage: Double,
    open val side: Direction,
    open val hitVecOffset: Vec3f,
    open val hitVec: Vec3,
) {
    class Mutable(
        target: LivingEntity
    ) : PlaceInfo(
        target,
        BlockPos.ZERO,
        Float.MAX_VALUE,
        -1.0,
        Direction.UP,
        Vec3f.ZERO,
        Vec3.ZERO
    ) {
        override var target = target; private set
        override var blockPos = super.blockPos; private set
        override var selfDamage = super.selfDamage; private set
        override var targetDamage = super.targetDamage; private set
        override var side = super.side; private set
        override var hitVecOffset = super.hitVecOffset; private set
        override var hitVec = super.hitVec; private set

        fun update(
            target: LivingEntity? = null,
            blockPos: BlockPos,
            selfDamage: Double,
            targetDamage: Double,
        ) {
            target?.let {
                this.target = it
            }
            this.blockPos = blockPos
            this.selfDamage = selfDamage.toFloat()
            this.targetDamage = targetDamage
        }

        fun clear(player: LocalPlayer) {
            update(player, BlockPos.ZERO, Double.MAX_VALUE, -1.0)
        }

        fun calcPlacement(event: SafeClientEvent, strict: Boolean = true) {
            event {
                side = getPlaceSide(blockPos)
                hitVecOffset = getHitVecOffset(side)
                hitVec = Vec3(
                    (blockPos.x + hitVecOffset.x).toDouble(),
                    (blockPos.y + hitVecOffset.y).toDouble(), (blockPos.z + hitVecOffset.z).toDouble()
                )
                if (!strict) {
                    hitVecOffset = Vec3f(0.5f, 1.0f, 0.5f)
                    hitVec = Vec3(blockPos.x + 0.5, blockPos.y + 1.0, blockPos.z + 0.5)
                }
            }
        }



        fun takeValid(): Mutable? {
            return this.takeIf {
                target != Wrapper.player
                        && !FriendManager.isTeammate(target)
                        && selfDamage != Float.MAX_VALUE
                        && targetDamage >= 0.0
            }
        }
    }

}
