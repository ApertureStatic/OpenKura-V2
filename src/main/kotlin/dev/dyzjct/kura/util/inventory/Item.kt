package dev.dyzjct.kura.util.inventory

import dev.dyzjct.kura.util.extension.fastCeil
import net.minecraft.world.level.block.Block
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.item.*
import net.minecraft.core.Holder
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.ItemTags
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.component.ItemAttributeModifiers

val ItemStack.originalName: String get() = item.getName(this).toString()

val Item.id get() = Item.getId(this)

val Item.block: Block get() = Block.byItem(this)

val Item.isSword: Boolean get() = builtInRegistryHolder().`is`(ItemTags.SWORDS)

val Item.isWeapon: Boolean get() = isSword || builtInRegistryHolder().`is`(ItemTags.AXES)

val Item.isTool: Boolean
    get() = isSword || components().has(DataComponents.TOOL) || this === Items.SHEARS

val LivingEntity.armorItems: List<ItemStack>
    get() = listOf(EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD).map(::getItemBySlot)

val ItemStack.armorSlot: EquipmentSlot?
    get() = get(DataComponents.EQUIPPABLE)?.slot()?.takeIf { it.isArmor && armorAttribute(Attributes.ARMOR, it) > 0.0 }

val ItemStack.armorProtection: Double
    get() = armorSlot?.let { armorAttribute(Attributes.ARMOR, it) } ?: 0.0

val ItemStack.armorToughness: Double
    get() = armorSlot?.let { armorAttribute(Attributes.ARMOR_TOUGHNESS, it) } ?: 0.0

private fun ItemStack.armorAttribute(attribute: Holder<Attribute>, slot: EquipmentSlot): Double =
    getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).compute(attribute, 0.0, slot)

val Item.foodValue: Int
    get() {
        val foodComponent = components().get(DataComponents.FOOD) ?: return 0
        return foodComponent.nutrition()
    }

val Item.saturation: Float
    get() {
        val foodComponent = components().get(DataComponents.FOOD) ?: return 0f
        return foodComponent.saturation()
    }

val ItemStack.attackDamage: Float
    get() {
        val baseDamage = getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY)
            .compute(Attributes.ATTACK_DAMAGE, 1.0, EquipmentSlot.MAINHAND).toFloat()
        val sharpnessLevel = this.getEnchantmentLevel(Enchantments.SHARPNESS)
        return baseDamage + if (sharpnessLevel > 0) sharpnessLevel * 0.5f + 0.5f else 0.0f
    }

val ItemStack.durability: Int
    get() = this.maxDamage - this.damageValue

val ItemStack.duraPercentage: Int
    get() = (this.durability * 100.0f / this.maxDamage.toFloat()).fastCeil()

fun ItemStack.getEnchantmentLevel(key: ResourceKey<Enchantment>): Int {
    val enchants = this.enchantments
    for (entry in enchants.entrySet()) {
        if (entry.key.`is`(key)) {
            return entry.intValue
        }
    }
    return 0
}
