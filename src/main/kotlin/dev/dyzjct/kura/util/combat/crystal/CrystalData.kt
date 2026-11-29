package dev.dyzjct.kura.util.combat.crystal

import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

object CrystalData {
    class Damage(
        private val selfV: Float,
        private val targetV: Float,
        private val balanceV: Float
    ) {
        fun self(): Float = selfV
        fun target(): Float = targetV
        fun balance(): Float = balanceV

        fun valid(): Boolean = selfV != Float.MAX_VALUE

        companion object {
            @JvmField
            val NONE = Damage(Float.MAX_VALUE, 0.0f, -Float.MAX_VALUE)

            @JvmStatic
            fun of(self: Float, target: Float): Damage = Damage(self, target, target - self)
        }
    }

    class TargetInfo(
        private val entityV: Player,
        private val posV: Vec3,
        private val boxV: AABB,
        private val motionV: Vec3,
        private val healthV: Float,
        private val totalV: Float,
        private val minArmorV: Int
    ) {
        fun entity(): Player = entityV
        fun pos(): Vec3 = posV
        fun box(): AABB = boxV
        fun motion(): Vec3 = motionV
        fun health(): Float = healthV
        fun total(): Float = totalV
        fun minArmor(): Int = minArmorV

        fun lethal(damage: Float): Boolean = damage > totalV
    }

    class PlaceCandidate(
        private val baseV: BlockPos,
        private val explosionV: Vec3,
        private val damageV: Damage,
        private val eyeDistV: Double,
        private val targetV: TargetInfo?
    ) {
        fun base(): BlockPos = baseV
        fun explosion(): Vec3 = explosionV
        fun damage(): Damage = damageV
        fun eyeDist(): Double = eyeDistV
        fun target(): TargetInfo? = targetV
    }

    class BreakCandidate(
        private val entityIdV: Int,
        private val baseV: BlockPos,
        private val explosionV: Vec3,
        private val damageV: Damage,
        private val eyeDistV: Double,
        private val targetV: TargetInfo?
    ) {
        fun entityId(): Int = entityIdV
        fun base(): BlockPos = baseV
        fun explosion(): Vec3 = explosionV
        fun damage(): Damage = damageV
        fun eyeDist(): Double = eyeDistV
        fun target(): TargetInfo? = targetV
    }
}
