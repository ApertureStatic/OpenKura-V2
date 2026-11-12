package dev.dyzjct.kura.util.inventory

import dev.dyzjct.kura.util.extension.fastCeil
import net.minecraft.block.Block
import net.minecraft.component.DataComponentTypes
import net.minecraft.enchantment.Enchantment
import net.minecraft.enchantment.EnchantmentHelper
import net.minecraft.enchantment.Enchantments
import net.minecraft.item.*
import net.minecraft.registry.RegistryKey

val ItemStack.originalName: String get() = item.getName(this).toString()

val Item.id get() = Item.getRawId(this)

val Item.block: Block get() = Block.getBlockFromItem(this)

val Item.isWeapon get() = this is SwordItem || this is AxeItem

val Item.isTool: Boolean
    get() = this is ToolItem
            || this is SwordItem
            || this is HoeItem
            || this is ShearsItem

val Item.foodValue: Int
    get() {
        val foodComponent = this.components.get(DataComponentTypes.FOOD) ?: return 0
        return foodComponent.nutrition
    }

val Item.saturation: Float
    get() {
        val foodComponent = this.components.get(DataComponentTypes.FOOD) ?: return 0f
        return foodComponent.saturation * foodValue * 2f
    }

val ItemStack.attackDamage: Float
    get() {
        val item = this.item
        val baseDamage = item.baseAttackDamage
        val sharpnessLevel = this.getEnchantmentLevel(Enchantments.SHARPNESS)
        return baseDamage + if (sharpnessLevel > 0) sharpnessLevel * 0.5f + 0.5f else 0.0f
    }

val Item.baseAttackDamage: Float
    get() = when (this) {
        is SwordItem -> this.material.attackDamage + 4.0f
        is ToolItem -> this.material.attackDamage + 1.0f
        else -> 1.0f
    }

val ItemStack.durability: Int
    get() = this.maxDamage - this.damage

val ItemStack.duraPercentage: Int
    get() = (this.durability * 100.0f / this.maxDamage.toFloat()).fastCeil()

fun ItemStack.getEnchantmentLevel(key: RegistryKey<Enchantment>): Int {
    val enchants = EnchantmentHelper.getEnchantments(this)
    for (entry in enchants.enchantmentEntries) {
        if (entry.key.matchesKey(key)) {
            return entry.intValue
        }
    }
    return 0
}
