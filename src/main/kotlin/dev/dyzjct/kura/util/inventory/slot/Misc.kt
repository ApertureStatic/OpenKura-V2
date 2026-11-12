package dev.dyzjct.kura.util.inventory.slot

import dev.dyzjct.kura.util.inventory.HotbarSlot
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.entity.player.PlayerEntity
import net.minecraft.item.ItemStack
import net.minecraft.screen.slot.Slot
import java.util.function.Predicate

fun PlayerEntity.anyHotbarSlot(predicate: Predicate<ItemStack>? = null): HotbarSlot {
    val hotbarSlots = this.hotbarSlots
    return hotbarSlots.firstEmpty()
        ?: hotbarSlots.firstByStack(predicate)
        ?: this.firstHotbarSlot
}

fun PlayerEntity.anyHotbarSlot() =
    this.hotbarSlots.firstEmpty()
        ?: this.firstHotbarSlot

fun Slot.isHotbarSlot(): Boolean {
    return this.index in 36..44 && this.inventory == MinecraftWrapper.player?.inventory
}

fun Slot.toHotbarSlotOrNull() =
    if (isHotbarSlot()) HotbarSlot(this)
    else null
