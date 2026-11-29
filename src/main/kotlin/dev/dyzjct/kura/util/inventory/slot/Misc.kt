package dev.dyzjct.kura.util.inventory.slot

import dev.dyzjct.kura.util.inventory.HotbarSlot
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.inventory.Slot
import java.util.function.Predicate

fun Player.anyHotbarSlot(predicate: Predicate<ItemStack>? = null): HotbarSlot {
    val hotbarSlots = this.hotbarSlots
    return hotbarSlots.firstEmpty()
        ?: hotbarSlots.firstByStack(predicate)
        ?: this.firstHotbarSlot
}

fun Player.anyHotbarSlot() =
    this.hotbarSlots.firstEmpty()
        ?: this.firstHotbarSlot

fun Slot.isHotbarSlot(): Boolean {
    return this.index in 36..44 && this.container == MinecraftWrapper.player?.inventory
}

fun Slot.toHotbarSlotOrNull() =
    if (isHotbarSlot()) HotbarSlot(this)
    else null
