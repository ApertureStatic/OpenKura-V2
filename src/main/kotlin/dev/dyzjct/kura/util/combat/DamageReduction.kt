package dev.dyzjct.kura.util.combat

import dev.dyzjct.kura.module.modules.crystal.AutoCrystal
import dev.dyzjct.kura.util.inventory.getEnchantmentLevel
import net.minecraft.enchantment.Enchantment
import net.minecraft.enchantment.Enchantments
import net.minecraft.entity.DamageUtil
import net.minecraft.entity.LivingEntity
import net.minecraft.entity.attribute.EntityAttributes
import net.minecraft.entity.effect.StatusEffects
import net.minecraft.item.ArmorItem
import net.minecraft.item.ItemStack
import net.minecraft.registry.RegistryKey
import net.minecraft.util.math.MathHelper
import kotlin.math.max
import kotlin.math.min

class DamageReduction(val entity: LivingEntity) {
    private val armorValue = entity.armor.toFloat()
    private val toughness = entity.getAttributeValue(EntityAttributes.GENERIC_ARMOR_TOUGHNESS).toFloat()
    private val resistanceMultiplier: Float
    private val genericMultiplier: Float
    private val blastMultiplier: Float

    init {
        var genericEPF = 0
        var blastEPF = 0

        for (itemStack in entity.armorItems) {
            if (AutoCrystal.isEnabled) {
                when (AutoCrystal.damageMode.value) {
                    AutoCrystal.DamageMode.Auto -> {
                        genericEPF += itemStack.getEnchantmentLevel(Enchantments.PROTECTION)
                        blastEPF += itemStack.getEnchantmentLevel(Enchantments.BLAST_PROTECTION) * 2
                    }

                    AutoCrystal.DamageMode.PPBP -> {
                        if (itemStack.item is ArmorItem) {
                            if ((itemStack.item as ArmorItem).type == ArmorItem.Type.LEGGINGS) {
                                blastEPF += 4 * 2
                            } else {
                                genericEPF += 4
                            }
                        }
                    }

                    AutoCrystal.DamageMode.BBBB -> {
                        blastEPF += 4 * 2
                    }
                }
            } else {
                genericEPF += itemStack.getEnchantmentLevel(Enchantments.PROTECTION)
                blastEPF += itemStack.getEnchantmentLevel(Enchantments.BLAST_PROTECTION) * 2
            }
        }

        resistanceMultiplier = entity.getStatusEffect(StatusEffects.RESISTANCE)?.let {
            max(1.0f - (it.amplifier + 1) * 0.2f, 0.0f)
        } ?: run {
            1.0f
        }

        genericMultiplier = (1.0f - min(genericEPF, 20) / 25.0f)
        blastMultiplier = (1.0f - min(genericEPF + blastEPF, 20) / 25.0f)
    }

    fun calcDamage(damage: Float, isExplosion: Boolean): Float {
        val f = 2.0f + toughness / 4.0f
        val g = MathHelper.clamp(armorValue - damage / f, armorValue * 0.2f, 20.0f)
        val damageLeft = damage * (1.0f - g / 25.0f)
        val mult = if (isExplosion) blastMultiplier else genericMultiplier
        return damageLeft * resistanceMultiplier * mult
    }
}
