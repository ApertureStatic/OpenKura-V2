package dev.dyzjct.kura.module.modules.crystal

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.util.inventory.armorSlot
import net.minecraft.world.entity.EquipmentSlot
import dev.dyzjct.kura.util.math.DamageCalculator.getExposure
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.world.FastRayTraceAction
import dev.dyzjct.kura.util.world.fastRaytrace
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.extension.fastFloor
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.Difficulty
import net.minecraft.world.level.BlockGetter
import java.util.*
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object CrystalDamageCalculator : AlwaysListening {
    val reductionMap: MutableMap<LivingEntity, DamageReduction> = Collections.synchronizedMap(WeakHashMap())

    class DamageReduction(
        private val armorValue: Float,
        private val toughness: Float,
        private val resistance: Float,
        private val blastReduction: Float
    ) {
        constructor(entity: LivingEntity) : this(
            entity.armorValue.toFloat(),
            entity.getAttribute(Attributes.ARMOR_TOUGHNESS)?.value?.toFloat() ?: 1f,
            entity.getEffect(MobEffects.RESISTANCE)?.let { max(1f - (it.amplifier + 1) * 0.2f, 0f) } ?: 1f,
            1f - min(calcTotalEPF(entity), 20) / 25f
        )

        fun calcReductionDamage(damage: Float, afterTotem: Boolean = false): Float {
            val f = 2.0f + toughness / 4.0f
            val g = Mth.clamp(armorValue - damage / f, armorValue * 0.2f, 20.0f)
            val damageLeft = damage * (1.0f - g / 25.0f)
            return damageLeft * (if (afterTotem) 1f else resistance) * blastReduction
        }

        fun calcOverrideDamage(damage: Float, lastDamage: Float, cooldown: Int, afterTotem: Boolean = false): Float {
            val effective = if (cooldown > 10) max(damage - lastDamage, 0f) else damage
            return calcReductionDamage(effective, afterTotem)
        }

        fun calcTotemFollowup(
            firstMin: Float, firstMax: Float, secondMin: Float,
            health: Float, absorption: Float, margin: Float
        ): Float {
            if (!firstMin.isFinite() || !firstMax.isFinite() || !secondMin.isFinite()
                || !health.isFinite() || !absorption.isFinite() || !margin.isFinite()
                || firstMin < 0f || firstMax < firstMin || health <= 0f || absorption < 0f || margin < 0f
            ) return 0f
            if (calcReductionDamage(firstMin) < health + absorption + margin) return 0f
            val followup = calcOverrideDamage(secondMin, firstMax, 20, true)
            // Totem: 1 health + 8 absorption; allow the first regeneration tick as well.
            return followup.takeIf { it >= 10f + margin } ?: 0f
        }
    }

    private fun calcTotalEPF(entity: LivingEntity): Int {
        var epf = 0
        for (itemStack in entity.armorItems) {
            when (AutoCrystalLite.damageMode.value) {
                AutoCrystalLite.DamageMode.Auto -> {
                    val enchantments = itemStack.enchantments
                    for (entry in enchantments.entrySet()) {
                        val level = entry.intValue
                        if (entry.key.`is`(Enchantments.PROTECTION)) {
                            epf += level
                        } else if (entry.key.`is`(Enchantments.BLAST_PROTECTION)) {
                            epf += level * 2
                        }
                    }
                }

                AutoCrystalLite.DamageMode.PPBP -> {
                    if (itemStack.armorSlot != null) {
                        epf += if (itemStack.armorSlot == EquipmentSlot.LEGS) {
                            4 * 2
                        } else {
                            4
                        }
                    }
                }

                AutoCrystalLite.DamageMode.BBBB -> {
                    epf += 4 * 2
                }
            }
        }
        return epf
    }

    private const val DOUBLE_SIZE = 12.0f
    private const val DAMAGE_FACTOR = 42.0f

    fun SafeClientEvent.calcDamage(
        entity: LivingEntity,
        entityPos: Vec3,
        entityBox: AABB,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos,
        isCrystal: Boolean = false,
        states: Map<BlockPos, BlockState> = emptyMap()
    ): Float = calcReductionDamage(
        entity, calcBaseDamage(entity, entityPos, entityBox, crystalX, crystalY, crystalZ, mutableBlockPos, isCrystal, states)
    )

    fun SafeClientEvent.calcBaseDamage(
        entity: LivingEntity,
        entityPos: Vec3,
        entityBox: AABB,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos,
        isCrystal: Boolean = false,
        states: Map<BlockPos, BlockState> = emptyMap()
    ): Float = world.calcBaseDamage(
        world.difficulty, entity is Player, entityPos, entityBox, crystalX, crystalY, crystalZ, mutableBlockPos, isCrystal, states
    )

    internal fun BlockGetter.calcBaseDamage(
        difficulty: Difficulty,
        isPlayer: Boolean,
        entityPos: Vec3,
        entityBox: AABB,
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos,
        isCrystal: Boolean,
        states: Map<BlockPos, BlockState>
    ): Float {
        if (isPlayer && difficulty == Difficulty.PEACEFUL) return 0.0f

        val base = mutableBlockPos.set(crystalX.fastFloor(), crystalY.fastFloor() - 1, crystalZ.fastFloor())
        val baseState = states[base] ?: getBlockState(base)
        val raw = if (isPlayer && crystalY - entityPos.y > 1.5652173822904127
            && if (isCrystal) isResistant(baseState) else CrystalUtils.isResistant(baseState)) {
            1.0f
        } else {
            calcRawDamage(entityPos, entityBox, crystalX, crystalY, crystalZ, mutableBlockPos, isCrystal, states)
        }
        var damage = floor(raw)

        if (isPlayer) damage = calcDifficultyDamage(difficulty, damage)
        return damage
    }

    private fun BlockGetter.calcRawDamage(
        entityPos: Vec3,
        entityBox: AABB,
        posX: Double,
        posY: Double,
        posZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos,
        isCrystal: Boolean,
        states: Map<BlockPos, BlockState>
    ): Float {
        val scaledDist = entityPos.distanceTo(Vec3(posX, posY, posZ)).toFloat() / DOUBLE_SIZE
        if (scaledDist > 1.0f) return 0.0f

        val exposure = getExposureAmount(
            entityBox, posX, posY, posZ, mutableBlockPos, raytraceAction(isCrystal, states)
        )
        val factor = (1.0f - scaledDist) * exposure
        return ((factor * factor + factor) * DAMAGE_FACTOR + 1.0f)
    }

    private fun raytraceAction(
        isCrystal: Boolean,
        states: Map<BlockPos, BlockState>
    ): BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction = { pos, blockState ->
        val planned = states[pos]
        val state = planned ?: blockState
        val resistant = if (isCrystal) isResistant(state) else CrystalUtils.isResistant(state)
        when {
            state.isAir || !resistant -> FastRayTraceAction.SKIP
            planned != null -> FastRayTraceAction.HIT
            else -> FastRayTraceAction.CALC
        }
    }

    private fun BlockGetter.getExposureAmount(
        entityBox: AABB,
        posX: Double,
        posY: Double,
        posZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos,
        action: BlockGetter.(BlockPos, BlockState) -> FastRayTraceAction
    ): Float {
        if (entityBox.maxX <= entityBox.minX || entityBox.maxY <= entityBox.minY || entityBox.maxZ <= entityBox.minZ) {
            return 0.0f
        }

        var count = 0
        for (ix in 0..1) {
            val x = if (ix == 0) entityBox.minX else entityBox.maxX
            for (iy in 0..1) {
                val y = if (iy == 0) entityBox.minY else entityBox.maxY
                for (iz in 0..1) {
                    val z = if (iz == 0) entityBox.minZ else entityBox.maxZ
                    if (!fastRaytrace(x, y, z, posX, posY, posZ, 20, mutableBlockPos, action)) {
                        count++
                    }
                }
            }
        }

        return count / 8.0f
    }

    private fun calcReductionDamage(entity: LivingEntity, damage: Float): Float {
        val reduction = reductionMap[entity] ?: DamageReduction(entity).also { reductionMap[entity] = it }
        return reduction.calcReductionDamage(damage)
    }

    private fun calcDifficultyDamage(difficulty: Difficulty, damage: Float): Float {
        return when (difficulty) {
            Difficulty.PEACEFUL -> 0.0f
            Difficulty.EASY -> min(damage * 0.5f + 1.0f, damage)
            Difficulty.HARD -> damage * 1.5f
            else -> damage
        }
    }

    @Suppress("NULLABILITY_MISMATCH_BASED_ON_JAVA_ANNOTATIONS", "DEPRECATION")
    fun isResistant(blockState: BlockState) = !blockState.liquid() && blockState.block.explosionResistance >= 19.7

    fun SafeClientEvent.anchorDamageNew(
        pos: BlockPos,
        target: Player,
        targetPos: Vec3 = target.position(),
        targetBox: AABB = target.boundingBox
    ): Float {
        if (world.difficulty == Difficulty.PEACEFUL || target.isInvulnerable || target.isCreative) return 0f
        val center = pos.toVec3dCenter()
        val diameter = 10.0
        val distance = targetPos.distanceTo(center) / diameter
        if (distance > 1.0) return 0f
        val ignored = pos.takeIf { world.getBlockState(it).`is`(Blocks.RESPAWN_ANCHOR) }
        val exposure = getExposure(center, target, targetBox, ignored, false)
        val impact = (1.0 - distance) * exposure
        val damage = floor((impact * impact + impact) * 3.5 * diameter + 1.0).toFloat()
        return calcReductionDamage(target, calcDifficultyDamage(world.difficulty, damage))
    }
}
