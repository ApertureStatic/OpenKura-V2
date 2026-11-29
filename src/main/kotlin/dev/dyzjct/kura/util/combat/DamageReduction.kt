package dev.dyzjct.kura.util.combat

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.util.inventory.armorSlot
import net.minecraft.world.entity.EquipmentSlot
import dev.dyzjct.kura.util.inventory.getEnchantmentLevel
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.effect.MobEffects
import net.minecraft.util.Mth
import kotlin.math.max
import kotlin.math.min

class DamageReduction(val entity: LivingEntity) {
    private val armorValue = entity.armorValue.toFloat()
    private val toughness = entity.getAttributeValue(Attributes.ARMOR_TOUGHNESS).toFloat()
    private val resistanceMultiplier: Float
    private val genericMultiplier: Float
    private val blastMultiplier: Float

    init {
        var genericEPF = 0
        var blastEPF = 0

        for (itemStack in entity.armorItems) {
            genericEPF += itemStack.getEnchantmentLevel(Enchantments.PROTECTION)
            blastEPF += itemStack.getEnchantmentLevel(Enchantments.BLAST_PROTECTION) * 2
        }

        resistanceMultiplier = entity.getEffect(MobEffects.RESISTANCE)?.let {
            max(1.0f - (it.amplifier + 1) * 0.2f, 0.0f)
        } ?: run {
            1.0f
        }

        genericMultiplier = (1.0f - min(genericEPF, 20) / 25.0f)
        blastMultiplier = (1.0f - min(genericEPF + blastEPF, 20) / 25.0f)
    }

    fun calcDamage(damage: Float, isExplosion: Boolean): Float {
        val f = 2.0f + toughness / 4.0f
        val g = Mth.clamp(armorValue - damage / f, armorValue * 0.2f, 20.0f)
        val damageLeft = damage * (1.0f - g / 25.0f)
        val mult = if (isExplosion) blastMultiplier else genericMultiplier
        return damageLeft * resistanceMultiplier * mult
    }
}
