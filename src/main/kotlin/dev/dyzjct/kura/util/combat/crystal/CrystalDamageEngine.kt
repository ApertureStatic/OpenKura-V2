package dev.dyzjct.kura.util.combat.crystal

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.util.inventory.armorSlot
import dev.dyzjct.kura.util.inventory.getEnchantmentLevel
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.damagesource.CombatRules
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.Difficulty
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object CrystalDamageEngine {
    const val POWER = 12.0f
    private const val RAW_MAX = 85

    enum class EnchantMode {
        AUTO,
        PPBP,
        BBBB
    }

    class Defense internal constructor(private val reductions: FloatArray) {
        fun apply(raw: Int): Float = reductions[Mth.clamp(raw, 0, RAW_MAX)]
    }

    @JvmField
    @Volatile
    var SAMPLE_STRIDE: Int = 1

    @JvmStatic
    fun buildDefense(entity: LivingEntity, mode: EnchantMode): Defense {
        return Defense(buildTable(entity, mode))
    }

    private fun buildTable(entity: LivingEntity, mode: EnchantMode): FloatArray {
        val world = entity.level()
        val difficulty = world.difficulty
        val table = FloatArray(RAW_MAX + 1)
        if (difficulty == Difficulty.PEACEFUL) return table
        if (entity is Player && (entity.isCreative || entity.isSpectator)) return table

        val source = world.damageSources().explosion(null)
        val armor = entity.armorValue.toFloat()
        val toughness = entity.getAttribute(Attributes.ARMOR_TOUGHNESS)?.value?.toFloat() ?: 0.0f
        val resistance = resistanceFactor(entity)
        val epf = min(calcEpf(entity, mode), 20).toFloat()

        for (raw in 1..RAW_MAX) {
            var damage = raw.toFloat()

            if (source.scalesWithDifficulty()) {
                when (difficulty) {
                    Difficulty.EASY -> damage = min(damage / 2.0f + 1.0f, damage)
                    Difficulty.HARD -> damage *= 1.5f
                    else -> {}
                }
            }

            damage = CombatRules.getDamageAfterAbsorb(entity, damage, source, armor, toughness)
            damage *= resistance
            damage = CombatRules.getDamageAfterMagicAbsorb(damage, epf)

            table[raw] = max(damage, 0.0f)
        }
        return table
    }

    private fun resistanceFactor(entity: LivingEntity): Float {
        val effect = entity.getEffect(MobEffects.RESISTANCE) ?: return 1.0f
        val level = effect.amplifier + 1
        return max(1.0f - level * 0.2f, 0.0f)
    }

    private fun calcEpf(entity: LivingEntity, mode: EnchantMode): Int {
        var epf = 0
        for (stack: ItemStack in entity.armorItems) {
            if (stack.isEmpty) continue
            when (mode) {
                EnchantMode.AUTO -> {
                    epf += stack.getEnchantmentLevel(Enchantments.PROTECTION)
                    epf += stack.getEnchantmentLevel(Enchantments.BLAST_PROTECTION) * 2
                }
                EnchantMode.PPBP -> {
                    val armorSlot = stack.armorSlot ?: continue
                    epf += if (armorSlot == EquipmentSlot.LEGS) 8 else 4
                }
                EnchantMode.BBBB -> {
                    if (stack.armorSlot == null) continue
                    epf += 8
                }
            }
        }
        return epf
    }

    @JvmStatic
    fun exposure(world: CrystalBlockSnapshot, box: AABB, targetPos: Vec3, explosion: Vec3): Float {
        if (!world.isUsable()) return 0.0f

        val distance = targetPos.distanceTo(explosion)
        if (distance > POWER) return 0.0f

        val dx = box.maxX - box.minX
        val dy = box.maxY - box.minY
        val dz = box.maxZ - box.minZ

        val multX = 1.0 / (dx * 2.0 + 1.0)
        val multY = 1.0 / (dy * 2.0 + 1.0)
        val multZ = 1.0 / (dz * 2.0 + 1.0)

        val nX = floor(dx * 2.0 + 1.0).toInt()
        val nY = floor(dy * 2.0 + 1.0).toInt()
        val nZ = floor(dz * 2.0 + 1.0).toInt()

        val gX = dx * multX
        val gY = dy * multY
        val gZ = dz * multZ

        val offX = (1.0 - multX * nX) / 2.0
        val offZ = (1.0 - multZ * nZ) / 2.0

        if (!world.hasSolids()) return 1.0f

        var stride = SAMPLE_STRIDE
        if (stride < 1) stride = 1

        var clear = 0
        var total = 0
        var i = 0
        while (i <= nX) {
            val px = box.minX + gX * i + offX
            var j = 0
            while (j <= nY) {
                val py = box.minY + gY * j
                var k = 0
                while (k <= nZ) {
                    val pz = box.minZ + gZ * k + offZ
                    if (world.visible(explosion.x, explosion.y, explosion.z, px, py, pz)) clear++
                    total++
                    k += stride
                }
                j += stride
            }
            i += stride
        }
        return if (total == 0) 0.0f else clear.toFloat() / total
    }

    @JvmStatic
    fun damage(
        world: CrystalBlockSnapshot,
        defense: Defense,
        box: AABB,
        targetPos: Vec3,
        explosion: Vec3
    ): Float {
        val distance = targetPos.distanceTo(explosion)
        if (distance > POWER) return 0.0f

        val dx = box.maxX - box.minX
        val dy = box.maxY - box.minY
        val dz = box.maxZ - box.minZ

        val multX = 1.0 / (dx * 2.0 + 1.0)
        val multY = 1.0 / (dy * 2.0 + 1.0)
        val multZ = 1.0 / (dz * 2.0 + 1.0)

        val nX = floor(dx * 2.0 + 1.0).toInt()
        val nY = floor(dy * 2.0 + 1.0).toInt()
        val nZ = floor(dz * 2.0 + 1.0).toInt()

        val gX = dx * multX
        val gY = dy * multY
        val gZ = dz * multZ

        val offX = (1.0 - multX * nX) / 2.0
        val offZ = (1.0 - multZ * nZ) / 2.0

        if (!world.isUsable()) return 0.0f

        if (!world.hasSolids()) {
            val impact = 1.0 - distance / POWER
            val raw = ((impact * impact + impact) * 42.0 + 1.0).toInt()
            return defense.apply(raw)
        }

        val ex = explosion.x
        val ey = explosion.y
        val ez = explosion.z

        var stride = SAMPLE_STRIDE
        if (stride < 1) stride = 1

        var clear = 0
        var total = 0
        var i = 0
        while (i <= nX) {
            val px = box.minX + gX * i + offX
            var j = 0
            while (j <= nY) {
                val py = box.minY + gY * j
                var k = 0
                while (k <= nZ) {
                    val pz = box.minZ + gZ * k + offZ
                    if (world.visible(ex, ey, ez, px, py, pz)) clear++
                    total++
                    k += stride
                }
                j += stride
            }
            i += stride
        }

        if (total == 0) return 0.0f

        val impact = (1.0 - distance / POWER) * (clear.toDouble() / total)
        val raw = ((impact * impact + impact) * 42.0 + 1.0).toInt()
        return defense.apply(raw)
    }
}
