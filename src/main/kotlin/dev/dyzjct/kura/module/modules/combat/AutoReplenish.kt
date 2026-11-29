package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.module.modules.player.AutoSupply
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.inventory.Pair
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.inventory.ContainerInput

object AutoReplenish : Module(
    name = "AutoReplenish",
    description = "Refills items in your hotbar",
    category = Category.COMBAT
) {
    private val refillWhile = isetting("RefillAt", 32, 1, 64)
    private val tickDelay = isetting("TickDelay", 1, 0, 10)
    private val checkName by bsetting("CheckName", false)
    private val checkDamage by bsetting("CheckDamage", false)
    private var delayStep = 0

    init {
        onMotion {
            if ((AutoSupply.isSupplying() || AntiRegear.ownsContainer()) && player.containerMenu !== player.inventoryMenu) return@onMotion
            if (mc.gui.screen() is ContainerLevelAccess && mc.gui.screen() !is InventoryScreen) {
                return@onMotion
            }
            delayStep = if (delayStep < tickDelay.value) {
                delayStep++
                return@onMotion
            } else {
                0
            }
            val slots = findReplenishableHotbarSlot() ?: return@onMotion
            val inventorySlot = slots.key

            playerController.handleContainerInput(
                player.containerMenu.containerId,
                inventorySlot,
                0,
                ContainerInput.QUICK_MOVE,
                player
            )
        }
    }

    private fun SafeClientEvent.findReplenishableHotbarSlot(): Pair<Int, Int>? {
        var returnPair: Pair<Int, Int>? = null
        for ((key, stack) in hotbar) {
            if (stack.isEmpty || stack.item == Items.AIR) {
                continue
            }
            if (!stack.isStackable) {
                continue
            }
            if (stack.count >= stack.maxStackSize) {
                continue
            }
            if (stack.count > refillWhile.value) {
                continue
            }
            val inventorySlot = findCompatibleInventorySlot(stack)
            if (inventorySlot == -1) {
                continue
            }
            returnPair = Pair(inventorySlot, key)
        }
        return returnPair
    }

    private fun SafeClientEvent.findCompatibleInventorySlot(hotbarStack: ItemStack): Int {
        var inventorySlot = -1
        var smallestStackSize = 999
        for ((key, inventoryStack) in inventory) {
            if (inventoryStack.isEmpty || inventoryStack.item === Items.AIR) {
                continue
            }
            if (!isCompatibleStacks(hotbarStack, inventoryStack)) {
                continue
            }
            val currentStackSize = player.inventory.getItem(key).count
            if (smallestStackSize > currentStackSize) {
                smallestStackSize = currentStackSize
                inventorySlot = key
            }
        }
        return inventorySlot
    }

    private fun isCompatibleStacks(stack1: ItemStack, stack2: ItemStack): Boolean {

        // check if not same item
        if (stack1.item != stack2.item) {
            return false
        }

        // check if not same block
        if (stack1.item is BlockItem && stack2.item is BlockItem) {
            val block1 = (stack1.item as BlockItem).block
            val block2 = (stack2.item as BlockItem).block
            if (block1.defaultBlockState() != block2.defaultBlockState()) {
                return false
            }
        }

        // check if not same names
        if (checkName && stack1.hoverName != stack2.hoverName) {
            return false
        }

        // check if not same damage (e.g. skulls)
        if (checkDamage && stack1.damageValue == stack2.damageValue) {
            return false
        }

        return true
    }


    private val SafeClientEvent.inventory: Map<Int, ItemStack>
        get() = getInventorySlots(9, 35)
    private val SafeClientEvent.hotbar: Map<Int, ItemStack>
        get() = getInventorySlots(36, 44)

    private fun SafeClientEvent.getInventorySlots(current: Int, last: Int): Map<Int, ItemStack> {
        val fullInventorySlots: MutableMap<Int, ItemStack> = HashMap()
        for (i in current..last) {
            fullInventorySlots[i] = player.inventoryMenu.getSlot(i).item
        }
        return fullInventorySlots
    }
}
