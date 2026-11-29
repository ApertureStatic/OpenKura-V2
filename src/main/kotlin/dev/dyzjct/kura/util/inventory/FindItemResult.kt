package dev.dyzjct.kura.util.inventory

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import net.minecraft.world.InteractionHand

data class FindItemResult(val slot: Int, val count: Int) {
    fun found(): Boolean {
        return slot != -1
    }

    val SafeClientEvent.hand: InteractionHand?
        get() {
            if (slot == SlotUtils.OFFHAND) return InteractionHand.OFF_HAND else if (slot == player.inventory.selectedSlot) return InteractionHand.MAIN_HAND
            return null
        }
    val SafeClientEvent.isMainHand: Boolean
        get() = hand == InteractionHand.MAIN_HAND
    val SafeClientEvent.isOffhand: Boolean
        get() = hand == InteractionHand.OFF_HAND
    val isHotbar: Boolean
        get() = slot >= SlotUtils.HOTBAR_START && slot <= SlotUtils.HOTBAR_END
    val isMain: Boolean
        get() = slot >= SlotUtils.MAIN_START && slot <= SlotUtils.MAIN_END
    val isArmor: Boolean
        get() = slot >= SlotUtils.ARMOR_START && slot <= SlotUtils.ARMOR_END
}
