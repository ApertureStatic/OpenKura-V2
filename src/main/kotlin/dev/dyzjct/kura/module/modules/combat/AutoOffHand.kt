package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.inventory.InvUtils.inventoryAndHotbarSlots
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.inventory.ContainerInput
import java.util.concurrent.atomic.AtomicInteger

object AutoOffHand : Module(
    name = "AutoOffHand",
    description = "auto swap item to offhand",
    category = Category.COMBAT
) {
    private val strict = bsetting("Strict", false)
    private val itemMode = msetting("Items", ItemMode.Totem)
    private var preferredSlot = 0
    private var numOfItems = 0
    private val timer = TimerUtils()

    init {
        onMotion {
            val findingItem = when (itemMode.value) {
                ItemMode.Totem -> Items.TOTEM_OF_UNDYING
                ItemMode.Gap -> Items.ENCHANTED_GOLDEN_APPLE
                else -> Items.END_CRYSTAL
            }
            if (!findItems(findingItem) || (mc.gui.screen() is ContainerLevelAccess && mc.gui.screen() !is InventoryScreen)) {
                return@onMotion
            }
            if (timer.tickAndReset(25)) {
                if (player.offhandItem.item != findingItem) {
                    val offhandEmptyPreSwitch = player.offhandItem.item == Items.AIR
                    legitBypass(preferredSlot)
                    legitBypass(45)
                    if (!offhandEmptyPreSwitch) {
                        legitBypass(preferredSlot)
                    }
                }
            }
        }
    }

    private fun SafeClientEvent.legitBypass(slot: Int) {
        runCatching {
            if (strict.value) {
                player.deltaMovement.x = 0.0
                player.deltaMovement.z = 0.0
                player.speed = 0.0f
            }
            playerController.handleContainerInput(player.containerMenu.containerId, slot, 0, ContainerInput.PICKUP, player)
        }
    }

    private fun SafeClientEvent.findItems(item: Item): Boolean {
        numOfItems = 0
        val preferredSlotStackSize = AtomicInteger()
        preferredSlotStackSize.set(Int.MIN_VALUE)
        inventoryAndHotbarSlots.forEach { (slotKey: Int, slotValue: ItemStack) ->
            var numOfItemsInStack = 0
            if (slotValue.item == item) {
                numOfItemsInStack = slotValue.count
                if (preferredSlotStackSize.get() < numOfItemsInStack) {
                    preferredSlotStackSize.set(numOfItemsInStack)
                    preferredSlot = slotKey
                }
            }
            numOfItems += numOfItemsInStack
        }
        if (player.offhandItem.item == item) {
            numOfItems += player.offhandItem.count
        }
        return numOfItems != 0
    }

    @Suppress("UNUSED")
    enum class ItemMode {
        Totem, EndCrystal, Gap
    }

    override fun getHudInfo(): String {
        return numOfItems.toString() + ""
    }
}
