package dev.dyzjct.kura.util.inventory

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen.ItemPickerMenu
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.inventory.*

object SlotUtils {
    const val HOTBAR_START = 0
    const val HOTBAR_END = 8
    const val OFFHAND = 45
    const val MAIN_START = 9
    const val MAIN_END = 35
    const val ARMOR_START = 36
    const val ARMOR_END = 39

    fun indexToId(i: Int): Int {
        return runSafe {
            val handler: AbstractContainerMenu = player.containerMenu
            if (handler is InventoryMenu) return survivalInventory(i)
            if (handler is ItemPickerMenu) return creativeInventory(i)
            if (handler is ChestMenu) return genericContainer(i, handler.rowCount)
            if (handler is CraftingMenu) return craftingTable(i)
            if (handler is FurnaceMenu) return furnace(i)
            if (handler is BlastFurnaceMenu) return furnace(i)
            if (handler is SmokerMenu) return furnace(i)
            if (handler is DispenserMenu) return generic3x3(i)
            if (handler is EnchantmentMenu) return enchantmentTable(i)
            if (handler is BrewingStandMenu) return brewingStand(i)
            if (handler is MerchantMenu) return villager(i)
            if (handler is BeaconMenu) return beacon(i)
            if (handler is AnvilMenu) return anvil(i)
            if (handler is HopperMenu) return hopper(i)
            if (handler is ShulkerBoxMenu) return genericContainer(i, 3)
            if (handler is HorseInventoryMenu) return handler.slots.firstOrNull { it.container === player.inventory && it.containerSlot == i }?.index ?: -1
            if (handler is CartographyTableMenu) return cartographyTable(i)
            if (handler is GrindstoneMenu) return grindstone(i)
            if (handler is LecternMenu) return lectern()
            if (handler is LoomMenu) return loom(i)
            return if (handler is StonecutterMenu) stonecutter(i) else -1
        } ?: -1
    }

    private fun survivalInventory(i: Int): Int {
        if (isHotbar(i)) return 36 + i
        return if (isArmor(i)) 5 + (i - 36) else i
    }

    private fun SafeClientEvent.creativeInventory(i: Int): Int {
        return try {
            if (mc.gui.screen() !is CreativeModeInventoryScreen || CreativeModeInventoryScreen.selectedTab?.type != CreativeModeTab.Type.INVENTORY) -1 else survivalInventory(
                i
            )
        } catch (e: Exception) {
            -1
        }
    }

    private fun genericContainer(i: Int, rows: Int): Int {
        if (isHotbar(i)) return (rows + 3) * 9 + i
        return if (isMain(i)) rows * 9 + (i - 9) else -1
    }

    private fun craftingTable(i: Int): Int {
        if (isHotbar(i)) return 37 + i
        return if (isMain(i)) i + 1 else -1
    }

    private fun furnace(i: Int): Int {
        if (isHotbar(i)) return 30 + i
        return if (isMain(i)) 3 + (i - 9) else -1
    }

    private fun generic3x3(i: Int): Int {
        if (isHotbar(i)) return 36 + i
        return if (isMain(i)) i else -1
    }

    private fun enchantmentTable(i: Int): Int {
        if (isHotbar(i)) return 29 + i
        return if (isMain(i)) 2 + (i - 9) else -1
    }

    private fun brewingStand(i: Int): Int {
        if (isHotbar(i)) return 32 + i
        return if (isMain(i)) 5 + (i - 9) else -1
    }

    private fun villager(i: Int): Int {
        if (isHotbar(i)) return 30 + i
        return if (isMain(i)) 3 + (i - 9) else -1
    }

    private fun beacon(i: Int): Int {
        if (isHotbar(i)) return 28 + i
        return if (isMain(i)) 1 + (i - 9) else -1
    }

    private fun anvil(i: Int): Int {
        if (isHotbar(i)) return 30 + i
        return if (isMain(i)) 3 + (i - 9) else -1
    }

    private fun hopper(i: Int): Int {
        if (isHotbar(i)) return 32 + i
        return if (isMain(i)) 5 + (i - 9) else -1
    }

    private fun cartographyTable(i: Int): Int {
        if (isHotbar(i)) return 30 + i
        return if (isMain(i)) 3 + (i - 9) else -1
    }

    private fun grindstone(i: Int): Int {
        if (isHotbar(i)) return 30 + i
        return if (isMain(i)) 3 + (i - 9) else -1
    }

    private fun lectern(): Int {
        return -1
    }

    private fun loom(i: Int): Int {
        if (isHotbar(i)) return 31 + i
        return if (isMain(i)) 4 + (i - 9) else -1
    }

    private fun stonecutter(i: Int): Int {
        if (isHotbar(i)) return 29 + i
        return if (isMain(i)) 2 + (i - 9) else -1
    }

    fun isHotbar(i: Int): Boolean {
        return i >= HOTBAR_START && i <= HOTBAR_END
    }

    fun isMain(i: Int): Boolean {
        return i >= MAIN_START && i <= MAIN_END
    }

    fun isArmor(i: Int): Boolean {
        return i >= ARMOR_START && i <= ARMOR_END
    }
}
