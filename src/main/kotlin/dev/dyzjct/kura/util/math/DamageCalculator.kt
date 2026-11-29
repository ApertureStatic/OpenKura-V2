package dev.dyzjct.kura.util.math

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.extension.sq
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.Difficulty
import net.minecraft.world.level.ClipContext
import kotlin.math.floor

object DamageCalculator {
    // Bed damage
    fun SafeClientEvent.bedDamage(
        player: LivingEntity,
        targetPos: Vec3,
        box: AABB,
        bed: Vec3,
        ignore: BlockPos?
    ): Double {
        if (player is Player && player.isCreative) return 0.0
        val modDistance = targetPos.distanceTo(bed).sq
        if (modDistance > 10) return 0.0
        val exposure = getExposure(bed, player, box, ignore, true)
        val impact = (1.0 - modDistance / 10.0) * exposure
        var damage = (impact * impact + impact) / 2 * 7 * (5 * 2) + 1

        // Multiply damage by difficulty
        damage = getDamageForDifficulty(damage)

        // Reduce by resistance
        damage = resistanceReduction(player, damage)

        // Reduce by armour
        val armor = player.armorValue.toFloat()
        val toughness = player.getAttribute(Attributes.ARMOR_TOUGHNESS)?.value?.toFloat() ?: 0f
        val f = 2.0f + toughness / 4.0f
        val g = Mth.clamp(armor - damage.toFloat() / f, armor * 0.2f, 20.0f)
        damage *= (1.0f - g / 25.0f).toDouble()

        // Reduce by enchants
        damage = blastProtReduction(player, damage)
        if (damage < 0) damage = 0.0
        return damage
    }

    // Anchor damage
    fun SafeClientEvent.anchorDamage(player: LivingEntity, targetPos: Vec3, box: AABB, anchor: BlockPos): Double {
        return bedDamage(player, targetPos, box, anchor.toVec3dCenter(), anchor)
    }

    // Utils
    private fun SafeClientEvent.getDamageForDifficulty(damage: Double): Double {
        return when (world.difficulty) {
            Difficulty.EASY -> (damage / 2 + 1).coerceAtMost(damage)
            Difficulty.HARD, Difficulty.PEACEFUL -> damage * 3 / 2
            else -> damage
        }
    }

    private fun blastProtReduction(player: LivingEntity, damage0: Double): Double {
        var damage = damage0
        var protLevel = 0
        for (itemStack in player.armorItems) {
            val enchantments = itemStack.enchantments
            for (entry in enchantments.entrySet()) {
                val level = entry.intValue
                if (entry.key.`is`(Enchantments.PROTECTION)) {
                    protLevel += level
                } else if (entry.key.`is`(Enchantments.BLAST_PROTECTION)) {
                    protLevel += level * 2
                }
            }
        }
        if (protLevel > 20) protLevel = 20
        damage *= 1.0 - protLevel / 25.0
        return if (damage < 0.0) 0.0 else damage
    }

    private fun resistanceReduction(player: LivingEntity, damage0: Double): Double {
        var damage = damage0
        if (player.hasEffect(MobEffects.RESISTANCE)) {
            player.getEffect(MobEffects.RESISTANCE)?.let {
                val lvl = it.amplifier + 1
                damage *= 1 - lvl * 0.2
            }
        }
        return if (damage < 0) 0.0 else damage
    }

    internal fun SafeClientEvent.getExposure(
        source: Vec3,
        entity: Entity,
        box: AABB,
        ignore: BlockPos?,
        ignoreTerrain: Boolean
    ): Double {
        val d = 1 / ((box.maxX - box.minX) * 2 + 1)
        val e = 1 / ((box.maxY - box.minY) * 2 + 1)
        val f = 1 / ((box.maxZ - box.minZ) * 2 + 1)
        val g = (1 - floor(1 / d) * d) / 2
        val h = (1 - floor(1 / f) * f) / 2
        if (!(d < 0) && !(e < 0) && !(f < 0)) {
            var i = 0
            var j = 0
            var k = 0.0
            while (k <= 1) {
                var l = 0.0
                while (l <= 1) {
                    var m = 0.0
                    while (m <= 1) {
                        val n = Mth.lerp(k, box.minX, box.maxX)
                        val o = Mth.lerp(l, box.minY, box.maxY)
                        val p = Mth.lerp(m, box.minZ, box.maxZ)
                        val ray = ClipContext(Vec3(n + g, o, p + h), source, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity)
                        if (raycast(ray, ignore, ignoreTerrain).type == HitResult.Type.MISS) i++
                        j++
                        m += f
                    }
                    l += e
                }
                k += d
            }
            return i.toDouble() / j
        }
        return 0.0
    }

    fun SafeClientEvent.raycast(context: ClipContext): BlockHitResult = raycast(context, null, false)

    private fun SafeClientEvent.raycast(
        context: ClipContext,
        ignore: BlockPos?,
        ignoreTerrain: Boolean
    ): BlockHitResult {
        return BlockGetter.traverseBlocks(context.from, context.to, context, { ray, pos ->
            val state = world.getBlockState(pos)
            if (pos == ignore || (ignoreTerrain && state.block.explosionResistance < 600)) {
                null
            } else {
                val shape = ray.getBlockShape(state, world, pos)
                world.clipWithInteractionOverride(ray.from, ray.to, pos, shape, state)
            }
        }, { ray ->
            BlockHitResult.miss(ray.to, Direction.getApproximateNearest(ray.from.subtract(ray.to)), BlockPos.containing(ray.to))
        })
    }

}
